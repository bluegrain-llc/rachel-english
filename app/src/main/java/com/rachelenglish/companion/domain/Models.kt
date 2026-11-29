package com.rachelenglish.companion.domain

import kotlinx.serialization.Serializable

@Serializable enum class LessonType { VIDEO, AUDIO, TEXT, QUIZ, EXTERNAL }
@Serializable enum class AssetKind { AUDIO, VIDEO, IMAGE, CAPTION }
@Serializable enum class DownloadStatus { QUEUED, DOWNLOADING, PAUSED, READY, FAILED, NEEDS_SIGN_IN, WAITING_FOR_WIFI }
@Serializable enum class DownloadPriority { OPENED, SELECTED, ENROLLED }

@Serializable data class Chapter(val id: Long, val title: String, val position: Int)
@Serializable data class Lesson(
    val id: Long, val resourceId: Long, val courseId: Long, val chapterId: Long,
    val title: String, val type: LessonType, val position: Int, val slug: String,
    val sourceUrl: String, val durationSeconds: Long = 0, val accessible: Boolean = true,
    val prerequisite: Boolean = false,
)
@Serializable data class Course(
    val id: Long, val slug: String, val title: String, val description: String = "",
    val coverUrl: String? = null, val collections: List<String> = emptyList(),
    val chapters: List<Chapter> = emptyList(), val lessons: List<Lesson> = emptyList(),
    val remoteCompletedIds: Set<Long> = emptySet(),
)
@Serializable data class Library(
    val accountId: String = "", val name: String = "", val courses: List<Course> = emptyList(),
    val currentLessonId: Long? = null, val updatedAt: Long = 0,
)
@Serializable data class AssetSpec(
    val id: String, val url: String, val kind: AssetKind, val required: Boolean = true,
    val sizeBytes: Long? = null,
)
@Serializable data class PhraseClip(
    val id: String, val label: String, val normalUrl: String? = null, val slowUrl: String? = null,
)
@Serializable data class QuizChoice(val id: Long, val textHtml: String, val correct: Boolean? = null)
@Serializable data class QuizQuestion(
    val id: Long, val promptHtml: String, val choices: List<QuizChoice>,
    val explanationHtml: String = "", val multiple: Boolean = false,
)
@Serializable data class Quiz(
    val questions: List<QuizQuestion>, val gradingSupported: Boolean = false,
    val passingPercent: Int? = null,
)
@Serializable data class LessonContent(
    val lessonId: Long, val html: String = "", val audioUrl: String? = null,
    val videoUrl: String? = null, val downloadableVideo: Boolean = false,
    val externalUrl: String? = null, val soundboard: List<PhraseClip> = emptyList(),
    val quiz: Quiz? = null, val assets: List<AssetSpec> = emptyList(), val audioDownloadable: Boolean = false,
    val sourceVideoDownloadEnabled: Boolean = false,
    val sourceAudioDownloadEnabled: Boolean = false,
)
@Serializable data class LocalAsset(
    val id: String, val url: String, val path: String, val bytes: Long,
    val sha256: String = "", val lessonIds: Set<Long> = emptySet(),
)
@Serializable data class DownloadTask(
    val id: String, val courseId: Long, val lessonIds: List<Long>,
    val includeVideo: Boolean = false, val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytes: Long = 0, val totalBytes: Long? = null, val currentLabel: String = "",
    val error: String? = null, val allowMetered: Boolean = false,
    val automatic: Boolean = false, val pausedBySettings: Boolean = false,
    val priority: DownloadPriority = DownloadPriority.SELECTED, val pausedForStorage: Boolean = false,
)
@Serializable data class RecordingTake(
    val id: String, val lessonId: Long, val phraseId: String? = null, val path: String,
    val createdAt: Long, val durationMillis: Long,
)
@Serializable data class QuizAttempt(
    val id: String, val lessonId: Long, val answers: Map<Long, List<Long>> = emptyMap(),
    val confirmed: Set<Long> = emptySet(), val questionIndex: Int = 0,
    val finishedAt: Long = 0, val scorePercent: Int? = null,
)
@Serializable data class LocalState(
    val completedIds: Set<Long> = emptySet(), val positions: Map<Long, Long> = emptyMap(),
    val lastLessonId: Long? = null, val recentLessonIds: List<Long> = emptyList(),
    val downloads: List<DownloadTask> = emptyList(), val assets: Map<String, LocalAsset> = emptyMap(),
    val recordings: List<RecordingTake> = emptyList(), val quizAttempts: List<QuizAttempt> = emptyList(),
    val wifiOnly: Boolean = true, val storageLimitBytes: Long = 5L * 1024 * 1024 * 1024,
    val lessonScroll: Map<Long, Int> = emptyMap(), val expandedChapterIds: Set<Long> = emptySet(),
    val automaticDownloads: Boolean = true, val downloadVideos: Boolean = true,
    val excludedDownloadCourseIds: Set<Long> = emptySet(),
    val saveAllEnrolledCourses: Boolean = true,
)
data class AppState(
    val library: Library = Library(), val contents: Map<Long, LessonContent> = emptyMap(),
    val local: LocalState = LocalState(), val loading: Boolean = false,
    val error: String? = null, val signedIn: Boolean = false, val initialised: Boolean = false,
)

fun Course.orderedLessons(): List<Lesson> {
    val order = chapters.associate { it.id to it.position }
    return lessons.sortedWith(compareBy<Lesson> { order[it.chapterId] ?: Int.MAX_VALUE }.thenBy { it.position })
}
fun AppState.lesson(id: Long): Lesson? = library.courses.firstNotNullOfOrNull { c -> c.lessons.find { it.id == id } }
fun AppState.course(id: Long): Course? = library.courses.find { it.id == id }
fun AppState.isCompleted(id: Long): Boolean = id in local.completedIds || library.courses.any { id in it.remoteCompletedIds }
