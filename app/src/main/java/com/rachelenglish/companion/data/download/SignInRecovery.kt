package com.rachelenglish.companion.data.download

import kotlinx.coroutines.CancellationException

internal suspend fun resumeSignInDownloads(resume: suspend () -> Unit, showError: suspend (String) -> Unit) {
    try { resume() }
    catch (e: CancellationException) { throw e }
    catch (e: Exception) { showError(e.message ?: "Could not resume downloads. Retry from Offline courses.") }
}
