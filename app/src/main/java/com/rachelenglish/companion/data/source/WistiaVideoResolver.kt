package com.rachelenglish.companion.data.source

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import java.net.URI

/** Selects ordinary unprotected playback variants; it does not alter the website's download-button flag. */
object WistiaVideoResolver {
    data class Video(val url: String, val width: Int, val height: Int, val sizeBytes: Long?, val captionLanguages: List<String>)
    private val mediaPath = Regex("^/embed/medias/([a-zA-Z0-9]+)\\.jsonp$")

    fun metadataScript(viewerHtml: String): String? = Jsoup.parse(viewerHtml, ThinkificParser.ORIGIN)
        .select("script[src]").mapNotNull { ThinkificParser.safeUrl(it.attr("src")) }
        .firstOrNull { value -> runCatching {
            val uri = URI(value)
            uri.scheme == "https" && uri.host in setOf("fast.wistia.com", "fast.wistia.net") && mediaPath.matches(uri.path)
        }.getOrDefault(false) }

    fun resolve(jsonp: String): Video? {
        val begin = jsonp.indexOf('{'); val end = jsonp.lastIndexOf('}')
        if (begin < 0 || end <= begin) return null
        val root = runCatching { ThinkificParser.parseObject(jsonp.substring(begin, end + 1)) }.getOrNull() ?: return null
        val media = root.obj("media") ?: root
        if (media.bool("protected") != false) return null
        val variants = media.array("assets").mapNotNull { element ->
            val asset = element as? JsonObject ?: return@mapNotNull null
            if (asset.string("ext") != "mp4" || asset.string("type") == "original" ||
                asset.bool("public") != true || asset.int("status") != 2) return@mapNotNull null
            val url = ThinkificParser.safeUrl(asset.string("url")) ?: return@mapNotNull null
            val width = asset.int("width") ?: return@mapNotNull null
            val height = asset.int("height") ?: return@mapNotNull null
            if (width <= 0 || height <= 0) return@mapNotNull null
            Video(url, width, height, asset.long("size"), emptyList())
        }
        val useful = variants.filter { it.height <= 720 && it.width <= 1280 }
        val selected = if (useful.isNotEmpty()) useful.sortedWith(compareByDescending<Video> { it.height }.thenBy { it.sizeBytes ?: Long.MAX_VALUE }).first()
            else variants.minWithOrNull(compareBy<Video> { it.height }.thenBy { it.sizeBytes ?: Long.MAX_VALUE }) ?: return null
        // Only languages actually declared by this media are considered; caption responses are validated separately.
        val languages = media.array("captions").mapNotNull { (it as? JsonObject)?.string("language") }
            .filter { Regex("^[a-zA-Z0-9_-]{2,20}$").matches(it) }.distinct()
        return selected.copy(captionLanguages = languages)
    }

    fun captionUrl(scriptUrl: String, language: String): String? {
        if (!Regex("^[a-zA-Z0-9_-]{2,20}$").matches(language)) return null
        val uri = runCatching { URI(scriptUrl) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host !in setOf("fast.wistia.com", "fast.wistia.net")) return null
        val id = mediaPath.matchEntire(uri.path)?.groupValues?.get(1) ?: return null
        return "https://${uri.host}/embed/captions/$id.vtt?language=$language"
    }

    fun isTimedCaption(text: String): Boolean = text.trimStart().startsWith("WEBVTT") &&
        Regex("(?:\\d{2}:)?\\d{2}:\\d{2}\\.\\d{3}\\s*-->\\s*(?:\\d{2}:)?\\d{2}:\\d{2}\\.\\d{3}").containsMatchIn(text)
}
