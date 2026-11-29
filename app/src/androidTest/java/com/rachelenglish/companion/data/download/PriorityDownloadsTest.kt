package com.rachelenglish.companion.data.download

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.source.AcademySource
import com.rachelenglish.companion.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PriorityDownloadsTest {
    private class Source : AcademySource {
        val account = "priority-${UUID.randomUUID()}"
        val requests = mutableListOf<Long>()
        var onLoad: suspend (Long) -> Unit = {}
        override fun hasSession() = true
        override suspend fun loadLibrary() = Library(account, "Student", (1L..4L).map { id ->
            Course(id, "course-$id", "Course $id", lessons = listOf(
                Lesson(id, id, id, id, "Lesson $id", LessonType.TEXT, 0, "lesson-$id", "https://example.test/$id"),
            ))
        })
        override suspend fun loadContent(lesson: Lesson): LessonContent {
            requests += lesson.id
            onLoad(lesson.id)
            return LessonContent(lesson.id, html = "<p>Lesson ${lesson.id}</p>")
        }
    }

    private suspend fun withRepository(block: suspend (Source, AcademyRepository, CourseDownloads, File) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = Source()
        val database = "${source.account}.db"
        val repository = AcademyRepository(context, source, database)
        val directory = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(source.account)}").apply { mkdirs() }
        try {
            repository.initialise(); repository.refresh()
            repository.updateLocal { it.copy(wifiOnly = false, excludedDownloadCourseIds = setOf(4)) }
            block(source, repository, CourseDownloads(context, repository), directory)
        } finally {
            WorkManager.getInstance(context).cancelAllWorkByTag("academy-account-${DownloadPlanner.stableKey(source.account)}").result.get()
            repository.close(); context.deleteDatabase(database); directory.deleteRecursively()
        }
    }

    @Test fun libraryFillingDeduplicatesAndProcessesOpenedThenSelectedThenOtherCourses() = runBlocking {
        withRepository { source, repository, downloads, _ ->
            downloads.prepareLibrary(); downloads.prepareLibrary()
            assertEquals(3, repository.state.value.local.downloads.size)
            downloads.saveCourse(2)
            downloads.prepareCourse(1)
            val tasks = repository.state.value.local.downloads.associateBy { it.courseId }
            assertEquals(DownloadPriority.OPENED, tasks.getValue(1).priority)
            assertEquals(DownloadPriority.SELECTED, tasks.getValue(2).priority)
            assertFalse(tasks.getValue(2).automatic)
            assertEquals(DownloadPriority.ENROLLED, tasks.getValue(3).priority)
            assertEquals(DownloadOutcome.RETRY, downloads.perform(tasks.getValue(3).id, source.account, 0))
            assertTrue(source.requests.isEmpty())
            for (id in listOf(1L, 2L, 3L)) {
                assertEquals(DownloadOutcome.COMPLETE, downloads.perform(tasks.getValue(id).id, source.account, 0))
            }
            assertEquals(listOf(1L, 2L, 3L), source.requests)
        }
    }

    @Test fun openingACoursePreemptsLowerPriorityPreparationWithoutDiscardingSavedContent() = runBlocking {
        withRepository { source, repository, downloads, _ ->
            downloads.prepareLibrary()
            val tasks = repository.state.value.local.downloads.associateBy { it.courseId }
            source.onLoad = { id -> if (id == 1L) downloads.prepareCourse(3) }
            assertEquals(DownloadOutcome.RETRY, downloads.perform(tasks.getValue(1).id, source.account, 0))
            assertNotNull(repository.state.value.contents[1])
            assertEquals(DownloadOutcome.COMPLETE, downloads.perform(tasks.getValue(3).id, source.account, 0))
            assertEquals(DownloadOutcome.COMPLETE, downloads.perform(tasks.getValue(1).id, source.account, 1))
            assertEquals(listOf(1L, 3L), source.requests)
        }
    }

    @Test fun manualModeStopsAutomaticWorkAndExplicitSavingStillWorks() = runBlocking {
        withRepository { _, repository, downloads, _ ->
            downloads.prepareLibrary()
            downloads.setAutomaticDownloads(false)
            downloads.prepareCourse(1); downloads.prepareLibrary()
            assertTrue(repository.state.value.local.downloads.all { it.status == DownloadStatus.PAUSED })
            downloads.saveCourse(2)
            val selected = repository.state.value.local.downloads.single { it.courseId == 2L }
            assertFalse(selected.automatic)
            assertEquals(DownloadStatus.QUEUED, selected.status)
            downloads.pause(selected.id)
            downloads.setAutomaticDownloads(true)
            assertEquals(DownloadStatus.PAUSED, repository.state.value.local.downloads.single { it.id == selected.id }.status)
        }
    }

    @Test fun openedOnlyModeResumesOnlySettingsPausedWorkWhenCourseIsOpened() = runBlocking {
        withRepository { _, repository, downloads, _ ->
            downloads.prepareLibrary()
            val manuallyPaused = repository.state.value.local.downloads.single { it.courseId == 2L }
            downloads.pause(manuallyPaused.id)
            downloads.setSaveAllEnrolledCourses(false)
            downloads.prepareCourse(1); downloads.prepareCourse(2)
            val tasks = repository.state.value.local.downloads.associateBy { it.courseId }
            assertEquals(DownloadStatus.QUEUED, tasks.getValue(1).status)
            assertEquals(DownloadStatus.PAUSED, tasks.getValue(2).status)
            assertEquals(DownloadStatus.PAUSED, tasks.getValue(3).status)
            assertTrue(tasks.getValue(3).pausedBySettings)
        }
    }

    @Test fun storageLimitPausesLibraryFillingBeforeContentRequestsAndResumesAfterIncrease() = runBlocking {
        withRepository { source, repository, downloads, directory ->
            downloads.prepareLibrary()
            val tasks = repository.state.value.local.downloads.associateBy { it.courseId }
            downloads.pause(tasks.getValue(2).id)
            File(directory, "occupied.part").writeText("occupied space")
            repository.updateLocal { it.copy(storageLimitBytes = 1) }
            assertEquals(DownloadOutcome.FAILED, downloads.perform(tasks.getValue(1).id, source.account, 0))
            assertTrue(source.requests.isEmpty())
            assertTrue(repository.state.value.local.downloads.filter { it.courseId != 2L }.all { it.pausedForStorage && it.status == DownloadStatus.PAUSED })
            repository.updateLocal { it.copy(storageLimitBytes = 1024 * 1024) }
            downloads.resumeAfterStorageChange()
            val resumed = repository.state.value.local.downloads.associateBy { it.courseId }
            assertEquals(DownloadStatus.QUEUED, resumed.getValue(1).status)
            assertEquals(DownloadStatus.QUEUED, resumed.getValue(3).status)
            assertEquals(DownloadStatus.PAUSED, resumed.getValue(2).status)
        }
    }
}
