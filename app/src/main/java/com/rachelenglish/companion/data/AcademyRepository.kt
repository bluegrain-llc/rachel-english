package com.rachelenglish.companion.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rachelenglish.companion.data.source.AcademySource
import com.rachelenglish.companion.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Entity(tableName = "documents") data class StoredDocument(@PrimaryKey val key: String, val value: String)
@Entity(tableName = "account_assets", primaryKeys = ["accountId", "id"])
data class StoredAsset(val accountId: String, val id: String, val value: String)
@Entity(tableName = "lesson_contents", primaryKeys = ["accountId", "lessonId"])
data class StoredContent(val accountId: String, val lessonId: Long, val value: String)
@Dao interface DocumentDao {
    // SQLite accepts large TEXT values, but Android CursorWindow cannot return a row over ~2 MiB.
    // Chunk reads also recover libraries written by the original document schema without data loss.
    @Query("SELECT length(value) FROM documents WHERE `key` = :key") suspend fun documentLength(key: String): Int?
    @Query("SELECT substr(value, :start, :count) FROM documents WHERE `key` = :key") suspend fun documentChunk(key: String, start: Int, count: Int): String?
    @Transaction suspend fun get(key: String): String? {
        val length = documentLength(key) ?: return null
        return buildString {
            var start = 1
            while (start <= length) {
                append(documentChunk(key, start, 65_536) ?: error("Saved library changed while reading."))
                start += 65_536
            }
        }
    }
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(vararg documents: StoredDocument)
    @Query("SELECT * FROM account_assets WHERE accountId = :account") suspend fun assets(account: String): List<StoredAsset>
    @Query("SELECT lessonId FROM lesson_contents WHERE accountId = :account") suspend fun contentIds(account: String): List<Long>
    @Query("SELECT length(value) FROM lesson_contents WHERE accountId = :account AND lessonId = :lessonId") suspend fun contentLength(account: String, lessonId: Long): Int
    @Query("SELECT substr(value, :start, :count) FROM lesson_contents WHERE accountId = :account AND lessonId = :lessonId") suspend fun contentChunk(account: String, lessonId: Long, start: Int, count: Int): String
    @Transaction suspend fun contents(account: String): List<StoredContent> = contentIds(account).map { id ->
        val length = contentLength(account, id)
        StoredContent(account, id, buildString {
            var start = 1
            while (start <= length) {
                append(contentChunk(account, id, start, 65_536))
                start += 65_536
            }
        })
    }
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAssets(assets: List<StoredAsset>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putContents(contents: List<StoredContent>)
    @Query("DELETE FROM account_assets WHERE accountId = :account AND id IN (:ids)") suspend fun deleteAssets(account: String, ids: List<String>)
    @Transaction suspend fun saveLocal(document: StoredDocument, changed: List<StoredAsset>, account: String, removed: List<String>) {
        putAll(document)
        if (changed.isNotEmpty()) putAssets(changed)
        removed.chunked(500).forEach { if (it.isNotEmpty()) deleteAssets(account, it) }
    }
}
@Database(entities = [StoredDocument::class, StoredAsset::class, StoredContent::class], version = 2, exportSchema = true)
abstract class AcademyDatabase : RoomDatabase() { abstract fun documents(): DocumentDao }

class AcademyRepository(context: Context, val source: AcademySource, databaseName: String = "academy.db") {
    private val database = Room.databaseBuilder(context.applicationContext, AcademyDatabase::class.java, databaseName)
        .addMigrations(object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS account_assets (accountId TEXT NOT NULL, id TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(accountId, id))")
                db.execSQL("CREATE TABLE IF NOT EXISTS lesson_contents (accountId TEXT NOT NULL, lessonId INTEGER NOT NULL, value TEXT NOT NULL, PRIMARY KEY(accountId, lessonId))")
            }
        }).build()
    private val dao = database.documents()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val recordingJournal = RecordingJournal(context.filesDir)
    private val mutex = Mutex()
    private val contentMutex = Mutex()
    private val mutableState = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = mutableState.asStateFlow()
    @Volatile private var accountId: String = ""
    private var refreshGeneration = 0L

    suspend fun initialise() = mutex.withLock {
        accountId = dao.get("activeAccount") ?: ""
        val library = if (accountId.isBlank()) Library() else dao.get("$accountId:library")?.let { json.decodeFromString<Library>(it) } ?: Library()
        val local = if (accountId.isBlank()) LocalState() else loadLocal(accountId)
        val contents = if (accountId.isBlank()) emptyMap() else loadContents(accountId)
        mutableState.value = AppState(library, contents, local, signedIn = accountId.isNotBlank(), initialised = true)
    }

    suspend fun refresh(quiet: Boolean = false) {
        val generation = mutex.withLock {
            mutableState.value = mutableState.value.copy(loading = !quiet || mutableState.value.library.courses.isEmpty(), error = if (quiet) mutableState.value.error else null)
            ++refreshGeneration
        }
        try {
            val library = source.loadLibrary()
            require(library.accountId.isNotBlank()) { "The Academy did not identify your account. Please sign in again." }
            mutex.withLock {
                if (generation != refreshGeneration) throw CancellationException("The account changed during refresh.")
                val switching = accountId != library.accountId
                val local = if (switching) loadLocal(library.accountId) else mutableState.value.local
                val contents = if (switching) loadContents(library.accountId) else mutableState.value.contents
                withContext(NonCancellable) {
                    dao.putAll(StoredDocument("activeAccount", library.accountId), StoredDocument("${library.accountId}:library", json.encodeToString(library)))
                    accountId = library.accountId
                    mutableState.value = AppState(library, contents, local, signedIn = true, initialised = true)
                }
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                mutex.withLock {
                    if (generation == refreshGeneration) mutableState.value = mutableState.value.copy(loading = false)
                }
            }
            throw e
        } catch (e: Exception) {
            mutex.withLock {
                if (generation != refreshGeneration) throw CancellationException("The account changed during refresh.")
                mutableState.value = mutableState.value.copy(loading = false, error = if (quiet) mutableState.value.error else e.message ?: "Could not refresh courses. Try again.")
            }
            throw e
        }
    }

    suspend fun contentFor(lessonId: Long, force: Boolean = false): LessonContent = contentMutex.withLock {
        val lesson = state.value.lesson(lessonId) ?: error("Lesson is no longer in your library. Your course list updates automatically when online.")
        val cached = state.value.contents[lessonId]
        val legacyVideo = lesson.type == LessonType.VIDEO && cached != null && !cached.downloadableVideo && cached.videoUrl?.contains("/api/course_player/") == true
        val legacyAudio = lesson.type == LessonType.AUDIO && cached?.audioDownloadable == false
        if (!force && !legacyVideo && !legacyAudio) cached?.let { return@withLock it }
        val requestedAccount = accountId
        val content = try { source.loadContent(lesson) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { if (!force && cached != null) return@withLock cached else throw e }
        mutex.withLock {
            check(accountId == requestedAccount && state.value.signedIn) { "The account changed while loading this lesson." }
            val contents = state.value.contents + (lessonId to content)
            withContext(NonCancellable) {
                dao.putContents(listOf(StoredContent(accountId, lessonId, json.encodeToString(content))))
                mutableState.value = state.value.copy(contents = contents)
            }
        }
        content
    }

    suspend fun updateLocal(transform: (LocalState) -> LocalState) = mutex.withLock {
        check(accountId.isNotBlank() && state.value.signedIn) { "Sign in to save your study work." }
        val local = transform(state.value.local)
        withContext(NonCancellable) {
            persistLocal(accountId, state.value.local, local)
            mutableState.value = state.value.copy(local = local)
        }
    }

    suspend fun recoverRecordings() = mutex.withLock {
        check(state.value.signedIn && accountId.isNotBlank()) { "Sign in to recover your recordings." }
        val pending = withContext(Dispatchers.IO) { recordingJournal.pending(accountId) }
        if (pending.isEmpty()) return@withLock
        val local = state.value.local.copy(recordings = (state.value.local.recordings + pending).distinctBy { it.id })
        withContext(NonCancellable) {
            persistLocal(accountId, state.value.local, local)
            mutableState.value = state.value.copy(local = local)
            withContext(Dispatchers.IO) { pending.forEach(recordingJournal::clear) }
        }
    }

    suspend fun selectLesson(id: Long) = updateLocal { it.copy(lastLessonId = id, recentLessonIds = (listOf(id) + it.recentLessonIds).distinct().take(30)) }
    suspend fun completeLesson(id: Long) = updateLocal { it.copy(completedIds = it.completedIds + id, lastLessonId = id) }
    suspend fun savePosition(id: Long, position: Long) = updateLocal { it.copy(positions = it.positions + (id to position.coerceAtLeast(0))) }
    fun localFile(url: String): File? = state.value.local.assets.values.firstOrNull { it.url == url }?.let { asset -> File(asset.path).takeIf { it.isFile && it.length() == asset.bytes && asset.bytes > 0 } }
    suspend fun showError(message: String?) = mutex.withLock { mutableState.value = state.value.copy(error = message) }
    fun close() = database.close()

    suspend fun signOut(removeDownloads: Boolean) = mutex.withLock { withContext(NonCancellable) {
        ++refreshGeneration
        if (removeDownloads) {
            withContext(Dispatchers.IO) { state.value.local.assets.values.forEach { File(it.path).delete() } }
            val local = state.value.local.copy(assets = emptyMap(), downloads = emptyList())
            persistLocal(accountId, state.value.local, local)
        }
        dao.putAll(StoredDocument("activeAccount", ""))
        accountId = ""
        mutableState.value = AppState(initialised = true)
    } }

    private suspend fun loadLocal(account: String): LocalState = withContext(Dispatchers.IO) {
        val local = dao.get("$account:local")?.let { json.decodeFromString<LocalState>(it) } ?: LocalState()
        val rows = dao.assets(account).associate { it.id to json.decodeFromString<LocalAsset>(it.value) }
        val assets = local.assets + rows
        val pending = recordingJournal.pending(account)
        val recovered = local.copy(recordings = (local.recordings + pending).distinctBy { it.id })
        if (local.assets.isNotEmpty() || pending.isNotEmpty()) {
            dao.saveLocal(StoredDocument("$account:local", json.encodeToString(recovered.copy(assets = emptyMap()))),
                local.assets.values.filter { it.id !in rows }.map { StoredAsset(account, it.id, json.encodeToString(it)) }, account, emptyList())
            pending.forEach(recordingJournal::clear)
        }
        recovered.copy(assets = assets)
    }

    private suspend fun loadContents(account: String): Map<Long, LessonContent> = withContext(Dispatchers.IO) {
        val legacy = dao.get("$account:contents")?.let { json.decodeFromString<Map<Long, LessonContent>>(it) } ?: emptyMap()
        val rows = dao.contents(account).associate { it.lessonId to json.decodeFromString<LessonContent>(it.value) }
        if (legacy.isNotEmpty()) {
            dao.putContents(legacy.values.filter { it.lessonId !in rows }.map { StoredContent(account, it.lessonId, json.encodeToString(it)) })
            dao.putAll(StoredDocument("$account:contents", "{}"))
        }
        legacy + rows
    }

    private suspend fun persistLocal(account: String, previous: LocalState, current: LocalState) = withContext(Dispatchers.IO) {
        val changed = current.assets.filter { (id, asset) -> previous.assets[id] != asset }.map { (id, asset) -> StoredAsset(account, id, json.encodeToString(asset)) }
        val removed = previous.assets.keys.filter { it !in current.assets }
        dao.saveLocal(StoredDocument("$account:local", json.encodeToString(current.copy(assets = emptyMap()))), changed, account, removed)
    }
}
