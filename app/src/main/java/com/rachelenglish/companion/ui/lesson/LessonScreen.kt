package com.rachelenglish.companion.ui.lesson

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.ui.PlayerView
import androidx.media3.common.C
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.media.PlaybackController
import com.rachelenglish.companion.media.PlaybackState
import com.rachelenglish.companion.media.formatMediaTime
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun LessonScreen(
    state: AppState,
    lesson: Lesson,
    content: LessonContent?,
    repository: AcademyRepository,
    playback: PlaybackController,
    onOpenUrl: (String) -> Unit,
    onComplete: () -> Unit,
    onContentLink: (String) -> Unit = onOpenUrl,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val online = rememberInternet()
    var error by remember(lesson.id) { mutableStateOf<String?>(null) }
    var loading by remember(lesson.id) { mutableStateOf(content == null) }
    var recordingTarget by remember(lesson.id) { mutableStateOf<RecordingTarget?>(null) }
    val body = content ?: state.contents[lesson.id]
    val scroll = rememberScrollState(state.local.lessonScroll[lesson.id] ?: 0)
    val savedScroll = remember(lesson.id) { scroll.value }
    var scrollRestored by remember(lesson.id) { mutableStateOf(false) }
    var htmlReady by remember(lesson.id, body?.html) { mutableStateOf(body?.html?.isBlank() == true) }
    fun load() {
        scope.launch {
            loading = true; error = null
            runCatching { repository.contentFor(lesson.id) }.onFailure { error = it.message ?: "Could not load this lesson." }
            loading = false
        }
    }
    LaunchedEffect(lesson.id) { if (body == null) load() else loading = false }
    LaunchedEffect(body) { if (body != null) loading = false }
    DisposableEffect(lesson.id) {
        onDispose {
            if (playback.state.value.video && playback.state.value.lessonId == lesson.id) playback.pause()
        }
    }
    LaunchedEffect(lesson.id, body != null, htmlReady) {
        if (body != null && htmlReady && !scrollRestored) {
            // Let the expanded WebView participate in layout before restoring the outer scroll.
            withFrameNanos { }
            withFrameNanos { }
            scroll.scrollTo(savedScroll)
            scrollRestored = true
        }
    }
    LaunchedEffect(scrollRestored, scroll.value) {
        if (!scrollRestored) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        runCatching { repository.updateLocal { it.copy(lessonScroll = it.lessonScroll + (lesson.id to scroll.value)) } }
    }

    Column(modifier.widthIn(max = 760.dp).fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Surface(tonalElevation = 1.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                onBack?.let { back -> TextButton(onClick = back, contentPadding = PaddingValues(horizontal = 0.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Course contents")
                } }
                Text(lesson.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!online) Text("Offline · downloaded materials remain available", style = MaterialTheme.typography.labelMedium)
            if (!lesson.accessible) {
                Text("This lesson is not currently available in your Academy account.")
                OutlinedButton(onClick = { onOpenUrl(lesson.sourceUrl) }, enabled = online) { Text("Open original lesson") }
            } else if (body == null) {
                if (loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Loading lesson…") }
                else {
                    Text(error ?: "This lesson has not been saved on this device.")
                    if (online) Button(onClick = ::load) { Text("Retry") }
                    else Text("Connect to the internet to load this lesson. Offline saving can be managed in Settings.")
                }
                onBack?.let { back -> OutlinedButton(onClick = back) { Text("Back") } }
            } else {
                if (lesson.type == LessonType.VIDEO) {
                    if (body.downloadableVideo && !body.videoUrl.isNullOrBlank()) {
                        NativeVideo(body.videoUrl, lesson, repository, playback, online)
                    } else {
                        Text("This video's source is available through the Academy website. A native download source is not available for this lesson.")
                        Button(onClick = { onOpenUrl(lesson.sourceUrl) }, enabled = online) { Text("Watch video online") }
                        if (!online) Text("Video requires internet. Downloaded lesson text remains available below.")
                    }
                }
                body.audioUrl?.let { url ->
                    AudioControls(url, lesson.title, lesson.id, repository, playback, online)
                }
                if (body.html.isNotBlank()) LessonHtml(body.html, repository, onContentLink, onContentReady = { htmlReady = true })
                if (body.soundboard.isNotEmpty()) {
                    Soundboard(body.soundboard, lesson, repository, playback, online) { recordingTarget = it }
                }
                body.quiz?.let { quiz ->
                    QuizPractice(state, lesson, body, quiz, repository, playback, online, onContentLink, onComplete)
                }
                if (lesson.type == LessonType.QUIZ && body.quiz == null) {
                    Text("This quiz format requires the Academy website.")
                    Button(onClick = { onOpenUrl(lesson.sourceUrl) }, enabled = online) { Text("Open quiz online") }
                }
                body.externalUrl?.let { url ->
                    Text("This activity opens on its original website and needs internet.")
                    Button(onClick = { onOpenUrl(url) }, enabled = online) { Text("Open activity online") }
                }
                if (body.soundboard.isEmpty() && (body.audioUrl != null || lesson.title.contains("record", true))) {
                    OutlinedButton(onClick = { recordingTarget = RecordingTarget(null, lesson.title, body.audioUrl) }) { Text("Record yourself") }
                }
                if (lesson.type != LessonType.VIDEO && lesson.type != LessonType.QUIZ && body.externalUrl == null) {
                    TextButton(onClick = { onOpenUrl(lesson.sourceUrl) }, enabled = online) { Text("Open original lesson") }
                }
            }
        }
        if (lesson.type != LessonType.QUIZ) {
            Surface(shadowElevation = 4.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("On this device · Academy sync unavailable", style = MaterialTheme.typography.labelSmall)
                    Button(onClick = onComplete, enabled = body != null && lesson.accessible, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Complete & Continue")
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp))
                    }
                }
            }
        }
    }
    recordingTarget?.let { target ->
        RecordingSheet(state, lesson, target, repository, playback) { recordingTarget = null }
    }
}

