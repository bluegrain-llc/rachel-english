package com.rachelenglish.companion

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.rachelenglish.companion.data.AutomaticLibraryRefresh
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.download.CourseDownloads
import com.rachelenglish.companion.data.download.DownloadHost
import com.rachelenglish.companion.data.source.ThinkificSource
import com.rachelenglish.companion.data.source.SourceException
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
        observeLibraryFreshness()
        initialiseLibrary()
    }

    private fun observeLibraryFreshness() {
        val foreground = MutableStateFlow(false)
        val connectivity = getSystemService(ConnectivityManager::class.java)
        fun connected() = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val online = MutableStateFlow(connected())
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { foreground.value = true }
            override fun onStop(owner: LifecycleOwner) { foreground.value = false }
        })
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online.value = connected() }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { online.value = connected() }
            override fun onLost(network: Network) { online.value = connected() }
        })
        applicationScope.launch {
            var signInWarningShown = false
            AutomaticLibraryRefresh(
                foreground, online,
                repository.state.map { state -> state.library.accountId.takeIf { state.initialised && state.signedIn } }.distinctUntilChanged(),
                lastUpdated = { repository.state.value.library.updatedAt },
                refresh = {
                    repository.refresh(quiet = true)
                    signInWarningShown = false
                    courseDownloads.reconcile()
                    courseDownloads.prepareLibrary()
                },
                onFailure = { error ->
                    android.util.Log.w("LibraryRefresh", "Automatic library refresh will retry", error)
                    if (error is SourceException && error.authenticationRequired && !signInWarningShown) {
                        signInWarningShown = true
                        repository.showError("Sign in again in Settings & Help to update your courses. Saved courses remain available offline.")
                    }
                },
            ).run()
        }
    }

    fun initialiseLibrary() = applicationScope.launch {
        try {
            repository.initialise()
            if (repository.state.value.signedIn) {
                courseDownloads.reconcile()
                courseDownloads.prepareLibrary()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            repository.showError(e.message ?: "Could not restore your saved library.")
        }
    }
}
