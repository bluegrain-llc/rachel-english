package com.rachelenglish.companion.ui.lesson

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.R
import org.jsoup.Jsoup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLConnection

internal fun Context.hasInternet(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    return manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}

@Composable
internal fun rememberInternet(): Boolean {
    val context = LocalContext.current
    var online by remember { mutableStateOf(context.hasInternet()) }
    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = context.hasInternet() }
            override fun onLost(network: Network) { online = context.hasInternet() }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { online = context.hasInternet() }
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { manager.unregisterNetworkCallback(callback) } }
    }
    return online
}

internal fun plainLessonText(html: String): String = Jsoup.parse(html).apply {
    select("audio,video,source,track,script,style").remove()
}.text()
internal fun embeddedAudio(html: String): List<String> {
    val document = Jsoup.parse(html, "https://www.rachelsenglishacademy.com/")
    return document.select("audio[src], audio source[src]").map { it.absUrl("src") }.filter { it.startsWith("https://") }.distinct()
}

private data class HtmlAssetRevision(val id: String, val url: String, val path: String, val bytes: Long, val sha256: String, val modified: Long, val actualBytes: Long)
private data class HtmlRenderKey(val document: String, val assets: List<HtmlAssetRevision>)

/** Non-scriptable reading surface. Interactive media is rendered as native controls. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LessonHtml(
    html: String,
    repository: AcademyRepository,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    onContentReady: () -> Unit = {},
) {
    val density = LocalDensity.current.density
    val fontScale = LocalDensity.current.fontScale
    val colors = MaterialTheme.colorScheme
    val background = colors.surface.toArgb()
    fun cssColor(color: androidx.compose.ui.graphics.Color) = "#%06X".format(color.toArgb() and 0xFFFFFF)
    val textColor = cssColor(colors.onSurface)
    val linkColor = cssColor(colors.primary)
    val backgroundColor = cssColor(colors.surface)
    var height by remember { mutableFloatStateOf(64f) }
    var readingView by remember { mutableStateOf<WebView?>(null) }
    val currentOnUrl by rememberUpdatedState(onOpenUrl)
    val currentOnReady by rememberUpdatedState(onContentReady)
    val appState by repository.state.collectAsStateWithLifecycle()
    var assetRevision by remember(html) { mutableStateOf<List<HtmlAssetRevision>>(emptyList()) }
    val safeDocument = remember(html) {
        Jsoup.parse(html, "https://www.rachelsenglishacademy.com/").apply {
            select("script,iframe,form,input,button,object,embed,video,audio,source,track,link,meta,style").remove()
            select("*").forEach { element ->
                element.attributes().asList().filter { it.key.startsWith("on", true) || it.key.equals("srcdoc", true) }.forEach { element.removeAttr(it.key) }
                if (element.hasAttr("href") && !element.absUrl("href").let { it.startsWith("https://") || it.startsWith("mailto:") }) element.removeAttr("href")
                if (element.hasAttr("src")) {
                    val src = element.absUrl("src")
                    if (src.startsWith("https://")) element.attr("src", src) else element.removeAttr("src")
                }
            }
        }.body().html()
    }
    val imageUrls = remember(safeDocument) { Jsoup.parse(safeDocument).select("img[src]").map { it.attr("src") }.toSet() }
    LaunchedEffect(appState.local.assets, appState.local.downloads, imageUrls) {
        // Observe actual image identity and file replacement, not just the number of downloaded assets.
        // Disk metadata stays off the composition thread; a repaired same-count image refreshes the view.
        assetRevision = withContext(Dispatchers.IO) {
            appState.local.assets.values.filter { it.url in imageUrls }.sortedBy { it.id }.map { asset ->
                val file = File(asset.path)
                HtmlAssetRevision(asset.id, asset.url, asset.path, asset.bytes, asset.sha256, file.lastModified(), file.length())
            }
        }
    }
    val document = remember(safeDocument, textColor, linkColor, backgroundColor, fontScale) {
        """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>
        @font-face{font-family:AcademyLesson;src:url('https://appassets.androidplatform.net/lesson-font.ttf');font-weight:400}
        @font-face{font-family:AcademyLesson;src:url('https://appassets.androidplatform.net/lesson-font-semibold.ttf');font-weight:600 900}
        body{margin:0;padding:0;color:$textColor;background:$backgroundColor;font-family:AcademyLesson,sans-serif;font-size:${17 * fontScale}px;line-height:1.6;overflow-wrap:anywhere}
        img{max-width:100%!important;height:auto!important}table{max-width:100%;width:100%!important;border-collapse:collapse}td,th{padding:4px;vertical-align:top}
        a{color:$linkColor;text-decoration:underline}p{margin:0 0 16px}h1,h2,h3{line-height:1.3;color:$linkColor}*{box-sizing:border-box;max-width:100%}
        </style></head><body>$safeDocument</body></html>"""
    }
    AndroidView(
        modifier = modifier.fillMaxWidth().height(height.dp).onGloballyPositioned {
            // Parent scrolling changes which part of the document needs to be recorded.
            readingView?.invalidate()
        },
        factory = { context ->
            object : WebView(context) {
                private val visibleBounds = Rect()
                override fun onDraw(canvas: Canvas) {
                    if (!getLocalVisibleRect(visibleBounds)) return
                    // AndroidView records native drawing without the Compose viewport clip.
                    // A full-height WebView can exceed GPU surface limits and crash HWUI's
                    // GL functor. Record only its visible portion, without an outline layer.
                    val save = canvas.save()
                    try {
                        canvas.clipRect(visibleBounds)
                        super.onDraw(canvas)
                    } finally {
                        canvas.restoreToCount(save)
                    }
                }
            }.apply {
                readingView = this
                setBackgroundColor(background)
                settings.textZoom = 100
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.builtInZoomControls = false
                isVerticalScrollBarEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        currentOnUrl(request.url.toString())
                        return true
                    }
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val url = request.url.toString()
                        val font = when (url) {
                            "https://appassets.androidplatform.net/lesson-font.ttf" -> R.font.source_sans_regular
                            "https://appassets.androidplatform.net/lesson-font-semibold.ttf" -> R.font.source_sans_semibold
                            else -> null
                        }
                        if (font != null) return WebResourceResponse("font/ttf", null, 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), view.resources.openRawResource(font))
                        repository.localFile(url)?.let { file ->
                            return runCatching {
                                val type = URLConnection.guessContentTypeFromName(url.substringBefore('?')) ?: "application/octet-stream"
                                WebResourceResponse(type, null, file.inputStream())
                            }.getOrNull()
                        }
                        // Block arbitrary active documents and never give imported content local-file access.
                        if (request.url.scheme != "https" || request.isForMainFrame) {
                            return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                        }
                        return null
                    }
                    override fun onPageFinished(view: WebView, url: String?) {
                        fun resize() {
                            height = ((view.contentHeight * view.scale) / density).coerceIn(32f, 50000f)
                        }
                        resize()
                        view.postDelayed({ resize() }, 200)
                        val rendered = view.tag
                        view.postDelayed({
                            if (view.tag == rendered) {
                                resize()
                                currentOnReady()
                            }
                        }, 1000)
                    }
                }
            }
        },
        update = { view ->
            view.setBackgroundColor(background)
            val tag = HtmlRenderKey(document, assetRevision)
            if (view.tag != tag) {
                view.tag = tag
                view.loadDataWithBaseURL("https://www.rachelsenglishacademy.com/", document, "text/html", "UTF-8", null)
            }
        },
        onRelease = { readingView = null; it.stopLoading(); it.destroy() },
    )
}
