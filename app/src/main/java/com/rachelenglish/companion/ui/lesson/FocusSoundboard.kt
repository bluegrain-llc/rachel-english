package com.rachelenglish.companion.ui.lesson

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.media.PlaybackController
import com.rachelenglish.companion.ui.components.FocusStudioSecondary
import com.rachelenglish.companion.ui.components.isDownloaded
import com.rachelenglish.companion.ui.theme.AcademyAccent
import com.rachelenglish.companion.ui.theme.AcademyGreen
import java.io.File

/** A phrase at a time, with the original normal/slow sources and real local recording. */
@Composable
internal fun FocusSoundboard(
    state: AppState, phrases: List<PhraseClip>, lesson: Lesson, repository: AcademyRepository,
    playback: PlaybackController, online: Boolean, onRecord: (RecordingTarget) -> Unit,
) {
    var index by rememberSaveable(lesson.id) { mutableIntStateOf(0) }
    var mode by rememberSaveable(lesson.id) { mutableIntStateOf(0) }
    var repeat by rememberSaveable(lesson.id) { mutableStateOf(false) }
    var choosing by rememberSaveable(lesson.id) { mutableStateOf(false) }
    var query by rememberSaveable(lesson.id) { mutableStateOf("") }
    val phrase = phrases[index.coerceIn(phrases.indices)]
    val player by playback.state.collectAsState()
    fun available(url: String?) = url != null && (online || repository.localFile(url) != null || File(url).isFile)
    fun play(url: String?, variant: String) {
        if (url == null) return
        if (player.url == url && (player.playing || player.buffering)) playback.stop()
        else playback.play(url, "${phrase.label} · $variant", lesson.id, repeat)
    }
    fun select(next: Int) {
        if (player.lessonId == lesson.id) playback.stop()
        index = next
    }
    val playing = player.url == phrase.normalUrl && (player.playing || player.buffering)
    Column(Modifier.fillMaxWidth()) {
        Surface(color = AcademyGreen, contentColor = Color.White) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(state.course(lesson.courseId)?.title.orEmpty() + " · Soundboard", style = MaterialTheme.typography.bodySmall, color = FocusStudioSecondary)
                Text(lesson.title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                Text(phrase.label, style = MaterialTheme.typography.headlineLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.widthIn(max = 280.dp).padding(vertical = 16.dp))
                FilledIconButton(onClick = { play(phrase.normalUrl, "normal") }, enabled = available(phrase.normalUrl), modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = AcademyAccent, contentColor = AcademyGreen)) {
                    Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = "${phrase.label}: ${if (playing) "Stop" else "Play"} normal recording", modifier = Modifier.size(30.dp))
                }
                Text("Phrase ${index + 1} of ${phrases.size}" + if (isDownloaded(state, lesson.id)) " · Available offline" else "",
                    style = MaterialTheme.typography.bodySmall, color = FocusStudioSecondary)
                if (!available(phrase.normalUrl)) Text("Download this phrase before offline playback.", style = MaterialTheme.typography.bodySmall, color = FocusStudioSecondary)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { select(index - 1) }, enabled = index > 0, modifier = Modifier.heightIn(min = 48.dp)) { Text("Previous") }
            TextButton(onClick = { choosing = !choosing }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Choose phrase") }
            TextButton(onClick = { select(index + 1) }, enabled = index < phrases.lastIndex, modifier = Modifier.heightIn(min = 48.dp)) { Text("Next") }
        }
        if (choosing) {
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Search phrases") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp))
            val matching = phrases.withIndex().filter { query.isBlank() || it.value.label.contains(query.trim(), true) }
            if (matching.isEmpty()) Text("No phrases match your search.", Modifier.padding(20.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                itemsIndexed(matching, key = { _, item -> item.index }) { _, item ->
                    TextButton(onClick = { select(item.index); choosing = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(item.value.label, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        PrimaryTabRow(selectedTabIndex = mode) {
            listOf("Listen", "Repeat", "Record").forEachIndexed { i, label -> Tab(selected = mode == i, onClick = { mode = i }, text = { Text(label) }) }
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(listOf("Start by listening", "Take it a little slower", "Hear yourself back")[mode], style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            Text(listOf("Notice how the words connect. Listen once, then try saying the phrase yourself.",
                "Listen for the rhythm, then repeat the phrase aloud.", "Compare your pronunciation with the original. Your recordings stay on your device.")[mode],
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (mode == 2) OutlinedButton(onClick = { onRecord(RecordingTarget(phrase.id, phrase.label, phrase.normalUrl)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Record yourself") }
            else {
                OutlinedButton(onClick = { play(phrase.slowUrl, "slow") }, enabled = available(phrase.slowUrl), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    contentPadding = PaddingValues(12.dp)) {
                    Text(if (player.url == phrase.slowUrl && (player.playing || player.buffering)) "Stop slow" else "Play slowly")
                }
                if (phrase.slowUrl == null) Text("No slow recording is provided for this phrase.", style = MaterialTheme.typography.bodySmall)
                if (mode == 1) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Repeat clip", Modifier.weight(1f))
                    Switch(checked = repeat, onCheckedChange = { repeat = it; if (player.lessonId == lesson.id) playback.setRepeat(it) }, modifier = Modifier.semantics { contentDescription = "Repeat selected clip" })
                }
            }
            if (player.lessonId == lesson.id && player.error != null) Text(player.error!!, color = MaterialTheme.colorScheme.error)
        }
    }
}
