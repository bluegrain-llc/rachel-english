package com.rachelenglish.companion.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutomaticLibraryRefreshTest {
    @Test fun supersededRequestRetriesWithoutAnEligibilityChange() = runTest {
        val h = Harness(this)
        h.action = { if (h.calls == 1) throw kotlinx.coroutines.CancellationException("Superseded") }
        h.ready(); h.start(); runCurrent()
        assertEquals(1, h.calls)
        advanceTimeBy(AutomaticLibraryRefresh.RETRY_INTERVAL_MS); runCurrent()
        assertEquals(2, h.calls)
        advanceTimeBy(AutomaticLibraryRefresh.REFRESH_INTERVAL_MS); runCurrent()
        assertEquals(3, h.calls)
    }

    private class Harness(val scope: TestScope) {
        val foreground = MutableStateFlow(false)
        val online = MutableStateFlow(false)
        val account = MutableStateFlow<String?>(null)
        var updated = 0L
        var calls = 0
        var failures = 0
        var action: suspend () -> Unit = {}
        val clock get() = 1000L + scope.testScheduler.currentTime
        fun start() = scope.backgroundScope.launch {
            AutomaticLibraryRefresh(foreground, online, account,
                lastUpdated = { updated }, clock = { clock },
                refresh = { calls++; action(); updated = clock },
                onFailure = { failures++ }).run()
        }
        fun ready() { foreground.value = true; online.value = true; account.value = "student" }
    }

    @Test fun waitsForForegroundInternetAndRestoredAccount() = runTest {
        val h = Harness(this)
        h.start(); runCurrent()
        h.foreground.value = true; runCurrent()
        h.account.value = "student"; runCurrent()
        assertEquals(0, h.calls)
        h.online.value = true; runCurrent()
        assertEquals(1, h.calls)
    }

    @Test fun cachedLibraryRefreshesWhenDueWithoutAnotherUserAction() = runTest {
        val h = Harness(this)
        h.ready(); h.updated = h.clock
        h.start(); runCurrent()
        assertEquals(0, h.calls)
        advanceTimeBy(AutomaticLibraryRefresh.REFRESH_INTERVAL_MS); runCurrent()
        assertEquals(1, h.calls)
        advanceTimeBy(AutomaticLibraryRefresh.REFRESH_INTERVAL_MS); runCurrent()
        assertEquals(2, h.calls)
    }

    @Test fun resumingFreshLibraryDoesNotDuplicateRequests() = runTest {
        val h = Harness(this)
        h.ready(); h.start(); runCurrent()
        assertEquals(1, h.calls)
        repeat(3) {
            h.foreground.value = false; runCurrent()
            advanceTimeBy(1000)
            h.foreground.value = true; runCurrent()
        }
        assertEquals(1, h.calls)
    }

    @Test fun failuresRetryAutomaticallyWithoutLoopingImmediately() = runTest {
        val h = Harness(this)
        h.action = { if (h.calls == 1) error("Temporary outage") }
        h.ready(); h.start(); runCurrent()
        assertEquals(1, h.failures)
        advanceTimeBy(AutomaticLibraryRefresh.RETRY_INTERVAL_MS - 1); runCurrent()
        assertEquals(1, h.calls)
        advanceTimeBy(1); runCurrent()
        assertEquals(2, h.calls)
        assertEquals(h.clock, h.updated)
    }

    @Test fun overdueRefreshWaitsForNetworkAndForeground() = runTest {
        val h = Harness(this)
        h.ready(); h.start(); runCurrent()
        h.online.value = false; h.foreground.value = false; runCurrent()
        advanceTimeBy(2 * AutomaticLibraryRefresh.REFRESH_INTERVAL_MS); runCurrent()
        assertEquals(1, h.calls)
        h.online.value = true; runCurrent()
        assertEquals(1, h.calls)
        h.foreground.value = true; runCurrent()
        assertEquals(2, h.calls)
    }

    @Test fun signOutCancelsInflightRefreshAndNewAccountGetsItsOwnRequest() = runTest {
        val h = Harness(this)
        var cancelled = 0
        h.action = { try { awaitCancellation() } finally { cancelled++ } }
        h.ready(); h.start(); runCurrent()
        assertEquals(1, h.calls)
        h.account.value = null; runCurrent()
        assertEquals(1, cancelled)
        h.action = {}
        h.account.value = "other-student"; runCurrent()
        assertEquals(2, h.calls)
    }

    @Test fun externallyRefreshedLibraryExtendsTheFreshnessWindow() = runTest {
        val h = Harness(this)
        h.ready(); h.start(); runCurrent()
        advanceTimeBy(AutomaticLibraryRefresh.REFRESH_INTERVAL_MS / 2)
        h.updated = h.clock
        advanceTimeBy(AutomaticLibraryRefresh.REFRESH_INTERVAL_MS / 2); runCurrent()
        assertEquals(1, h.calls)
        advanceTimeBy(AutomaticLibraryRefresh.REFRESH_INTERVAL_MS / 2); runCurrent()
        assertEquals(2, h.calls)
    }
}
