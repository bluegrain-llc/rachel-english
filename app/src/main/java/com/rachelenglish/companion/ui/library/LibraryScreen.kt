package com.rachelenglish.companion.ui.library

import androidx.compose.foundation.clickable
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
    onRefresh: () -> Unit,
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
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item("heading") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (dashboard) "My Dashboard" else collection, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                if (dashboard) {
                    Text(if (state.library.name.isBlank()) "Welcome to Rachel's English Academy" else "Welcome, ${state.library.name}", style = MaterialTheme.typography.titleMedium)
                    Text("Start with Essentials. Use the Play it, Say it method. Keep practising.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (state.loading) item("loading") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if (state.library.courses.isEmpty()) "Importing your courses…" else "Refreshing your courses…", style = MaterialTheme.typography.bodySmall)
            }
        }
        state.error?.let { error -> item("error") {
            InformationPanel(error) { TextButton(onClick = onRefresh, enabled = !state.loading) { Text("Retry") } }
        } }
        if (dashboard && current != null && currentCourse != null) {
            item("current-label") { SectionTitle("My Current Lesson") }
            item("current-course") {
                CourseCard(state, currentCourse, onCourse, onLesson, featuredLesson = current)
            }
            val recent = state.local.recentLessonIds.mapNotNull(state::lesson).filter { it.id != current.id }.take(8)
            if (recent.isNotEmpty()) {
                item("recent-label") { SectionTitle("My Latest Activity") }
                items(recent, key = { "recent-${it.id}" }) { lesson ->
                    OutlinedCard(onClick = { onLesson(lesson) }, colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(state.course(lesson.courseId)?.title.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(lesson.title, style = MaterialTheme.typography.titleSmall)
                            Text("${lessonTypeLabel(lesson, state.contents[lesson.id])} · On this device", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        } else if (!dashboard) {
            item("search") {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Search courses") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, contentDescription = "Clear course search") } }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val filtered = courses.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
            items(filtered, key = { it.id }) { course -> CourseCard(state, course, onCourse, onLesson) }
            if (filtered.isEmpty() && !state.loading) item("no-results") {
                InformationPanel(if (query.isNotBlank()) "No courses match “$query”. Try another title." else "No courses are currently indexed in $collection.")
            }
        }
        if (state.library.courses.isEmpty() && !state.loading) item("empty") {
            InformationPanel("Your course library has not loaded yet. Connect to the internet and refresh to import the courses available to your account.") {
                Button(onClick = onRefresh) { Text("Refresh library") }
            }
        }
        item("refresh") {
            TextButton(onClick = onRefresh, enabled = !state.loading, modifier = Modifier.heightIn(min = 48.dp)) { Text("Refresh library") }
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
    val action = courseActionLabel(state, course)
    val coverModel = remember(course.coverUrl, state.local.assets) {
        state.local.assets.values.firstOrNull { it.url == course.coverUrl }?.path?.let(::File)?.takeIf { it.isFile } ?: course.coverUrl
    }
    var coverFailed by remember(coverModel, state.library.updatedAt) { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (coverModel != null && !coverFailed) {
                AsyncImage(
                    model = coverModel, contentDescription = null, onError = { coverFailed = true },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 190.dp).clickable(enabled = current != null) { current?.let(onLesson) },
                )
            }
            Text(course.title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().clickable(enabled = current != null) { current?.let(onLesson) })
            if (course.description.isNotBlank()) Text(course.description, style = MaterialTheme.typography.bodyMedium)
            featuredLesson?.let { Text(it.title, style = MaterialTheme.typography.bodyLarge) }
            CourseProgress(state, course)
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
