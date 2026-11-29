package com.rachelenglish.companion.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rachelenglish.companion.data.download.DownloadPlanner
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.ui.components.ScreenHeading
import com.rachelenglish.companion.ui.components.StudySearchField
import com.rachelenglish.companion.ui.components.InformationPanel
import com.rachelenglish.companion.ui.components.formatBytes
import com.rachelenglish.companion.ui.components.courseOfflineSummary

/** Course-level controls live in settings; individual transfer and repair controls are in Details. */
@Composable
fun OfflineCoursesScreen(
    state: AppState,
    onSave: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onDetails: (Long) -> Unit,
    onOpenCourse: ((Long) -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var removeCourseId by rememberSaveable { mutableStateOf<Long?>(null) }
    val tasksByCourse = state.local.downloads.groupBy { it.courseId }
    val courses = state.library.courses + tasksByCourse.keys.filter { state.course(it) == null }
        .map { Course(it, "", "Previously saved course") }
    val matching = courses.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item("heading") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScreenHeading("Offline courses", "Take your practice with you.")
                Text("${formatBytes(state.local.assets.values.sumOf { it.bytes })} used of ${formatBytes(state.local.storageLimitBytes)}", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { (state.local.assets.values.sumOf { it.bytes }.toDouble() / state.local.storageLimitBytes.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceVariant)
                Text("Choose courses to save, or remove materials to free space. Your recordings and progress stay.", style = MaterialTheme.typography.bodyMedium)
                Text("Your course list and lesson outlines are saved on this device. External activities need internet.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item("search") {
            StudySearchField(query, { query = it }, "Search offline courses", "Clear offline course search")
        }
        if (matching.isEmpty()) item("empty") { Text(if (courses.isEmpty()) "Your courses will appear when your library updates online." else "No courses match your search. Try another title or clear the search.") }
        listOf(true, false).forEach { saved ->
            val group = matching.filter { tasksByCourse[it.id].orEmpty().isNotEmpty() == saved }
            if (group.isNotEmpty()) {
                item("group-$saved") { Text(if (saved) "On this device" else "Other courses", style = MaterialTheme.typography.titleMedium) }
                items(group, key = { it.id }) { course ->
                    val tasks = tasksByCourse[course.id].orEmpty()
                    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(course.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            val summary = when {
                                tasks.any { it.status in setOf(DownloadStatus.FAILED, DownloadStatus.NEEDS_SIGN_IN) || !it.error.isNullOrBlank() } -> "Needs attention · View details"
                                tasks.any { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED } -> "Saving in the background"
                                tasks.any { it.status == DownloadStatus.WAITING_FOR_WIFI } -> "Waiting for Wi-Fi"
                                tasks.any { it.status == DownloadStatus.PAUSED } -> "Saving paused"
                                tasks.isNotEmpty() -> "Selected materials saved"
                                course.id in state.local.excludedDownloadCourseIds -> "Not saved · Automatic saving excluded"
                                state.local.automaticDownloads && state.local.saveAllEnrolledCourses -> "Saves after opened and selected courses"
                                state.local.automaticDownloads -> "Saves when you open this course"
                                else -> "Not saved on this device"
                            }
                            Text(summary, style = MaterialTheme.typography.bodySmall)
                            if (state.course(course.id) != null) Text(courseOfflineSummary(state, course), style = MaterialTheme.typography.bodySmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (state.course(course.id) != null && onOpenCourse != null) TextButton(onClick = { onOpenCourse(course.id) }) { Text("Open course") }
                                if (state.course(course.id) != null && (DownloadPlanner.unscheduledLessons(course, state, state.local.downloadVideos).isNotEmpty() ||
                                        tasks.any { it.automatic && it.priority == DownloadPriority.ENROLLED || it.status in setOf(DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.NEEDS_SIGN_IN) })) {
                                    OutlinedButton(onClick = { onSave(course.id) }) { Text("Save offline") }
                                }
                                if (tasks.isNotEmpty()) {
                                    TextButton(onClick = { onDetails(course.id) }) { Text("Details") }
                                    TextButton(onClick = { removeCourseId = course.id }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove from device") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    removeCourseId?.let { id ->
        val remaining = state.local.downloads.filterNot { it.courseId == id }
        val retained = DownloadPlanner.retainedAssets(state, remaining)
        val reclaimable = state.local.assets.filterKeys { it !in retained }.values.sumOf { it.bytes }
        AlertDialog(
            onDismissRequest = { removeCourseId = null },
            title = { Text("Remove course from this device?") },
            text = { Text("${state.course(id)?.title ?: "This course"} will no longer be saved automatically. This can free ${formatBytes(reclaimable)}. Shared files, recordings, and study progress are kept. You can still study online or save it again here.") },
            confirmButton = { TextButton(onClick = { removeCourseId = null; onRemove(id) }) { Text("Remove course") } },
            dismissButton = { TextButton(onClick = { removeCourseId = null }) { Text("Keep course") } },
        )
    }
}
