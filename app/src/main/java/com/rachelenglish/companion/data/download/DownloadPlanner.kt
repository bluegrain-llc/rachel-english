package com.rachelenglish.companion.data.download

import com.rachelenglish.companion.domain.AssetKind
import com.rachelenglish.companion.domain.AssetSpec
import com.rachelenglish.companion.domain.DownloadTask
import com.rachelenglish.companion.domain.LessonContent
import com.rachelenglish.companion.domain.LocalAsset
import com.rachelenglish.companion.domain.Course
import com.rachelenglish.companion.domain.LessonType
import com.rachelenglish.companion.domain.Lesson
import com.rachelenglish.companion.domain.DownloadStatus
import com.rachelenglish.companion.domain.DownloadPriority
import com.rachelenglish.companion.domain.AppState
import com.rachelenglish.companion.domain.orderedLessons
import com.rachelenglish.companion.domain.lesson
import org.jsoup.Jsoup
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest

/** A plan contains the complete local dependencies of the selected supported capability. */
object DownloadPlanner {
    /** Wi-Fi-blocked work must not prevent a mobile-data selection from running. */
    fun nextTask(state: AppState, metered: Boolean): DownloadTask? = state.local.downloads
        .filter { it.status in setOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.WAITING_FOR_WIFI) &&
            (!state.local.wifiOnly || it.allowMetered || !metered) }
        .minByOrNull { it.priority.ordinal }

    fun automaticAllowed(task: DownloadTask, local: com.rachelenglish.companion.domain.LocalState): Boolean =
        !task.automatic || local.automaticDownloads && (task.priority != DownloadPriority.ENROLLED || local.saveAllEnrolledCourses)

    fun requiresInternet(lesson: Lesson, content: LessonContent): Boolean =
        lesson.type == LessonType.EXTERNAL || content.externalUrl != null ||
            lesson.type == LessonType.VIDEO && (!content.downloadableVideo || content.videoUrl.isNullOrBlank()) ||
            lesson.type == LessonType.AUDIO && (!content.audioDownloadable || content.audioUrl.isNullOrBlank()) ||
            lesson.type == LessonType.QUIZ && content.quiz == null

    /** Validate the resolved package, including dependencies whose registration was lost. */
    fun hasMissingDependencies(task: DownloadTask, state: AppState): Boolean =
        task.lessonIds.any { state.lesson(it) == null || state.contents[it] == null } ||
            assetsForTask(task, state).any { it.required && it.id !in state.local.assets }

    fun isAvailableOffline(lesson: Lesson, state: AppState): Boolean {
        if (!lesson.accessible) return false
        val content = state.contents[lesson.id] ?: return false
        if (requiresInternet(lesson, content)) return false
        return state.local.downloads.any { task ->
            task.status == DownloadStatus.READY && lesson.id in task.lessonIds &&
                (lesson.type != LessonType.VIDEO || task.includeVideo) &&
                assets(content, task.includeVideo).none { it.required && it.id !in state.local.assets }
        }
    }

    /** Existing plans also cover paused/failed work: browsing must never restart a user's pause. */
    fun unscheduledLessons(course: Course, state: AppState, includeVideo: Boolean): List<Long> {
        val plans = state.local.downloads.filter { it.courseId == course.id }
        return course.orderedLessons().filter { lesson ->
            lesson.accessible && lesson.type != LessonType.EXTERNAL &&
                plans.none { lesson.id in it.lessonIds && (!includeVideo || lesson.type != LessonType.VIDEO || it.includeVideo) }
        }.map { it.id }
    }

    fun coverAsset(courseId: Long, url: String?): AssetSpec? = url?.takeIf { it.startsWith("https://") }?.let {
        AssetSpec("course-cover:$courseId:${stableKey(it)}", it, AssetKind.IMAGE, required = false)
    }

    fun assetsForTask(task: DownloadTask, state: AppState): List<AssetSpec> = (
        task.lessonIds.flatMap { lessonId -> state.contents[lessonId]?.let { assets(it, task.includeVideo) }.orEmpty() } +
            listOfNotNull(coverAsset(task.courseId, state.library.courses.find { it.id == task.courseId }?.coverUrl))
        ).distinctBy { it.id }

    /** Resolve actual selected dependencies, not broad lesson references that may include unselected video. */
    fun tasksReferencing(assetId: String, state: AppState): List<DownloadTask> =
        state.local.downloads.filter { task -> assetsForTask(task, state).any { it.id == assetId } }

    fun assets(content: LessonContent, includeVideo: Boolean): List<AssetSpec> {
        val byUrl = linkedMapOf<String, AssetSpec>()
        content.assets.filter { it.kind != AssetKind.VIDEO || includeVideo && content.downloadableVideo }
            .forEach { byUrl[it.url] = it }
        fun add(url: String?, kind: AssetKind) {
            if (url.isNullOrBlank()) return
            if (!url.startsWith("https://") && !url.startsWith("http://localhost") && !url.startsWith("http://127.0.0.1")) return
            byUrl.putIfAbsent(url, AssetSpec(stableKey(url), url, kind))
        }
        if (content.audioDownloadable) add(content.audioUrl, AssetKind.AUDIO)
        if (includeVideo && content.downloadableVideo) add(content.videoUrl, AssetKind.VIDEO)
        content.soundboard.forEach { add(it.normalUrl, AssetKind.AUDIO); add(it.slowUrl, AssetKind.AUDIO) }
        fun addHtml(html: String) {
            val doc = Jsoup.parseBodyFragment(html)
            doc.select("img[src]").forEach { add(it.attr("src"), AssetKind.IMAGE) }
            doc.select("audio[src], audio source[src]").forEach { add(it.attr("src"), AssetKind.AUDIO) }
        }
        addHtml(content.html)
        content.quiz?.questions?.forEach { q ->
            addHtml(q.promptHtml)
            addHtml(q.explanationHtml)
            q.choices.forEach { addHtml(it.textHtml) }
        }
        return byUrl.values.toList()
    }

    /** Resolve the same learning file after a signed URL or CDN address changes. */
    fun replacementAsset(asset: AssetSpec, previous: LessonContent, current: LessonContent, includeVideo: Boolean): AssetSpec? {
        val candidates = assets(current, includeVideo).filter { it.kind == asset.kind }
        candidates.find { it.id == asset.id || it.url == asset.url }?.let { return it }
        val roleUrl = when (asset.url) {
            previous.audioUrl -> current.audioUrl
            previous.videoUrl -> current.videoUrl
            else -> {
                val phrase = previous.soundboard.find { it.normalUrl == asset.url || it.slowUrl == asset.url }
                val replacement = phrase?.let { old -> current.soundboard.singleOrNull { it.id == old.id || it.label == old.label } }
                if (phrase?.normalUrl == asset.url) replacement?.normalUrl else replacement?.slowUrl
            }
        }
        candidates.singleOrNull { it.url == roleUrl }?.let { return it }
        val original = asset.url.toHttpUrlOrNull() ?: return null
        return candidates.singleOrNull { candidate ->
            candidate.url.toHttpUrlOrNull()?.let { it.host == original.host && it.encodedPath == original.encodedPath } == true
        }
    }

    fun stableKey(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** Keep any asset needed by another plan, including an unfinished one. */
    fun retainedAssets(state: AppState, remainingTasks: List<DownloadTask>): Map<String, LocalAsset> {
        val neededBy = linkedMapOf<String, MutableSet<Long>>()
        for (task in remainingTasks) {
            for (lessonId in task.lessonIds) {
                val content = state.contents[lessonId]
                if (content != null) {
                    assets(content, task.includeVideo).forEach { neededBy.getOrPut(it.id) { mutableSetOf() }.add(lessonId) }
                } else {
                    // Preserve known bytes when metadata is unavailable rather than guessing
                    // that an unfinished/older selection cannot still need them.
                    state.local.assets.values.filter { lessonId in it.lessonIds }.forEach {
                        neededBy.getOrPut(it.id) { mutableSetOf() }.add(lessonId)
                    }
                }
            }
            coverAsset(task.courseId, state.library.courses.find { it.id == task.courseId }?.coverUrl)?.let {
                neededBy.getOrPut(it.id) { mutableSetOf() }.addAll(task.lessonIds)
            }
        }
        return state.local.assets.mapNotNull { (key, asset) ->
            val references = neededBy[asset.id].orEmpty()
            if (references.isEmpty()) null else key to asset.copy(lessonIds = references)
        }.toMap()
    }

    /** Conservative fallback for callers that do not have a content dependency snapshot. */
    fun retainedAssets(assets: Map<String, LocalAsset>, remainingTasks: List<DownloadTask>): Map<String, LocalAsset> {
        val retainedLessons = remainingTasks.flatMap { it.lessonIds }.toSet()
        return assets.mapNotNull { (key, asset) ->
            val references = asset.lessonIds.intersect(retainedLessons)
            if (references.isEmpty()) null else key to asset.copy(lessonIds = references)
        }.toMap()
    }
}
