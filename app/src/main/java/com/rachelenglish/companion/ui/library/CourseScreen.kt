package com.rachelenglish.companion.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.data.download.DownloadPlanner
import com.rachelenglish.companion.ui.components.*
import com.rachelenglish.companion.ui.theme.CurriculumBackground
import kotlinx.coroutines.launch

@Composable
fun CourseScreen(
    state: AppState,
    course: Course,
    onLesson: (Lesson) -> Unit,
    onExpandedChange: ((Set<Long>) -> Unit)? = null,
) {
    var query by rememberSaveable(course.id) { mutableStateOf("") }
    val current = courseCurrentLesson(state, course)
    var expanded by rememberSaveable(course.id) {
        mutableStateOf(if (course.chapters.isEmpty()) listOf(0L) else (state.local.expandedChapterIds.intersect(course.chapters.map { it.id }.toSet()) + listOfNotNull(current?.chapterId, course.chapters.firstOrNull()?.id)).toList())
    }
    val listState = rememberSaveable(course.id, saver = LazyListState.Saver) { LazyListState() }
    val ordered = course.orderedLessons()
    val chapters = course.chapters.sortedBy { it.position }.ifEmpty { listOf(Chapter(0, "Lessons", 0)) }
    var beforeSearchExpanded by rememberSaveable(course.id) { mutableStateOf(emptyList<Long>()) }
    var beforeSearchIndex by rememberSaveable(course.id) { mutableIntStateOf(0) }
    var beforeSearchOffset by rememberSaveable(course.id) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun updateQuery(value: String) {
        if (query.isBlank() && value.isNotBlank()) {
            beforeSearchExpanded = expanded
            beforeSearchIndex = listState.firstVisibleItemIndex
            beforeSearchOffset = listState.firstVisibleItemScrollOffset
        }
        val clearing = query.isNotBlank() && value.isBlank()
        query = value
        if (value.isNotBlank()) {
            expanded = chapters.filter { chapter -> ordered.any { lesson ->
                (lesson.chapterId == chapter.id || course.chapters.isEmpty()) && lesson.title.contains(value.trim(), true)
            } }.map { it.id }
        } else if (clearing) {
            expanded = beforeSearchExpanded
            scope.launch { listState.scrollToItem(beforeSearchIndex, beforeSearchOffset) }
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("summary") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(course.title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                if (course.description.isNotBlank()) Text(course.description, style = MaterialTheme.typography.bodyMedium)
                CourseProgress(state, course)
                current?.let { lesson ->
                    Button(onClick = { onLesson(lesson) }) { Text(courseActionLabel(state, course)) }
                }
                Text("Study progress is stored on this device. Academy sync unavailable.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item("search") {
            OutlinedTextField(
                value = query, onValueChange = ::updateQuery, singleLine = true,
                label = { Text("Search by lesson title") }, leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = if (query.isNotBlank()) ({ IconButton(onClick = { updateQuery("") }) { Icon(Icons.Outlined.Close, "Clear lesson search") } }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val matching = ordered.filter { query.isBlank() || it.title.contains(query.trim(), true) }
        if (matching.isEmpty()) item("empty") { InformationPanel(if (ordered.isEmpty()) "This course has no indexed lessons yet." else "No lesson titles match “$query”.") }
        chapters.forEach { chapter ->
            val allSectionLessons = ordered.filter { it.chapterId == chapter.id || (course.chapters.isEmpty() && chapter.id == 0L) }
            val lessons = matching.filter { it.chapterId == chapter.id || (course.chapters.isEmpty() && chapter.id == 0L) }
            if (lessons.isNotEmpty()) {
                val isExpanded = chapter.id in expanded
                item("chapter-${chapter.id}") {
                    Surface(color = CurriculumBackground, shape = MaterialTheme.shapes.small) {
                        Column {
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    expanded = if (chapter.id in expanded) expanded - chapter.id else expanded + chapter.id
                                    if (query.isBlank()) onExpandedChange?.invoke(expanded.toSet())
                                }.padding(horizontal = 14.dp, vertical = 12.dp).semantics { contentDescription = "${chapter.title}, ${if (isExpanded) "expanded" else "collapsed"}" },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(chapter.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Text("${allSectionLessons.count { state.isCompleted(it.id) }} / ${allSectionLessons.size}", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.width(8.dp))
                                Icon(if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                            }
                        }
                    }
                }
                if (isExpanded) items(lessons, key = { "lesson-${it.id}" }) { lesson ->
                    LessonRow(state, lesson, selected = current?.id == lesson.id, onClick = { onLesson(lesson) })
                }
            }
        }
    }
}

@Composable
fun LessonRow(state: AppState, lesson: Lesson, selected: Boolean = false, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Icon(
                if (state.isCompleted(lesson.id)) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = if (state.isCompleted(lesson.id)) "Study completed" else "Not completed",
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(lesson.title, style = MaterialTheme.typography.titleSmall)
                val duration = if (lesson.durationSeconds > 0) " · ${(lesson.durationSeconds + 59) / 60} min" else ""
                Text(lessonTypeLabel(lesson, state.contents[lesson.id]) + duration, style = MaterialTheme.typography.bodySmall)
                when {
                    !lesson.accessible -> Text("Access unavailable. Open the lesson for details.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    isDownloaded(state, lesson.id) -> Text("Available offline", style = MaterialTheme.typography.bodySmall)
                    lesson.type == LessonType.EXTERNAL || state.contents[lesson.id]?.let { DownloadPlanner.requiresInternet(lesson, it) } == true -> Text("Internet required", style = MaterialTheme.typography.bodySmall)
                    else -> Text("Not fully saved offline", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