@Composable
fun AudioControls(
    url: String,
    title: String,
    lessonId: Long,
    repository: AcademyRepository,
    playback: PlaybackController,
    online: Boolean,
    modifier: Modifier = Modifier,
    showRepeat: Boolean = true,
) {
    val player by playback.state.collectAsState()
    val active = player.url == url
    val available = online || repository.localFile(url) != null || java.io.File(url).isFile
    var repeat by remember(url) { mutableStateOf(false) }
    var speedMenu by remember { mutableStateOf(false) }
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (active) playback.toggle() else playback.play(url, title, lessonId, repeat)
                }, enabled = available) { Text(if (active && (player.playing || player.buffering)) "Pause" else "Play") }
                if (active && player.buffering) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(if (active) "${formatMediaTime(player.positionMillis)} / ${formatMediaTime(player.durationMillis)}" else if (available) "Ready to play" else "Not downloaded", style = MaterialTheme.typography.labelMedium)
            }
            if (active) AudioSeekControl(player, title, playback::seekTo)
            FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    TextButton(onClick = { speedMenu = true }, enabled = active) { Text("Speed ${if (active) player.speed else 1f}×") }
                    DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                        listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                            DropdownMenuItem(text = { Text("${speed}×") }, onClick = { playback.setSpeed(speed); speedMenu = false })
                        }
                    }
                }
                if (showRepeat) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Repeat")
                    Switch(checked = if (active) player.repeat else repeat, onCheckedChange = { repeat = it; if (active) playback.setRepeat(it) }, modifier = Modifier.semantics { contentDescription = "Repeat $title" })
                }
            }
            if (!available) Text("Download required for offline playback.", style = MaterialTheme.typography.bodySmall)
            if (active && player.error != null) {
                Text(player.error!!, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { playback.stop(); playback.play(url, title, lessonId, repeat) }) { Text("Retry playback") }
            }
        }
    }
}

