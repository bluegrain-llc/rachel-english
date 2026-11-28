package com.rachelenglish.companion

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademyWebScreen(url: String, signingIn: Boolean, onClose: () -> Unit, onSignedIn: () -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var delivered by remember { mutableStateOf(false) }
    val signedInCallback by rememberUpdatedState(onSignedIn)
    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onClose()
    }
    DisposableEffect(Unit) { onDispose { webView?.stopLoading(); webView?.onPause(); webView?.destroy(); webView = null } }
    Scaffold(topBar = {
        TopAppBar(title = { Text(if (signingIn) "Sign in to Academy" else "Academy website") }, navigationIcon = {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close website") }
        }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0E3327), titleContentColor = Color.White, navigationIconContentColor = Color.White))
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != null) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(error!!)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { error = null; loading = true; webView?.reload() }) { Text("Retry") }
                        OutlinedButton(onClick = onClose) { Text("Back") }
                    }
                }
            }
            AndroidView(modifier = Modifier.fillMaxWidth().weight(1f), factory = { context ->
                WebView(context).apply {
                    webView = this
                    if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mediaPlaybackRequiresUserGesture = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, currentUrl: String?, favicon: Bitmap?) { loading = true; error = null }
                        override fun onPageFinished(view: WebView, currentUrl: String?) {
                            loading = false; canGoBack = view.canGoBack()
                            CookieManager.getInstance().flush()
                            val uri = currentUrl?.let(Uri::parse)
                            if (signingIn && !delivered && uri?.host == "www.rachelsenglishacademy.com" && (uri.path.orEmpty().startsWith("/enrollments") || uri.path.orEmpty().startsWith("/courses/take/"))) {
                                delivered = true; signedInCallback()
                            }
                        }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                            if (request.isForMainFrame) { loading = false; error = "This page needs an internet connection. Check your connection and retry." }
                        }
                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                            if (request.isForMainFrame && response.statusCode >= 400) { loading = false; error = "The Academy returned an error (${response.statusCode}). You can retry or return to your saved lessons." }
                        }
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if (request.url.scheme == "https") return false
                            if (request.url.scheme == "http" && request.url.host in setOf("www.rachelsenglishacademy.com", "rachelsenglishacademy.com")) {
                                view.loadUrl(request.url.buildUpon().scheme("https").authority("www.rachelsenglishacademy.com").build().toString())
                                return true
                            }
                            if (!request.isForMainFrame) return true
                            try { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                            catch (_: Exception) { error = "No installed app can open this link." }
                            return true
                        }
                    }
                    setDownloadListener { downloadUrl, _, _, mimeType, _ ->
                        try { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(downloadUrl), mimeType)) }
                        catch (_: Exception) { error = "Open Settings, then Manage offline courses to save this course in the app." }
                    }
                    loadUrl(url)
                }
            })
        }
    }
}
