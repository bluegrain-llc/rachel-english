package com.rachelenglish.companion

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.source.AcademySource
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.media.PlaybackController
import com.rachelenglish.companion.ui.lesson.LessonScreen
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
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun capturePublicShowcase() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("captureShowcase") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val chapter = Chapter(10, "Everyday practice", 0)
        val lessons = listOf(
            Lesson(101, 201, 1, 10, "Find your rhythm", LessonType.TEXT, 0, "rhythm", "https://example.test/rhythm"),
            Lesson(102, 202, 1, 10, "Listen, then say it", LessonType.AUDIO, 1, "say-it", "https://example.test/say-it"),
            Lesson(103, 203, 1, 10, "Check your rhythm", LessonType.QUIZ, 2, "practice", "https://example.test/practice"),
        )
        val course = Course(1, "everyday", "Everyday pronunciation", "Build a small daily habit. Listen closely, repeat a phrase, and make it your own.",
            collections = listOf("Essentials"), chapters = listOf(chapter), lessons = lessons)
        val next = Course(2, "conversation", "Conversation practice", "Keep your English moving.",
            chapters = listOf(Chapter(20, "Getting started", 0)),
            lessons = listOf(Lesson(104, 204, 2, 20, "Start a conversation", LessonType.TEXT, 0, "conversation", "https://example.test/conversation")))
        val listening = Course(3, "listening", "Everyday listening", "Train your ear with short, everyday conversations.",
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
        val state = AppState(library = Library("showcase-sample", "Alex", listOf(course, next, listening)),
            contents = mapOf(102L to content, 103L to quizContent), signedIn = true, initialised = true,
            local = LocalState(lastLessonId = 102, completedIds = setOf(101), recentLessonIds = listOf(101),
                downloads = listOf(DownloadTask("showcase", 1, lessons.map { it.id }, includeVideo = true, status = DownloadStatus.READY)),
                assets = mapOf("sample" to LocalAsset("sample", "https://example.test/sample", "/sample", 186 * 1024 * 1024)),
                excludedDownloadCourseIds = setOf(2),
                quizAttempts = listOf(QuizAttempt("sample-answer", 103, answers = mapOf(301L to listOf(403L)), confirmed = setOf(301)))))
        val database = "showcase-${UUID.randomUUID()}.db"
        val repository = AcademyRepository(context, object : AcademySource {
            override fun hasSession() = true
            override suspend fun loadLibrary() = state.library
            override suspend fun loadContent(lesson: Lesson) = content
        }, database)
        repository.initialise()
        val playback = withContext(Dispatchers.Main) { PlaybackController(context, repository) }
        var screen by mutableStateOf("dashboard")
        try {
            compose.setContent {
                AcademyTheme {
                    Scaffold(topBar = {
                        TopAppBar(title = { Text("Rachel’s English Academy", maxLines = 1, style = MaterialTheme.typography.titleMedium) },
                            navigationIcon = { IconButton(onClick = {}) { Icon(Icons.Default.Menu, "Open menu") } },
                            actions = { IconButton(onClick = {}) { Icon(Icons.Default.Settings, "Settings and Help") } },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0E3327), titleContentColor = Color.White,
                                navigationIconContentColor = Color.White, actionIconContentColor = Color.White))
                    }) { padding ->
                        Box(Modifier.fillMaxSize().padding(padding)) {
                            key(screen) {
                                when (screen) {
                                    "dashboard" -> LibraryScreen(state, "My Dashboard", {}, {}, {})
                                    "courses" -> LibraryScreen(state, "All Courses", {}, {}, {})
                                    "course" -> CourseScreen(state, course, {})
                                    "quiz" -> AcademyLessonTheme { LessonScreen(state, lessons[2], quizContent, repository, playback, {}, {}) }
                                    "practice" -> AcademyLessonTheme { LessonScreen(state, lessons[1], content, repository, playback, {}, {}) }
                                    "settings" -> AccountScreen(state, {}, {}, {}, {}, {}, onDownloads = {})
                                    else -> OfflineCoursesScreen(state, {}, {}, {})
                                }
                            }
                        }
                    }
                }
            }
            val output = File(context.getExternalFilesDir(null), "showcase").apply { mkdirs() }
            for (name in listOf("dashboard", "courses", "course", "practice", "quiz", "settings", "offline")) {
                compose.runOnIdle { screen = name }
                compose.waitForIdle()
                if (name == "settings") compose.onNodeWithContentDescription("Save courses automatically").performScrollTo()
                if (name == "courses") compose.onNodeWithText("Search courses").assertIsDisplayed()
                if (name == "course") compose.onNodeWithContentDescription("Everyday practice, expanded").assertExists()
                if (name == "quiz") compose.onNodeWithText("Correct for this practice question.").performScrollTo()
                if (name == "practice") compose.onNodeWithText("Soundboard").assertIsDisplayed()
                compose.mainClock.advanceTimeBy(1000)
                compose.waitForIdle()
                Thread.sleep(300) // Let the Android window draw the settled Compose frame.
                compose.onRoot().captureToImage().asAndroidBitmap().let { image ->
                    File(output, "showcase-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        } finally {
            withContext(Dispatchers.Main) { playback.release() }
            repository.close()
            context.deleteDatabase(database)
        }
    }
}
