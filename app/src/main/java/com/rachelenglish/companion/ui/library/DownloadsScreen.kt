package com.rachelenglish.companion.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.data.download.DownloadPlanner
import com.rachelenglish.companion.ui.components.*
import org.jsoup.Jsoup
import java.io.File

@Composable
fun DownloadsScreen(
    state: AppState,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    onRemove: (String) -> Unit,
    onOpenCourse: (Long) -> Unit,
    onBrowse: () -> Unit,
    onUseMobileData: ((String) -> Unit)? = null,
    onSignIn: (() -> Unit)? = null,
    onStorageSettings: (() -> Unit)? = null,
    onRedownloadAsset: ((String) -> Unit)? = null,
    courseId: Long? = null,
) {
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    val tasks = state.local.downloads.filter { courseId == null || it.courseId == courseId }.sortedBy { if (it.status in listOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.WAITING_FOR_WIFI)) 0 else 1 }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item("heading") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScreenHeading("Offline details", courseId?.let { state.course(it)?.title } ?: "Transfers and saved materials")
                Text("Pause, resume, or repair your saved materials here.", style = MaterialTheme.typography.bodyMedium)
                Text("${formatBytes(state.local.assets.values.sumOf { it.bytes })} stored · ${formatBytes(state.local.storageLimitBytes)} limit", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (tasks.isEmpty()) item("empty") {
            InformationPanel("No saved materials yet. Open a course to prepare it automatically, or save it from Settings.") {
                Button(onClick = onBrowse) { Text("Browse courses") }
            }
        }
        items(tasks, key = { it.id }) { task ->
            var expanded by rememberSaveable(task.id) { mutableStateOf(false) }
            var showAllMaterials by rememberSaveable(task.id) { mutableStateOf(false) }
            val course = state.course(task.courseId)
            val title = course?.title ?: "Course materials"
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(1.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            Text("${task.lessonIds.size} selected ${if (task.lessonIds.size == 1) "lesson" else "lessons"} · ${downloadStateLabel(task.status)}", style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = if (expanded) "Hide download details" else "Show download details")
                    }
                    when {
                        task.status == DownloadStatus.READY -> {
                            val hasOnlineContent = task.lessonIds.any { id ->
                                val lesson = state.lesson(id)
                                val content = state.contents[id]
                                lesson != null && content != null &&
                                    (DownloadPlanner.requiresInternet(lesson, content) || lesson.type == LessonType.VIDEO && !task.includeVideo)
                            }
                            Text(if (hasOnlineContent) "Available materials saved; some lesson content requires internet." else task.currentLabel.ifBlank { "Selected materials downloaded." }, style = MaterialTheme.typography.bodyMedium)
                        }
                        task.status == DownloadStatus.DOWNLOADING -> {
                            val total = task.totalBytes
                            if (total != null && total > 0) LinearProgressIndicator(progress = { (task.bytes.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        task.status == DownloadStatus.WAITING_FOR_WIFI -> Text("Wi-Fi only is enabled. This download will continue on an unmetered connection.", style = MaterialTheme.typography.bodyMedium)
                        task.status == DownloadStatus.NEEDS_SIGN_IN -> Text("Sign in again to continue. Existing downloaded materials are kept.", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (task.currentLabel.isNotBlank() && task.status != DownloadStatus.READY) Text(task.currentLabel, style = MaterialTheme.typography.bodySmall)
                    Text(if (task.totalBytes != null) "${formatBytes(task.bytes)} / ${formatBytes(task.totalBytes)}" else "${formatBytes(task.bytes)} transferred · total size not yet known", style = MaterialTheme.typography.bodySmall)
                    task.error?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    if (expanded) {
                        HorizontalDivider()
                        val details = downloadMaterialDetails(state, task)
                        val visibleDetails = if (showAllMaterials) details else details.take(8)
                        Text("Materials in this selection", style = MaterialTheme.typography.titleSmall)
                        if (details.isEmpty()) Text(if (task.lessonIds.any { it !in state.contents }) "Material details will appear after the lesson sources are checked." else "This selection has no separate media files.", style = MaterialTheme.typography.bodySmall)
                        visibleDetails.forEach { material ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(material.label, style = MaterialTheme.typography.bodySmall)
                                val local = state.local.assets[material.id] ?: state.local.assets.values.firstOrNull { it.url == material.url }
                                Text(if (local != null && File(local.path).isFile) "Saved file · ${formatBytes(local.bytes)}" else "Not downloaded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (onRedownloadAsset != null && task.status !in listOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.WAITING_FOR_WIFI)) {
                                    TextButton(onClick = { onRedownloadAsset(material.id) }, modifier = Modifier.semantics { contentDescription = "Redownload ${material.label}" }) { Text("Redownload") }
                                }
                            }
                        }
                        if (details.size > 8) TextButton(onClick = { showAllMaterials = !showAllMaterials }) { Text(if (showAllMaterials) "Show fewer materials" else "Show all ${details.size} materials") }
                        task.lessonIds.forEach { id ->
                            val content = state.contents[id]
                            if (content != null && (content.html.isNotBlank() || content.quiz != null)) {
                                Text("${state.lesson(id)?.title ?: "Selected lesson"} · ${if (content.quiz != null) "Practice questions saved on this device" else "Lesson text saved on this device"}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (content == null || state.lesson(id)?.type == LessonType.VIDEO && (!task.includeVideo || !content.downloadableVideo)) {
                                Text("${state.lesson(id)?.title ?: "Selected lesson"} · ${if (content == null) "Source details not checked" else if (!task.includeVideo) "Video not selected" else "Video is not available for offline playback"}", style = MaterialTheme.typography.bodySmall)
                            }
                            val lesson = state.lesson(id)
                            if (lesson != null && content != null && DownloadPlanner.requiresInternet(lesson, content) && lesson.type != LessonType.VIDEO) {
                                Text("${lesson.title} · Internet required", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        when (task.status) {
                            DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.WAITING_FOR_WIFI -> {
                                OutlinedButton(onClick = { onPause(task.id) }) { Text("Pause") }
                                TextButton(onClick = { onCancel(task.id) }) { Text("Cancel download") }
                            }
                            DownloadStatus.PAUSED -> OutlinedButton(onClick = { onResume(task.id) }) { Text("Resume") }
                            DownloadStatus.FAILED -> OutlinedButton(onClick = { onResume(task.id) }) { Text("Retry") }
                            DownloadStatus.NEEDS_SIGN_IN -> if (onSignIn != null) OutlinedButton(onClick = onSignIn) { Text("Sign in again") }
                            DownloadStatus.READY -> Unit
                        }
                        if (task.status == DownloadStatus.WAITING_FOR_WIFI && onUseMobileData != null) {
                            TextButton(onClick = { onUseMobileData(task.id) }) { Text("Use mobile data for this download") }
                        }
                        if (task.status in listOf(DownloadStatus.PAUSED, DownloadStatus.FAILED) && isStorageFailure(task.error) && onStorageSettings != null) {
                            TextButton(onClick = onStorageSettings) { Text("Open Android storage settings") }
                        }
                        if (course != null) TextButton(onClick = { onOpenCourse(task.courseId) }) { Text("Open course") }
                        if (task.status !in listOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.WAITING_FOR_WIFI)) {
                            TextButton(onClick = { removeId = task.id }) { Text("Remove downloaded materials") }
                        }
                    }
                }
            }
        }
    }
    removeId?.let { id ->
        val task = state.local.downloads.find { it.id == id }
        if (task != null) {
            val retained = DownloadPlanner.retainedAssets(state, state.local.downloads.filter { it.id != id })
            val reclaimable = state.local.assets.filterKeys { it !in retained }.values.sumOf { it.bytes }
            AlertDialog(
                onDismissRequest = { removeId = null },
                title = { Text("Remove downloaded materials?") },
                text = { Text("This can free ${formatBytes(reclaimable)}. Shared materials used by other downloads are kept. Your recordings, practice results, and study progress will remain.") },
                confirmButton = { TextButton(onClick = { removeId = null; onRemove(id) }) { Text("Remove materials") } },
                dismissButton = { TextButton(onClick = { removeId = null }) { Text("Keep materials") } },
            )
        }
    }
}

private fun isStorageFailure(error: String?): Boolean = error?.let {
    Regex("storage|quota|disk|no space|not enough space|ENOSPC", RegexOption.IGNORE_CASE).containsMatchIn(it)
} == true

private data class DownloadMaterialDetail(val id: String, val url: String, val label: String)

/** Use the same dependency graph as transfer planning, including assets whose local file is missing. */
private fun downloadMaterialDetails(state: AppState, task: DownloadTask): List<DownloadMaterialDetail> {
    val details = linkedMapOf<String, DownloadMaterialDetail>()
    task.lessonIds.forEach { id ->
        val content = state.contents[id] ?: return@forEach
        val lessonTitle = state.lesson(id)?.title ?: "Selected lesson"
        val quizContexts = quizMaterialContexts(content.quiz)
        DownloadPlanner.assets(content, task.includeVideo).forEach { spec ->
            val phrase = content.soundboard.firstOrNull { it.normalUrl == spec.url || it.slowUrl == spec.url }
            val type = if (phrase != null) "${phrase.label} · ${if (phrase.slowUrl == spec.url) "Slow audio" else "Normal audio"}" else when (spec.kind) {
                AssetKind.AUDIO -> "Audio"
                AssetKind.VIDEO -> "Video"
                AssetKind.IMAGE -> "Teaching image"
                AssetKind.CAPTION -> "Timed captions"
            }
            val assetId = spec.id
            val context = quizContexts[spec.url]?.let { "$it · " }.orEmpty()
            details.putIfAbsent(spec.url, DownloadMaterialDetail(assetId, spec.url, "$lessonTitle · $context$type"))
        }
    }
    state.course(task.courseId)?.let { course ->
        DownloadPlanner.coverAsset(course.id, course.coverUrl)?.let { cover ->
            val assetId = cover.id
            details.putIfAbsent(cover.url, DownloadMaterialDetail(assetId, cover.url, "${course.title} · Course cover"))
        }
    }
    val labelCounts = details.values.groupingBy { it.label }.eachCount()
    val occurrences = mutableMapOf<String, Int>()
    return details.values.map { detail ->
        if (labelCounts.getValue(detail.label) == 1) detail else {
            val number = (occurrences[detail.label] ?: 0) + 1
            occurrences[detail.label] = number
            detail.copy(label = "${detail.label} $number")
        }
    }
}

/** Match actual source attributes, including HTML-decoded query parameters. */
private fun quizMaterialContexts(quiz: Quiz?): Map<String, String> = buildMap {
    fun add(html: String, context: String) {
        Jsoup.parseBodyFragment(html).select("img[src], audio[src], audio source[src]").forEach { element ->
            putIfAbsent(element.attr("src"), context)
        }
    }
    quiz?.questions?.forEachIndexed { questionIndex, question ->
        val title = "Question ${questionIndex + 1}"
        add(question.promptHtml, "$title · Prompt")
        question.choices.forEachIndexed { choiceIndex, choice -> add(choice.textHtml, "$title · Answer ${choiceIndex + 1}") }
        add(question.explanationHtml, "$title · Explanation")
    }
}

private fun downloadStateLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> "Queued"
    DownloadStatus.DOWNLOADING -> "Downloading"
    DownloadStatus.PAUSED -> "Paused"
    DownloadStatus.READY -> "Ready"
    DownloadStatus.FAILED -> "Needs attention"
    DownloadStatus.NEEDS_SIGN_IN -> "Needs sign-in"
    DownloadStatus.WAITING_FOR_WIFI -> "Waiting for Wi-Fi"
}

@Composable
fun DownloadSelectionDialog(
    state: AppState,
    course: Course,
    initialLessonIds: List<Long>,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>, Boolean, Boolean) -> Unit,
) {
    val lessons = course.orderedLessons()
    val eligible = lessons.filter { it.accessible && it.type != LessonType.EXTERNAL }
    var selected by rememberSaveable(course.id, initialLessonIds) { mutableStateOf(initialLessonIds.filter { id -> eligible.any { it.id == id } }) }
    var includeVideo by rememberSaveable(course.id) { mutableStateOf(false) }
    var allowMetered by rememberSaveable(course.id) { mutableStateOf(false) }
    var expanded by rememberSaveable(course.id) { mutableStateOf(listOfNotNull(eligible.firstOrNull { it.id in selected }?.chapterId)) }
    val selectedVideoIds = lessons.filter { it.id in selected && it.type == LessonType.VIDEO }.map { it.id }
    val hasSelectedVideo = selectedVideoIds.isNotEmpty()
    val chosenAssets = selected.flatMap { id ->
        state.contents[id]?.let { content -> content.assets.filter { it.kind != AssetKind.VIDEO || includeVideo && content.downloadableVideo } }.orEmpty()
    }.distinctBy { it.id }
    val allDetailsKnown = selected.isNotEmpty() && selected.all { it in state.contents }
    val videoDetailsKnown = !includeVideo || selectedVideoIds.all { id -> state.contents[id]?.let { it.downloadableVideo && it.assets.any { asset -> asset.kind == AssetKind.VIDEO } } == true }
    val sizeKnown = allDetailsKnown && videoDetailsKnown && chosenAssets.all { it.sizeBytes != null }
    val knownBytes = chosenAssets.sumOf { it.sizeBytes ?: 0L }
    val chapters = course.chapters.sortedBy { it.position }.ifEmpty { listOf(Chapter(0, "Lessons", 0)) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.large, tonalElevation = 4.dp, modifier = Modifier.padding(16.dp).widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(0.92f)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Download materials", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item("selection-summary") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(course.title, style = MaterialTheme.typography.bodyMedium)
                            Text("${selected.size} selected lessons · Audio and practice materials${if (includeVideo && hasSelectedVideo) " + available videos" else ""}", style = MaterialTheme.typography.labelLarge)
                            Text(if (sizeKnown) "Estimated assets: ${formatBytes(knownBytes)}, plus lesson text" else "Size not yet known. Materials are checked when the download starts.", style = MaterialTheme.typography.bodySmall)
                            if (hasSelectedVideo) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = includeVideo, onCheckedChange = { includeVideo = it }, modifier = Modifier.semantics { contentDescription = "Include videos where offline playback is available" })
                                    Text("Include videos where offline playback is available", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                }
                                Text("The app checks each video's playback source before saving it. Any video that cannot be saved is listed in download details.", style = MaterialTheme.typography.bodySmall)
                            }
                            if (lessons.any { it.type == LessonType.EXTERNAL }) Text("External forms and community activities require internet and are not included.", style = MaterialTheme.typography.bodySmall)
                            HorizontalDivider()
                        }
                    }
                    chapters.forEach { chapter ->
                        val chapterLessons = lessons.filter { it.chapterId == chapter.id || (course.chapters.isEmpty() && chapter.id == 0L) }
                        val ids = chapterLessons.filter { it.accessible && it.type != LessonType.EXTERNAL }.map { it.id }
                        if (chapterLessons.isNotEmpty()) {
                            item("chapter-${chapter.id}") {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    val checked = when {
                                        ids.isEmpty() || ids.none { it in selected } -> ToggleableState.Off
                                        ids.all { it in selected } -> ToggleableState.On
                                        else -> ToggleableState.Indeterminate
                                    }
                                    TriStateCheckbox(state = checked, enabled = ids.isNotEmpty(), modifier = Modifier.semantics { contentDescription = "Select materials in ${chapter.title}" }, onClick = {
                                        selected = if (ids.all { it in selected }) selected - ids.toSet() else (selected + ids).distinct()
                                    })
                                    Row(Modifier.weight(1f).clickable { expanded = if (chapter.id in expanded) expanded - chapter.id else expanded + chapter.id }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(chapter.title, style = MaterialTheme.typography.titleSmall)
                                            if (ids.isEmpty()) Text("No available offline materials", style = MaterialTheme.typography.labelSmall)
                                        }
                                        Icon(if (chapter.id in expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = if (chapter.id in expanded) "Collapse ${chapter.title}" else "Expand ${chapter.title}")
                                    }
                                }
                            }
                            if (chapter.id in expanded) items(chapterLessons, key = { "lesson-${it.id}" }) { lesson ->
                                val canSelect = lesson.accessible && lesson.type != LessonType.EXTERNAL
                                Row(
                                    Modifier.fillMaxWidth().clickable(enabled = canSelect) { selected = if (lesson.id in selected) selected - lesson.id else selected + lesson.id }.padding(start = 16.dp).heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (canSelect) Checkbox(checked = lesson.id in selected, onCheckedChange = { checked -> selected = if (checked) (selected + lesson.id).distinct() else selected - lesson.id }, modifier = Modifier.semantics { contentDescription = "Select ${lesson.title}" })
                                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                        Text(lesson.title, style = MaterialTheme.typography.bodySmall)
                                        if (!canSelect) Text(if (!lesson.accessible) "Access unavailable" else "Online activity", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                if (state.local.wifiOnly) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Use mobile data for this download", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = allowMetered, onCheckedChange = { allowMetered = it }, modifier = Modifier.semantics { contentDescription = "Use mobile data for this download" })
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onConfirm(lessons.filter { it.id in selected }.map { it.id }, includeVideo && hasSelectedVideo, allowMetered) }, enabled = selected.isNotEmpty()) { Text("Download selected") }
                }
            }
        }
    }
}
