package com.rachelenglish.companion.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.rachelenglish.companion.ui.theme.AcademyGreen
import com.rachelenglish.companion.ui.theme.AcademyAccent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.ui.components.*
import java.io.File

@Composable
fun LibraryScreen(
    state: AppState,
    collection: String,
    onCourse: (Course) -> Unit,
    onLesson: (Lesson) -> Unit,
    onNavigate: ((String) -> Unit)? = null,
) {
    var query by rememberSaveable(collection, state.library.accountId) { mutableStateOf("") }
    val listState = rememberSaveable(collection, state.library.accountId, saver = LazyListState.Saver) { LazyListState() }
    val dashboard = collection.isBlank() || collection.equals("My Dashboard", true) || collection.equals("dashboard", true)
    val courses = state.library.courses.filter { course ->
        when {
            dashboard -> true
            collection.equals("All Courses", true) -> course.collections.any { it.equals(collection, true) } || state.library.courses.none { c -> c.collections.any { it.equals(collection, true) } }
            else -> course.collections.any { it.equals(collection, true) } || (collection.equals("Essentials", true) && course.title.startsWith("ESSENTIALS", true))
        }
    }
    val current = state.local.lastLessonId?.let(state::lesson)
        ?: state.library.currentLessonId?.let(state::lesson)
        ?: state.library.courses.firstOrNull { it.collections.any { c -> c.equals("Essentials", true) } || it.title.startsWith("ESSENTIALS", true) }?.let { courseCurrentLesson(state, it) }
        ?: courses.firstNotNullOfOrNull { courseCurrentLesson(state, it) }
    val currentCourse = current?.let { state.course(it.courseId) }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = if (dashboard) PaddingValues(bottom = 24.dp) else PaddingValues(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(if (dashboard) 0.dp else 20.dp),
    ) {
        if (!dashboard || current == null) item("heading") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenHeading(if (dashboard) "My Dashboard" else collection)
                if (dashboard) {
                    Text(if (state.library.name.isBlank()) "A little practice, every day." else "Welcome back, ${state.library.name}.", style = MaterialTheme.typography.titleMedium)
                    Text("Listen closely. Say it your way. Pick up where you left off.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else Text("${courses.size} ${if (courses.size == 1) "course" else "courses"} · Find your next lesson", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state.loading) item("loading") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if (state.library.courses.isEmpty()) "Importing your courses…" else "Refreshing your courses…", style = MaterialTheme.typography.bodySmall)
            }
        }
        state.error?.let { error -> item("error") {
            InformationPanel(error)
        } }
        if (dashboard && current != null && currentCourse != null) {
            item("current-course") {
                FocusLessonPanel(state, currentCourse, current, onLesson, onCourse, dashboard = true)
            }
            item("browse") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("Keep exploring")
                    state.library.courses.take(6).forEach { course ->
                        CompactCourseRow(state, course, onCourse)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    if (onNavigate != null) {
                        TextButton(onClick = { onNavigate("All Courses") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("All Courses") }
                        TextButton(onClick = { onNavigate("offline") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Offline courses") }
                    }
                }
            }
            val recent = state.local.recentLessonIds.mapNotNull(state::lesson).filter { it.id != current.id }.take(8)
            if (recent.isNotEmpty()) {
                item("recent-label") { Box(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) { SectionTitle("My Latest Activity") } }
                items(recent, key = { "recent-${it.id}" }) { lesson ->
                    OutlinedCard(onClick = { onLesson(lesson) }, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(lesson.title, style = MaterialTheme.typography.titleSmall)
                            Text(state.course(lesson.courseId)?.title.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${lessonTypeLabel(lesson, state.contents[lesson.id])} · On this device", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        } else if (!dashboard) {
            item("search") {
                StudySearchField(query, { query = it }, "Search courses", "Clear course search")
            }
            val filtered = courses.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
            items(filtered, key = { it.id }) { course -> CourseCard(state, course, onCourse, onLesson) }
            if (filtered.isEmpty() && !state.loading) item("no-results") {
                InformationPanel(if (query.isNotBlank()) "No courses match “$query”. Try another title." else "No courses are currently indexed in $collection.") {
                    if (query.isNotBlank()) TextButton(onClick = { query = "" }) { Text("Clear search") }
                    else if (onNavigate != null) TextButton(onClick = { onNavigate("All Courses") }) { Text("Browse all courses") }
                }
            }
        }
        if (state.library.courses.isEmpty() && !state.loading) item("empty") {
            InformationPanel("Your courses update automatically when you are online. Saved courses remain available offline.")
        }
    }
}

@Composable
private fun CourseCard(
    state: AppState,
    course: Course,
    onCourse: (Course) -> Unit,
    onLesson: (Lesson) -> Unit,
    featuredLesson: Lesson? = null,
) {
    val current = featuredLesson ?: courseCurrentLesson(state, course)
    if (featuredLesson != null) {
        Surface(color = AcademyGreen, contentColor = Color.White, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(featuredLesson.title, style = MaterialTheme.typography.headlineSmall)
                Text(course.title, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFD0E2D7))
                Text(lessonTypeLabel(featuredLesson, state.contents[featuredLesson.id]) + if (isDownloaded(state, featuredLesson.id)) " · Available offline" else "", style = MaterialTheme.typography.labelLarge, color = Color(0xFFD0E2D7))
                Button(onClick = { onLesson(featuredLesson) }, colors = ButtonDefaults.buttonColors(containerColor = AcademyAccent, contentColor = AcademyGreen), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(courseActionLabel(state, course))
                    Spacer(Modifier.width(12.dp))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp))
                }
                TextButton(onClick = { onCourse(course) }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White), modifier = Modifier.fillMaxWidth()) { Text("Course contents") }
            }
        }
        return
    }
    val action = courseActionLabel(state, course)
    val coverModel = remember(course.coverUrl, state.local.assets) {
        state.local.assets.values.firstOrNull { it.url == course.coverUrl }?.path?.let(::File)?.takeIf { it.isFile } ?: course.coverUrl
    }
    var coverFailed by remember(coverModel, state.library.updatedAt) { mutableStateOf(false) }
    OutlinedCard(
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (coverModel != null && !coverFailed) {
                AsyncImage(
                    model = coverModel, contentDescription = "Open ${course.title}", onError = { coverFailed = true },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 190.dp).clickable(enabled = current != null) { current?.let(onLesson) },
                )
            }
            Text(course.title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().clickable(enabled = current != null) { current?.let(onLesson) })
            if (course.description.isNotBlank()) Text(course.description, style = MaterialTheme.typography.bodyMedium)
            CourseProgress(state, course)
            if (state.local.downloads.any { it.courseId == course.id }) {
                Text(courseOfflineSummary(state, course), style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (current != null) {
                    Button(onClick = { onLesson(current) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(action)
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                } else Text("No accessible lessons are currently available.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { onCourse(course) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Course contents") }
            }
        }
    }
}

@Composable
private fun CompactCourseRow(state: AppState, course: Course, onCourse: (Course) -> Unit) {
    val cover = state.local.assets.values.firstOrNull { it.url == course.coverUrl }?.path?.let(::File)?.takeIf { it.isFile } ?: course.coverUrl
    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(role = androidx.compose.ui.semantics.Role.Button) { onCourse(course) }.padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.extraSmall) {
            if (cover != null) AsyncImage(model = cover, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(48.dp, 54.dp))
            else Box(Modifier.size(48.dp, 54.dp), contentAlignment = Alignment.Center) { Text(course.title.take(2), style = MaterialTheme.typography.titleSmall) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(course.title, style = MaterialTheme.typography.titleSmall)
            Text(course.collections.firstOrNull().orEmpty().let { if (it.isBlank()) "${course.lessons.size} lessons" else "$it · ${course.lessons.size} lessons" },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
