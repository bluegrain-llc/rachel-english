package com.rachelenglish.companion.media

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.domain.AssetKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackState(
    val connected: Boolean = false,
    val url: String? = null,
    val title: String = "",
    val lessonId: Long? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val positionMillis: Long = 0,
    val durationMillis: Long = 0,
    val seekable: Boolean = false,
    val speed: Float = 1f,
    val repeat: Boolean = false,
    val video: Boolean = false,
    val hasCaptions: Boolean = false,
    val error: String? = null,
)

class PlaybackController(context: Context, private val repository: AcademyRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(PlaybackState())
    val state = mutableState.asStateFlow()
    private var controller: MediaController? = null
    private var queuedPlay: (() -> Unit)? = null
    private var videoItem = false
    private var released = false
    private val future = MediaController.Builder(
        context.applicationContext,
        SessionToken(context, ComponentName(context, PlaybackService::class.java)),
    ).buildAsync()

    init {
        future.addListener({
            if (!released) {
                runCatching {
                    controller = future.get().also { it.addListener(listener) }
                    publish()
                    queuedPlay?.invoke()
                    queuedPlay = null
                }.onFailure { mutableState.value = mutableState.value.copy(error = "Audio player could not start. Reopen the app to retry.") }
            }
        }, ContextCompat.getMainExecutor(context))
        scope.launch {
            var lastSaved = 0L
            while (true) {
                publish()
                val now = System.currentTimeMillis()
                if (mutableState.value.playing && now - lastSaved >= 5000) {
                    persistPosition()
                    lastSaved = now
                }
                delay(400)
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { publish() }
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) persistPosition() }
        override fun onPlayerError(error: PlaybackException) {
            mutableState.value = mutableState.value.copy(
                playing = false,
                buffering = false,
                error = "Could not play this recording. Check your connection or download it again.",
            )
        }
    }

    fun player(): Player? = controller

    fun play(url: String, title: String, lessonId: Long, repeat: Boolean = false, video: Boolean = false) {
        if (controller == null) {
            queuedPlay = { play(url, title, lessonId, repeat, video) }
            mutableState.value = PlaybackState(url = url, title = title, lessonId = lessonId,
                buffering = true, repeat = repeat, video = video)
            return
        }
        val player = controller ?: return
        if (state.value.url == url && player.playbackState != Player.STATE_ENDED) {
            player.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.play()
            return
        }
        persistPosition()
        videoItem = video
        val file = repository.localFile(url) ?: url.takeIf { it.startsWith("/") }?.let(::File)?.takeIf(File::isFile)
        val extras = Bundle().apply { putLong("lessonId", lessonId) }
        val item = MediaItem.Builder()
            .setMediaId(url)
            .setUri(file?.let(Uri::fromFile) ?: Uri.parse(url))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setExtras(extras).build())
            .setSubtitleConfigurations(if (video) repository.state.value.contents[lessonId]?.assets.orEmpty().mapNotNull { asset ->
                if (asset.kind != AssetKind.CAPTION) return@mapNotNull null
                val type = when (asset.url.substringBefore('?').substringAfterLast('.').lowercase()) {
                    "vtt" -> MimeTypes.TEXT_VTT
                    "srt" -> MimeTypes.APPLICATION_SUBRIP
                    else -> return@mapNotNull null
                }
                val uri = repository.localFile(asset.url)?.let(Uri::fromFile) ?: Uri.parse(asset.url)
                MediaItem.SubtitleConfiguration.Builder(uri).setMimeType(type).setLabel("Captions").build()
            } else emptyList())
            .build()
        mutableState.value = state.value.copy(url = url, title = title, lessonId = lessonId, error = null, video = video)
        player.setMediaItem(item)
        if (!video && url != repository.state.value.contents[lessonId]?.audioUrl) player.setPlaybackSpeed(1f)
        player.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        // Phrase clips and local takes always start from the beginning. Long lesson tracks resume.
        val saved = repository.state.value.local.positions[lessonId] ?: 0
        if (url == repository.state.value.contents[lessonId]?.audioUrl || video) player.seekTo(saved)
        player.prepare()
        player.play()
    }

    fun toggle() {
        controller?.let { player ->
            if (player.playbackState == Player.STATE_ENDED) { player.seekTo(0); player.play() }
            else if (player.isPlaying || player.playWhenReady) { player.pause(); persistPosition() }
            else player.play()
        }
    }
    fun pause() {
        queuedPlay = null
        mutableState.value = mutableState.value.copy(buffering = false)
        controller?.pause()
        persistPosition()
    }
    fun stop() {
        queuedPlay = null
        persistPosition()
        videoItem = false
        controller?.run { stop(); clearMediaItems() }
        mutableState.value = PlaybackState(connected = controller != null)
    }
    fun seekTo(positionMillis: Long) {
        val player = controller ?: return
        if (!player.isCurrentMediaItemSeekable || !player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) return
        player.seekTo(positionMillis.coerceAtLeast(0))
        publish()
        persistPosition()
    }
    fun setSpeed(speed: Float) { controller?.setPlaybackSpeed(speed.coerceIn(.5f, 2f)); publish() }
    fun setRepeat(repeat: Boolean) { controller?.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF; publish() }
    fun dismissError() { mutableState.value = mutableState.value.copy(error = null) }

    private fun publish() {
        val player = controller ?: return
        val item = player.currentMediaItem
        val duration = player.duration.takeIf { it > 0 } ?: 0
        mutableState.value = mutableState.value.copy(
            connected = true, url = item?.mediaId,
            title = item?.mediaMetadata?.title?.toString() ?: "",
            lessonId = item?.mediaMetadata?.extras?.getLong("lessonId"),
            playing = player.isPlaying,
            buffering = player.playbackState == Player.STATE_BUFFERING,
            positionMillis = player.currentPosition.coerceAtLeast(0), durationMillis = duration,
            seekable = player.isCurrentMediaItemSeekable && player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM),
            speed = player.playbackParameters.speed, repeat = player.repeatMode == Player.REPEAT_MODE_ONE,
            video = videoItem,
            hasCaptions = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT },
        )
    }

    private fun persistPosition() {
        val snapshot = state.value
        val player = controller ?: return
        if (player.currentMediaItem?.mediaId != snapshot.url) return
        val lessonId = snapshot.lessonId ?: return
        val original = repository.state.value.contents[lessonId]
        if (snapshot.url != original?.audioUrl && !snapshot.video) return
        val position = controller?.currentPosition?.coerceAtLeast(0) ?: snapshot.positionMillis
        scope.launch { runCatching { repository.savePosition(lessonId, position) } }
    }

    fun release() {
        val snapshot = state.value
        val hasCurrentItem = snapshot.url != null && controller?.currentMediaItem?.mediaId == snapshot.url
        val position = controller?.currentPosition?.coerceAtLeast(0) ?: snapshot.positionMillis
        released = true
        queuedPlay = null
        controller?.removeListener(listener)
        MediaController.releaseFuture(future)
        scope.launch {
            snapshot.lessonId?.takeIf { hasCurrentItem }?.let { id ->
                if (snapshot.video || repository.state.value.contents[id]?.audioUrl == snapshot.url) runCatching { repository.savePosition(id, position) }
            }
            scope.cancel()
        }
    }
}

fun formatMediaTime(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
