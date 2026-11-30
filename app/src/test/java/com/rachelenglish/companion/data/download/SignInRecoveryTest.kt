package com.rachelenglish.companion.data.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class SignInRecoveryTest {
    @Test fun persistenceFailureIsReportedWithoutEscapingTheRecoveryAction() = runTest {
        var error: String? = null
        resumeSignInDownloads({ throw IOException("Device storage is full") }, { error = it })
        assertEquals("Device storage is full", error)
    }

    @Test fun cancellationStillCancelsRecovery() = runTest {
        val cancellation = CancellationException("Account changed")
        val result = runCatching { resumeSignInDownloads({ throw cancellation }, { fail("Cancellation is not a storage error") }) }
        assertSame(cancellation, result.exceptionOrNull())
    }
}
