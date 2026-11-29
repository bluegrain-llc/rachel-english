package com.rachelenglish.companion.ui.lesson

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.domain.AppState
import com.rachelenglish.companion.domain.Lesson
import com.rachelenglish.companion.domain.RecordingTake
import com.rachelenglish.companion.media.PlaybackController
import com.rachelenglish.companion.media.RecordingController
import com.rachelenglish.companion.media.formatMediaTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

data class RecordingTarget(val phraseId: String?, val label: String, val originalUrl: String?)

@Composable
fun RecordingSheet(
    state: AppState,
    lesson: Lesson,
    target: RecordingTarget,
    repository: AcademyRepository,
    playback: PlaybackController,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember(lesson.id, target.phraseId) { RecordingController(context.applicationContext, repository, playback) }
    val capture by controller.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current
    val player by playback.state.collectAsState()
    val online = rememberInternet()
    var elapsed by remember { mutableLongStateOf(0) }
    var permissionDenied by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmClose by remember { mutableStateOf(false) }
    var deleteTake by remember { mutableStateOf<RecordingTake?>(null) }
    val takes = state.local.recordings.filter { it.lessonId == lesson.id && it.phraseId == target.phraseId }.sortedByDescending { it.createdAt }

    LaunchedEffect(controller) {
        try { repository.recoverRecordings() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { error = "A previous recording could not be recovered. Try reopening this lesson when storage is available." }
    }

    fun start() { scope.launch { controller.start(lesson.id, target.phraseId) } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted) start()
    }
    fun close() { if (capture.recording || capture.pendingSave) confirmClose = true else onDismiss() }
    BackHandler { close() }
    DisposableEffect(controller, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) controller.stopAfterInterruption() }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer); controller.release() }
    }
    LaunchedEffect(capture.recording, capture.startedElapsed) {
        elapsed = 0
        while (capture.recording) { elapsed = SystemClock.elapsedRealtime() - capture.startedElapsed; delay(200) }
    }

    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false)) {
        Surface(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Record yourself", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = ::close) { Text("Close") }
                }
                Text(target.label, style = MaterialTheme.typography.titleMedium)
                Text("Record, listen, and compare. Your recordings stay on this device.")
                if (!capture.recording) target.originalUrl?.let { url ->
                    AudioControls(url, "Listen to original", lesson.id, repository, playback, online, showRepeat = false)
                }
                if (capture.recording) {
                    Text("Recording ${formatMediaTime(elapsed)}", style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = { scope.launch { controller.stop() } }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text("Stop and save") }
                } else if (capture.pendingSave) {
                    Button(onClick = { scope.launch { controller.stop(save = true) } }) { Text("Retry save") }
                    TextButton(onClick = { scope.launch { controller.stop(save = false) } }) { Text("Discard recording") }
                } else {
                    Button(onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
                        else permission.launch(Manifest.permission.RECORD_AUDIO)
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Record") }
                }
                if (permissionDenied) {
                    Text("Microphone permission is required to record. The lesson remains available.")
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
                            .onFailure { error = "Open Android app settings to allow microphone access." }
                    }) { Text("Open microphone settings") }
                }
                (capture.error ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                HorizontalDivider()
                Text("Saved takes", style = MaterialTheme.typography.titleMedium)
                if (takes.isEmpty()) Text("No recordings yet for this ${if (target.phraseId != null) "phrase" else "lesson"}.")
                takes.forEachIndexed { index, take ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Take ${takes.size - index} · ${formatMediaTime(take.durationMillis)}", style = MaterialTheme.typography.titleSmall)
                            Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(take.createdAt)), style = MaterialTheme.typography.labelSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    if (player.url == take.path && player.playing) playback.pause()
                                    else if (File(take.path).isFile) playback.play(take.path, "Your recording · ${target.label}", lesson.id)
                                    else error = "This recording file is missing from the device."
                                }, enabled = !capture.recording) { Text(if (player.url == take.path && player.playing) "Pause recording" else "Listen to recording") }
                                TextButton(onClick = { deleteTake = take }, enabled = !capture.recording) { Text("Delete take") }
                            }
                        }
                    }
                }
            }
            }
        }
    }
    if (confirmClose) AlertDialog(
        onDismissRequest = { confirmClose = false },
        title = { Text("Finish your recording?") },
        text = { Text(capture.error ?: "Save this take or discard it before closing.") },
        confirmButton = { TextButton(onClick = { scope.launch {
            val saved = controller.stop(save = true)
            confirmClose = false
            if (saved) onDismiss()
        } }) { Text(if (capture.pendingSave) "Retry save" else "Stop and save") } },
        dismissButton = { TextButton(onClick = { scope.launch {
            val discarded = controller.stop(save = false)
            confirmClose = false
            if (discarded) onDismiss()
        } }) { Text("Discard recording") } },
    )
    deleteTake?.let { take ->
        AlertDialog(
            onDismissRequest = { deleteTake = null },
            title = { Text("Delete this take?") },
            text = { Text("Only this recording will be removed. Course downloads and other takes remain.") },
            confirmButton = { TextButton(onClick = {
                scope.launch {
                    if (player.url == take.path) playback.stop()
                    val removed = withContext(Dispatchers.IO) { val file = File(take.path); !file.exists() || file.delete() }
                    if (removed) runCatching { repository.updateLocal { it.copy(recordings = it.recordings.filterNot { item -> item.id == take.id }) } }
                        .onFailure { error = "The file was removed, but the recording list could not be updated." }
                    else error = "Could not remove this recording. Please try again."
                    deleteTake = null
                }
            }) { Text("Delete take") } },
            dismissButton = { TextButton(onClick = { deleteTake = null }) { Text("Cancel") } },
        )
    }
}
