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
class RedownloadAssetTest {
    @Test fun restartRejectsReadySelectionsWithMissingContentOrUnregisteredRequiredFiles() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = SyntheticSource("missing-dependencies-${UUID.randomUUID()}")
        val database = "missing-dependencies-${UUID.randomUUID()}.db"
        var repository = AcademyRepository(context, source, database)
        val directory = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(source.account)}").apply { mkdirs() }
        try {
            repository.initialise(); repository.refresh()
            repository.contentFor(20); repository.contentFor(30)
            val retained = File(directory, "${DownloadPlanner.stableKey(source.retained.id)}.asset").apply { writeText("intact bytes") }
            repository.updateLocal { it.copy(downloads = listOf(
                DownloadTask("missing-content", 1, listOf(10), status = DownloadStatus.READY),
                DownloadTask("missing-asset-row", 1, listOf(20), status = DownloadStatus.READY),
                DownloadTask("complete", 1, listOf(30), status = DownloadStatus.READY),
            ), assets = mapOf(source.retained.id to LocalAsset(source.retained.id, source.retained.url,
                retained.path, retained.length(), HttpAssetTransfer.sha256(retained), setOf(30)))) }
            repository.close()
            repository = AcademyRepository(context, source, database)
            repository.initialise()
            CourseDownloads(context, repository).reconcile()
            val tasks = repository.state.value.local.downloads.associateBy { it.id }
            assertEquals(DownloadStatus.FAILED, tasks.getValue("missing-content").status)
            assertEquals(DownloadStatus.FAILED, tasks.getValue("missing-asset-row").status)
            assertEquals(DownloadStatus.READY, tasks.getValue("complete").status)
            assertTrue(retained.isFile)
        } finally {
            WorkManager.getInstance(context).cancelAllWorkByTag("academy-account-${DownloadPlanner.stableKey(source.account)}").result.get()
            repository.close(); context.deleteDatabase(database); directory.deleteRecursively()
        }
    }

    private class SyntheticSource(val account: String) : AcademySource {
        val selected = AssetSpec("synthetic-selected", "https://example.test/selected.mp3", AssetKind.AUDIO)
        val retained = AssetSpec("synthetic-retained", "https://example.test/retained.mp3", AssetKind.AUDIO)
        override fun hasSession() = true
        override suspend fun loadLibrary() = Library(account, "Synthetic student", listOf(
            Course(1, "synthetic", "Synthetic course", chapters = listOf(Chapter(1, "Part 1", 0)), lessons = listOf(
                Lesson(10, 10, 1, 1, "First", LessonType.TEXT, 0, "10-first", "https://example.test/first"),
                Lesson(20, 20, 1, 1, "Second", LessonType.TEXT, 1, "20-second", "https://example.test/second"),
                Lesson(30, 30, 1, 1, "Other", LessonType.TEXT, 2, "30-other", "https://example.test/other"),
            )),
        ))
        override suspend fun loadContent(lesson: Lesson) = LessonContent(lesson.id, assets = when (lesson.id) {
            10L -> listOf(selected, retained)
            20L -> listOf(selected)
            else -> listOf(retained)
        })
    }

    @Test fun signingInResumesAuthenticationFailuresAndPreservesManualPauses() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = SyntheticSource("auth-recovery-${UUID.randomUUID()}")
        val database = "auth-recovery-${UUID.randomUUID()}.db"
        val repository = AcademyRepository(context, source, database)
        try {
            repository.initialise(); repository.refresh()
            repository.updateLocal { it.copy(downloads = listOf(
                DownloadTask("auth", 1, listOf(10), status = DownloadStatus.NEEDS_SIGN_IN, error = "Sign in again"),
                DownloadTask("manual", 1, listOf(20), status = DownloadStatus.PAUSED),
                DownloadTask("active", 1, listOf(30)),
            )) }
            val downloads = CourseDownloads(context, repository)
            downloads.pauseAll(forSignIn = true)
            assertEquals(DownloadStatus.NEEDS_SIGN_IN, repository.state.value.local.downloads.single { it.id == "active" }.status)
            downloads.resumeAfterSignIn()
            val tasks = repository.state.value.local.downloads.associateBy { it.id }
            assertTrue(tasks.getValue("auth").status in setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_FOR_WIFI))
            assertNull(tasks.getValue("auth").error)
            assertEquals(DownloadStatus.PAUSED, tasks.getValue("manual").status)
            assertTrue(tasks.getValue("active").status in setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_FOR_WIFI))
        } finally {
            WorkManager.getInstance(context).cancelAllWorkByTag("academy-account-${DownloadPlanner.stableKey(source.account)}").result.get()
            repository.close(); context.deleteDatabase(database)
        }
    }

    @Test fun automaticPreparationIsDeduplicatedAndRespectsRemovalAcrossRestart() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = SyntheticSource("automatic-${UUID.randomUUID()}")
        val database = "automatic-${UUID.randomUUID()}.db"
        var repository = AcademyRepository(context, source, database)
        val directory = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(source.account)}")
        try {
            repository.initialise(); repository.refresh()
            val downloads = CourseDownloads(context, repository)
            downloads.prepareCourse(1); downloads.prepareCourse(1)
            assertEquals(1, repository.state.value.local.downloads.size)
            val task = repository.state.value.local.downloads.single()
            assertTrue(task.automatic); assertTrue(task.includeVideo)
            downloads.pause(task.id)
            downloads.prepareCourse(1)
            assertEquals(DownloadStatus.PAUSED, repository.state.value.local.downloads.single().status)
            downloads.removeCourse(1)
            assertTrue(repository.state.value.local.downloads.isEmpty())
            repository.close()
            repository = AcademyRepository(context, source, database)
            repository.initialise()
            val restored = CourseDownloads(context, repository)
            restored.prepareCourse(1)
            assertTrue(repository.state.value.local.downloads.isEmpty())
            assertTrue(1L in repository.state.value.local.excludedDownloadCourseIds)
            restored.saveCourse(1)
            assertEquals(1, repository.state.value.local.downloads.size)
            assertFalse(1L in repository.state.value.local.excludedDownloadCourseIds)
            assertFalse(repository.state.value.local.downloads.single().automatic)
        } finally {
            WorkManager.getInstance(context).cancelAllWorkByTag("academy-account-${DownloadPlanner.stableKey(source.account)}").result.get()
            repository.close(); context.deleteDatabase(database); directory.deleteRecursively()
        }
    }

    @Test fun disablingAutomaticSavingPreservesManualPausesAndExplicitDownloads() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = SyntheticSource("automatic-${UUID.randomUUID()}")
        val database = "automatic-${UUID.randomUUID()}.db"
        val repository = AcademyRepository(context, source, database)
        try {
            repository.initialise(); repository.refresh()
            repository.updateLocal { it.copy(downloads = listOf(
                DownloadTask("automatic", 1, listOf(10), automatic = true),
                DownloadTask("user-paused", 1, listOf(20), automatic = true, status = DownloadStatus.PAUSED),
                DownloadTask("explicit", 1, listOf(30)),
            )) }
            val downloads = CourseDownloads(context, repository)
            downloads.setAutomaticDownloads(false)
            var tasks = repository.state.value.local.downloads.associateBy { it.id }
            assertEquals(DownloadStatus.PAUSED, tasks.getValue("automatic").status)
            assertTrue(tasks.getValue("automatic").pausedBySettings)
            assertEquals(DownloadStatus.QUEUED, tasks.getValue("explicit").status)
            downloads.setAutomaticDownloads(true)
            tasks = repository.state.value.local.downloads.associateBy { it.id }
            assertTrue(tasks.getValue("automatic").status in setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_FOR_WIFI))
            assertEquals(DownloadStatus.PAUSED, tasks.getValue("user-paused").status)
            assertFalse(tasks.getValue("automatic").pausedBySettings)
        } finally {
            WorkManager.getInstance(context).cancelAllWorkByTag("academy-account-${DownloadPlanner.stableKey(source.account)}").result.get()
            repository.close(); context.deleteDatabase(database)
        }
    }

    @Test fun removingCoursePreservesOtherCoursesSharedFilesAndStudyHistory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = SyntheticSource("remove-course-${UUID.randomUUID()}")
        val database = "remove-course-${UUID.randomUUID()}.db"
        val repository = AcademyRepository(context, source, database)
        val directory = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(source.account)}").apply { mkdirs() }
        try {
            repository.initialise(); repository.refresh()
            listOf(10L, 20L, 30L).forEach { repository.contentFor(it) }
            val private = File(directory, "${DownloadPlanner.stableKey(source.selected.id)}.asset").apply { writeText("private bytes") }
            val shared = File(directory, "${DownloadPlanner.stableKey(source.retained.id)}.asset").apply { writeText("shared bytes") }
            val obsoleteKey = DownloadPlanner.stableKey("obsolete-signed-url")
            val orphan = File(directory, "$obsoleteKey.part").apply { writeText("old partial") }
            val orphanMetadata = File(directory, "$obsoleteKey.properties").apply { writeText("old validator") }
            val retainedPartial = File(directory, "${DownloadPlanner.stableKey(source.retained.id)}.part").apply { writeText("shared partial") }
            repository.updateLocal { it.copy(
                completedIds = setOf(10),
                downloads = listOf(
                    DownloadTask("selection-one", 1, listOf(10), status = DownloadStatus.READY),
                    DownloadTask("selection-two", 1, listOf(20), status = DownloadStatus.READY),
                    DownloadTask("other-course", 2, listOf(30), status = DownloadStatus.READY),
                ),
                assets = mapOf(
                    source.selected.id to LocalAsset(source.selected.id, source.selected.url, private.path, private.length(), lessonIds = setOf(10,20)),
                    source.retained.id to LocalAsset(source.retained.id, source.retained.url, shared.path, shared.length(), lessonIds = setOf(10,30)),
                ),
            ) }
            CourseDownloads(context, repository).removeCourse(1)
            assertEquals(listOf("other-course"), repository.state.value.local.downloads.map { it.id })
            assertFalse(private.exists()); assertTrue(shared.exists())
            assertFalse(orphan.exists()); assertFalse(orphanMetadata.exists()); assertTrue(retainedPartial.exists())
            assertEquals(setOf(30L), repository.state.value.local.assets.getValue(source.retained.id).lessonIds)
            assertTrue(10L in repository.state.value.local.completedIds)
        } finally {
            WorkManager.getInstance(context).cancelAllWorkByTag("academy-account-${DownloadPlanner.stableKey(source.account)}").result.get()
            repository.close(); context.deleteDatabase(database); directory.deleteRecursively()
        }
    }

    @Test fun redownloadInvalidatesOnlySelectedFileAndRequeuesSameAffectedPlans() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = SyntheticSource("redownload-${UUID.randomUUID()}")
        val database = "redownload-${UUID.randomUUID()}.db"
        val repository = AcademyRepository(context, source, database)
        val directory = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(source.account)}").apply { mkdirs() }
        val recording = File(context.cacheDir, "recording-${UUID.randomUUID()}").apply { writeText("synthetic recording") }
        try {
            repository.initialise(); repository.refresh()
            listOf(10L, 20L, 30L).forEach { repository.contentFor(it) }
            val selectedFile = File(directory, "${DownloadPlanner.stableKey(source.selected.id)}.asset").apply { writeText("selected bytes") }
            val sidecar = File(directory, "${DownloadPlanner.stableKey(source.selected.id)}.ready.properties").apply { writeText("synthetic sidecar") }
            val retainedFile = File(directory, "${DownloadPlanner.stableKey(source.retained.id)}.asset").apply { writeText("retained bytes") }
            val tasks = listOf(
                DownloadTask("first", 1, listOf(10), status = DownloadStatus.READY),
                DownloadTask("second", 1, listOf(20), status = DownloadStatus.READY),
                DownloadTask("unrelated", 1, listOf(30), status = DownloadStatus.READY),
            )
            repository.updateLocal { it.copy(
                completedIds = setOf(10),
                recordings = listOf(RecordingTake("take", 10, path = recording.path, createdAt = 1, durationMillis = 1000)),
                downloads = tasks,
                assets = mapOf(
                    source.selected.id to LocalAsset(source.selected.id, source.selected.url, selectedFile.path, selectedFile.length(), HttpAssetTransfer.sha256(selectedFile), setOf(10,20)),
                    source.retained.id to LocalAsset(source.retained.id, source.retained.url, retainedFile.path, retainedFile.length(), HttpAssetTransfer.sha256(retainedFile), setOf(10,30)),
                ),
            ) }
            CourseDownloads(context, repository).redownloadAsset(source.selected.id)
            val local = repository.state.value.local
            assertEquals(tasks.map { it.id }.toSet(), local.downloads.map { it.id }.toSet())
            assertFalse(selectedFile.exists()); assertFalse(sidecar.exists())
            assertFalse(source.selected.id in local.assets)
            assertTrue(retainedFile.exists()); assertTrue(source.retained.id in local.assets)
            assertEquals(DownloadStatus.READY, local.downloads.first { it.id == "unrelated" }.status)
            assertTrue(local.downloads.filter { it.id != "unrelated" }.all { it.status in setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_FOR_WIFI) })
            assertTrue(10L in local.completedIds); assertTrue(recording.exists()); assertEquals(1, local.recordings.size)
            assertFalse(directory.listFiles().orEmpty().any { it.extension == "redownload" })
        } finally {
            WorkManager.getInstance(context).cancelAllWorkByTag("academy-account-${DownloadPlanner.stableKey(source.account)}").result.get()
            repository.close(); context.deleteDatabase(database); directory.deleteRecursively(); recording.delete()
        }
    }

    @Test fun restartRecoversJournalEvenWhenAssetRegistrationIsMissing() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = SyntheticSource("redownload-${UUID.randomUUID()}")
        val database = "redownload-${UUID.randomUUID()}.db"
        val repository = AcademyRepository(context, source, database)
        val directory = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(source.account)}").apply { mkdirs() }
        try {
            repository.initialise(); repository.refresh(); repository.contentFor(20)
            repository.updateLocal { it.copy(downloads = listOf(DownloadTask("recover", 1, listOf(20), status = DownloadStatus.PAUSED))) }
            val key = DownloadPlanner.stableKey(source.selected.id)
            val file = File(directory, "$key.asset").apply { writeText("unregistered corrupt bytes") }
            File(directory, "$key.redownload").writeText(source.selected.id)
            CourseDownloads(context, repository).reconcile()
            assertFalse(file.exists())
            assertEquals("recover", repository.state.value.local.downloads.single().id)
            assertTrue(repository.state.value.local.downloads.single().status in setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_FOR_WIFI))
            assertFalse(directory.listFiles().orEmpty().any { it.extension == "redownload" })
        } finally {
            WorkManager.getInstance(context).cancelAllWorkByTag("academy-account-${DownloadPlanner.stableKey(source.account)}").result.get()
            repository.close(); context.deleteDatabase(database); directory.deleteRecursively()
        }
    }

    @Test fun acceptedRedownloadStillRequeuesItsPlanAfterSourceAssetIdentityChanges() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = SyntheticSource("redownload-${UUID.randomUUID()}")
        val database = "redownload-${UUID.randomUUID()}.db"
        val repository = AcademyRepository(context, source, database)
        val directory = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(source.account)}").apply { mkdirs() }
        try {
            repository.initialise(); repository.refresh(); repository.contentFor(20)
            repository.updateLocal { it.copy(downloads = listOf(DownloadTask("recover", 1, listOf(20), status = DownloadStatus.PAUSED))) }
            // The request was accepted for an earlier locator; the course now exposes a new asset ID.
            val retiredId = "retired-source-asset"
            val key = DownloadPlanner.stableKey(retiredId)
            val old = File(directory, "$key.asset").apply { writeText("outdated media") }
            File(directory, "$key.redownload").writeText("$retiredId\nrecover")
            CourseDownloads(context, repository).reconcile()
            assertFalse(old.exists())
            assertEquals("recover", repository.state.value.local.downloads.single().id)
            assertTrue(repository.state.value.local.downloads.single().status in setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_FOR_WIFI))
            assertFalse(directory.listFiles().orEmpty().any { it.extension == "redownload" })
        } finally {
            WorkManager.getInstance(context).cancelAllWorkByTag("academy-account-${DownloadPlanner.stableKey(source.account)}").result.get()
            repository.close(); context.deleteDatabase(database); directory.deleteRecursively()
        }
    }
}
