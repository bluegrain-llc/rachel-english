package com.rachelenglish.companion.ui.lesson

import android.Manifest
import android.media.MediaMetadataRetriever
import android.os.Build
import android.webkit.WebView
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.foundation.layout.Column
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click as clickWebView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.source.AcademySource
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.media.PlaybackController
import com.rachelenglish.companion.media.PlaybackState
import com.rachelenglish.companion.media.RecordingController
import com.rachelenglish.companion.ui.theme.AcademyLessonTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LessonPracticeTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val lesson = Lesson(101, 201, 1, 10, "Synthetic quiz", LessonType.QUIZ, 0, "synthetic", "https://example.test/lesson")
    private val quiz = Quiz(listOf(QuizQuestion(1, "<p>Choose A.</p>", listOf(QuizChoice(11, "A", true), QuizChoice(12, "B", false)), explanationHtml = "<p>A is the synthetic correct answer.</p>")), gradingSupported = true)
    private val content = LessonContent(lesson.id, quiz = quiz)
    private var sourceContent = content
    private lateinit var repository: AcademyRepository
    private lateinit var playback: PlaybackController
    private lateinit var databaseName: String
    private val files = mutableListOf<File>()

    @Before fun setup() = runBlocking {
        databaseName = "lesson-practice-${UUID.randomUUID()}.db"
        val source = object : AcademySource {
            override fun hasSession() = true
            override suspend fun loadLibrary() = Library("synthetic-practice-account", "Test student", listOf(Course(1, "synthetic", "Synthetic course", chapters = listOf(Chapter(10, "Part 1", 0)), lessons = listOf(lesson))))
            override suspend fun loadContent(lesson: Lesson) = sourceContent
        }
        repository = AcademyRepository(context, source, databaseName)
        repository.initialise(); repository.refresh(); repository.contentFor(lesson.id)
        withContext(Dispatchers.Main) { playback = PlaybackController(context, repository) }
        waitFor { playback.state.value.connected }
    }

    @After fun cleanup() = runBlocking {
        if (::playback.isInitialized) withContext(Dispatchers.Main) { playback.stop(); playback.release() }
        delay(200)
        if (::repository.isInitialized) {
            repository.state.value.local.recordings.forEach { File(it.path).delete() }
            repository.close()
        }
        if (::databaseName.isInitialized) context.deleteDatabase(databaseName)
        files.forEach(File::delete)
    }

    @Test fun quizControlsSaveAnswersAndARealLocalResult() {
        var continued = false
        compose.setContent {
            val state by repository.state.collectAsState()
            AcademyLessonTheme {
                LessonScreen(state, lesson, content, repository, playback, {}, { continued = true })
            }
        }
        compose.waitUntil(10000) { repository.state.value.local.quizAttempts.isNotEmpty() }
        compose.onNodeWithText("Confirm").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("A", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithText("Confirm").performScrollTo().performClick()
        compose.waitUntil(5000) { 1L in repository.state.value.local.quizAttempts.last().confirmed }
        compose.onNodeWithText("Finish practice").performScrollTo().performClick()
        compose.waitUntil(5000) { repository.state.value.local.quizAttempts.last().finishedAt > 0 }
        compose.onNodeWithText("Your practice score: 100%").assertExists()
        compose.onNodeWithText("This does not submit an official Academy quiz or grade.").assertExists()
        assertTrue(repository.state.value.local.completedIds.isEmpty())
        compose.onNodeWithText("Continue →").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(continued) }
        compose.onNodeWithText("Retry practice").performScrollTo().performClick()
        compose.waitUntil(5000) { repository.state.value.local.quizAttempts.size == 2 }
        assertEquals(0L, repository.state.value.local.quizAttempts.last().finishedAt)
        assertEquals(100, repository.state.value.local.quizAttempts.first().scorePercent)
    }

    @Test fun localAudioReallyPlaysAndStopsThroughTheMediaSession() = runBlocking {
        val file = File(context.cacheDir, "synthetic-${UUID.randomUUID()}.wav").also { files += it }
        writeSilenceWav(file, 3)
        withContext(Dispatchers.Main) { playback.play(file.absolutePath, "Synthetic local audio", lesson.id) }
        waitFor { playback.state.value.playing && playback.state.value.durationMillis > 0 }
        assertTrue(playback.state.value.durationMillis >= 2900)
        withContext(Dispatchers.Main) { playback.pause() }
        waitFor { !playback.state.value.playing }
        withContext(Dispatchers.Main) { playback.stop() }
        assertNull(playback.state.value.url)
    }

    @Test fun microphoneRecordingProducesAStoredPlayableTake() = runBlocking {
        if (Build.VERSION.SDK_INT >= 28) InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val recorder = RecordingController(context, repository, playback)
        try {
            withContext(Dispatchers.Main) { recorder.start(lesson.id, "synthetic-phrase") }
            assertTrue("Microphone start failed: ${recorder.state.value.error}", recorder.state.value.recording)
            delay(1100)
            withContext(Dispatchers.Main) { recorder.stop() }
            val take = repository.state.value.local.recordings.single()
            assertEquals("synthetic-phrase", take.phraseId)
            assertTrue(File(take.path).length() > 0)
            val metadata = MediaMetadataRetriever()
            try {
                metadata.setDataSource(take.path)
                assertTrue((metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) > 0)
            } finally { metadata.release() }
            assertFalse(recorder.state.value.recording)
        } finally { withContext(Dispatchers.Main) { recorder.release() } }
    }

    @Test fun nativeVideoRendersFullscreenSeeksAndPausesWhenLeaving() = runBlocking {
        val video = File(context.cacheDir, "synthetic-${UUID.randomUUID()}.mp4").also { files += it }
        InstrumentationRegistry.getInstrumentation().context.assets.open("synthetic-video.mp4").use { input -> video.outputStream().use { output -> input.copyTo(output) } }
        val url = "https://example.test/synthetic-video.mp4"
        repository.updateLocal { it.copy(assets = mapOf("synthetic-video" to LocalAsset("synthetic-video", url, video.path, video.length()))) }
        val videoLesson = lesson.copy(type = LessonType.VIDEO, title = "Synthetic native video")
        val videoContent = LessonContent(lesson.id, videoUrl = url, downloadableVideo = true)
        var showLesson by androidx.compose.runtime.mutableStateOf(true)
        compose.setContent {
            val state by repository.state.collectAsState()
            AcademyLessonTheme {
                if (showLesson) LessonScreen(state, videoLesson, videoContent, repository, playback, {}, {})
            }
        }
        compose.onNodeWithText("Play video").performScrollTo().performClick()
        waitFor { playback.state.value.playing && playback.state.value.video && playback.state.value.durationMillis > 0 }
        withContext(Dispatchers.Main) { playback.seekTo(1000); playback.setSpeed(1.25f) }
        waitFor { playback.state.value.positionMillis >= 900 && playback.state.value.speed == 1.25f }
        compose.onNodeWithText("Fullscreen").performScrollTo().performClick()
        compose.onNodeWithText("Close fullscreen").assertIsDisplayed().performClick()
        compose.onNodeWithText("Fullscreen").assertExists()
        compose.runOnIdle { showLesson = false }
        waitFor { !playback.state.value.playing }
        assertTrue(repository.state.value.local.completedIds.isEmpty())
        assertFalse(playback.state.value.hasCaptions)
    }

    @Test fun timedCaptionsAreLoadedAsActualLocalMediaTracks() = runBlocking {
        val video = File(context.cacheDir, "synthetic-${UUID.randomUUID()}.mp4").also { files += it }
        InstrumentationRegistry.getInstrumentation().context.assets.open("synthetic-video.mp4").use { input -> video.outputStream().use { output -> input.copyTo(output) } }
        val vtt = File(context.cacheDir, "synthetic-${UUID.randomUUID()}.vtt").also { files += it }
        vtt.writeText("WEBVTT\n\n00:00.000 --> 00:05.000\nSynthetic caption.\n")
        val captionUrl = "https://example.test/captions.vtt?language=eng"
        sourceContent = LessonContent(lesson.id, videoUrl = video.path, downloadableVideo = true, assets = listOf(AssetSpec("timed-caption", captionUrl, AssetKind.CAPTION)))
        repository.contentFor(lesson.id, force = true)
        repository.updateLocal { it.copy(assets = mapOf("timed-caption" to LocalAsset("timed-caption", captionUrl, vtt.path, vtt.length()))) }
        withContext(Dispatchers.Main) { playback.play(video.path, "Captioned synthetic video", lesson.id, video = true) }
        waitFor { playback.state.value.hasCaptions }
        assertTrue(playback.state.value.durationMillis > 0)
        withContext(Dispatchers.Main) { playback.stop() }
    }

    @Test fun readingAnInternalLessonLinkUsesContentNavigationWithoutOpeningTheWebsite() {
        val linkedUrl = "https://www.rachelsenglishacademy.com/courses/take/synthetic/texts/102-next-lesson"
        val reading = LessonContent(lesson.id, html = "<a style=\"display:block;padding:24px\" href=\"$linkedUrl\">Open another saved lesson</a>")
        var contentNavigation: String? = null
        var websiteNavigation: String? = null
        compose.setContent {
            val state by repository.state.collectAsState()
            AcademyLessonTheme {
                LessonScreen(state, lesson.copy(type = LessonType.TEXT), reading, repository, playback,
                    onOpenUrl = { websiteNavigation = it }, onComplete = {}, onContentLink = { contentNavigation = it })
            }
        }
        var readingView: WebView? = null
        onView(isAssignableFrom(WebView::class.java)).check { view, failure ->
            if (failure != null) throw failure
            readingView = view as WebView
        }
        compose.waitUntil(10000) { compose.runOnIdle { readingView?.let { it.progress == 100 && it.contentHeight > 0 } == true } }
        onView(isAssignableFrom(WebView::class.java)).perform(clickWebView())
        compose.waitUntil(5000) { contentNavigation != null }
        assertEquals(linkedUrl, contentNavigation)
        assertNull(websiteNavigation)
    }

    @Test fun audioSeekAvailabilityControlsTheRealSliderAndExplainsTheRestriction() {
        var player by androidx.compose.runtime.mutableStateOf(PlaybackState(durationMillis = 60000, seekable = false))
        var requestedPosition: Long? = null
        compose.setContent {
            AcademyLessonTheme { Column { AudioSeekControl(player, "synthetic audio") { requestedPosition = it } } }
        }
        compose.onNodeWithContentDescription("Seek synthetic audio").assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithText("Seeking is unavailable for this recording.").assertIsDisplayed()
        compose.runOnIdle { assertNull(requestedPosition); player = player.copy(seekable = true) }
        compose.onNodeWithContentDescription("Seek synthetic audio").assertIsEnabled().performSemanticsAction(SemanticsActions.SetProgress) { action -> assertTrue(action(30000f)) }
        compose.runOnIdle { assertEquals(30000L, requestedPosition) }
        compose.onNodeWithText("Seeking is unavailable for this recording.").assertDoesNotExist()
    }

    @Test fun closingARecordingKeepsTheSheetAndErrorWhenSavingFails() {
        if (Build.VERSION.SDK_INT >= 28) InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        var dismissed = false
        val recordingDirectory = File(context.filesDir, "recordings")
        val priorFiles = recordingDirectory.walkTopDown().filter(File::isFile).map { it.path }.toSet()
        try {
            compose.setContent {
                val state by repository.state.collectAsState()
                AcademyLessonTheme {
                    RecordingSheet(state, lesson, RecordingTarget("save-failure-phrase", "Synthetic save failure", null), repository, playback) { dismissed = true }
                }
            }
            compose.onNodeWithText("Record").performScrollTo().performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("Recording 0:01").fetchSemanticsNodes().isNotEmpty() }
            repository.close() // Real Room write failure; this is a unique test database.
            compose.onNodeWithText("Close").performScrollTo().performClick()
            compose.onNodeWithText("Finish your recording?").assertIsDisplayed()
            compose.onAllNodesWithText("Stop and save").onLast().performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("The take could not be saved", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("The take could not be saved", substring = true).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Retry save").assertExists()
            compose.runOnIdle { assertFalse(dismissed) }
            compose.onNodeWithText("Discard recording").performScrollTo().performClick()
            compose.onNodeWithText("Retry save").assertDoesNotExist()
        } finally {
            files += recordingDirectory.walkTopDown().filter(File::isFile).filter { it.path !in priorFiles }.toList()
        }
    }

    private suspend fun waitFor(condition: () -> Boolean) {
        repeat(100) { if (condition()) return; delay(100) }
        assertTrue("Timed out waiting for real player/recording state", condition())
    }

    private fun writeSilenceWav(file: File, seconds: Int) {
        val sampleRate = 44100
        val bytes = sampleRate * 2 * seconds
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        header.put("data".toByteArray()).putInt(bytes)
        file.outputStream().use { it.write(header.array()); it.write(ByteArray(bytes)) }
    }
}
