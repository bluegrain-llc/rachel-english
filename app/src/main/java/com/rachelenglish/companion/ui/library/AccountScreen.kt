package com.rachelenglish.companion.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rachelenglish.companion.BuildConfig
import com.rachelenglish.companion.domain.AppState
import com.rachelenglish.companion.ui.components.*
import java.text.DateFormat
import java.util.Date

@Composable
fun AccountScreen(
    state: AppState,
    onWifiOnly: (Boolean) -> Unit,
    onStorageLimit: (Long) -> Unit,
    onSignOut: (Boolean) -> Unit,
    onWebsite: (String) -> Unit,
    onDownloads: (() -> Unit)? = null,
    onSignIn: (() -> Unit)? = null,
    onAutomaticDownloads: (Boolean) -> Unit = {},
    onDownloadVideos: (Boolean) -> Unit = {},
    onSaveAllEnrolledCourses: (Boolean) -> Unit = {},
) {
    var showStorage by rememberSaveable { mutableStateOf(false) }
    var showSignOut by rememberSaveable { mutableStateOf(false) }
    var removeDownloads by rememberSaveable { mutableStateOf(false) }
    val usedBytes = state.local.assets.values.sumOf { it.bytes }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item("heading") { ScreenHeading("Settings & Help", "Make space for your way of learning.") }
        item("downloads") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Offline courses", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                DownloadPreference(
                    "Save courses automatically", "Save as you study. Turn off to choose courses manually.",
                    state.local.automaticDownloads, onAutomaticDownloads,
                )
                DownloadPreference(
                    "Save all enrolled courses", "Opened courses first, selected courses next, then the rest while space allows. Requires automatic saving.",
                    state.local.saveAllEnrolledCourses, onSaveAllEnrolledCourses, enabled = state.local.automaticDownloads,
                )
                Text(when {
                    !state.local.automaticDownloads -> "Manual mode · Only courses you select are saved."
                    state.local.saveAllEnrolledCourses -> "Automatic mode · Opened, selected, then other enrolled courses."
                    else -> "Automatic mode · Opened and selected courses only."
                }, style = MaterialTheme.typography.bodySmall)
                DownloadPreference(
                    "Include videos", "Save available videos with future downloads. Existing files are kept when this is turned off.",
                    state.local.downloadVideos, onDownloadVideos,
                )
                DownloadPreference("Wi-Fi only", "Save on unmetered networks. Individual downloads can use mobile data from Details.", state.local.wifiOnly, onWifiOnly, accessibilityLabel = "Wi-Fi only downloads")
                OutlinedButton(onClick = { showStorage = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Download storage limit: ${formatBytes(state.local.storageLimitBytes)}")
                }
                Text("${formatBytes(usedBytes)} of downloaded assets stored. Recordings and study history are kept separately.", style = MaterialTheme.typography.bodySmall)
                if (onDownloads != null) FilledTonalButton(onClick = onDownloads, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Manage offline courses") }
            }
        }
        item("divider-one") { HorizontalDivider() }
        item("account") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Academy account", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                if (state.library.name.isNotBlank()) Text(state.library.name, style = MaterialTheme.typography.bodyLarge)
                Text("Your courses come from your enrolled Academy account.", style = MaterialTheme.typography.bodyMedium)
                ExternalAction("My Account", onClick = { onWebsite("https://www.rachelsenglishacademy.com/account") }, modifier = Modifier.fillMaxWidth())
                ExternalAction("Your Subscription", onClick = { onWebsite("https://www.rachelsenglishacademy.com/account/billing") }, modifier = Modifier.fillMaxWidth())
                ExternalAction("Open Academy website", onClick = { onWebsite("https://www.rachelsenglishacademy.com/enrollments") }, modifier = Modifier.fillMaxWidth())
            }
        }
        item("divider-two") { HorizontalDivider() }
        item("library") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Library and progress", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                if (state.library.updatedAt > 0) Text("Last refreshed: ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(state.library.updatedAt))}", style = MaterialTheme.typography.bodySmall)
                Text("Your practice results and new study completions are saved on this device. Academy sync unavailable.", style = MaterialTheme.typography.bodyMedium)
                Text("Your courses update automatically while the app is open and online.", style = MaterialTheme.typography.bodyMedium)
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onSignIn != null) TextButton(onClick = onSignIn) { Text("Sign in again") }
                }
            }
        }
        item("divider-three") { HorizontalDivider() }
        item("support") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Academy support", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Text("Questions about your courses or membership? Contact the Academy team.", style = MaterialTheme.typography.bodyMedium)
                ExternalAction("Contact Academy support", onClick = { onWebsite("mailto:REA@RachelsEnglish.com") }, modifier = Modifier.fillMaxWidth())
            }
        }
        item("divider-four") { HorizontalDivider() }
        item("about") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("About this app", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() })
                Text("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium)
            }
        }
        item("sign-out") { OutlinedButton(onClick = { showSignOut = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Sign out") } }
    }
    if (showStorage) {
        var entered by rememberSaveable(state.local.storageLimitBytes) { mutableStateOf((state.local.storageLimitBytes / GIB).toString()) }
        val amount = entered.toLongOrNull()
        val bytes = amount?.takeIf { it > 0 && it <= Long.MAX_VALUE / GIB }?.times(GIB)
        val belowUsage = bytes != null && bytes < usedBytes
        AlertDialog(
            onDismissRequest = { showStorage = false },
            title = { Text("Download storage limit") },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = entered,
                        onValueChange = { entered = it.filter(Char::isDigit).take(10) },
                        label = { Text("Limit in whole GiB") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = bytes == null || belowUsage,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Set the maximum space for downloaded materials. Existing material is never deleted automatically.")
                    if (belowUsage) {
                        Text("Downloaded assets already use ${formatBytes(usedBytes)}. Remove materials before choosing a lower limit.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        if (onDownloads != null) TextButton(onClick = { showStorage = false; onDownloads() }) { Text("Manage offline courses") }
                    } else if (bytes == null) Text("Enter a positive whole number.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { bytes?.let(onStorageLimit); showStorage = false }, enabled = bytes != null && !belowUsage) { Text("Apply limit") } },
            dismissButton = { TextButton(onClick = { showStorage = false }) { Text("Cancel") } },
        )
    }
    if (showSignOut) AlertDialog(
        onDismissRequest = { showSignOut = false },
        title = { Text("Sign out of the Academy?") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Your session will be cleared. Retained course materials, recordings, and study history stay private to this account and become available when you sign in again.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = removeDownloads, onCheckedChange = { removeDownloads = it }, modifier = Modifier.semantics { contentDescription = "Also remove downloaded course materials" })
                    Text("Also remove downloaded course materials", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
                Text("Recordings and study history will be kept.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { showSignOut = false; onSignOut(removeDownloads) }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { showSignOut = false }) { Text("Stay signed in") } },
    )
}

private const val GIB = 1024L * 1024 * 1024

@Composable
private fun DownloadPreference(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true, accessibilityLabel: String = title) {
    Row(Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
        .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                modifier = if (accessibilityLabel == title) Modifier else Modifier.clearAndSetSemantics { contentDescription = accessibilityLabel },
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
