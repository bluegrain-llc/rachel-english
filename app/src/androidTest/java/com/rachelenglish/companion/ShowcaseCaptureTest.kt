package com.rachelenglish.companion

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.compose.setContent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.download.DownloadPlanner
import com.rachelenglish.companion.data.source.AcademySource
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.media.PlaybackController
import com.rachelenglish.companion.ui.lesson.LessonScreen
import com.rachelenglish.companion.ui.lesson.RecordingSheet
import com.rachelenglish.companion.ui.lesson.RecordingTarget
import com.rachelenglish.companion.ui.components.AcademyTopBar
import com.rachelenglish.companion.ui.components.AcademyNavigationPane
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import com.rachelenglish.companion.ui.library.*
import com.rachelenglish.companion.ui.theme.AcademyLessonTheme
import com.rachelenglish.companion.ui.theme.AcademyTheme
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in asset capture. Uses production screens and original sample data, never a live account. */
@RunWith(AndroidJUnit4::class)
class ShowcaseCaptureTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun capturePublicShowcase() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("captureShowcase") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val chapter = Chapter(10, "Listen & notice", 0)
        val lessons = listOf(
            Lesson(101, 201, 1, 10, "Find your rhythm", LessonType.AUDIO, 0, "rhythm", "https://example.test/rhythm"),
            Lesson(102, 202, 1, 10, "Listen, then say it", LessonType.TEXT, 1, "say-it", "https://example.test/say-it"),
            Lesson(103, 203, 1, 11, "Make it a conversation", LessonType.AUDIO, 2, "practice", "https://example.test/practice"),
        )
        val course = Course(1, "everyday", "Everyday pronunciation", "Listen closely, find the rhythm and connect your words. Work through short phrases at normal and slow speeds, then practise in your own voice.",
            collections = listOf("Essentials"), chapters = listOf(chapter, Chapter(11, "Put it together", 1)), lessons = lessons)
        val next = Course(2, "conversation", "A little practice, every day", "Keep your English moving.", collections = listOf("Daily Plan"),
            chapters = listOf(Chapter(20, "Getting started", 0)),
            lessons = listOf(Lesson(104, 204, 2, 20, "Start a conversation", LessonType.TEXT, 0, "conversation", "https://example.test/conversation")))
        val listening = Course(3, "listening", "Listening in context", "Train your ear with short, everyday conversations.", collections = listOf("All Courses"),
            chapters = listOf(Chapter(30, "Listen closely", 0)),
            lessons = listOf(Lesson(105, 205, 3, 30, "Catch the key words", LessonType.AUDIO, 0, "listen", "https://example.test/listen")))
        val quizContent = LessonContent(103, quiz = Quiz(listOf(QuizQuestion(301,
            "<p>Which word carries the main stress in ‘See you tomorrow’?</p>",
            listOf(QuizChoice(401, "See", false), QuizChoice(402, "you", false), QuizChoice(403, "tomorrow", true)),
            "<p>‘Tomorrow’ carries the main stress. Let the other words flow into it.</p>")), gradingSupported = true))
        val content = LessonContent(102, soundboard = listOf(
            PhraseClip("morning", "Good morning. How are you?", "https://example.test/morning.mp3", "https://example.test/morning-slow.mp3"),
            PhraseClip("ready", "Ready when you are.", "https://example.test/ready.mp3", "https://example.test/ready-slow.mp3"),
            PhraseClip("tomorrow", "See you tomorrow!", "https://example.test/tomorrow.mp3", "https://example.test/tomorrow-slow.mp3"),
        ))
        val sampleContents = mapOf(101L to LessonContent(101, audioUrl = "https://example.test/morning.mp3", audioDownloadable = true),
            102L to content, 103L to LessonContent(103, audioUrl = "https://example.test/ready.mp3", audioDownloadable = true))
        val sampleFiles = mutableListOf<File>()
        val sampleAssets = sampleContents.values.flatMap { DownloadPlanner.assets(it, true) }.associate { spec ->
            val phraseNumber = when { spec.url.contains("morning") -> 1; spec.url.contains("ready") -> 2; else -> 3 }
            val asset = "focus-phrase-$phraseNumber${if (spec.url.contains("slow")) "-slow" else ""}.wav"
            val file = File(context.cacheDir, "focus-${UUID.randomUUID()}.wav").also { sampleFiles += it }
            InstrumentationRegistry.getInstrumentation().context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
            spec.id to LocalAsset(spec.id, spec.url, file.path, file.length())
        }
        val state = AppState(library = Library("showcase-sample", "Alex", listOf(course, next, listening)),
            contents = sampleContents, signedIn = true, initialised = true,
            local = LocalState(lastLessonId = 102, completedIds = setOf(101), recentLessonIds = listOf(101),
                downloads = listOf(DownloadTask("showcase", 1, lessons.map { it.id }, includeVideo = true, status = DownloadStatus.READY)),
                assets = sampleAssets,
                excludedDownloadCourseIds = setOf(2),
                quizAttempts = listOf(QuizAttempt("sample-answer", 103, answers = mapOf(301L to listOf(403L)), confirmed = setOf(301)))))
        val quizLesson = lessons[2].copy(title = "Check your rhythm", type = LessonType.QUIZ)
        val quizState = state.copy(contents = state.contents + (103L to quizContent))
        val videoFile = File(context.cacheDir, "showcase-video-${UUID.randomUUID()}.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("synthetic-video.mp4").use { input ->
            videoFile.outputStream().use { output -> input.copyTo(output) }
        }
        val videoLesson = Lesson(106, 206, 1, 10, "Watch, then practise", LessonType.VIDEO, 3, "watch", "https://example.test/watch")
        val videoContent = LessonContent(106, videoUrl = videoFile.path, downloadableVideo = true)
        val videoState = state.copy(library = state.library.copy(courses = listOf(course.copy(lessons = course.lessons + videoLesson), next, listening)),
            contents = state.contents + (106L to videoContent))
        val videoScreens = setOf("video", "video-active", "video-fullscreen")
        val database = "showcase-${UUID.randomUUID()}.db"
        val repository = AcademyRepository(context, object : AcademySource {
            override fun hasSession() = true
            override suspend fun loadLibrary() = state.library
            override suspend fun loadContent(lesson: Lesson) = content
        }, database)
        repository.initialise()
        repository.refresh()
        repository.updateLocal { state.local }
        val playback = withContext(Dispatchers.Main) { PlaybackController(context, repository) }
        var screen by mutableStateOf("dashboard")
        var selectedAnswerColor = 0
        try {
            compose.activityRule.scenario.onActivity { activity -> activity.setContent {
                AcademyTheme {
                    selectedAnswerColor = MaterialTheme.colorScheme.primaryContainer.toArgb()
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth >= 840.dp
                    Row(Modifier.fillMaxSize()) {
                    if (wide && screen !in listOf("signin", "import-error", "recording")) AcademyNavigationPane {
                        if (screen in videoScreens) AcademyLessonTheme { CurriculumMenu(videoState, videoLesson, {}, {}, {}) }
                        else if (screen in listOf("practice", "quiz")) AcademyLessonTheme { CurriculumMenu(state, if (screen == "quiz") quizLesson else lessons[1], {}, {}, {}) }
                        else MainMenu(when (screen) { "courses" -> "All Courses"; "settings", "storage-dialog" -> "account"; "offline" -> "offline"; else -> "dashboard" }, {}, {})
                    }
                    Box(Modifier.weight(1f)) {
                    Scaffold(topBar = {
                        AcademyTopBar(when (screen) {
                            "dashboard", "signin", "import-error" -> "Rachel’s English"
                            "courses" -> "All Courses"
                            "course" -> "Course overview"
                            "practice", "quiz", "video", "video-active", "video-fullscreen" -> "Lesson & practice"
                            "settings", "storage-dialog" -> "Settings & Help"
                            "details" -> "Offline details"
                            else -> "Offline courses"
                        }, navigationIcon = { if (!wide && screen !in listOf("signin", "import-error")) IconButton(onClick = {}) { if (screen in listOf("course", "practice", "quiz") || screen in videoScreens) Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, "Back") else Icon(Icons.Default.Menu, "Open menu") } },
                            actions = { if (screen !in listOf("signin", "import-error")) IconButton(onClick = {}) { if (screen in listOf("practice", "quiz") || screen in videoScreens) Icon(Icons.Default.Menu, "Open curriculum") else Icon(Icons.Default.Settings, "Settings and Help") } })
                    }) { padding ->
                        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = androidx.compose.ui.Alignment.TopCenter) { Box(Modifier.widthIn(max = 920.dp).fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
                            key(screen) {
                                when (screen) {
                                    "dashboard" -> LibraryScreen(state, "My Dashboard", {}, {}, onNavigate = {})
                                    "courses" -> LibraryScreen(state, "All Courses", {}, {})
                                    "course" -> CourseScreen(state, course, {})
                                    "video", "video-active", "video-fullscreen" -> AcademyLessonTheme { LessonScreen(videoState, videoLesson, videoContent, repository, playback, {}, {}, onBack = {}) }
                                    "quiz" -> AcademyLessonTheme { LessonScreen(quizState, quizLesson, quizContent, repository, playback, {}, {}, onBack = {}) }
                                    "practice" -> AcademyLessonTheme { LessonScreen(state, lessons[1], content, repository, playback, {}, {}, onBack = {}) }
                                    "settings", "storage-dialog" -> AccountScreen(state, {}, {}, {}, {}, onDownloads = {})
                                    "signin" -> SignInScreen(false, null, {}, {}, {})
                                    "import-error" -> SignInScreen(false, "Your session has expired. Sign in again to import your courses.", {}, {}, {})
                                    "recording" -> RecordingSheet(state, lessons[1], RecordingTarget(null, "Listen, then say it", null), repository, playback, {})
                                    "details" -> DownloadsScreen(state, {}, {}, {}, {}, {}, {})
                                    else -> OfflineCoursesScreen(state, {}, {}, {}, onOpenCourse = {})
                                }
                            }
                        }
                    }
                    }
                    }
                    }
                    }
                }
            }
            }
            val output = File(context.getExternalFilesDir(null), "showcase").apply { mkdirs() }
            val screens = listOf("dashboard", "courses", "course", "practice", "quiz", "settings", "offline") +
                if (InstrumentationRegistry.getArguments().getString("reviewScreens") == "true") listOf("signin", "import-error", "recording", "details", "storage-dialog", "video", "video-active", "video-fullscreen") else emptyList()
            val requestedScreen = InstrumentationRegistry.getArguments().getString("captureScreen")
            for (name in requestedScreen?.let(::listOf) ?: screens) {
                compose.runOnIdle { if (name in videoScreens) playback.stop(); screen = name }
                compose.waitForIdle()
                if (name == "settings") {
                    val section = if (InstrumentationRegistry.getArguments().getString("captureSection") == "about") "About this app" else "Save courses automatically"
                    compose.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToNode(hasText(section))
                }
                if (name in videoScreens) {
                    compose.onNodeWithText("Play video").assertDoesNotExist()
                    compose.onNodeWithContentDescription("Play video").performScrollTo().assertIsDisplayed()
                    if (name != "video") {
                        compose.onNodeWithContentDescription("Play video").performClick()
                        compose.waitUntil(10000) { playback.state.value.playing && playback.state.value.positionMillis > 100 }
                        withContext(Dispatchers.Main) { playback.pause() }
                        if (name == "video-fullscreen") compose.onNodeWithText("Fullscreen").performScrollTo().performClick()
                    }
                }
                if (name == "courses") compose.onNodeWithText("Search courses").assertIsDisplayed()
                if (name == "course") compose.onNodeWithText("About").assertIsDisplayed()
                if (name == "quiz") compose.onNodeWithText("Question 1 of 1").performScrollTo()
                if (name == "practice") compose.onNode(hasText("Soundboard", substring = true) and !hasClickAction()).performScrollTo().assertIsDisplayed()
                if (name == "storage-dialog") compose.onNodeWithText("Download storage limit: 5.0 GiB").performScrollTo().performClick()
                compose.mainClock.advanceTimeBy(1000)
                compose.waitForIdle()
                Thread.sleep(600) // Let native WebViews and the Android window draw the settled frame.
                requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()).let { image ->
                    if (name == "quiz") {
                        val answer = compose.onNodeWithContentDescription("Answer 3: tomorrow").fetchSemanticsNode().boundsInRoot
                        if (answer.width > 8f && answer.height > 8f && answer.center.y in 0f..image.height.toFloat()) assertEquals("Selected answer must remain visible beneath embedded HTML", selectedAnswerColor, image.getPixel(answer.center.x.toInt(), answer.center.y.toInt()))
                    }
                    File(output, "showcase-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        } finally {
            withContext(Dispatchers.Main) { playback.release() }
            repository.close()
            context.deleteDatabase(database)
            videoFile.delete()
            sampleFiles.forEach { it.delete() }
        }
    }
}
