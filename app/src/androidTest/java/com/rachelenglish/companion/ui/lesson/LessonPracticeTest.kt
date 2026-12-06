package com.rachelenglish.companion.ui.lesson

import android.Manifest
import android.media.MediaMetadataRetriever
import android.os.Build
import android.webkit.WebView
import android.database.sqlite.SQLiteDatabase
import androidx.media3.common.Player
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.foundation.layout.Column
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.web.sugar.Web.onWebView
import androidx.test.espresso.web.webdriver.DriverAtoms.findElement
import androidx.test.espresso.web.webdriver.DriverAtoms.webClick
import androidx.test.espresso.web.webdriver.Locator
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
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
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
        // Dispose the UI before closing the player/database it observes.
        try {
            compose.waitForIdle()
            compose.activityRule.scenario.close()
        } finally {
            if (::playback.isInitialized) withContext(Dispatchers.Main) { playback.stop(); playback.release() }
            delay(200)
            if (::repository.isInitialized) {
                repository.state.value.local.recordings.forEach { File(it.path).delete() }
                repository.close()
            }
            if (::databaseName.isInitialized) context.deleteDatabase(databaseName)
            files.forEach(File::delete)
        }
    }

    @Test fun longHtmlRestoresReadingPositionAfterWebViewExpands() = runBlocking {
        val saved = 2500
        repository.updateLocal { it.copy(lessonScroll = mapOf(lesson.id to saved)) }
        val reading = LessonContent(lesson.id, html = (1..150).joinToString("") { "<p>Synthetic reading paragraph $it.</p>" })
        var showLesson by androidx.compose.runtime.mutableStateOf(true)
        compose.setContent {
            val state by repository.state.collectAsState()
            AcademyLessonTheme {
                if (showLesson) LessonScreen(state, lesson.copy(type = LessonType.TEXT), reading, repository, playback, {}, {})
            }
        }
        fun readingOffset() = compose.onNode(hasScrollAction()).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value()
        compose.waitUntil(15000) { readingOffset() >= saved }
        delay(800)
        assertEquals(saved, repository.state.value.local.lessonScroll[lesson.id])
        compose.runOnIdle { showLesson = false }
        compose.waitForIdle()
        compose.runOnIdle { showLesson = true }
        compose.waitUntil(15000) { readingOffset() >= saved }
        assertEquals(saved, repository.state.value.local.lessonScroll[lesson.id])
    }

    @Test fun resumeCurrentLessonCanFlingPastTheBottomAndResumeAgain() = runBlocking {
        val readingLesson = lesson.copy(type = LessonType.TEXT, title = "Long resumed lesson")
        val reading = LessonContent(lesson.id,
            html = (1..300).joinToString("") { "<p>Reading paragraph $it with teaching notes.</p>" },
            soundboard = (1..150).map { PhraseClip("phrase-$it", "Example $it", "https://example.test/$it.wav") })
        repository.updateLocal { it.copy(lastLessonId = lesson.id, recentLessonIds = listOf(lesson.id), lessonScroll = mapOf(lesson.id to 2500)) }
        var showLesson by androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            val state by repository.state.collectAsState()
            AcademyLessonTheme {
                if (showLesson) {
                    LessonScreen(state, readingLesson, reading, repository, playback, {}, {}, onBack = { showLesson = false })
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        // Clear after the screen captures its initial position. Its rewrite
                        // proves the deferred HTML sizing and restoration have finished.
                        repository.updateLocal { it.copy(lessonScroll = it.lessonScroll - lesson.id) }
                    }
                }
                else com.rachelenglish.companion.ui.library.LibraryScreen(state, "My Dashboard", {}, { showLesson = true })
            }
        }
        fun offset() = compose.onNode(hasScrollAction()).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value()
        suspend fun resumeAt(saved: Int) {
            compose.onNodeWithText("Resume lesson").performScrollTo().performClick()
            compose.waitForIdle()
            compose.waitUntil(15000) { repository.state.value.local.lessonScroll[lesson.id] == saved && offset().toInt() == saved }
        }
        resumeAt(2500)
        compose.onNodeWithText("Open original lesson").performScrollTo().assertIsDisplayed()
        repeat(3) {
            compose.onNode(hasScrollAction()).performTouchInput { swipeUp(durationMillis = 100) }
            compose.waitForIdle()
        }
        compose.onNodeWithText("Open original lesson").assertIsDisplayed()
        compose.onNodeWithText("Complete & Continue").assertIsDisplayed().assertIsEnabled()
        compose.waitUntil(5000) { repository.state.value.local.lessonScroll[lesson.id] == offset().toInt() }
        val bottom = offset()
        assertTrue(bottom > 2500)
        compose.onNodeWithText("Course contents").performClick()
        resumeAt(bottom.toInt())
        compose.onNodeWithText("Open original lesson").assertIsDisplayed()
        assertTrue(repository.state.value.local.completedIds.isEmpty())
    }

    @Test fun leavingVideoBeforeControllerConnectsCancelsQueuedPlayback() = runBlocking {
        val video = File(context.cacheDir, "queued-${UUID.randomUUID()}.mp4").also { files += it }
        InstrumentationRegistry.getInstrumentation().context.assets.open("synthetic-video.mp4").use { input -> video.outputStream().use { input.copyTo(it) } }
        repository.savePosition(lesson.id, 1200)
        val pending = withContext(Dispatchers.Main) {
            PlaybackController(context, repository).also {
                assertFalse(it.state.value.connected)
                it.play(video.path, "Queued video", lesson.id, video = true)
                assertTrue(it.state.value.video)
                assertEquals(lesson.id, it.state.value.lessonId)
                // Lesson disposal must be able to identify and pause this queued request.
                it.pause()
            }
        }
        try {
            waitFor { pending.state.value.connected }
            delay(500)
            withContext(Dispatchers.Main) {
                assertFalse(pending.state.value.playing)
                assertEquals(0, pending.player()!!.mediaItemCount)
            }
            assertEquals(1200L, repository.state.value.local.positions[lesson.id])
        } finally { withContext(Dispatchers.Main) { pending.stop(); pending.release() } }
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
        compose.onNodeWithContentDescription("Answer 1: A").performScrollTo().performClick()
        compose.onNodeWithText("Confirm").performScrollTo().performClick()
        compose.waitUntil(5000) { 1L in repository.state.value.local.quizAttempts.last().confirmed }
        compose.onNodeWithText("Finish practice").performScrollTo().performClick()
        compose.waitUntil(5000) { repository.state.value.local.quizAttempts.last().finishedAt > 0 }
        compose.onNodeWithText("Your practice score: 100%").assertExists()
        compose.onNodeWithText("This does not submit an official Academy quiz or grade.").assertExists()
        assertTrue(repository.state.value.local.completedIds.isEmpty())
        compose.onNodeWithText("Continue").performScrollTo().performClick()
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

    @Test fun completedAudioRestartsWithOnePress() = runBlocking {
        val file = File(context.cacheDir, "completed-${UUID.randomUUID()}.wav").also { files += it }
        writeSilenceWav(file, 1)
        withContext(Dispatchers.Main) { playback.play(file.path, "Completed audio", lesson.id) }
        waitFor { playback.state.value.playing }
        repeat(100) {
            if (withContext(Dispatchers.Main) { playback.player()?.playbackState == Player.STATE_ENDED }) return@repeat
            delay(50)
        }
        withContext(Dispatchers.Main) {
            assertEquals(Player.STATE_ENDED, playback.player()?.playbackState)
            playback.toggle()
        }
        waitFor { playback.state.value.playing }
    }

    @Test fun rapidCheckboxSelectionsMergeBeforeRecomposition() {
        val multiple = quiz.copy(questions = quiz.questions.map { it.copy(multiple = true) })
        compose.setContent {
            val state by repository.state.collectAsState()
            AcademyLessonTheme { LessonScreen(state, lesson, content.copy(quiz = multiple), repository, playback, {}, {}) }
        }
        compose.waitUntil(10000) { repository.state.value.local.quizAttempts.isNotEmpty() }
        val selectA = compose.onNodeWithContentDescription("Answer 1: A").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        val selectB = compose.onNodeWithContentDescription("Answer 2: B").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnIdle { selectA(); selectB() }
        compose.waitUntil(5000) { repository.state.value.local.quizAttempts.last().answers[1]?.size == 2 }
        assertEquals(setOf(11L, 12L), repository.state.value.local.quizAttempts.last().answers[1]?.toSet())
    }

    @Test fun initialPracticeSaveFailureIsVisibleAndCanBeRetried() {
        SQLiteDatabase.openDatabase(context.getDatabasePath(databaseName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("CREATE TRIGGER fail_practice_save BEFORE INSERT ON documents WHEN NEW.`key`='synthetic-practice-account:local' BEGIN SELECT RAISE(FAIL, 'Synthetic save failure'); END")
        }
        compose.setContent {
            val state by repository.state.collectAsState()
            AcademyLessonTheme { LessonScreen(state, lesson, content, repository, playback, {}, {}) }
        }
        compose.waitUntil(10000) { compose.onAllNodesWithText("Retry practice").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Preparing your practice attempt…").assertDoesNotExist()
        compose.onNodeWithText("Synthetic save failure", substring = true).assertExists()
        SQLiteDatabase.openDatabase(context.getDatabasePath(databaseName).path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("DROP TRIGGER fail_practice_save") }
        compose.onNodeWithText("Retry practice").performScrollTo().performClick()
        compose.waitUntil(5000) { repository.state.value.local.quizAttempts.isNotEmpty() }
        compose.onNodeWithText("Confirm").assertExists()
    }

    @Test fun focusedSoundboardUsesProvidedSlowAudioAndStopsWhenChangingPhrase() = runBlocking {
        val normal = File(context.cacheDir, "focus-normal-${UUID.randomUUID()}.wav").also { files += it }
        val slow = File(context.cacheDir, "focus-slow-${UUID.randomUUID()}.wav").also { files += it }
        writeSilenceWav(normal, 5)
        writeSilenceWav(slow, 5)
        val board = LessonContent(lesson.id, soundboard = listOf(
            PhraseClip("first", "First sample phrase", normal.path, slow.path),
            PhraseClip("second", "Second sample phrase", normal.path, slow.path),
        ))
        compose.setContent {
            val state by repository.state.collectAsState()
            AcademyLessonTheme { LessonScreen(state, lesson, board, repository, playback, {}, {}) }
        }
        compose.onNodeWithText("Play slowly").performScrollTo().performClick()
        waitFor { playback.state.value.playing }
        assertEquals(slow.path, playback.state.value.url)
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.onNodeWithText("Second sample phrase").assertExists()
        waitFor { !playback.state.value.playing }
        compose.onNodeWithText("Record", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("Record yourself").assertExists()
        Unit
    }

    @Test fun longSoundboardCanPlayNearTheEndAndReachTheFinalAction() = runBlocking {
        val file = File(context.cacheDir, "long-soundboard-${UUID.randomUUID()}.wav").also { files += it }
        writeSilenceWav(file, 3)
        val phrases = (1..1200).map { n -> PhraseClip("synthetic-$n", "Example $n", file.absolutePath) }
        val board = LessonContent(lesson.id, html = "<p>Soundboard teaching notes.</p>", soundboard = phrases)
        val textLesson = lesson.copy(type = LessonType.TEXT, title = "Long synthetic soundboard")
        compose.setContent {
            val state by repository.state.collectAsState()
            AcademyLessonTheme { LessonScreen(state, textLesson, board, repository, playback, {}, {}) }
        }
        compose.onNodeWithText("Choose phrase").performScrollTo().performClick()
        compose.onNodeWithText("Search phrases").performScrollTo().performTextInput("Example 1190")
        compose.onNode(hasText("Example 1190") and !hasSetTextAction()).performScrollTo().performClick()
        compose.onNodeWithContentDescription("Example 1190: Play normal recording").performScrollTo().performClick()
        waitFor { playback.state.value.playing && playback.state.value.durationMillis > 0 }
        compose.onNodeWithText("Open original lesson").performScrollTo().assertIsDisplayed()
        assertTrue(repository.state.value.local.completedIds.isEmpty())
    }

    @Test fun retainedReadingViewResizesWhenTheHtmlChanges() {
        var html by androidx.compose.runtime.mutableStateOf("<p>Short text.</p>")
        compose.setContent { Column { LessonHtml(html, repository, {}) } }
        var web: WebView? = null
        onView(isAssignableFrom(WebView::class.java)).check { view, failure ->
            if (failure != null) throw failure
            web = view as WebView
        }
        compose.waitUntil(10000) { compose.runOnIdle { web?.progress == 100 && (web?.contentHeight ?: 0) > 0 } }
        compose.runOnIdle { html = "<p>A longer teaching paragraph.</p>".repeat(20) }
        compose.waitUntil(10000) { compose.runOnIdle { (web?.height ?: 0) > context.resources.displayMetrics.density * 200 } }
    }

    @Test fun failedRecordingSaveSurvivesControllerDisposalAndRepositoryRestart() = runBlocking {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val recorder = RecordingController(context, repository, playback)
        withContext(Dispatchers.Main) { recorder.start(lesson.id, "recover-after-disposal") }
        assertTrue(recorder.state.value.recording)
        delay(1000)
        repository.close()
        withContext(Dispatchers.Main) {
            assertFalse(recorder.stop())
            recorder.release()
        }
        delay(300)
        val source = repository.source
        repository = AcademyRepository(context, source, databaseName)
        repository.initialise()
        val take = repository.state.value.local.recordings.single { it.phraseId == "recover-after-disposal" }
        assertTrue(File(take.path).length() > 0)
        assertTrue(take.durationMillis >= 250)
        assertFalse(File(take.path + ".pending.json").exists())
    }

    @Test fun reopeningRecordingsRecoversADisposedTakeAfterStorageRecovers() = runBlocking {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val recorder = RecordingController(context, repository, playback)
        withContext(Dispatchers.Main) { recorder.start(lesson.id, "recover-on-reopen") }
        assertTrue(recorder.state.value.recording)
        delay(1000)
        SQLiteDatabase.openDatabase(context.getDatabasePath(databaseName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("CREATE TRIGGER fail_recording_save BEFORE INSERT ON documents WHEN NEW.`key`='synthetic-practice-account:local' BEGIN SELECT RAISE(FAIL, 'Synthetic save failure'); END")
        }
        withContext(Dispatchers.Main) { assertFalse(recorder.stop()); recorder.release() }
        delay(300)
        SQLiteDatabase.openDatabase(context.getDatabasePath(databaseName).path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("DROP TRIGGER fail_recording_save") }
        repository.recoverRecordings()
        val take = repository.state.value.local.recordings.single { it.phraseId == "recover-on-reopen" }
        assertTrue(File(take.path).length() > 0)
        assertFalse(File(take.path + ".pending.json").exists())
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
        compose.onNodeWithText("Play video").assertDoesNotExist()
        compose.onNodeWithContentDescription("Play video").performScrollTo().assertIsDisplayed()
        onView(isAssignableFrom(androidx.media3.ui.PlayerView::class.java)).check { view, failure ->
            if (failure != null) throw failure
            assertTrue("The inline video widget must be visible before playback.", view.isShown && view.width > 0 && view.height > 0)
        }
        assertFalse("Video must wait for the learner to press play.", playback.state.value.playing)
        compose.onNodeWithContentDescription("Play video").performClick()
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
        // Espresso-Web targets the actual DOM link instead of blank container space.
        // JavaScript is enabled only in this synthetic test to run WebDriver atoms.
        compose.runOnIdle { readingView!!.settings.javaScriptEnabled = true }
        onWebView()
            .withElement(findElement(Locator.LINK_TEXT, "Open another saved lesson"))
            .perform(webClick())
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
