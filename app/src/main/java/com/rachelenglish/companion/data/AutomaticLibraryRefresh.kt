package com.rachelenglish.companion.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive

/** Refresh metadata only while a signed-in account can use the foreground app. */
class AutomaticLibraryRefresh(
    private val foreground: Flow<Boolean>,
    private val online: Flow<Boolean>,
    private val account: Flow<String?>,
    private val lastUpdated: () -> Long,
    private val refresh: suspend () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onFailure: suspend (Exception) -> Unit = {},
) {
    suspend fun run() {
        var attemptedAccount: String? = null
        var retryAt = 0L
        var refreshedAt = 0L
        combine(foreground, online, account) { active, connected, id ->
            id?.takeIf { active && connected }
        }.distinctUntilChanged().collectLatest { id ->
            if (id == null) return@collectLatest
            if (attemptedAccount != id) {
                attemptedAccount = id
                retryAt = 0L
                refreshedAt = 0L
            }
            while (currentCoroutineContext().isActive) {
                val now = clock()
                val updated = maxOf(lastUpdated(), refreshedAt).takeIf { it <= now } ?: 0L
                val freshUntil = if (updated > 0L) updated + REFRESH_INTERVAL_MS else 0L
                val wait = (maxOf(freshUntil, retryAt) - now).coerceIn(0L, REFRESH_INTERVAL_MS)
                if (wait > 0L) { delay(wait); continue }
                try {
                    refresh()
                    refreshedAt = clock()
                    retryAt = 0L
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    // A superseded repository request does not cancel this scheduler.
                    retryAt = clock() + RETRY_INTERVAL_MS
                } catch (e: Exception) {
                    retryAt = clock() + RETRY_INTERVAL_MS
                    onFailure(e)
                }
            }
        }
    }

    companion object {
        const val REFRESH_INTERVAL_MS = 15 * 60 * 1000L
        const val RETRY_INTERVAL_MS = 60 * 1000L
    }
}
