package com.rachelenglish.companion

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException

/** The caller saves the browser intent; recreated screens repeat any interrupted preparation. */
@Composable
internal fun SignInPreparation(
    prepare: suspend () -> Unit,
    onError: (Exception) -> Unit,
    content: @Composable () -> Unit,
) {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try { prepare(); ready = true }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { onError(e) }
    }
    if (ready) content()
    else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}