@Composable
internal fun AudioSeekControl(player: PlaybackState, title: String, onSeek: (Long) -> Unit) {
    if (player.durationMillis > 0) Slider(
        value = player.positionMillis.toFloat().coerceIn(0f, player.durationMillis.toFloat()),
        onValueChange = { if (player.seekable) onSeek(it.toLong()) },
        valueRange = 0f..player.durationMillis.toFloat(),
        enabled = player.seekable,
        modifier = Modifier.semantics { contentDescription = "Seek $title" },
    )
    if (!player.seekable && !player.buffering) Text("Seeking is unavailable for this recording.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Soundboard(
    phrases: List<PhraseClip>, lesson: Lesson, repository: AcademyRepository,
    playback: PlaybackController, online: Boolean, onRecord: (RecordingTarget) -> Unit,
) {
    val player by playback.state.collectAsState()
    var selected by remember(lesson.id) { mutableStateOf<PhraseClip?>(null) }
    var repeat by remember(lesson.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Soundboard", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(selected?.label ?: "Select a phrase to practise.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Repeat clip", modifier = Modifier.weight(1f))
            Switch(checked = repeat, enabled = selected != null, onCheckedChange = { repeat = it; if (player.lessonId == lesson.id) playback.setRepeat(it) }, modifier = Modifier.semantics { contentDescription = "Repeat selected clip" })
        }
        if (selected == null) Text("Select a phrase first", style = MaterialTheme.typography.labelSmall)
        OutlinedButton(onClick = {
            onRecord(RecordingTarget(selected?.id, selected?.label ?: lesson.title, selected?.normalUrl))
        }) { Text("Record yourself") }
        phrases.forEach { phrase ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(phrase.label, style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("normal" to phrase.normalUrl, "slow" to phrase.slowUrl).forEach { (variant, url) ->
                            if (url != null) {
                                val playing = player.url == url && (player.playing || player.buffering)
                                val available = online || repository.localFile(url) != null
                                OutlinedButton(onClick = {
                                    selected = phrase
                                    if (playing) playback.stop() else playback.play(url, "${phrase.label} · $variant", lesson.id, repeat)
                                }, enabled = available, modifier = Modifier.semantics { contentDescription = "${phrase.label}: ${if (playing) "Stop" else "Play"} $variant recording" }) { Text(if (playing) "Stop $variant" else "Play $variant", modifier = Modifier.clearAndSetSemantics {}) }
                                if (!available) Text("$variant: download required", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        if (player.lessonId == lesson.id && player.error != null) Text(player.error!!, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
private fun NativeVideo(url: String, lesson: Lesson, repository: AcademyRepository, playback: PlaybackController, online: Boolean) {
    val player by playback.state.collectAsState()
    var fullscreen by rememberSaveable(lesson.id) { mutableStateOf(false) }
    val active = player.url == url && player.video
    val available = online || repository.localFile(url) != null || java.io.File(url).isFile
    if (!fullscreen) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(androidx.compose.ui.graphics.Color.Black)) {
            AndroidView(
                modifier = Modifier.matchParentSize(),
                factory = { PlayerView(it).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                } },
                update = { view ->
                    view.useController = active
                    view.player = if (active) playback.player() else null
                    view.setShowSubtitleButton(active && player.hasCaptions)
                },
                onRelease = { it.player = null },
            )
            if (!active) {
                FilledIconButton(
                    onClick = { playback.play(url, lesson.title, lesson.id, video = true) },
                    enabled = available,
                    modifier = Modifier.align(Alignment.Center).size(72.dp),
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = "Play video", modifier = Modifier.size(40.dp))
                }
            }
        }
    }
    if (!available) Text("Video requires a download before offline playback.")
    if (active) {
        TextButton(onClick = { fullscreen = true }) { Text("Fullscreen") }
        player.error?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { playback.stop(); playback.play(url, lesson.title, lesson.id, video = true) }) { Text("Retry video") }
        }
    }
    if (fullscreen) Dialog(onDismissRequest = { fullscreen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column {
                TextButton(onClick = { fullscreen = false }) { Text("Close fullscreen") }
                AndroidView(modifier = Modifier.fillMaxWidth().weight(1f), factory = { PlayerView(it).apply { useController = true; setBackgroundColor(android.graphics.Color.BLACK); setShutterBackgroundColor(android.graphics.Color.BLACK) } }, update = { view ->
                    view.player = playback.player()
                    view.setShowSubtitleButton(player.hasCaptions)
                }, onRelease = { it.player = null })
            }
        }
    }
}

@Composable
fun PlaybackMiniPlayer(playback: PlaybackController, onOpenLesson: (Long) -> Unit, modifier: Modifier = Modifier) {
    val player by playback.state.collectAsState()
    if (player.url == null || player.video) return
    Surface(modifier.fillMaxWidth(), tonalElevation = 3.dp) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { player.lessonId?.let(onOpenLesson) }, modifier = Modifier.weight(1f)) { Text(player.title, maxLines = 2) }
            TextButton(onClick = playback::toggle) { Text(if (player.playing) "Pause" else "Play") }
            TextButton(onClick = playback::stop) { Text("Close") }
        }
    }
}

