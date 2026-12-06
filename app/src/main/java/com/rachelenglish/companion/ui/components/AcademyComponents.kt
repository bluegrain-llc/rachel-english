package com.rachelenglish.companion.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import com.rachelenglish.companion.ui.theme.AcademyGreen
import com.rachelenglish.companion.ui.theme.AcademyLessonFont
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.data.download.DownloadPlanner
import java.io.File
import java.util.Locale

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f GiB", bytes.toDouble() / (1024L * 1024 * 1024))
    bytes >= 1024L * 1024 -> String.format(Locale.getDefault(), "%.1f MiB", bytes.toDouble() / (1024L * 1024))
    bytes >= 1024L -> String.format(Locale.getDefault(), "%.1f KiB", bytes.toDouble() / 1024)
    else -> "$bytes B"
}

fun courseCurrentLesson(state: AppState, course: Course): Lesson? {
    val ordered = course.orderedLessons().filter { it.accessible }
    state.local.lastLessonId?.let { id -> ordered.find { it.id == id }?.let { return it } }
    state.library.currentLessonId?.let { id -> ordered.find { it.id == id }?.let { return it } }
    return ordered.firstOrNull { !state.isCompleted(it.id) } ?: ordered.firstOrNull()
}

fun courseActionLabel(state: AppState, course: Course): String {
    if (course.lessons.isNotEmpty() && course.lessons.all { state.isCompleted(it.id) }) return "Review course"
    val ids = course.lessons.map { it.id }.toSet()
    return if (ids.any { state.isCompleted(it) } || state.local.recentLessonIds.any { it in ids }) "Resume Course" else "Start Course"
}

fun isDownloaded(state: AppState, lessonId: Long): Boolean =
    state.lesson(lessonId)?.let { DownloadPlanner.isAvailableOffline(it, state) } == true

fun courseOfflineSummary(state: AppState, course: Course): String {
    val saved = course.lessons.count { DownloadPlanner.isAvailableOffline(it, state) }
    val online = course.lessons.count { lesson -> lesson.accessible &&
        (lesson.type == LessonType.EXTERNAL || state.contents[lesson.id]?.let { DownloadPlanner.requiresInternet(lesson, it) } == true)
    }
    return "$saved of ${course.lessons.size} lessons available offline" +
        if (online > 0) " · $online need internet" else ""
}

fun isMediaSaved(state: AppState, url: String?): Boolean = !url.isNullOrBlank() && state.local.assets.values.any {
    it.url == url && File(it.path).isFile
}

fun lessonTypeLabel(lesson: Lesson, content: LessonContent? = null): String = when {
    content?.soundboard?.isNotEmpty() == true || lesson.title.contains("soundboard", ignoreCase = true) -> "Soundboard"
    else -> when (lesson.type) {
        LessonType.VIDEO -> "Video"
        LessonType.AUDIO -> "Audio"
        LessonType.TEXT -> "Text"
        LessonType.QUIZ -> "Quiz"
        LessonType.EXTERNAL -> "Multimedia · Online"
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, modifier = modifier.semantics { heading() })
}

@Composable
fun ScreenHeading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() })
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun StudySearchField(value: String, onValueChange: (String) -> Unit, label: String, clearLabel: String) {
    OutlinedTextField(value = value, onValueChange = onValueChange, singleLine = true,
        label = { Text(label) }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onValueChange("") }) { Icon(Icons.Outlined.Close, clearLabel) } },
        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
}

/** Shared by the application and public sample captures so the shell cannot drift. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademyTopBar(title: String, navigationIcon: @Composable () -> Unit = {}, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = if (title == "Lesson & practice") MaterialTheme.typography.titleMedium.copy(fontFamily = AcademyLessonFont) else MaterialTheme.typography.titleMedium) },
        navigationIcon = navigationIcon, actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = AcademyGreen,
            titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White))
}

@Composable
fun AcademyNavigationPane(content: @Composable () -> Unit) {
    Surface(Modifier.width(300.dp).fillMaxHeight(), color = AcademyGreen, contentColor = MaterialTheme.colorScheme.onSurface) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)) { content() }
    }
}

@Composable
fun CourseProgress(state: AppState, course: Course, modifier: Modifier = Modifier) {
    val total = course.lessons.size
    val completed = course.lessons.count { state.isCompleted(it.id) }
    val progress = if (total == 0) 0f else completed.toFloat() / total
    val hasLocal = course.lessons.any { it.id in state.local.completedIds && it.id !in course.remoteCompletedIds }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(4.dp))
        Text(
            if (total == 0) "No lessons indexed" else "${(progress * 100).toInt()}% complete · $completed / $total${if (hasLocal) " · On this device" else ""}",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun InformationPanel(message: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
            action?.invoke()
        }
    }
}

@Composable
fun ExternalAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp)) {
        Text(text, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(12.dp))
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Opens outside this screen", modifier = Modifier.size(18.dp))
    }
}
