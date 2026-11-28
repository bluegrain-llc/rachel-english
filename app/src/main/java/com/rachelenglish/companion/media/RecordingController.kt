package com.rachelenglish.companion.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.RecordingJournal
import com.rachelenglish.companion.domain.RecordingTake
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID

data class RecordingState(
    val recording: Boolean = false,
    val startedElapsed: Long = 0,
    val error: String? = null,
    val pendingSave: Boolean = false,
)

class RecordingController(
    private val context: Context,
    private val repository: AcademyRepository,
    private val playback: PlaybackController,
) {
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(RecordingState())
    val state = mutableState.asStateFlow()
    private var recorder: MediaRecorder? = null
    private var pendingFile: File? = null
    private var pendingTake: RecordingTake? = null
    private var lessonId: Long = 0
    private var phraseId: String? = null
    private var ownerAccount: String = ""
    private val journal = RecordingJournal(context.filesDir)

    suspend fun start(lessonId: Long, phraseId: String?) = mutex.withLock {
        if (recorder != null) return@withLock
        if (pendingTake != null) {
            mutableState.value = state.value.copy(error = "Save or discard the previous take before recording again.", pendingSave = true)
            return@withLock
        }
        playback.stop()
        this.lessonId = lessonId
        this.phraseId = phraseId
        ownerAccount = repository.state.value.library.accountId
        if (ownerAccount.isBlank()) { mutableState.value = RecordingState(error = "Sign in before recording."); return@withLock }
        val directory = File(journal.directory(ownerAccount), "$lessonId").apply { mkdirs() }
        val file = File(directory, "${UUID.randomUUID()}.m4a")
        val mediaRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mediaRecorder.setAudioEncodingBitRate(128000)
            mediaRecorder.setAudioSamplingRate(44100)
            mediaRecorder.setOutputFile(file.absolutePath)
            mediaRecorder.prepare()
            journal.write(ownerAccount, RecordingTake(file.nameWithoutExtension, lessonId, phraseId, file.absolutePath, System.currentTimeMillis(), 0))
            mediaRecorder.start()
            recorder = mediaRecorder
            pendingFile = file
            mutableState.value = RecordingState(recording = true, startedElapsed = SystemClock.elapsedRealtime())
        } catch (error: Exception) {
            runCatching { mediaRecorder.release() }; file.delete(); File(file.path + ".pending.json").delete()
            mutableState.value = RecordingState(error = "Could not start the microphone. Check permission and available storage.")
        }
    }

    /** True only when the take was durably saved or explicitly discarded. */
    suspend fun stop(save: Boolean = true): Boolean = mutex.withLock {
        val mediaRecorder = recorder ?: return@withLock if (save) savePendingTake() else discardPendingTake()
        val file = pendingFile
        recorder = null; pendingFile = null
        val duration = SystemClock.elapsedRealtime() - state.value.startedElapsed
        val stopped = runCatching { mediaRecorder.stop() }.isSuccess
        runCatching { mediaRecorder.release() }
        mutableState.value = RecordingState()
        if (!stopped || duration < 250 || file == null || !file.isFile || file.length() <= 0) {
            file?.delete()
            file?.let { File(it.path + ".pending.json").delete() }
            if (save) mutableState.value = RecordingState(error = "The recording was too short or interrupted. Please record again.")
            return@withLock !save
        }
        if (ownerAccount != repository.state.value.library.accountId || !repository.state.value.signedIn) {
            file.delete()
            File(file.path + ".pending.json").delete()
            mutableState.value = RecordingState(error = "Your account changed. The unfinished recording was discarded.")
            return@withLock false
        }
        pendingTake = RecordingTake(file.nameWithoutExtension, lessonId, phraseId, file.absolutePath, System.currentTimeMillis(), duration)
        if (save) savePendingTake() else discardPendingTake()
    }

    private suspend fun savePendingTake(): Boolean {
        val take = pendingTake ?: return state.value.error == null
        if (ownerAccount != repository.state.value.library.accountId || !repository.state.value.signedIn) {
            mutableState.value = RecordingState(error = "Sign back into the recording's account to save this take, or discard it.", pendingSave = true)
            return false
        }
        if (!File(take.path).isFile || File(take.path).length() <= 0) {
            pendingTake = null
            mutableState.value = RecordingState(error = "The recording file is missing. Please record again.")
            return false
        }
        try {
            withContext(NonCancellable + Dispatchers.IO) {
                journal.write(ownerAccount, take)
                repository.updateLocal {
                    check(repository.state.value.signedIn && repository.state.value.library.accountId == ownerAccount) { "The recording's account changed." }
                    it.copy(recordings = it.recordings.filterNot { item -> item.id == take.id } + take)
                }
                journal.clear(take)
            }
            pendingTake = null
            mutableState.value = RecordingState()
            return true
        } catch (e: Exception) {
            mutableState.value = RecordingState(error = "The take could not be saved to your lesson. Retry saving or discard it; the recording file is still on this device.", pendingSave = true)
            return false
        }
    }

    private fun discardPendingTake(): Boolean {
        val file = pendingTake?.let { File(it.path) }
        if (file != null && file.exists() && !file.delete()) {
            mutableState.value = RecordingState(error = "Could not discard this take. Please try again.", pendingSave = true)
            return false
        }
        pendingTake?.let(journal::clear)
        pendingTake = null
        mutableState.value = RecordingState()
        return true
    }

    fun stopAfterInterruption() { scope.launch { stop(save = true) } }
    fun release() { scope.launch { stop(save = true); scope.cancel() } }
}
