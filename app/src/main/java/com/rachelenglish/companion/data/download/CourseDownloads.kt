package com.rachelenglish.companion.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.webkit.CookieManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.source.SourceException
import com.rachelenglish.companion.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Implement this on the Application so persisted WorkManager jobs use its existing repository. */
interface DownloadHost { val courseDownloads: CourseDownloads }

internal enum class DownloadOutcome { COMPLETE, RETRY, STOPPED, FAILED }
private class TaskStopped : CancellationException("The download was paused, removed, or its account changed.")
private class PriorityPending : IOException()

class CourseDownloads internal constructor(
    private val context: Context,
    internal val repository: AcademyRepository,
    private val createTransfer: (File) -> HttpAssetTransfer,
) {
    constructor(context: Context, repository: AcademyRepository) : this(context, repository, { directory ->
        HttpAssetTransfer(directory, cookieForUrl = { url ->
            if (url.isHttps && url.host in ACADEMY_HOSTS) CookieManager.getInstance().getCookie(url.toString()) else null
        })
    })
    private val workManager = WorkManager.getInstance(context.applicationContext)
    private val planMutex = Mutex()
    private val transferMutex = Mutex()
    private val redownloadMutex = Mutex()

    suspend fun enqueue(
        courseId: Long,
        lessonIds: List<Long>,
        includeVideo: Boolean = false,
        allowMetered: Boolean = false,
    ): String = planMutex.withLock { enqueuePlan(courseId, lessonIds, includeVideo, allowMetered) }

    /** Called by navigation; it only queues missing work and never resumes paused or failed plans. */
    suspend fun prepareCourse(courseId: Long) = planMutex.withLock {
        val state = repository.state.value
        if (!state.signedIn) return@withLock
        promoteCourse(courseId, DownloadPriority.OPENED)
        if (!state.local.automaticDownloads || courseId in state.local.excludedDownloadCourseIds) return@withLock
        val course = state.course(courseId) ?: return@withLock
        val ids = DownloadPlanner.unscheduledLessons(course, state, state.local.downloadVideos)
        if (ids.isNotEmpty()) enqueuePlan(courseId, ids, state.local.downloadVideos, automatic = true, priority = DownloadPriority.OPENED)
    }

    /** Fill unused space after opened and explicitly selected courses, without reviving user pauses. */
    suspend fun prepareLibrary() = planMutex.withLock {
        val state = repository.state.value
        if (!state.signedIn || !state.local.automaticDownloads || !state.local.saveAllEnrolledCourses) return@withLock
        val currentCourseId = (state.local.lastLessonId ?: state.library.currentLessonId)?.let(state::lesson)?.courseId
        for (course in state.library.courses.sortedBy { if (it.id == currentCourseId) 0 else 1 }) {
            if (course.id in state.local.excludedDownloadCourseIds) continue
            val current = repository.state.value
            val ids = DownloadPlanner.unscheduledLessons(course, current, current.local.downloadVideos)
            val priority = if (course.id == currentCourseId) DownloadPriority.OPENED else
                current.local.downloads.filter { it.courseId == course.id }.minByOrNull { it.priority.ordinal }?.priority ?: DownloadPriority.ENROLLED
            if (ids.isNotEmpty()) enqueuePlan(course.id, ids, current.local.downloadVideos, automatic = true, priority = priority)
        }
    }

    private suspend fun promoteCourse(courseId: Long, priority: DownloadPriority, manual: Boolean = false) {
        val account = repository.state.value.library.accountId
        repository.updateLocal { local ->
            ensureAccount(account)
            local.copy(downloads = local.downloads.map { task ->
                if (task.courseId != courseId) task else task.copy(
                    priority = if (priority.ordinal < task.priority.ordinal) priority else task.priority,
                    automatic = task.automatic && !manual,
                )
            })
        }
        val state = repository.state.value
        state.local.downloads.filter { it.courseId == courseId && it.pausedBySettings && !it.pausedForStorage && DownloadPlanner.automaticAllowed(it, state.local) }
            .forEach { resume(it.id, null) }
    }

    /** Explicitly saving a course opts it back in after removal. */
    suspend fun saveCourse(courseId: Long) = planMutex.withLock {
        val state = repository.state.value
        val course = state.course(courseId) ?: error("Refresh your library before saving this course.")
        val account = state.library.accountId
        repository.updateLocal { ensureAccount(account); it.copy(excludedDownloadCourseIds = it.excludedDownloadCourseIds - courseId) }
        promoteCourse(courseId, DownloadPriority.SELECTED, manual = true)
        repository.state.value.local.downloads.filter { it.courseId == courseId && it.status !in ACTIVE_STATUSES && it.status != DownloadStatus.READY }
            .forEach { resume(it.id) }
        val ids = DownloadPlanner.unscheduledLessons(course, repository.state.value, state.local.downloadVideos)
        if (ids.isNotEmpty()) enqueuePlan(courseId, ids, state.local.downloadVideos)
    }

    suspend fun setAutomaticDownloads(enabled: Boolean) {
        setSavingPreferences(automatic = enabled)
        if (enabled) prepareLibrary()
    }

    suspend fun setSaveAllEnrolledCourses(enabled: Boolean) {
        setSavingPreferences(allEnrolled = enabled)
        if (enabled) prepareLibrary()
    }

    private suspend fun setSavingPreferences(automatic: Boolean? = null, allEnrolled: Boolean? = null) = planMutex.withLock {
        val account = repository.state.value.library.accountId
        repository.updateLocal { local ->
            ensureAccount(account)
            val settings = local.copy(automaticDownloads = automatic ?: local.automaticDownloads,
                saveAllEnrolledCourses = allEnrolled ?: local.saveAllEnrolledCourses)
            settings.copy(downloads = local.downloads.map { task ->
                val allowed = DownloadPlanner.automaticAllowed(task, settings)
                when {
                    !allowed && task.status in ACTIVE_STATUSES -> task.copy(status = DownloadStatus.PAUSED, pausedBySettings = true)
                    allowed && task.pausedBySettings && !task.pausedForStorage -> task.copy(status = queuedStatus(local.wifiOnly, task.allowMetered), pausedBySettings = false)
                    else -> task
                }
            })
        }
        repository.state.value.local.downloads.filter { it.automatic }.forEach { task ->
            if (task.pausedBySettings) withContext(Dispatchers.IO) { workManager.cancelUniqueWork(workName(account, task.id)).result.get() }
            else if (task.status in ACTIVE_STATUSES) schedule(task, account)
        }
    }

    suspend fun removeCourse(courseId: Long) = planMutex.withLock {
        val account = repository.state.value.library.accountId
        // Persist the exclusion first, so reopening a removed course cannot quietly save it again.
        repository.updateLocal { ensureAccount(account); it.copy(excludedDownloadCourseIds = it.excludedDownloadCourseIds + courseId) }
        withContext(NonCancellable) {
            repository.state.value.local.downloads.filter { it.courseId == courseId }.forEach { removePlan(it.id) }
            resumeAfterStorageChange()
        }
    }

    private suspend fun enqueuePlan(
        courseId: Long, lessonIds: List<Long>, includeVideo: Boolean = false,
        allowMetered: Boolean = false, automatic: Boolean = false, priority: DownloadPriority = DownloadPriority.SELECTED,
    ): String {
        val state = repository.state.value
        check(state.signedIn && state.library.accountId.isNotBlank()) { "Sign in to download your courses." }
        val course = state.course(courseId) ?: error("Refresh your library before downloading this course.")
        val selected = lessonIds.distinct()
        require(selected.isNotEmpty()) { "Select at least one lesson to download." }
        require(selected.all { id -> course.lessons.any { it.id == id && it.accessible } }) {
            "Some selected lessons are not available in this course. Refresh your library."
        }
        val existing = state.local.downloads.find {
            it.courseId == courseId && it.lessonIds.toSet() == selected.toSet() && it.includeVideo == includeVideo
        }
        if (existing != null) {
            if (existing.status != DownloadStatus.READY) resume(existing.id, allowMetered)
            return existing.id
        }
        val task = DownloadTask(
            id = UUID.randomUUID().toString(), courseId = courseId, lessonIds = selected,
            includeVideo = includeVideo, allowMetered = allowMetered, automatic = automatic,
            priority = priority,
            status = queuedStatus(state.local.wifiOnly, allowMetered),
            currentLabel = "Preparing selected learning materials",
        )
        val account = state.library.accountId
        repository.updateLocal {
            ensureAccount(account)
            it.copy(downloads = it.downloads + task, excludedDownloadCourseIds = it.excludedDownloadCourseIds - courseId)
        }
        schedule(task, account)
        return task.id
    }

    suspend fun pause(id: String) {
        val account = repository.state.value.library.accountId
        updateTask(id, account) { if (it.status in ACTIVE_STATUSES || it.status == DownloadStatus.PAUSED) it.copy(status = DownloadStatus.PAUSED, error = null, pausedBySettings = false, pausedForStorage = false) else it }
        workManager.cancelUniqueWork(workName(account, id))
    }

    suspend fun resume(id: String) = resume(id, null, manual = true)

    private suspend fun resume(id: String, allowMetered: Boolean?, manual: Boolean = false) {
        val account = repository.state.value.library.accountId
        val current = repository.state.value.local.downloads.find { it.id == id } ?: return
        if (current.status == DownloadStatus.READY) return
        val task = current.copy(
            allowMetered = allowMetered ?: current.allowMetered,
            status = queuedStatus(repository.state.value.local.wifiOnly, allowMetered ?: current.allowMetered),
            error = null, pausedBySettings = false, pausedForStorage = false,
            automatic = current.automatic && !manual,
            priority = if (manual && current.priority == DownloadPriority.ENROLLED) DownloadPriority.SELECTED else current.priority,
        )
        updateTask(id, account) { task }
        schedule(task, account, replace = true)
    }

    suspend fun useMobileData(id: String) = resume(id, true, manual = true)

    /** Authentication recovery leaves manually paused downloads paused. */
    suspend fun resumeAfterSignIn() {
        val state = repository.state.value
        state.local.downloads.filter { it.status == DownloadStatus.NEEDS_SIGN_IN && DownloadPlanner.automaticAllowed(it, state.local) }
            .forEach { resume(it.id, null) }
    }

    suspend fun resumeAfterStorageChange() {
        val state = repository.state.value
        state.local.downloads.filter { it.pausedForStorage && DownloadPlanner.automaticAllowed(it, state.local) }
            .forEach { resume(it.id, null) }
    }

    suspend fun cancel(id: String) = remove(id)

    /** Force one dependency to be fetched again, preserving the existing plans and all other assets. */
    suspend fun redownloadAsset(assetId: String) = redownloadMutex.withLock {
        val state = repository.state.value
        val account = state.library.accountId
        ensureAccount(account)
        require(assetId.isNotBlank()) { "Select a learning file to redownload." }
        val affected = DownloadPlanner.tasksReferencing(assetId, state)
        require(affected.isNotEmpty()) { "This file is no longer part of a saved download selection. Refresh its course and select the materials again." }
        // Once accepted, finish the finite control operation across Activity recreation.
        // The actual replacement transfer remains cancellable through its persisted task.
        withContext(NonCancellable) {
        // The private journal makes the user's request recoverable if the process stops
        // between pausing transfers, deleting a file, and queueing its replacement.
        val taskIds = affected.map { it.id }.toSet()
        withContext(Dispatchers.IO) { writeRedownloadRequest(account, assetId, taskIds) }
        repository.updateLocal { local ->
            ensureAccount(account)
            local.copy(downloads = local.downloads.map { task ->
                if (task.id in taskIds) task.copy(status = DownloadStatus.PAUSED, error = null, currentLabel = "Preparing to redownload selected file") else task
            })
        }
        withContext(Dispatchers.IO) { taskIds.forEach { workManager.cancelUniqueWork(workName(account, it)).result.get() } }
        transferMutex.withLock {
            ensureAccount(account)
            val requeued = applyPendingRedownloads(account)
            repository.state.value.local.downloads.filter { it.id in requeued && it.status in ACTIVE_STATUSES }
                .forEach { schedule(it, account, replace = true) }
        }
        }
    }

    fun removableBytes(id: String): Long {
        val state = repository.state.value
        val local = state.local
        val retained = DownloadPlanner.retainedAssets(state, local.downloads.filterNot { it.id == id })
        return local.assets.filterKeys { it !in retained }.values.sumOf { it.bytes }
    }

    /** Removes only this account's offline materials, including interrupted partial files. */
    suspend fun removeAllMaterials() {
        pauseAll()
        val account = repository.state.value.library.accountId
        transferMutex.withLock {
            ensureAccount(account)
            repository.updateLocal {
                ensureAccount(account)
                it.copy(downloads = emptyList(), assets = emptyMap())
            }
            withContext(Dispatchers.IO) { directory(account).deleteRecursively() }
        }
    }

    suspend fun remove(id: String) = planMutex.withLock {
        val state = repository.state.value
        val task = state.local.downloads.find { it.id == id } ?: return@withLock
        val account = state.library.accountId
        repository.updateLocal { ensureAccount(account); it.copy(excludedDownloadCourseIds = it.excludedDownloadCourseIds + task.courseId) }
        withContext(NonCancellable) { removePlan(id) }
    }

    private suspend fun removePlan(id: String) {
        val account = repository.state.value.library.accountId
        val oldTask = repository.state.value.local.downloads.find { it.id == id } ?: return
        updateTask(id, account) { it.copy(status = DownloadStatus.PAUSED) }
        withContext(Dispatchers.IO) { workManager.cancelUniqueWork(workName(account, id)).result.get() }
        transferMutex.withLock {
            ensureAccount(account)
            val state = repository.state.value
            val oldAssets = state.local.assets
            val remaining = state.local.downloads.filterNot { it.id == id }
            val retained = DownloadPlanner.retainedAssets(state, remaining)
            repository.updateLocal {
                ensureAccount(account)
                it.copy(downloads = it.downloads.filterNot { task -> task.id == id }, assets = retained)
            }
            withContext(Dispatchers.IO) {
                (oldAssets.keys - retained.keys).forEach { key -> oldAssets[key]?.let {
                    File(it.path).delete()
                    File(directory(account), "${DownloadPlanner.stableKey(it.id)}.ready.properties").delete()
                } }
                val remainingAssetIds = remaining.flatMap { DownloadPlanner.assetsForTask(it, state) }.map { it.id }.toSet() + retained.values.map { it.id }
                val previousAssets = DownloadPlanner.assetsForTask(oldTask, state)
                previousAssets.filterNot { it.id in remainingAssetIds }.forEach { asset ->
                    val key = DownloadPlanner.stableKey(asset.id)
                    File(directory(account), "$key.part").delete()
                    File(directory(account), "$key.properties").delete()
                    File(directory(account), "$key.asset").delete()
                    File(directory(account), "$key.ready.properties").delete()
                }
                // Older metadata may no longer name a partial left by an expired source URL.
                val retainedKeys = remainingAssetIds.map(DownloadPlanner::stableKey).toSet()
                directory(account).listFiles().orEmpty().filter { file ->
                    file.isFile && file.name.matches(Regex("[0-9a-f]{64}\\.(part|properties)")) &&
                        file.name.substringBefore('.') !in retainedKeys
                }.forEach { it.delete() }
            }
        }
    }

    /** Call before signing out or switching account; it never deletes saved study materials. */
    suspend fun pauseAll(forSignIn: Boolean = false) {
        val account = repository.state.value.library.accountId
        val active = repository.state.value.local.downloads.filter { it.status in ACTIVE_STATUSES }
        if (active.isEmpty()) return
        repository.updateLocal {
            ensureAccount(account)
            it.copy(downloads = it.downloads.map { task ->
                if (task.status in ACTIVE_STATUSES) task.copy(status = if (forSignIn) DownloadStatus.NEEDS_SIGN_IN else DownloadStatus.PAUSED) else task
            })
        }
        active.forEach { workManager.cancelUniqueWork(workName(account, it.id)) }
        // Await any finite in-flight transfer's cancellation checks before account teardown.
        transferMutex.withLock { }
    }

    /** Reapply actual constraints when the download-network preference changes. */
    suspend fun refreshConstraints() {
        val account = repository.state.value.library.accountId
        repository.state.value.local.downloads.filter { it.status in ACTIVE_STATUSES }.forEach { task ->
            val updated = task.copy(status = queuedStatus(repository.state.value.local.wifiOnly, task.allowMetered))
            updateTask(task.id, account) { updated }
            schedule(updated, account, replace = true)
        }
    }

    /** Validate ready files and recover interrupted jobs after the persisted repository loads. */
    suspend fun reconcile() = redownloadMutex.withLock { transferMutex.withLock reconcileTransfer@ {
        if (!repository.state.value.signedIn) return@reconcileTransfer
        val account = repository.state.value.library.accountId
        applyPendingRedownloads(account)
        val state = repository.state.value
        val invalid = withContext(Dispatchers.IO) {
            state.local.assets.values.filterNot { AssetIntegrity.isValid(it, directory(account)) }.map { it.id }.toSet()
        }
        if (invalid.isNotEmpty()) {
            repository.updateLocal { local ->
                ensureAccount(account)
                val affectedLessons = local.assets.filterKeys { it in invalid && !it.startsWith("course-cover:") }.values.flatMap { it.lessonIds }.toSet()
                local.copy(
                    assets = local.assets.filterKeys { it !in invalid },
                    downloads = local.downloads.map { task ->
                        if (task.status == DownloadStatus.READY && task.lessonIds.any { it in affectedLessons }) {
                            task.copy(status = DownloadStatus.FAILED, error = "A local file is missing or damaged. Retry to download it again.")
                        } else task
                    },
                )
            }
            withContext(Dispatchers.IO) {
                state.local.assets.filterKeys { it in invalid }.values.forEach { asset ->
                    val file = File(asset.path)
                    if (file.canonicalPath.startsWith(directory(account).canonicalPath + File.separator)) file.delete()
                    File(directory(account), "${DownloadPlanner.stableKey(asset.id)}.ready.properties").delete()
                }
            }
        }
        repository.updateLocal { local ->
            ensureAccount(account)
            val current = repository.state.value
            local.copy(downloads = local.downloads.map { task ->
                if (task.status == DownloadStatus.READY && DownloadPlanner.hasMissingDependencies(task, current)) {
                    task.copy(status = DownloadStatus.FAILED, error = "Some lesson content or required files are missing. Retry to finish saving this selection.")
                } else task
            })
        }
        repository.state.value.local.downloads.filter { it.status in ACTIVE_STATUSES }.forEach { task ->
            ensureAccount(account)
            val work = withContext(Dispatchers.IO) { workManager.getWorkInfosForUniqueWork(workName(account, task.id)).get() }
            if (work.none { it.state in setOf(WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED) }) {
                val queued = task.copy(status = queuedStatus(repository.state.value.local.wifiOnly, task.allowMetered))
                updateTask(task.id, account) { queued }
                schedule(queued, account)
            }
        }
    } }

    internal suspend fun perform(id: String, account: String, attempt: Int): DownloadOutcome = transferMutex.withLock {
        try {
            ensureAccount(account)
            var task = repository.state.value.local.downloads.find { it.id == id } ?: return@withLock DownloadOutcome.STOPPED
            if (task.status !in ACTIVE_STATUSES) return@withLock DownloadOutcome.STOPPED
            updateTask(id, account) { current ->
                if (current.status !in ACTIVE_STATUSES) throw TaskStopped()
                current.copy(status = DownloadStatus.DOWNLOADING, error = null, currentLabel = "Preparing learning materials")
            }
            assertRunning(id, account)
            withContext(Dispatchers.IO) { checkStorage(account, 1) }
            val assets = linkedMapOf<String, Pair<AssetSpec, MutableSet<Long>>>()
            var onlineOnly = false
            for ((index, lessonId) in task.lessonIds.withIndex()) {
                assertRunning(id, account)
                val lesson = repository.state.value.lesson(lessonId) ?: throw IOException("A selected lesson is no longer in your library.")
                if (!lesson.accessible) throw IOException("A selected lesson is no longer available to your account.")
                updateTask(id, account) { it.copy(currentLabel = "Preparing lesson ${index + 1} of ${task.lessonIds.size}: ${lesson.title}") }
                var content = repository.contentFor(lessonId)
                if (task.includeVideo && lesson.type == LessonType.VIDEO && !content.downloadableVideo) {
                    // An older cached payload may only describe the website's export button.
                    // Resolve the current verified private-playback cache capability before deciding coverage.
                    content = repository.contentFor(lessonId, force = true)
                }
                if (DownloadPlanner.requiresInternet(lesson, content) ||
                    lesson.type == LessonType.VIDEO && !task.includeVideo) onlineOnly = true
                DownloadPlanner.assets(content, task.includeVideo).forEach { asset ->
                    val existing = assets[asset.id]
                    if (existing == null) assets[asset.id] = asset to mutableSetOf(lessonId)
                    else existing.second.add(lessonId)
                }
            }
            DownloadPlanner.coverAsset(task.courseId, repository.state.value.course(task.courseId)?.coverUrl)?.let { cover ->
                assets[cover.id] = cover to task.lessonIds.toMutableSet()
            }
            var completedBytes = 0L
            val totals = assets.mapValues { (_, value) -> value.first.sizeBytes }.toMutableMap()
            val transfer = createTransfer(directory(account))
            for ((index, entry) in assets.values.withIndex()) {
                assertRunning(id, account)
                var asset = entry.first
                val lessonReferences = entry.second
                val saved = repository.state.value.local.assets[asset.id]
                val reusable = withContext(Dispatchers.IO) {
                    saved?.takeIf { AssetIntegrity.isValid(it, directory(account)) }
                }
                if (reusable != null) {
                    repository.updateLocal {
                        ensureAccount(account)
                        assertRunning(id, account)
                        it.copy(assets = it.assets + (asset.id to reusable.copy(url = asset.url, lessonIds = reusable.lessonIds + lessonReferences)))
                    }
                    totals[asset.id] = reusable.bytes
                    completedBytes += reusable.bytes
                    continue
                }
                if (saved != null) {
                    repository.updateLocal { local ->
                        ensureAccount(account)
                        assertRunning(id, account)
                        local.copy(
                            assets = local.assets - saved.id,
                            downloads = local.downloads.map { other ->
                                if (asset.required && other.id != id && other.status == DownloadStatus.READY && other.lessonIds.any { it in saved.lessonIds }) {
                                    other.copy(status = DownloadStatus.FAILED, error = "A shared local file is damaged. Retry to restore it.")
                                } else other
                            },
                        )
                    }
                    withContext(Dispatchers.IO) {
                        val file = File(saved.path)
                        if (file.canonicalPath.startsWith(directory(account).canonicalPath + File.separator)) file.delete()
                        File(directory(account), "${DownloadPlanner.stableKey(saved.id)}.ready.properties").delete()
                    }
                }
                var lastProgressSave = 0L
                var refreshed = false
                var result: TransferResult? = null
                var skippedOptional = false
                while (true) {
                    try {
                        result = transfer.download(asset, checkCapacity = { additional ->
                            assertRunning(id, account)
                            checkStorage(account, additional)
                            val currentTask = repository.state.value.local.downloads.find { it.id == id } ?: throw TaskStopped()
                            if (repository.state.value.local.wifiOnly && !currentTask.allowMetered && isMetered()) throw WifiRequired()
                        }, onProgress = { progress ->
                            assertRunning(id, account)
                            totals[asset.id] = progress.totalBytes
                            val now = System.currentTimeMillis()
                            if (now - lastProgressSave >= 600 || progress.bytes == progress.totalBytes) {
                                lastProgressSave = now
                                updateTask(id, account) { current ->
                                    if (current.status != DownloadStatus.DOWNLOADING) throw TaskStopped()
                                    current.copy(
                                        bytes = completedBytes + progress.bytes,
                                        totalBytes = if (totals.values.all { it != null }) totals.values.sumOf { it ?: 0 } else null,
                                        currentLabel = "Downloading file ${index + 1} of ${assets.size}",
                                    )
                                }
                            }
                        })
                        break
                    } catch (e: HttpTransferException) {
                        if (!asset.required) { skippedOptional = true; break }
                        if (e.statusCode !in setOf(401, 403) || refreshed) throw e
                        refreshed = true
                        // Re-resolve an expired source URL once; never guess a hidden video URL.
                        val lessonId = lessonReferences.first()
                        val previous = repository.state.value.contents[lessonId]
                            ?: throw IOException("Refresh the lesson before retrying this file.")
                        val content = repository.contentFor(lessonId, force = true)
                        val replacement = DownloadPlanner.replacementAsset(asset, previous, content, task.includeVideo)
                            ?: throw IOException("This learning file is no longer offered for download.")
                        if (replacement.id != asset.id) {
                            // Partial bytes cannot be reused under a different file identity.
                            withContext(Dispatchers.IO) {
                                val key = DownloadPlanner.stableKey(asset.id)
                                File(directory(account), "$key.part").delete()
                                File(directory(account), "$key.properties").delete()
                            }
                            totals.remove(asset.id)
                        }
                        asset = replacement
                    } catch (e: IOException) {
                        // A cover is optional. Its network/storage failure must not withhold
                        // an otherwise complete study package from offline use.
                        if (!asset.required) { skippedOptional = true; break }
                        throw e
                    }
                }
                if (skippedOptional) { totals.remove(asset.id); continue }
                val downloaded = requireNotNull(result)
                currentCoroutineContext().ensureActive()
                assertRunning(id, account)
                val local = LocalAsset(asset.id, asset.url, downloaded.file.absolutePath, downloaded.bytes, downloaded.sha256, lessonReferences)
                repository.updateLocal {
                    ensureAccount(account)
                    assertRunning(id, account)
                    val previousReferences = it.assets[asset.id]?.lessonIds.orEmpty()
                    it.copy(assets = it.assets + (asset.id to local.copy(lessonIds = lessonReferences + previousReferences)))
                }
                totals[asset.id] = downloaded.bytes
                completedBytes += downloaded.bytes
            }
            assertRunning(id, account)
            // Refreshing one expired URL can rotate other dependencies already transferred.
            // Rebuild the plan on the next worker attempt before advertising offline readiness.
            if (DownloadPlanner.hasMissingDependencies(task, repository.state.value)) {
                safelySet(id, account) { it.copy(status = queuedStatus(repository.state.value.local.wifiOnly, it.allowMetered), currentLabel = "Updating refreshed learning files") }
                return@withLock DownloadOutcome.RETRY
            }
            updateTask(id, account) { current ->
                if (current.status != DownloadStatus.DOWNLOADING) throw TaskStopped()
                current.copy(
                    status = DownloadStatus.READY, bytes = completedBytes, totalBytes = completedBytes,
                    currentLabel = if (onlineOnly) "Available materials downloaded; some lesson content requires internet" else "Selected learning materials available offline",
                    error = null,
                )
            }
            DownloadOutcome.COMPLETE
        } catch (e: PriorityPending) {
            safelySet(id, account) { it.copy(status = queuedStatus(repository.state.value.local.wifiOnly, it.allowMetered), currentLabel = "Waiting for higher-priority courses") }
            DownloadOutcome.RETRY
        } catch (e: TaskStopped) {
            DownloadOutcome.STOPPED
        } catch (e: CancellationException) {
            throw e // WorkManager cancellation leaves partial files intact for explicit resume.
        } catch (e: WifiRequired) {
            safelySet(id, account) { it.copy(status = DownloadStatus.WAITING_FOR_WIFI, error = "Waiting for Wi-Fi. You can allow mobile data for this download.") }
            DownloadOutcome.RETRY
        } catch (e: StorageLimitException) {
            safelySet(id, account) { it.copy(status = DownloadStatus.PAUSED, error = e.message, pausedForStorage = true) }
            // Once background filling reaches capacity, avoid fetching every other course's metadata.
            repository.updateLocal { local ->
                ensureAccount(account)
                local.copy(downloads = local.downloads.map { task ->
                    if (task.automatic && task.priority == DownloadPriority.ENROLLED && task.status in ACTIVE_STATUSES)
                        task.copy(status = DownloadStatus.PAUSED, error = e.message, pausedForStorage = true)
                    else task
                })
            }
            DownloadOutcome.FAILED
        } catch (e: SourceException) {
            safelySet(id, account) { it.copy(status = if (e.authenticationRequired) DownloadStatus.NEEDS_SIGN_IN else DownloadStatus.FAILED, error = e.message) }
            DownloadOutcome.FAILED
        } catch (e: Exception) {
            val retry = e is IOException && e !is HttpTransferException && attempt < 4
            safelySet(id, account) {
                it.copy(
                    status = if (retry) DownloadStatus.QUEUED else DownloadStatus.FAILED,
                    error = if (retry) "Connection interrupted. The download will retry automatically." else e.message ?: "Could not download these materials. Retry.",
                )
            }
            if (retry) DownloadOutcome.RETRY else DownloadOutcome.FAILED
        }
    }

    private fun checkStorage(account: String, additionalBytes: Long) {
        val folder = directory(account)
        val occupied = folder.walkTopDown().filter(File::isFile).sumOf(File::length)
        val limit = repository.state.value.local.storageLimitBytes
        if (occupied + additionalBytes > limit) throw StorageLimitException("The download storage limit has been reached. Increase the limit or remove materials, then Resume.")
        if (folder.usableSpace < additionalBytes + 8L * 1024 * 1024) throw StorageLimitException("Your device is running out of space. Free storage, then Resume.")
    }

    private suspend fun schedule(task: DownloadTask, account: String, replace: Boolean = false) {
        ensureAccount(account)
        val request = OneTimeWorkRequestBuilder<CourseDownloadWorker>()
            .setInputData(workDataOf(CourseDownloadWorker.TASK_ID to task.id, CourseDownloadWorker.ACCOUNT_ID to account))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(
                if (repository.state.value.local.wifiOnly && !task.allowMetered) NetworkType.UNMETERED else NetworkType.CONNECTED,
            ).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .addTag("academy-downloads")
            .addTag("academy-account-${DownloadPlanner.stableKey(account)}")
            .build()
        workManager.enqueueUniqueWork(workName(account, task.id), if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    private fun queuedStatus(wifiOnly: Boolean, allowMetered: Boolean): DownloadStatus =
        if (wifiOnly && !allowMetered && isMetered()) DownloadStatus.WAITING_FOR_WIFI else DownloadStatus.QUEUED

    private fun isMetered(): Boolean = (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered

    private fun ensureAccount(account: String) {
        val state = repository.state.value
        if (!state.signedIn || account.isBlank() || state.library.accountId != account) throw TaskStopped()
    }

    private fun assertRunning(id: String, account: String) {
        ensureAccount(account)
        val state = repository.state.value
        if (state.local.downloads.find { it.id == id }?.status != DownloadStatus.DOWNLOADING) throw TaskStopped()
        if (DownloadPlanner.nextTask(state, isMetered())?.id?.let { it != id } == true) throw PriorityPending()
    }

    private suspend fun updateTask(id: String, account: String, update: (DownloadTask) -> DownloadTask) {
        repository.updateLocal { local ->
            ensureAccount(account)
            if (local.downloads.none { it.id == id }) throw TaskStopped()
            local.copy(downloads = local.downloads.map { if (it.id == id) update(it) else it })
        }
    }

    private suspend fun safelySet(id: String, account: String, update: (DownloadTask) -> DownloadTask) {
        try { updateTask(id, account) { task -> if (task.status in ACTIVE_STATUSES) update(task) else task } } catch (_: TaskStopped) { }
    }

    private fun directory(account: String): File = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(account)}").apply { mkdirs() }

    private fun requestFile(account: String, assetId: String): File =
        File(directory(account), "${DownloadPlanner.stableKey(assetId)}.redownload")

    private fun writeRedownloadRequest(account: String, assetId: String, taskIds: Set<String>) {
        val target = requestFile(account, assetId)
        val temporary = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temporary).use { output ->
            output.write((listOf(assetId) + taskIds).joinToString("\n").toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        if (!temporary.renameTo(target)) throw IOException("Could not save the redownload request. Try again.")
    }

    /** Must be called under transferMutex so no writer can publish the selected old file. */
    private suspend fun applyPendingRedownloads(account: String): Set<String> {
        ensureAccount(account)
        val requests = withContext(Dispatchers.IO) {
            directory(account).listFiles().orEmpty().filter { it.isFile && it.extension == "redownload" }.map { file ->
                val lines = file.readLines(Charsets.UTF_8).map(String::trim).filter(String::isNotEmpty)
                val assetId = lines.firstOrNull().orEmpty()
                check(assetId.isNotEmpty() && file.nameWithoutExtension == DownloadPlanner.stableKey(assetId)) { "A saved redownload request could not be read. Remove and download its course materials again." }
                Triple(file, assetId, lines.drop(1).toSet())
            }
        }
        if (requests.isEmpty()) return emptySet()
        val assetIds = requests.map { it.second }.toSet()
        val state = repository.state.value
        val existingTaskIds = state.local.downloads.map { it.id }.toSet()
        val affected = requests.flatMap { request ->
            DownloadPlanner.tasksReferencing(request.second, state).map { it.id } + request.third.intersect(existingTaskIds)
        }.toSet()
        val previousAssets = state.local.assets.filterKeys { it in assetIds }
        repository.updateLocal { local ->
            ensureAccount(account)
            local.copy(
                assets = local.assets - assetIds,
                downloads = local.downloads.map { task ->
                    if (task.id in affected) task.copy(status = DownloadStatus.PAUSED, error = null, currentLabel = "Replacing selected learning file") else task
                },
            )
        }
        // Tasks added while waiting for the mutex can also reference this dependency.
        withContext(Dispatchers.IO) { affected.forEach { workManager.cancelUniqueWork(workName(account, it)).result.get() } }
        withContext(Dispatchers.IO) {
            val folder = directory(account)
            for (assetId in assetIds) {
                val key = DownloadPlanner.stableKey(assetId)
                val files = listOf(
                    File(folder, "$key.ready.properties"), File(folder, "$key.properties"),
                    File(folder, "$key.part"), File(folder, "$key.asset"),
                ) + listOfNotNull(previousAssets[assetId]?.path?.let(::File))
                for (file in files.distinctBy { it.absolutePath }) {
                    if (!file.canonicalPath.startsWith(folder.canonicalPath + File.separator)) continue
                    if (file.exists() && !file.delete()) throw IOException("Could not remove the selected learning file. Check device storage and try Redownload again.")
                }
            }
        }
        repository.updateLocal { local ->
            ensureAccount(account)
            val currentState = repository.state.value
            local.copy(downloads = local.downloads.map { task ->
                if (task.id !in affected) task else {
                    val savedBytes = DownloadPlanner.assetsForTask(task, currentState).sumOf { local.assets[it.id]?.bytes ?: 0L }
                    task.copy(status = queuedStatus(local.wifiOnly, task.allowMetered), bytes = savedBytes,
                        totalBytes = null, error = null, currentLabel = "Queued to redownload selected file")
                }
            })
        }
        withContext(Dispatchers.IO) {
            requests.forEach { (file, _) -> if (file.exists() && !file.delete()) throw IOException("The redownload request could not be completed. Try again.") }
        }
        return affected
    }

    private class WifiRequired : IOException()

    companion object {
        private val ACTIVE_STATUSES = setOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.WAITING_FOR_WIFI)
        private val ACADEMY_HOSTS = setOf("www.rachelsenglishacademy.com", "rachelsenglishacademy.com")
        private fun workName(account: String, id: String) = "academy-download-${DownloadPlanner.stableKey(account)}-$id"
    }
}
