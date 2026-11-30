package com.rachelenglish.companion.data.source

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Serialize cookie publication with sign-out and reject responses from older sessions. */
internal class SessionCookies(
    private val read: () -> String,
    private val write: (String) -> Unit,
    private val remove: suspend () -> Unit,
) {
    data class Request(val generation: Long, val header: String)
    private val lock = Any()
    private val clearMutex = Mutex()
    private var generation = 0L
    private var clearing = false

    fun request(): Request = synchronized(lock) {
        if (clearing) throw CancellationException("Sign-out is in progress.")
        Request(generation, read())
    }

    fun store(request: Request, cookies: List<String>) = synchronized(lock) {
        if (clearing || request.generation != generation) throw CancellationException("The session changed during this request.")
        // A browser login or another completed request already replaced these cookies.
        // Keep the newer session rather than publishing an older response over it.
        if (read() != request.header) return@synchronized
        cookies.forEach(write)
    }

    suspend fun clear() = clearMutex.withLock { withContext(NonCancellable) {
        synchronized(lock) { generation++; clearing = true }
        try { remove() } finally { synchronized(lock) { clearing = false } }
    } }
}
