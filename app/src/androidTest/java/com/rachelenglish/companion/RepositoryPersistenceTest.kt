package com.rachelenglish.companion

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.source.AcademySource
import com.rachelenglish.companion.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import android.database.sqlite.SQLiteDatabase
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@RunWith(AndroidJUnit4::class)
class RepositoryPersistenceTest {
    @Test fun acceptedStudySaveFinishesAfterCancellationAndSurvivesLaterWrites() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "cancel-save-${UUID.randomUUID()}.db"
        var repository = AcademyRepository(context, FakeSource(), name)
        try {
            repository.initialise(); repository.refresh()
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.beginTransaction()
                val accepted = CompletableDeferred<Unit>()
                val save = launch(kotlinx.coroutines.Dispatchers.Default) {
                    repository.updateLocal { accepted.complete(Unit); it.copy(completedIds = it.completedIds + 100L) }
                }
                try { accepted.await(); save.cancel() } finally { db.endTransaction() }
                save.join()
            }
            assertTrue(100L in repository.state.value.local.completedIds)
            repository.savePosition(100, 456)
            repository.close()
            repository = AcademyRepository(context, FakeSource(), name)
            repository.initialise()
            assertTrue(100L in repository.state.value.local.completedIds)
            assertEquals(456L, repository.state.value.local.positions[100])
        } finally { repository.close(); context.deleteDatabase(name) }
    }

    @Test fun lessonLargerThanCursorWindowRestoresWithoutLosingTheAccount() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "large-content-${UUID.randomUUID()}.db"
        val content = LessonContent(100, html = "<p>" + "🗣 practice ".repeat(250_000) + "</p>")
        assertTrue(Json.encodeToString(content).toByteArray().size > 2 * 1024 * 1024)
        val source = object : AcademySource by FakeSource() { override suspend fun loadContent(lesson: Lesson) = content }
        var repository = AcademyRepository(context, source, name)
        try {
            repository.initialise(); repository.refresh(); repository.contentFor(100); repository.completeLesson(100)
            repository.close()
            repository = AcademyRepository(context, source, name)
            repository.initialise()
            assertTrue(repository.state.value.signedIn)
            assertEquals(content, repository.contentFor(100))
            assertTrue(100L in repository.state.value.local.completedIds)
        } finally { repository.close(); context.deleteDatabase(name) }
    }

    @Test fun entireCourseListCollectionsAndCurriculaOpenAfterRestartWithoutASessionOrNetwork() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "offline-library-${UUID.randomUUID()}.db"
        val fake = FakeSource()
        val template = fake.loadLibrary().courses.single()
        val library = Library("offline-student", "Student", listOf("Essentials", "Daily Plan", "All Courses").mapIndexed { index, collection ->
            val id = index + 1L
            template.copy(id = id, slug = "course-$id", title = "Course $id", collections = listOf(collection),
                lessons = template.lessons.map { it.copy(id = id * 100, courseId = id) })
        }, updatedAt = 123)
        var online = true
        var networkCalls = 0
        val source = object : AcademySource {
            override fun hasSession() = online
            override suspend fun loadLibrary(): Library {
                networkCalls++
                check(online) { "No network" }
                return library
            }
            override suspend fun loadContent(lesson: Lesson): LessonContent {
                networkCalls++
                check(online) { "No network" }
                return LessonContent(lesson.id, html = "<p>Saved lesson ${lesson.id}</p>")
            }
        }
        var repository = AcademyRepository(context, source, name)
        try {
            repository.initialise(); repository.refresh(); repository.contentFor(100)
            repository.close()
            online = false
            val callsBeforeRestart = networkCalls
            repository = AcademyRepository(context, source, name)
            repository.initialise()
            assertTrue(repository.state.value.signedIn)
            assertEquals(library, repository.state.value.library)
            assertEquals("<p>Saved lesson 100</p>", repository.contentFor(100).html)
            assertEquals(callsBeforeRestart, networkCalls)
            assertNotNull(runCatching { repository.refresh(quiet = true) }.exceptionOrNull())
            assertEquals(library, repository.state.value.library)
        } finally { repository.close(); context.deleteDatabase(name) }
    }

    private class FakeSource(var account: String = "student-a") : AcademySource {
        override fun hasSession() = true
        override suspend fun loadLibrary() = Library(account, "Test student", listOf(Course(1, "synthetic", "Synthetic course", chapters = listOf(Chapter(10, "Part 1", 0)), lessons = listOf(Lesson(100, 200, 1, 10, "Synthetic lesson", LessonType.TEXT, 0, "100-synthetic", "https://example.com/lesson")), remoteCompletedIds = setOf(101))), updatedAt = 1)
        override suspend fun loadContent(lesson: Lesson) = LessonContent(lesson.id, html = "<p>Synthetic fixture</p>")
    }

    @Test fun failedAutomaticRefreshKeepsSavedLibraryProgressAndExistingError() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "quiet-refresh-${UUID.randomUUID()}.db"
        var fail = false
        val fake = FakeSource()
        val source = object : AcademySource by fake {
            override suspend fun loadLibrary(): Library {
                if (fail) error("Connection lost")
                return fake.loadLibrary()
            }
        }
        val repository = AcademyRepository(context, source, name)
        try {
            repository.initialise(); repository.refresh(); repository.completeLesson(100)
            repository.showError("Existing recording error")
            val before = repository.state.value
            fail = true
            assertNotNull(runCatching { repository.refresh(quiet = true) }.exceptionOrNull())
            assertEquals(before, repository.state.value)
            fail = false
            repository.refresh(quiet = true)
            assertTrue(100L in repository.state.value.local.completedIds)
        } finally { repository.close(); context.deleteDatabase(name) }
    }

    @Test fun cancellingAutomaticRefreshClearsPendingLoading() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "cancel-refresh-${UUID.randomUUID()}.db"
        val entered = CompletableDeferred<Unit>()
        val source = object : AcademySource by FakeSource() {
            override suspend fun loadLibrary(): Library {
                entered.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
        }
        val repository = AcademyRepository(context, source, name)
        try {
            repository.initialise()
            val pending = async { repository.refresh(quiet = true) }
            entered.await()
            assertTrue(repository.state.value.loading)
            pending.cancelAndJoin()
            assertFalse(repository.state.value.loading)
            assertNull(repository.state.value.error)
        } finally { repository.close(); context.deleteDatabase(name) }
    }

    @Test fun signOutInvalidatesAnInFlightRefreshAndItsPersistedAccount() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "refresh-race-${UUID.randomUUID()}.db"
        val entered = CompletableDeferred<Unit>()
        val response = CompletableDeferred<Library>()
        val fake = FakeSource()
        var hold = false
        val source = object : AcademySource by fake {
            override suspend fun loadLibrary(): Library {
                if (!hold) return fake.loadLibrary()
                entered.complete(Unit)
                return response.await()
            }
        }
        var repository = AcademyRepository(context, source, name)
        try {
            repository.initialise(); repository.refresh()
            hold = true
            val refresh = async { repository.refresh() }
            entered.await()
            repository.signOut(false)
            response.complete(fake.loadLibrary())
            assertTrue(runCatching { refresh.await() }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
            assertFalse(repository.state.value.signedIn)
            repository.close()
            repository = AcademyRepository(context, source, name)
            repository.initialise()
            assertFalse(repository.state.value.signedIn)
        } finally { repository.close(); context.deleteDatabase(name) }
    }

    @Test fun failedAccountSwitchKeepsSubsequentSavesWithTheVisibleAccount() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "switch-failure-${UUID.randomUUID()}.db"
        val source = FakeSource()
        var repository = AcademyRepository(context, source, name)
        try {
            repository.initialise(); repository.refresh()
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("INSERT OR REPLACE INTO documents (`key`,value) VALUES (?,?)", arrayOf("student-b:local", "corrupt"))
            }
            source.account = "student-b"
            assertNotNull(runCatching { repository.refresh() }.exceptionOrNull())
            assertEquals("student-a", repository.state.value.library.accountId)
            repository.completeLesson(100)
            repository.close()
            repository = AcademyRepository(context, source, name)
            repository.initialise()
            assertEquals("student-a", repository.state.value.library.accountId)
            assertTrue(100L in repository.state.value.local.completedIds)
        } finally { repository.close(); context.deleteDatabase(name) }
    }

    @Test fun localStudySurvivesRestartRefreshAndSignOutButIsIsolatedByAccount() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "repository-${UUID.randomUUID()}.db"
        val source = FakeSource()
        var repository = AcademyRepository(context, source, name)
        try {
            repository.initialise(); repository.refresh(); repository.contentFor(100)
            repository.completeLesson(100); repository.savePosition(100, 3210)
            repository.updateLocal { it.copy(quizAttempts = listOf(QuizAttempt("attempt", 100, answers = mapOf(7L to listOf(9L)), confirmed = setOf(7), questionIndex = 1)), wifiOnly = false) }
            repository.close()
            repository = AcademyRepository(context, source, name)
            repository.initialise()
            assertTrue(repository.state.value.signedIn)
            assertTrue(100L in repository.state.value.local.completedIds)
            assertEquals(3210L, repository.state.value.local.positions[100])
            assertEquals(listOf(9L), repository.state.value.local.quizAttempts.single().answers[7])
            assertEquals("<p>Synthetic fixture</p>", repository.state.value.contents[100]?.html)
            repository.refresh()
            assertTrue(100L in repository.state.value.local.completedIds)
            repository.signOut(false)
            assertFalse(repository.state.value.signedIn)
            source.account = "student-b"; repository.refresh()
            assertTrue(repository.state.value.local.completedIds.isEmpty())
            assertTrue(repository.state.value.contents.isEmpty())
            source.account = "student-a"; repository.refresh()
            assertTrue(100L in repository.state.value.local.completedIds)
            assertFalse(repository.state.value.local.wifiOnly)
        } finally { repository.close(); context.deleteDatabase(name) }
    }

    @Test fun removingDownloadedMaterialsPreservesRecordingsAndLearningHistory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "repository-${UUID.randomUUID()}.db"
        val source = FakeSource()
        val repository = AcademyRepository(context, source, name)
        val asset = File(context.cacheDir, "asset-${UUID.randomUUID()}").apply { writeText("synthetic asset") }
        val take = File(context.cacheDir, "take-${UUID.randomUUID()}").apply { writeText("synthetic take") }
        try {
            repository.initialise(); repository.refresh(); repository.completeLesson(100)
            repository.updateLocal { it.copy(assets = mapOf("asset" to LocalAsset("asset", "https://example.com/a", asset.path, asset.length())), recordings = listOf(RecordingTake("take",100,path=take.path,createdAt=1,durationMillis=1000))) }
            repository.signOut(true)
            assertFalse(asset.exists()); assertTrue(take.exists())
            repository.refresh()
            assertTrue(repository.state.value.local.assets.isEmpty())
            assertTrue(100L in repository.state.value.local.completedIds)
            assertEquals(take.path, repository.state.value.local.recordings.single().path)
        } finally { repository.close(); context.deleteDatabase(name); asset.delete(); take.delete() }
    }

    @Test fun legacyDocumentDatabaseMigratesOfflineContentAndAssetsWithoutLosingStudyWork() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "repository-${UUID.randomUUID()}.db"
        val source = FakeSource()
        val file = File(context.cacheDir, "legacy-${UUID.randomUUID()}").apply { writeText("synthetic legacy asset") }
        val asset = LocalAsset("legacy", "https://example.com/legacy", file.path, file.length())
        val local = LocalState(completedIds = setOf(100), positions = mapOf(100L to 42L), assets = mapOf(asset.id to asset))
        val databasePath = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(databasePath, null).use { db ->
            db.execSQL("CREATE TABLE documents (`key` TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)")
            mapOf("activeAccount" to "student-a", "student-a:library" to Json.encodeToString(source.loadLibrary()), "student-a:local" to Json.encodeToString(local), "student-a:contents" to Json.encodeToString(mapOf(100L to LessonContent(100, html = "<p>Offline legacy text</p>")))).forEach { (key, value) -> db.execSQL("INSERT INTO documents (`key`,value) VALUES (?,?)", arrayOf(key,value)) }
            db.version = 1
        }
        val repository = AcademyRepository(context, source, name)
        try {
            repository.initialise()
            assertTrue(repository.state.value.signedIn)
            assertTrue(100L in repository.state.value.local.completedIds)
            assertEquals(42L, repository.state.value.local.positions[100])
            assertEquals(file.path, repository.localFile(asset.url)?.path)
            assertEquals("<p>Offline legacy text</p>", repository.state.value.contents[100]?.html)
            SQLiteDatabase.openDatabase(databasePath.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT count(*) FROM account_assets", null).use { it.moveToFirst(); assertEquals(1,it.getInt(0)) }
                db.rawQuery("SELECT count(*) FROM lesson_contents", null).use { it.moveToFirst(); assertEquals(1,it.getInt(0)) }
            }
        } finally { repository.close(); context.deleteDatabase(name); file.delete() }
    }

    @Test fun frequentPlaybackProgressDoesNotRewriteTheOfflineAssetLibrary() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "repository-${UUID.randomUUID()}.db"
        val repository = AcademyRepository(context, FakeSource(), name)
        try {
            repository.initialise(); repository.refresh()
            repository.updateLocal { it.copy(assets = (1..1000).associate { n -> "asset-$n" to LocalAsset("asset-$n", "https://example.com/$n", "synthetic-$n", n.toLong()) }) }
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("CREATE TABLE test_asset_writes (count INTEGER NOT NULL)")
                db.execSQL("INSERT INTO test_asset_writes VALUES (0)")
                db.execSQL("CREATE TRIGGER record_asset_write AFTER INSERT ON account_assets BEGIN UPDATE test_asset_writes SET count=count+1; END")
                repeat(20) { repository.savePosition(100, it.toLong()) }
                db.rawQuery("SELECT count FROM test_asset_writes", null).use { it.moveToFirst(); assertEquals(0,it.getInt(0)) }
                repository.updateLocal { local -> local.copy(assets = local.assets + ("asset-1" to local.assets.getValue("asset-1").copy(bytes = 200))) }
                db.rawQuery("SELECT count FROM test_asset_writes", null).use { it.moveToFirst(); assertEquals(1,it.getInt(0)) }
            }
        } finally { repository.close(); context.deleteDatabase(name) }
    }
    @Test fun fullLibraryLargerThanAndroidCursorWindowSurvivesColdStart() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "large-library-${UUID.randomUUID()}.db"
        val lessons = (1L..7004L).map { id -> Lesson(id, id + 10000, 1, 10, "Lesson $id 🗣 " + "Synthetic pronunciation practice. ".repeat(8), LessonType.TEXT, id.toInt(), "$id-synthetic", "https://example.com/lessons/$id") }
        val library = Library("large-student", "Synthetic student", listOf(Course(1, "large", "Large course", chapters = listOf(Chapter(10, "Lessons", 0)), lessons = lessons)))
        assertTrue(Json.encodeToString(library).toByteArray().size > 2 * 1024 * 1024)
        val source = object : AcademySource by FakeSource() { override suspend fun loadLibrary() = library }
        var repository = AcademyRepository(context, source, name)
        try {
            repository.initialise(); repository.refresh(); repository.savePosition(7004, 1234)
            repository.close()
            repository = AcademyRepository(context, source, name)
            repository.initialise()
            assertTrue(repository.state.value.signedIn)
            assertEquals(library, repository.state.value.library)
            assertEquals(1234L, repository.state.value.local.positions[7004])
        } finally { repository.close(); context.deleteDatabase(name) }
    }

}
