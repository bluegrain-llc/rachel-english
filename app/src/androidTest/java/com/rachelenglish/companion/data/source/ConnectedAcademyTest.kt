package com.rachelenglish.companion.data.source

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rachelenglish.companion.AcademyApplication
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.download.AssetIntegrity
import com.rachelenglish.companion.data.download.DownloadPlanner
import com.rachelenglish.companion.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Opt-in tests against the current, already signed-in account. No credentials or course fixtures.
 * Run online with -e connected true, then after a separate force-stop/airplane step with -e offline true.
 * These tests never call Complete & Continue, submit quiz answers, or change official progress.
 */
@RunWith(AndroidJUnit4::class)
class ConnectedAcademyTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val app: AcademyApplication get() = context.applicationContext as AcademyApplication
    private val repository get() = app.repository
    private val args get() = InstrumentationRegistry.getArguments()
    private val connected get() = args.getString("connected") == "true"
    private val offline get() = args.getString("offline") == "true"
    private val marker get() = File(context.filesDir, "connected-offline-marker.json")

    @Before fun onlyRunWhenExplicitlyRequested() = runBlocking {
        assumeTrue("Real-account tests require connected=true or offline=true.", connected || offline)
        await("Application repository initialisation", 20_000) { repository.state.value.initialised }
    }

    @Test fun connectedLibraryAndNativeVideoResolveFromTheRealAccount() = runBlocking {
        assumeTrue("Online-only integration case.", connected)
        repository.refresh()
        val state = repository.state.value
        assertTrue("The real account must be identified.", state.library.accountId.isNotBlank())
        assertTrue("The real enrolled library must not be empty.", state.library.courses.isNotEmpty())
        val lessons = state.library.courses.flatMap { it.lessons }
        assertTrue("Expected actual audio lessons.", lessons.any { it.type == LessonType.AUDIO })
        assertTrue("Expected actual video lessons.", lessons.any { it.type == LessonType.VIDEO })
        assertTrue("Expected actual teaching text.", lessons.any { it.type == LessonType.TEXT })
        assertTrue("Expected actual quiz practice.", lessons.any { it.type == LessonType.QUIZ })
        val candidates = essentials().orderedLessons().filter { it.type == LessonType.VIDEO && it.accessible }.take(3)
        var resolved: LessonContent? = null
        for (lesson in candidates) {
            val content = repository.contentFor(lesson.id, force = true)
            if (content.downloadableVideo && content.assets.any { it.kind == AssetKind.VIDEO && it.url == content.videoUrl }) {
                resolved = content
                break
            }
        }
        assertNotNull("No ordinary native video playback source was resolved for the inspected enrolled course.", resolved)
        assertTrue("A native video source must be HTTPS.", resolved!!.videoUrl?.startsWith("https://") == true)
        val captions = resolved.assets.filter { it.kind == AssetKind.CAPTION }
        captions.forEach { assertTrue("Only actual declared text-track endpoints are exposed.", it.url.substringBefore('?').endsWith(".vtt")) }
        report("Library imported: ${state.library.courses.size} courses, ${lessons.size} lessons; native video resolved; ${captions.size} timed caption tracks.")
    }

    @Test fun connectedWholeQuizSectionDownloadsWithVideoAndPracticeDependencies() = runBlocking {
        assumeTrue("Online-only integration case.", connected)
        repository.refresh()
        val course = essentials()
        val quiz = course.orderedLessons().firstOrNull { it.type == LessonType.QUIZ && it.accessible }
        assertNotNull("The selected real course has no quiz section.", quiz)
        val section = course.orderedLessons().filter { it.chapterId == quiz!!.chapterId && it.accessible }
        assertTrue("The complete quiz section must contain video.", section.any { it.type == LessonType.VIDEO })
        assertTrue("The complete quiz section must contain audio.", section.any { it.type == LessonType.AUDIO })
        val selected = section.toMutableList()
        // The first quiz section has no phrase table. Add one actual adjacent soundboard so the
        // same persisted package proves both the full section and native normal/slow practice.
        var soundboardLesson: Lesson? = null
        for (candidate in course.orderedLessons().filter { it.type == LessonType.TEXT && it.accessible && it.title.contains("soundboard", true) }) {
            val content = repository.contentFor(candidate.id)
            if (content.soundboard.any { it.normalUrl != null && it.slowUrl != null }) {
                soundboardLesson = candidate
                if (selected.none { it.id == candidate.id }) selected += candidate
                break
            }
        }
        assertNotNull("No actual normal/slow soundboard was found for offline verification.", soundboardLesson)
        val initialCompleted = repository.state.value.local.completedIds
        val initialRemote = course.remoteCompletedIds
        val taskId = app.courseDownloads.enqueue(course.id, selected.map { it.id }, includeVideo = true, allowMetered = true)
        val deadline = SystemClock.elapsedRealtime() + 5 * 60_000L
        var lastReport = 0L
        var pauseVerified = false
        while (true) {
            val task = repository.state.value.local.downloads.firstOrNull { it.id == taskId }
            assertNotNull("The durable download selection disappeared.", task)
            if (task!!.status == DownloadStatus.READY) {
                assertTrue("The transfer completed without an observable nonzero-progress pause; use a fresh test-owned selection to verify pause/resume.", pauseVerified)
                break
            }
            if (!pauseVerified && task.status == DownloadStatus.DOWNLOADING && task.bytes > 0) {
                app.courseDownloads.pause(taskId)
                val paused = repository.state.value.local.downloads.first { it.id == taskId }
                assertEquals("Pause did not update the durable task state.", DownloadStatus.PAUSED, paused.status)
                val bytesAtPause = paused.bytes
                delay(800)
                val stillPaused = repository.state.value.local.downloads.first { it.id == taskId }
                assertEquals("Paused progress advanced.", bytesAtPause, stillPaused.bytes)
                assertEquals(DownloadStatus.PAUSED, stillPaused.status)
                // A separate Room instance proves the pause state was committed, without killing the app.
                val persisted = AcademyRepository(context, repository.source)
                try {
                    persisted.initialise()
                    val savedPause = persisted.state.value.local.downloads.first { it.id == taskId }
                    assertEquals("Pause was not persisted in Room.", DownloadStatus.PAUSED, savedPause.status)
                    assertEquals(bytesAtPause, savedPause.bytes)
                } finally { persisted.close() }
                report("Real WorkManager transfer paused at $bytesAtPause bytes; state persisted and progress remained stable. Resuming.")
                app.courseDownloads.resume(taskId)
                pauseVerified = true
            }
            if (task.status in setOf(DownloadStatus.FAILED, DownloadStatus.NEEDS_SIGN_IN, DownloadStatus.PAUSED))
                fail("Download stopped in ${task.status}: ${task.error.orEmpty()}")
            if (task.status == DownloadStatus.WAITING_FOR_WIFI) app.courseDownloads.useMobileData(taskId)
            if (SystemClock.elapsedRealtime() - lastReport >= 10_000) {
                report("Selected real section: ${task.status}, ${task.bytes} bytes saved.")
                lastReport = SystemClock.elapsedRealtime()
            }
            if (SystemClock.elapsedRealtime() >= deadline) fail("Selected course section did not become READY within five minutes; final state ${task.status}.")
            delay(100)
        }
        val state = repository.state.value
        val requiredAssets = selected.flatMap { lesson ->
            val content = state.contents[lesson.id]
            assertNotNull("A selected lesson payload was not persisted.", content)
            if (lesson.type == LessonType.VIDEO) assertTrue("A selected video remains online-only.", content!!.downloadableVideo)
            DownloadPlanner.assets(content!!, includeVideo = true).filter { it.required }
        }.distinctBy { it.id }
        assertTrue("The package contains no real assets.", requiredAssets.isNotEmpty())
        verifyAssets(requiredAssets.map { it.id }, state)
        val videoLesson = selected.first { it.type == LessonType.VIDEO && state.contents[it.id]?.downloadableVideo == true }
        val audioLesson = selected.first { it.type == LessonType.AUDIO && state.contents[it.id]?.audioDownloadable == true }
        assertNotNull("The selected quiz was not parsed for native offline practice.", state.contents[quiz!!.id]?.quiz)
        assertTrue("The selected soundboard was not persisted.", state.contents[soundboardLesson!!.id]?.soundboard?.isNotEmpty() == true)
        assertTrue("Selected video bytes were not downloaded.", requiredAssets.any { it.kind == AssetKind.VIDEO && repository.localFile(it.url) != null })
        assertTrue("Selected phrase/quiz audio bytes were not downloaded.", requiredAssets.any { it.kind == AssetKind.AUDIO && repository.localFile(it.url) != null })
        assertEquals("This integration test must not complete lessons.", initialCompleted, state.local.completedIds)
        assertEquals("This integration test must not alter imported official completion.", initialRemote, state.course(course.id)!!.remoteCompletedIds)
        val payload = JSONObject()
            .put("accountId", state.library.accountId).put("courseId", course.id).put("taskId", taskId)
            .put("lessonIds", JSONArray(selected.map { it.id })).put("requiredAssetIds", JSONArray(requiredAssets.map { it.id }))
            .put("videoLessonId", videoLesson.id).put("audioLessonId", audioLesson.id)
            .put("soundboardLessonId", soundboardLesson.id).put("quizLessonId", quiz.id)
            .put("completedIds", JSONArray(initialCompleted.toList())).put("pauseResumeVerified", pauseVerified).put("createdAt", System.currentTimeMillis())
        withContext(Dispatchers.IO) { marker.writeText(payload.toString()) }
        report("Real section ready: ${section.size} section lessons plus ${selected.size - section.size} soundboard, ${requiredAssets.size} required assets, ${state.local.downloads.first { it.id == taskId }.bytes} bytes. Private cold-start marker saved.")
    }

    @Test fun offlineColdStartReadsThePersistedPackageAndActuallyPlaysVideoAndAudio() = runBlocking {
        assumeTrue("Offline-only integration case; force-stop and disable networking before running.", offline)
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        assertFalse("Disable actual device networking before the offline case; an argument alone is not offline proof.", network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
        assertTrue("Run the connected section download case first.", marker.isFile)
        val saved = withContext(Dispatchers.IO) { JSONObject(marker.readText()) }
        val state = repository.state.value
        assertTrue("Cold start lost the signed-in local library.", state.signedIn)
        assertEquals("The offline package belongs to a different account.", saved.getString("accountId"), state.library.accountId)
        val task = state.local.downloads.firstOrNull { it.id == saved.getString("taskId") }
        assertEquals("A complete package must remain ready after cold start.", DownloadStatus.READY, task?.status)
        assertTrue("Connected verification did not establish a real pause/resume cycle.", saved.getBoolean("pauseResumeVerified"))
        val requiredIds = saved.getJSONArray("requiredAssetIds").strings()
        verifyAssets(requiredIds, state)
        saved.getJSONArray("lessonIds").longs().forEach { id ->
            assertNotNull("A selected curriculum lesson was not restored.", state.lesson(id))
            assertNotNull("A selected lesson payload was not restored.", state.contents[id])
        }
        val quiz = state.contents[saved.getLong("quizLessonId")]?.quiz
        assertNotNull("Offline native quiz package is missing.", quiz)
        assertTrue("Offline quiz questions are empty.", quiz!!.questions.isNotEmpty())
        val soundboard = state.contents[saved.getLong("soundboardLessonId")]!!.soundboard
        val phrase = soundboard.firstOrNull { it.normalUrl != null && it.slowUrl != null }
        assertNotNull("Offline normal/slow phrase relationships are missing.", phrase)
        assertNotNull("The normal phrase file is absent.", repository.localFile(phrase!!.normalUrl!!))
        assertNotNull("The original slow phrase file is absent.", repository.localFile(phrase.slowUrl!!))
        val videoId = saved.getLong("videoLessonId")
        val videoContent = state.contents.getValue(videoId)
        val videoFile = repository.localFile(videoContent.videoUrl!!)
        assertNotNull("The private video file is absent.", videoFile)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(videoFile!!.absolutePath)
            assertTrue("The real local video has no readable duration.", (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) > 0)
            val frame = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            assertNotNull("The real downloaded video did not decode a frame offline.", frame)
            assertTrue("The decoded frame has no dimensions.", frame!!.width > 0 && frame.height > 0)
            frame.recycle()
        } finally { retriever.release() }
        await("Media3 connection", 20_000) { app.playback.state.value.connected }
        try {
            withContext(Dispatchers.Main) { app.playback.play(videoContent.videoUrl!!, state.lesson(videoId)!!.title, videoId, video = true) }
            await("Real local video playback", 20_000) { app.playback.state.value.playing && app.playback.state.value.video && app.playback.state.value.durationMillis > 0 }
            if (videoContent.assets.any { it.kind == AssetKind.CAPTION }) {
                await("Actual local caption track", 10_000) { app.playback.state.value.hasCaptions }
            }
            withContext(Dispatchers.Main) { app.playback.stop() }
            val audioId = saved.getLong("audioLessonId")
            val audio = state.contents.getValue(audioId).audioUrl!!
            assertNotNull("The real lesson audio file is absent.", repository.localFile(audio))
            withContext(Dispatchers.Main) { app.playback.play(audio, state.lesson(audioId)!!.title, audioId) }
            await("Real local lesson audio playback", 20_000) { app.playback.state.value.playing && !app.playback.state.value.video && app.playback.state.value.durationMillis > 0 }
            withContext(Dispatchers.Main) { app.playback.stop() }
            for (clip in listOf(phrase.normalUrl!!, phrase.slowUrl!!)) {
                withContext(Dispatchers.Main) { app.playback.play(clip, "Downloaded phrase practice", saved.getLong("soundboardLessonId")) }
                await("Real local normal/slow phrase playback", 10_000) { app.playback.state.value.playing && app.playback.state.value.durationMillis > 0 }
                withContext(Dispatchers.Main) { app.playback.stop() }
            }
        } finally { withContext(Dispatchers.Main) { app.playback.stop() } }
        assertEquals("Offline verification must not complete lessons.", saved.getJSONArray("completedIds").longs().toSet(), repository.state.value.local.completedIds)
        report("Cold-start offline verified: ${requiredIds.size} intact required files, actual decoded video frame, Media3 video/audio/normal/slow playback, persisted quiz, no completion writes.")
    }

    private fun essentials(): Course = repository.state.value.library.courses.firstOrNull { course ->
        course.collections.any { it.equals("Essentials", true) } && Regex("module\\s+1\\b", RegexOption.IGNORE_CASE).containsMatchIn(course.title)
    } ?: throw AssertionError("The real enrolled Essentials Module 1 course was not found.")

    private suspend fun verifyAssets(ids: List<String>, state: AppState) = withContext(Dispatchers.IO) {
        val directory = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(state.library.accountId)}")
        for (id in ids) {
            val asset = state.local.assets[id]
            assertNotNull("A required asset has no persisted local record.", asset)
            assertTrue("A required local asset is missing, truncated, or corrupt.", AssetIntegrity.isValid(asset!!, directory))
            assertNotNull("The local-first URL resolver cannot locate a required asset.", repository.localFile(asset.url))
        }
    }

    private suspend fun await(label: String, timeoutMillis: Long, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (!condition()) {
            if (SystemClock.elapsedRealtime() >= deadline) fail("Timed out waiting for $label.")
            delay(100)
        }
    }

    private fun report(message: String) { instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$message\n") }) }
    private fun JSONArray.longs(): List<Long> = (0 until length()).map { getLong(it) }
    private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
}
