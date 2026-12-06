package com.rachelenglish.companion.ui.library

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.ui.theme.AcademyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryUiTest {
    @get:Rule val compose = createComposeRule()

    private val first = Lesson(11, 111, 1, 101, "Listen and repeat", LessonType.AUDIO, 0, "listen", "https://example.test/listen")
    private val second = Lesson(12, 112, 1, 101, "Reflect on your practice", LessonType.TEXT, 1, "reflect", "https://example.test/reflect")
    private val course = Course(1, "vowels", "Vowel course", collections = listOf("All Courses"), chapters = listOf(Chapter(101, "Part 1", 0)), lessons = listOf(first, second))
    private val state = AppState(library = Library("synthetic-account", "Student", listOf(course)), signedIn = true, initialised = true)

    @Test fun offlineSummaryCountsCompleteLessonsAndExplainsOnlineOnlyActivities() {
        val external = second.copy(id = 13, type = LessonType.EXTERNAL, title = "Live activity")
        val selectedCourse = course.copy(lessons = listOf(first, second, external))
        val local = LocalState(downloads = listOf(DownloadTask("partial", course.id, listOf(second.id), status = DownloadStatus.READY)))
        compose.setContent { AcademyTheme { OfflineCoursesScreen(state.copy(
            library = state.library.copy(courses = listOf(selectedCourse)),
            contents = mapOf(second.id to LessonContent(second.id, html = "<p>Saved text</p>")), local = local,
        ), {}, {}, {}) } }
        compose.onNodeWithText("1 of 3 lessons available offline · 1 need internet").assertExists()
        compose.onNodeWithText("Selected materials saved").assertExists()
    }

    @Test fun libraryHasNoManualRefreshAction() {
        compose.setContent { AcademyTheme { LibraryScreen(state, "My Dashboard", {}, {}) } }
        compose.onNodeWithText("Refresh library").assertDoesNotExist()
        compose.onAllNodesWithText(course.title).onFirst().assertIsDisplayed()
    }

    @Test fun emptyLibraryExplainsAutomaticUpdates() {
        compose.setContent { AcademyTheme { LibraryScreen(state.copy(library = Library()), "My Dashboard", {}, {}) } }
        compose.onNodeWithText("Refresh library").assertDoesNotExist()
        compose.onNodeWithText("Your courses update automatically when you are online. Saved courses remain available offline.").assertIsDisplayed()
    }

    @Test fun studyingCourseHasNoDownloadControls() {
        compose.setContent { AcademyTheme { CourseScreen(state, course, {}) } }
        compose.onNodeWithText("Download materials").assertDoesNotExist()
        compose.onNodeWithText("Download section").assertDoesNotExist()
        compose.onNode(hasText(first.title) and hasClickAction()).performScrollTo().assertIsDisplayed()
    }

    @Test fun settingsExposesAutomaticSavingAndVideoPreferences() {
        var automatic: Boolean? = null
        var videos: Boolean? = null
        var managed = false
        compose.setContent {
            AcademyTheme { AccountScreen(state, {}, {}, {}, {}, onDownloads = { managed = true },
                onAutomaticDownloads = { automatic = it }, onDownloadVideos = { videos = it }) }
        }
        compose.onNodeWithText("Save courses automatically").performScrollTo().performClick()
        compose.onNodeWithText("Include videos").performScrollTo().performClick()
        compose.onNodeWithText("Manage offline courses").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(false, automatic); assertEquals(false, videos); assertEquals(true, managed) }
    }

    @Test fun courseRemovalIncludesAllSelectionsAndRequiresConfirmation() {
        var removed: Long? = null
        val local = LocalState(downloads = listOf(
            DownloadTask("first", course.id, listOf(first.id), status = DownloadStatus.DOWNLOADING),
            DownloadTask("second", course.id, listOf(second.id), status = DownloadStatus.READY),
        ))
        compose.setContent { AcademyTheme { OfflineCoursesScreen(state.copy(local = local), {}, { removed = it }, {}) } }
        compose.onAllNodesWithText(course.title).assertCountEquals(1)
        compose.onNodeWithText("Remove from device").performScrollTo().performClick()
        compose.onNodeWithText("Keep course").performClick()
        compose.runOnIdle { assertEquals(null, removed) }
        compose.onNodeWithText("Remove from device").performClick()
        compose.onNodeWithText("Remove course").performClick()
        compose.runOnIdle { assertEquals(course.id, removed) }
    }

    @Test fun removedCourseCanBeSavedAgainFromSettings() {
        var saved: Long? = null
        compose.setContent { AcademyTheme { OfflineCoursesScreen(state.copy(local = LocalState(excludedDownloadCourseIds = setOf(course.id))), { saved = it }, {}, {}) } }
        compose.onNodeWithText("Not saved · Automatic saving excluded").assertExists()
        compose.onNodeWithText("Save offline").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(course.id, saved) }
    }

    @Test fun courseSearchFiltersAndContentsNavigates() {
        val rhythm = course.copy(id = 2, slug = "rhythm", title = "Rhythm course", lessons = emptyList())
        var selectedCourse: Long? = null
        compose.setContent {
            AcademyTheme {
                LibraryScreen(state.copy(library = state.library.copy(courses = listOf(course, rhythm))), "All Courses", { selectedCourse = it.id }, {})
            }
        }
        compose.onNodeWithText("Search courses").performTextInput("rhythm")
        compose.onNodeWithText("Vowel course").assertDoesNotExist()
        compose.onNodeWithText("Rhythm course").assertIsDisplayed()
        compose.onNodeWithText("Course contents").performClick()
        compose.runOnIdle { assertEquals(2L, selectedCourse) }
        compose.onNodeWithContentDescription("Clear course search").performClick()
        compose.onNodeWithText("Vowel course").assertExists()
    }

    @Test fun focusCourseAboutTabReturnsToSearchableCurriculum() {
        compose.setContent { AcademyTheme { CourseScreen(state, course, {}) } }
        compose.onNodeWithText("About").performScrollTo().performClick()
        compose.onNodeWithText("About this course").assertExists()
        compose.onNodeWithText("0 of 2 lessons available offline").assertExists()
        compose.onNodeWithText("Contents").performClick()
        compose.onNodeWithText("Search by lesson title").performScrollTo().performTextInput("Reflect")
        compose.onNode(hasText(first.title) and hasClickAction()).assertDoesNotExist()
        compose.onNodeWithText(second.title).assertExists()
    }

    @Test fun curriculumOpensLessonAndSectionReallyCollapses() {
        var selectedLesson: Long? = null
        compose.setContent { AcademyTheme { CourseScreen(state, course, { selectedLesson = it.id }) } }
        compose.onNode(hasText(first.title) and hasClickAction()).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(first.id, selectedLesson) }
        compose.onNodeWithContentDescription("Part 1, expanded").performScrollTo().performClick()
        compose.onNode(hasText(first.title) and hasClickAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Part 1, collapsed").performClick()
        compose.onNode(hasText(first.title) and hasClickAction()).assertExists()
    }

    @Test fun selectedDownloadDispatchesOnlyChosenLessons() {
        var selected: List<Long>? = null
        var video: Boolean? = null
        compose.setContent {
            AcademyTheme {
                DownloadSelectionDialog(state, course, listOf(first.id), {}, { ids, includeVideo, _ -> selected = ids; video = includeVideo })
            }
        }
        compose.onNodeWithText("1 selected lessons · Audio and practice materials").assertExists()
        compose.onNodeWithText("Download selected").performClick()
        compose.runOnIdle { assertEquals(listOf(first.id), selected); assertEquals(false, video) }
    }

    @Test fun pauseAndRetryDispatchTheCorrectTask() {
        var paused: String? = null
        var resumed: String? = null
        val active = DownloadTask("active", course.id, listOf(first.id), status = DownloadStatus.DOWNLOADING)
        val failed = DownloadTask("failed", course.id, listOf(second.id), status = DownloadStatus.FAILED, error = "Connection lost")
        compose.setContent {
            AcademyTheme {
                DownloadsScreen(state.copy(local = LocalState(downloads = listOf(active, failed))), { paused = it }, { resumed = it }, {}, {}, {}, {})
            }
        }
        compose.onNodeWithText("Pause").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("active", paused) }
        compose.onNodeWithText("Retry").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("failed", resumed) }
    }

    @Test fun removingMaterialsRequiresConfirmation() {
        var removed: String? = null
        val ready = DownloadTask("ready", course.id, listOf(first.id), status = DownloadStatus.READY)
        compose.setContent {
            AcademyTheme {
                DownloadsScreen(state.copy(local = LocalState(downloads = listOf(ready))), {}, {}, {}, { removed = it }, {}, {})
            }
        }
        compose.onNodeWithText("Remove downloaded materials").performScrollTo().performClick()
        compose.onNodeWithText("Keep materials").performClick()
        compose.runOnIdle { assertEquals(null, removed) }
        compose.onNodeWithText("Remove downloaded materials").performClick()
        compose.onNodeWithText("Remove materials").performClick()
        compose.runOnIdle { assertEquals("ready", removed) }
    }

    @Test fun storageLimitCannotSilentlyDeleteExistingMaterials() {
        var limit: Long? = null
        val gib = 1024L * 1024 * 1024
        val local = LocalState(assets = mapOf("audio" to LocalAsset("audio", "https://example.test/audio.mp3", "/synthetic/audio", 2 * gib)), storageLimitBytes = 5 * gib)
        compose.setContent {
            AcademyTheme { AccountScreen(state.copy(local = local), {}, { limit = it }, {}, {}) }
        }
        compose.onNode(hasText("Download storage limit:", substring = true)).performScrollTo().performClick()
        compose.onNodeWithText("Limit in whole GiB").performTextClearance()
        compose.onNodeWithText("Limit in whole GiB").performTextInput("1")
        compose.onNodeWithText("Apply limit").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(null, limit) }
        compose.onNodeWithText("Limit in whole GiB").performTextClearance()
        compose.onNodeWithText("Limit in whole GiB").performTextInput("4")
        compose.onNodeWithText("Apply limit").performClick()
        compose.runOnIdle { assertEquals(4 * gib, limit) }
    }

    @Test fun readyDownloadKeepsItsActualOfflineCoverage() {
        val coverage = "Available materials downloaded; some lesson content requires internet"
        val ready = DownloadTask("ready", course.id, listOf(first.id), status = DownloadStatus.READY, currentLabel = coverage)
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(local = LocalState(downloads = listOf(ready))), {}, {}, {}, {}, {}, {}) }
        }
        compose.onNodeWithText(coverage).assertIsDisplayed()
        compose.onNodeWithText("Fully available offline").assertDoesNotExist()
    }

    @Test fun removalConfirmationDoesNotCountSharedAssets() {
        val firstTask = DownloadTask("first", course.id, listOf(first.id), status = DownloadStatus.READY)
        val secondTask = DownloadTask("second", course.id, listOf(second.id), status = DownloadStatus.READY)
        val assets = mapOf(
            "private" to LocalAsset("private", "https://example.test/private", "/synthetic/private", 2048, lessonIds = setOf(first.id)),
            "shared" to LocalAsset("shared", "https://example.test/shared", "/synthetic/shared", 4096, lessonIds = setOf(first.id, second.id)),
        )
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(local = LocalState(downloads = listOf(firstTask, secondTask), assets = assets)), {}, {}, {}, {}, {}, {}) }
        }
        compose.onAllNodesWithText("Remove downloaded materials")[0].performScrollTo().performClick()
        compose.onNode(hasText("This can free ${com.rachelenglish.companion.ui.components.formatBytes(2048)}.", substring = true)).assertIsDisplayed()
    }

    @Test fun curriculumSearchStillAllowsSectionCollapseAndClearRestoresRows() {
        compose.setContent { AcademyTheme { CourseScreen(state, course, {}) } }
        compose.onNodeWithText("Search by lesson title").performTextInput("Listen")
        compose.onNode(hasText(first.title) and hasClickAction()).assertExists()
        compose.onNodeWithContentDescription("Part 1, expanded").performScrollTo().performClick()
        compose.onNode(hasText(first.title) and hasClickAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Clear lesson search").performScrollTo().performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(second.title))
        compose.onNodeWithText(second.title).assertIsDisplayed()
    }

    @Test fun courseWithoutSectionMetadataHasAccurateFallbackCount() {
        val withoutSections = course.copy(chapters = emptyList())
        compose.setContent { AcademyTheme { CourseScreen(state.copy(library = state.library.copy(courses = listOf(withoutSections))), withoutSections, {}) } }
        compose.onNodeWithText("0 of 2 complete").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText(first.title) and hasClickAction()).performScrollTo().assertIsDisplayed()
    }

    @Test fun videoOfflineIntentCanBeSelectedBeforeOpeningTheVideo() {
        val video = first.copy(title = "Video lesson", type = LessonType.VIDEO)
        val videoCourse = course.copy(lessons = listOf(video))
        val unloaded = state.copy(library = state.library.copy(courses = listOf(videoCourse)), contents = emptyMap())
        var includeVideo: Boolean? = null
        compose.setContent {
            AcademyTheme { DownloadSelectionDialog(unloaded, videoCourse, listOf(video.id), {}, { _, videos, _ -> includeVideo = videos }) }
        }
        compose.onNodeWithContentDescription("Include videos where offline playback is available").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("Download selected").performClick()
        compose.runOnIdle { assertEquals(true, includeVideo) }
    }

    @Test fun knownNativeVideoDoesNotDependOnTheWebsiteExportButton() {
        val video = first.copy(title = "Video lesson", type = LessonType.VIDEO)
        val videoCourse = course.copy(lessons = listOf(video))
        val native = LessonContent(video.id, videoUrl = "https://example.test/playback.mp4", downloadableVideo = true,
            assets = listOf(AssetSpec("video", "https://example.test/playback.mp4", AssetKind.VIDEO, sizeBytes = 2048)))
        val loaded = state.copy(library = state.library.copy(courses = listOf(videoCourse)), contents = mapOf(video.id to native))
        var includeVideo: Boolean? = null
        compose.setContent {
            AcademyTheme { DownloadSelectionDialog(loaded, videoCourse, listOf(video.id), {}, { _, videos, _ -> includeVideo = videos }) }
        }
        compose.onNodeWithContentDescription("Include videos where offline playback is available").performClick()
        compose.onNodeWithText("Download selected").performClick()
        compose.runOnIdle { assertEquals(true, includeVideo) }
    }

    @Test fun storageFailureOffersActualAndroidSettingsRecovery() {
        var opened = false
        val failed = DownloadTask("quota", course.id, listOf(first.id), status = DownloadStatus.PAUSED, error = "Download storage limit reached. Remove materials or increase the limit.")
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(local = LocalState(downloads = listOf(failed))), {}, {}, {}, {}, {}, {}, onStorageSettings = { opened = true }) }
        }
        compose.onNodeWithText("Open Android storage settings").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(true, opened) }
    }

    @Test fun networkFailureDoesNotOfferUnrelatedStorageSettings() {
        val failed = DownloadTask("network", course.id, listOf(first.id), status = DownloadStatus.FAILED, error = "Connection lost")
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(local = LocalState(downloads = listOf(failed))), {}, {}, {}, {}, {}, {}, onStorageSettings = {}) }
        }
        compose.onNodeWithText("Open Android storage settings").assertDoesNotExist()
    }

    @Test fun materialDetailsUsePhraseLabelsAndRedownloadMissingKnownAsset() {
        var redownloaded: String? = null
        val audioUrl = "https://example.test/slow.mp3"
        val content = LessonContent(first.id, soundboard = listOf(PhraseClip("phrase", "Hello there", slowUrl = audioUrl)), assets = listOf(AssetSpec("slow-asset", audioUrl, AssetKind.AUDIO)))
        val ready = DownloadTask("ready", course.id, listOf(first.id), status = DownloadStatus.READY)
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(contents = mapOf(first.id to content), local = LocalState(downloads = listOf(ready))), {}, {}, {}, {}, {}, {}, onRedownloadAsset = { redownloaded = it }) }
        }
        compose.onNodeWithContentDescription("Show download details").performClick()
        compose.onNodeWithText("${first.title} · Hello there · Slow audio").assertExists()
        compose.onNodeWithText(audioUrl).assertDoesNotExist()
        compose.onNodeWithContentDescription("Redownload ${first.title} · Hello there · Slow audio").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("slow-asset", redownloaded) }
    }

    @Test fun sharedCoverUrlRepairsTheSelectedCoursesOwnAsset() {
        var redownloaded: String? = null
        val url = "https://example.test/shared-cover.png"
        val selectedCourse = course.copy(coverUrl = url)
        val ready = DownloadTask("ready", course.id, listOf(first.id), status = DownloadStatus.READY)
        val otherCover = LocalAsset("course-cover:2", url, "missing-other-cover", 100)
        val ownCover = com.rachelenglish.companion.data.download.DownloadPlanner.coverAsset(course.id, url)!!
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(library = state.library.copy(courses = listOf(selectedCourse)), local = LocalState(downloads = listOf(ready), assets = mapOf(otherCover.id to otherCover))), {}, {}, {}, {}, {}, {}, onRedownloadAsset = { redownloaded = it }) }
        }
        compose.onNodeWithContentDescription("Show download details").performClick()
        compose.onNodeWithContentDescription("Redownload ${course.title} · Course cover").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(ownCover.id, redownloaded) }
    }

    @Test fun longMaterialDetailsHaveFunctionalShowAllAndFewer() {
        val clips = (1..10).map { PhraseClip("phrase-$it", "Phrase $it", normalUrl = "https://example.test/$it.mp3") }
        val content = LessonContent(first.id, soundboard = clips)
        val ready = DownloadTask("ready", course.id, listOf(first.id), status = DownloadStatus.READY)
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(contents = mapOf(first.id to content), local = LocalState(downloads = listOf(ready))), {}, {}, {}, {}, {}, {}) }
        }
        compose.onNodeWithContentDescription("Show download details").performClick()
        compose.onNodeWithText("${first.title} · Phrase 10 · Normal audio").assertDoesNotExist()
        compose.onNodeWithText("Show all 10 materials").performScrollTo().performClick()
        compose.onNodeWithText("${first.title} · Phrase 10 · Normal audio").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Show fewer materials").performScrollTo().performClick()
        compose.onNodeWithText("${first.title} · Phrase 10 · Normal audio").assertDoesNotExist()
    }

    @Test fun removalPreviewReclaimsVideoWhenOnlyAudioForSameLessonRemains() {
        val videoTask = DownloadTask("with-video", course.id, listOf(first.id), includeVideo = true, status = DownloadStatus.READY)
        val audioTask = DownloadTask("audio-only", course.id, listOf(first.id), status = DownloadStatus.READY)
        val audio = AssetSpec("audio", "https://example.test/audio.mp3", AssetKind.AUDIO)
        val video = AssetSpec("video", "https://example.test/video.mp4", AssetKind.VIDEO)
        val content = LessonContent(first.id, downloadableVideo = true, assets = listOf(audio, video))
        val assets = mapOf("audio" to LocalAsset("audio", audio.url, "/synthetic/audio", 2048, lessonIds = setOf(first.id)), "video" to LocalAsset("video", video.url, "/synthetic/video", 8192, lessonIds = setOf(first.id)))
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(contents = mapOf(first.id to content), local = LocalState(downloads = listOf(videoTask, audioTask), assets = assets)), {}, {}, {}, {}, {}, {}) }
        }
        compose.onAllNodesWithText("Remove downloaded materials")[0].performScrollTo().performClick()
        compose.onNode(hasText("This can free ${com.rachelenglish.companion.ui.components.formatBytes(8192)}.", substring = true)).assertIsDisplayed()
    }

    @Test fun quizMaterialsIdentifyQuestionPromptAnswerAndExplanation() {
        var redownloaded: String? = null
        val prompt = AssetSpec("prompt", "https://example.test/quiz.mp3?part=prompt&version=1", AssetKind.AUDIO)
        val answer = AssetSpec("answer", "https://example.test/answer.mp3", AssetKind.AUDIO)
        val explanation = AssetSpec("explanation", "https://example.test/explanation.mp3", AssetKind.AUDIO)
        val nextQuestion = AssetSpec("next-question", "https://example.test/next.mp3", AssetKind.AUDIO)
        val questions = listOf(
            QuizQuestion(1, "<audio><source src=\"https://example.test/quiz.mp3?part=prompt&amp;version=1\"></audio>", listOf(QuizChoice(1, "<audio src=\"${answer.url}\"></audio>")), "<audio src=\"${explanation.url}\"></audio>"),
            QuizQuestion(2, "<audio src=\"${nextQuestion.url}\"></audio>", emptyList()),
        )
        val content = LessonContent(first.id, quiz = Quiz(questions), assets = listOf(prompt, answer, explanation, nextQuestion))
        val ready = DownloadTask("quiz-materials", course.id, listOf(first.id), status = DownloadStatus.READY)
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(contents = mapOf(first.id to content), local = LocalState(downloads = listOf(ready))), {}, {}, {}, {}, {}, {}, onRedownloadAsset = { redownloaded = it }) }
        }
        compose.onNodeWithContentDescription("Show download details").performClick()
        listOf("Question 1 · Prompt", "Question 1 · Answer 1", "Question 1 · Explanation", "Question 2 · Prompt").forEach {
            compose.onNodeWithText("${first.title} · $it · Audio").assertExists()
        }
        compose.onNodeWithContentDescription("Redownload ${first.title} · Question 1 · Answer 1 · Audio").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(answer.id, redownloaded) }
    }

    @Test fun otherwiseAmbiguousMaterialsReceiveDistinctNumberedTargets() {
        var redownloaded: String? = null
        val assets = (1..2).map { AssetSpec("audio-$it", "https://example.test/unlabelled-$it.mp3", AssetKind.AUDIO) }
        val content = LessonContent(first.id, assets = assets)
        val ready = DownloadTask("generic-materials", course.id, listOf(first.id), status = DownloadStatus.READY)
        compose.setContent {
            AcademyTheme { DownloadsScreen(state.copy(contents = mapOf(first.id to content), local = LocalState(downloads = listOf(ready))), {}, {}, {}, {}, {}, {}, onRedownloadAsset = { redownloaded = it }) }
        }
        compose.onNodeWithContentDescription("Show download details").performClick()
        compose.onNodeWithText("${first.title} · Audio 1").assertExists()
        compose.onNodeWithText("${first.title} · Audio 2").assertExists()
        compose.onNodeWithContentDescription("Redownload ${first.title} · Audio 2").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("audio-2", redownloaded) }
    }
    @Test fun dashboardOffersDirectCollectionAndOfflineNavigation() {
        var route: String? = null
        compose.setContent { AcademyTheme { LibraryScreen(state, "My Dashboard", {}, {}, onNavigate = { route = it }) } }
        compose.onNodeWithText("Offline courses").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("offline", route) }
        compose.onNodeWithText("All Courses").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("All Courses", route) }
    }

    @Test fun offlineCoursesOpenWithoutVisitingTransferDetails() {
        var opened: Long? = null
        compose.setContent { AcademyTheme { OfflineCoursesScreen(state, {}, {}, {}, onOpenCourse = { opened = it }) } }
        compose.onNodeWithText("Open course").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(course.id, opened) }
    }

    @Test fun offlineCourseSearchCanBeCleared() {
        compose.setContent { AcademyTheme { OfflineCoursesScreen(state, {}, {}, {}) } }
        compose.onNodeWithText("Search offline courses").performTextInput("no such course")
        compose.onNodeWithText(course.title).assertDoesNotExist()
        compose.onNodeWithContentDescription("Clear offline course search").performClick()
        compose.onNodeWithText(course.title).assertExists()
    }

    @Test fun preferenceLabelTogglesTheWholeRow() {
        var enabled: Boolean? = null
        compose.setContent { AcademyTheme { AccountScreen(state, {}, {}, {}, {}, onAutomaticDownloads = { enabled = it }) } }
        compose.onNodeWithText("Save courses automatically").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(false, enabled) }
    }

}
