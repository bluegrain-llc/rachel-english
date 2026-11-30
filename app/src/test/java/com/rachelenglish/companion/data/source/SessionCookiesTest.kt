package com.rachelenglish.companion.data.source

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionCookiesTest {
    @Test fun anOldResponseDoesNotOverwriteANewBrowserLogin() {
        var cookie = "account-a"
        val cookies = SessionCookies({ cookie }, { cookie = it }, { cookie = "" })
        val request = cookies.request()
        cookie = "account-b"
        cookies.store(request, listOf("account-a-rotated"))
        assertEquals("account-b", cookies.request().header)
    }

    @Test fun oldResponsesCannotRestoreCookiesDuringOrAfterSignOut() = runTest {
        var cookie = "old-session"
        val removing = CompletableDeferred<Unit>()
        val removed = CompletableDeferred<Unit>()
        val cookies = SessionCookies({ cookie }, { cookie = it }, {
            removing.complete(Unit); removed.await(); cookie = ""
        })
        val oldRequest = cookies.request()
        val signOut = launch { cookies.clear() }
        removing.await()
        assertTrue(runCatching { cookies.store(oldRequest, listOf("restored")) }.exceptionOrNull() is CancellationException)
        assertTrue(runCatching { cookies.request() }.exceptionOrNull() is CancellationException)
        // Activity cancellation must not interrupt cookie removal once accepted.
        signOut.cancel(); removed.complete(Unit); signOut.join()
        assertEquals("", cookie)
        assertTrue(runCatching { cookies.store(oldRequest, listOf("restored")) }.exceptionOrNull() is CancellationException)
        val newRequest = cookies.request()
        assertEquals("", newRequest.header)
        cookies.store(newRequest, listOf("new-session"))
        assertEquals("new-session", cookie)
    }

    @Test fun currentResponsesPublishRotatedCookies() = runTest {
        var cookie = "original"
        val cookies = SessionCookies({ cookie }, { cookie = it }, { cookie = "" })
        cookies.store(cookies.request(), listOf("rotated"))
        assertEquals("rotated", cookies.request().header)
    }
}
