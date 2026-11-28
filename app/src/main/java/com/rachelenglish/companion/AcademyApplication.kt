package com.rachelenglish.companion

import android.app.Application
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.download.CourseDownloads
import com.rachelenglish.companion.data.download.DownloadHost
import com.rachelenglish.companion.data.source.ThinkificSource
import com.rachelenglish.companion.media.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AcademyApplication : Application(), DownloadHost {
    lateinit var repository: AcademyRepository
        private set
    override lateinit var courseDownloads: CourseDownloads
        private set
    lateinit var playback: PlaybackController
        private set
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        repository = AcademyRepository(this, ThinkificSource(this))
        courseDownloads = CourseDownloads(this, repository)
        playback = PlaybackController(this, repository)
        initialiseLibrary()
    }

    fun initialiseLibrary() = applicationScope.launch {
        try {
            repository.initialise()
            if (repository.state.value.signedIn) courseDownloads.reconcile()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            repository.showError(e.message ?: "Could not restore your saved library.")
        }
    }
}