@Composable
private fun QuizPractice(
    state: AppState, lesson: Lesson, content: LessonContent, quiz: Quiz,
    repository: AcademyRepository, playback: PlaybackController, online: Boolean,
    onContentLink: (String) -> Unit, onComplete: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var error by remember(lesson.id) { mutableStateOf<String?>(null) }
    val attempt = state.local.quizAttempts.lastOrNull { it.lessonId == lesson.id }
    fun save(transform: (QuizAttempt?) -> QuizAttempt) {
        scope.launch {
            runCatching { repository.updateLocal { local ->
                val updated = transform(local.quizAttempts.lastOrNull { it.lessonId == lesson.id })
                local.copy(quizAttempts = local.quizAttempts.filterNot { it.id == updated.id } + updated)
            } }
                .onFailure { error = it.message ?: "Could not save your answer." }
        }
    }
    fun updateAttempt(transform: (QuizAttempt) -> QuizAttempt) = save { latest ->
        check(latest != null && latest.id == attempt?.id) { "This practice attempt changed. Please try again." }
        transform(latest)
    }
    fun newAttempt() { error = null; save { QuizAttempt(UUID.randomUUID().toString(), lesson.id) } }
    LaunchedEffect(lesson.id, quiz.questions.size) { if (attempt == null && quiz.questions.isNotEmpty()) newAttempt() }
    if (quiz.questions.isEmpty()) { Text("This quiz has no available questions."); return }
    val missing = content.assets.count { it.required && repository.localFile(it.url) == null }
    if (!online && missing > 0) {
        Text("Download the complete quiz before practising offline. $missing required media files are missing.")
        return
    }
    if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
    if (attempt == null) {
        if (error == null) Text("Preparing your practice attempt…")
        else Button(onClick = ::newAttempt) { Text("Retry practice") }
        return
    }
    if (attempt.finishedAt > 0) {
        Text("Practice result on this device", style = MaterialTheme.typography.titleLarge)
        Text(attempt.scorePercent?.let { "Your practice score: $it%" } ?: "Your practice answers have been saved.")
        Text("This does not submit an official Academy quiz or grade.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = ::newAttempt) { Text("Retry practice") }
        Button(onClick = onComplete) { Text("Continue"); Spacer(Modifier.width(8.dp)); Icon(Icons.AutoMirrored.Outlined.ArrowForward, null) }
        return
    }
    val index = attempt.questionIndex.coerceIn(0, quiz.questions.lastIndex)
    val question = quiz.questions[index]
    val confirmed = question.id in attempt.confirmed
    val selected = attempt.answers[question.id].orEmpty()
    Text("Question ${index + 1} of ${quiz.questions.size}", style = MaterialTheme.typography.titleLarge)
    LessonHtml(question.promptHtml, repository, onContentLink)
    embeddedAudio(question.promptHtml).forEachIndexed { n, url -> AudioControls(url, "Question audio ${n + 1}", lesson.id, repository, playback, online, showRepeat = false) }
    Text(if (question.multiple) "Choose all correct answers." else "Choose one answer.")
    question.choices.forEachIndexed { n, choice ->
        val answerText = plainLessonText(choice.textHtml)
        val answerLabel = if (answerText.isBlank()) "Answer ${n + 1}" else "Answer ${n + 1}: $answerText"
        val checked = choice.id in selected
        val answerModifier = if (question.multiple) Modifier.toggleable(value = checked, enabled = !confirmed, role = Role.Checkbox,
            onValueChange = { updateAttempt { QuizLogic.select(it, question, choice.id) } })
        else Modifier.selectable(selected = checked, enabled = !confirmed, role = Role.RadioButton,
            onClick = { updateAttempt { QuizLogic.select(it, question, choice.id) } })
        OutlinedCard(Modifier.fillMaxWidth(),
            colors = CardDefaults.outlinedCardColors(containerColor = if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface),
            border = BorderStroke(if (checked) 2.dp else 1.dp, if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(12.dp)) {
                Row(answerModifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (question.multiple) Checkbox(checked = checked, onCheckedChange = null)
                    else RadioButton(selected = checked, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(answerText.ifBlank { "Answer ${n + 1}" }, modifier = Modifier.weight(1f).clearAndSetSemantics { contentDescription = answerLabel })
                }
                // Preserve images in answers, while native media controls remain operable.
                if (choice.textHtml.contains("<img", true) || choice.textHtml.contains("<a", true)) LessonHtml(choice.textHtml, repository, onContentLink)
                embeddedAudio(choice.textHtml).forEachIndexed { clip, url -> AudioControls(url, "Answer ${n + 1} audio ${clip + 1}", lesson.id, repository, playback, online, showRepeat = false) }
            }
        }
    }
    if (!confirmed) {
        Button(onClick = { updateAttempt { QuizLogic.confirm(it, question) } }, enabled = selected.isNotEmpty()) { Text("Confirm") }
    } else {
        val correct = if (quiz.gradingSupported) QuizLogic.isCorrect(attempt, question) else null
        Text(when (correct) { true -> "Correct for this practice question."; false -> "Review this answer and try again in your next practice attempt."; null -> "Practice answer saved." })
        if (question.explanationHtml.isNotBlank()) LessonHtml(question.explanationHtml, repository, onContentLink)
        embeddedAudio(question.explanationHtml).forEachIndexed { n, url -> AudioControls(url, "Explanation audio ${n + 1}", lesson.id, repository, playback, online, showRepeat = false) }
        Button(onClick = {
            playback.stop()
            if (index == quiz.questions.lastIndex) updateAttempt { it.copy(finishedAt = System.currentTimeMillis(), scorePercent = QuizLogic.score(it, quiz)) }
            else updateAttempt { it.copy(questionIndex = index + 1) }
        }) { Text(if (index == quiz.questions.lastIndex) "Finish practice" else "Next") }
    }
}
