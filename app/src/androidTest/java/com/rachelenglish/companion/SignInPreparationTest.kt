package com.rachelenglish.companion

import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SignInPreparationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun recreationWhileDownloadsPauseRetainsAndFinishesTheSignInIntent() {
        val restoration = StateRestorationTester(compose)
        val finishPausing = CompletableDeferred<Unit>()
        var preparations = 0
        var downloadsNeedSignIn = false
        restoration.setContent {
            var opening by rememberSaveable { mutableStateOf(false) }
            if (!opening) Button(onClick = { opening = true }) { Text("Sign in") }
            else SignInPreparation(prepare = {
                preparations++
                downloadsNeedSignIn = true
                finishPausing.await()
            }, onError = { throw AssertionError(it) }) { Text("Sign-in browser ready") }
        }
        compose.onNodeWithText("Sign in").performClick()
        compose.waitUntil(5000) { preparations == 1 }
        assertTrue(downloadsNeedSignIn)
        compose.onNodeWithText("Sign-in browser ready").assertDoesNotExist()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntil(5000) { preparations == 2 }
        finishPausing.complete(Unit)
        compose.onNodeWithText("Sign-in browser ready").assertIsDisplayed()
    }
}
