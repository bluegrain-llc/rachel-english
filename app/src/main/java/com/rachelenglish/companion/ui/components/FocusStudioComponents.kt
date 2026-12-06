package com.rachelenglish.companion.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.ui.theme.AcademyAccent
import com.rachelenglish.companion.ui.theme.AcademyGreen

val FocusStudioSecondary = Color(0xFFD1EEDB)

/** The same focus surface is used by the dashboard, course and release captures. */
@Composable
fun FocusLessonPanel(
    state: AppState, course: Course, lesson: Lesson, onLesson: (Lesson) -> Unit,
    onCourse: ((Course) -> Unit)? = null, dashboard: Boolean = false,
) {
    Surface(color = AcademyGreen, contentColor = Color.White, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (dashboard) {
                Text("My Dashboard", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                Text(if (state.library.name.isBlank()) "Welcome back." else "Welcome back, ${state.library.name}.", style = MaterialTheme.typography.bodyMedium, color = FocusStudioSecondary)
                Spacer(Modifier.height(18.dp))
            }
            Text(lesson.title, style = if (dashboard) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() })
            if (dashboard) Text(course.title, style = MaterialTheme.typography.bodyLarge, color = FocusStudioSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isDownloaded(state, lesson.id)) Icon(Icons.Outlined.Download, null, Modifier.size(16.dp), tint = FocusStudioSecondary)
                Text(lessonTypeLabel(lesson, state.contents[lesson.id]) + if (isDownloaded(state, lesson.id)) " · saved for offline" else "",
                    style = MaterialTheme.typography.bodySmall, color = FocusStudioSecondary)
            }
            Button(onClick = { onLesson(lesson) }, colors = ButtonDefaults.buttonColors(containerColor = AcademyAccent, contentColor = AcademyGreen),
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 52.dp)) {
                Text(if (dashboard) "Resume lesson" else "Continue learning")
                Spacer(Modifier.width(10.dp))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp))
            }
            if (onCourse != null) TextButton(onClick = { onCourse(course) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = FocusStudioSecondary)) { Text("Course contents") }
            else FocusCourseProgress(state, course, onForest = true)
        }
    }
}

@Composable
fun FocusCourseProgress(state: AppState, course: Course, onForest: Boolean = false) {
    val complete = course.lessons.count { state.isCompleted(it.id) }
    val color = if (onForest) FocusStudioSecondary else MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("$complete of ${course.lessons.size} complete", style = MaterialTheme.typography.bodySmall, color = color)
            Text(if (course.remoteCompletedIds.isEmpty()) "On this device" else "Academy + this device", style = MaterialTheme.typography.bodySmall, color = color)
        }
        LinearProgressIndicator(progress = { if (course.lessons.isEmpty()) 0f else complete.toFloat() / course.lessons.size },
            modifier = Modifier.fillMaxWidth().height(4.dp), color = color,
            trackColor = if (onForest) Color(0xFF234E3A) else MaterialTheme.colorScheme.surfaceContainerHigh)
    }
}
