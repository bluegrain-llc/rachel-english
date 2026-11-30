package com.rachelenglish.companion.data.source

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import com.rachelenglish.companion.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Reads only the same enrolled content exposed by the Academy's own lesson player. */
class ThinkificSource internal constructor(
    private val client: OkHttpClient,
    private val userAgent: String,
    private val cookies: SessionCookies,
) : AcademySource {
    constructor(context: Context) : this(
        client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build(),
        userAgent = WebSettings.getDefaultUserAgent(context.applicationContext),
        cookies = SessionCookies(
            read = { CookieManager.getInstance().getCookie(ThinkificParser.ORIGIN).orEmpty() },
            write = { CookieManager.getInstance().setCookie(ThinkificParser.ORIGIN, it) },
            remove = {
                withContext(Dispatchers.Main) {
                    suspendCancellableCoroutine { continuation ->
                        CookieManager.getInstance().removeAllCookies { continuation.resume(Unit) }
                    }
                    CookieManager.getInstance().flush()
                }
            },
        ),
    )
    private val origin = ThinkificParser.ORIGIN
    private val api = "$origin/api/course_player/v2"

    override suspend fun clearSession() = cookies.clear()

    // This is a cookie-presence check, not an entitlement check. loadLibrary validates actual identity.
    override fun hasSession(): Boolean = runCatching {
        cookies.request().header.split(';').any { part ->
            val name = part.substringBefore('=').trim()
            name in setOf("_thinkific_session", "remember_user_token") && part.substringAfter('=', "").isNotBlank()
        }
    }.getOrDefault(false)

    override suspend fun loadLibrary(): Library = withContext(Dispatchers.IO) {
        // Every request in this import must authenticate as the same account, including
        // concurrent course requests and redirects after the browser switches accounts.
        val session = cookies.request()
        val dashboard = get("$origin/enrollments", session = session)
        val student = ThinkificParser.student(dashboard)
        val enrollmentData = getJson("$api/enrollments", session)
        val enrolled = ThinkificParser.enrollments(enrollmentData)
        if (enrolled.isEmpty()) throw SourceException("No enrolled courses were returned for this account. Open the Academy website to check your access.")
        val links = ThinkificParser.collectionLinks(dashboard).toMutableMap()
        // These are this school's established collection IDs, used only when theme links are absent.
        links.putIfAbsent("Essentials", "1201295")
        links.putIfAbsent("Daily Plan", "1352086")
        links.putIfAbsent("All Courses", "139466")
        val allCards = linkedMapOf<String, ThinkificParser.Card>()
        val bySlugCollections = linkedMapOf<String, MutableList<String>>()
        coroutineScope {
            listOf("Essentials", "Daily Plan", "All Courses").map { name -> async {
                name to ThinkificParser.cards(get("$origin/enrollments?collection_id=${links.getValue(name)}", session = session))
            } }.awaitAll()
        }.forEach { (name, cards) -> cards.forEach { card ->
            allCards.putIfAbsent(card.slug, card)
            bySlugCollections.getOrPut(card.slug) { mutableListOf() }.add(name)
        } }
        ThinkificParser.cards(dashboard).forEach { card ->
            val previous = allCards[card.slug]
            allCards[card.slug] = if (previous == null) card else previous.copy(description = card.description.ifBlank { previous.description })
        }
        if (allCards.size < enrolled.size) {
            // Auxiliary certificate/resource courses are enrolled but absent from the theme's main collections.
            // Discover their actual published slugs by matching the signed-in enrollment names, then verify IDs below.
            val names = ThinkificParser.enrolledCourseNames(dashboard)
            if (names.isNotEmpty()) {
                val catalogue = get("$origin/bundles/online-english-courses", session = session)
                ThinkificParser.catalogueCards(catalogue, names).forEach { card -> allCards.putIfAbsent(card.slug, card) }
            }
        }
        val completed = ThinkificParser.completedLessonIds(enrollmentData)
        val enrolledIds = enrolled.map { it.courseId }.toSet()
        val slots = Semaphore(4)
        val courses = coroutineScope {
            allCards.keys.map { discoveredSlug -> async {
                slots.withPermit {
                    val raw = getJson("$api/courses/${java.net.URLEncoder.encode(discoveredSlug, "UTF-8")}", session)
                    val slug = raw.obj("course")?.string("slug").orEmpty()
                    val labels = bySlugCollections[slug]?.distinct().orEmpty().ifEmpty { listOf("All Courses") }
                    ThinkificParser.course(raw, allCards[slug], labels, completed).takeIf { it.id in enrolledIds }
                }
            } }.awaitAll().filterNotNull()
        }
        if (!courses.map { it.id }.toSet().containsAll(enrolledIds))
            throw SourceException("Some enrolled courses could not be indexed after the Academy layout changed. Please retry or open the Academy website.")
        val order = allCards.keys.withIndex().associate { it.value to it.index }
        Library(student.accountId, student.name,
            courses.distinctBy { it.id }.sortedWith(compareBy<Course> { order[it.slug] ?: Int.MAX_VALUE }.thenBy { it.id }),
            ThinkificParser.currentLesson(dashboard), System.currentTimeMillis())
    }

    override suspend fun loadContent(lesson: Lesson): LessonContent = withContext(Dispatchers.IO) {
        if (!lesson.accessible) throw SourceException("This lesson is not currently available for your enrollment. Open the Academy website to check access.")
        val route = when (lesson.type) {
            LessonType.VIDEO -> "lessons"
            LessonType.AUDIO -> "audio"
            LessonType.TEXT -> "html_items"
            LessonType.QUIZ -> "quizzes"
            LessonType.EXTERNAL -> if ("/multimedia/" in lesson.sourceUrl) "iframes" else return@withContext LessonContent(lesson.id, externalUrl = lesson.sourceUrl)
        }
        val content = ThinkificParser.content(lesson, getJson("$api/$route/${lesson.resourceId}"))
        if (lesson.type == LessonType.VIDEO && !content.downloadableVideo) resolveVideo(content) else content
    }

    private fun resolveVideo(content: LessonContent): LessonContent {
        val viewer = content.videoUrl ?: return content
        return try {
            val script = WistiaVideoResolver.metadataScript(get(viewer)) ?: return content
            val metadata = WistiaVideoResolver.resolve(getPublic(script)) ?: return content
            val video = ThinkificParser.asset(metadata.url, AssetKind.VIDEO).copy(sizeBytes = metadata.sizeBytes)
            val captions = mutableListOf<AssetSpec>()
            for (language in metadata.captionLanguages) {
                val captionUrl = WistiaVideoResolver.captionUrl(script, language) ?: continue
                try {
                    val text = getPublic(captionUrl)
                    if (WistiaVideoResolver.isTimedCaption(text)) captions += ThinkificParser.asset(captionUrl, AssetKind.CAPTION)
                } catch (_: SourceException) { /* Captions are optional; do not break an otherwise playable lesson. */ }
            }
            content.copy(videoUrl = metadata.url, downloadableVideo = true,
                assets = (content.assets + video + captions).distinctBy { it.id })
        } catch (_: SourceException) { content }
    }

    private fun getPublic(url: String): String {
        val parsed = url.toHttpUrl()
        if (parsed.scheme != "https" || parsed.host !in setOf("fast.wistia.com", "fast.wistia.net") || parsed.port != 443)
            throw SourceException("Unsupported video metadata source.")
        try {
            // Browser playback metadata and captions are public CDN resources. Never attach Academy cookies.
            val request = Request.Builder().url(parsed).header("User-Agent", userAgent).header("Referer", "$origin/").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw SourceException("Video playback metadata is temporarily unavailable.")
                val body = response.body ?: throw SourceException("Video playback metadata is empty.")
                return body.readLimitedText(2L * 1024 * 1024)
            }
        } catch (e: SourceException) { throw e }
        catch (_: IOException) { throw SourceException("Video playback metadata could not be loaded. Open the original lesson when online.") }
    }

    private fun getJson(url: String, session: SessionCookies.Request = cookies.request()): JsonObject =
        ThinkificParser.parseObject(get(url, "application/json", session))

    private fun get(initialUrl: String, accept: String = "text/html", session: SessionCookies.Request = cookies.request()): String {
        var url = initialUrl
        repeat(4) {
            val parsed = url.toHttpUrl()
            if (parsed.scheme != "https" || parsed.host != "www.rachelsenglishacademy.com" || parsed.port != 443)
                throw SourceException("The Academy redirected to an unsupported address. Please open the original website.")
            if (cookies.request().generation != session.generation)
                throw kotlinx.coroutines.CancellationException("The session changed during this request.")
            val builder = Request.Builder().url(url)
                .header("User-Agent", userAgent).header("Accept", accept)
                .header("Referer", "$origin/enrollments")
            if (session.header.isNotBlank()) builder.header("Cookie", session.header)
            if (accept == "application/json") builder.header("X-Requested-With", "XMLHttpRequest")
            try {
                client.newCall(builder.build()).execute().use { response ->
                    // Persist only cookies returned by this exact first-party origin.
                    cookies.store(session, response.headers("Set-Cookie"))
                    if (response.code in 300..399) {
                        val next = response.header("Location")?.let { parsed.resolve(it) }
                            ?: throw SourceException("The Academy returned an incomplete redirect. Please try again.")
                        if ("/users/sign_in" in next.encodedPath || "/users/sign_up" in next.encodedPath)
                            throw SourceException("Your Academy session has expired. Please sign in again.", true)
                        url = if (next.scheme == "http" && next.host == "www.rachelsenglishacademy.com")
                            next.newBuilder().scheme("https").port(443).build().toString() else next.toString()
                        return@repeat
                    }
                    if (response.code == 401 || response.code == 403)
                        throw SourceException("Your Academy session or course access could not be verified. Please sign in again.", true)
                    if (!response.isSuccessful) throw SourceException("The Academy could not load this content (HTTP ${response.code}). Please try again.")
                    val body = response.body?.readLimitedText(16L * 1024 * 1024) ?: throw SourceException("The Academy returned an empty response. Please try again.")
                    if (accept == "application/json" && !body.trimStart().startsWith("{"))
                        throw SourceException("Your Academy session needs to be refreshed. Please sign in again.", true)
                    return body
                }
            } catch (e: SourceException) { throw e }
            catch (_: IOException) { throw SourceException("Could not connect to the Academy. Your downloaded lessons remain available; try again when online.") }
        }
        throw SourceException("The Academy sign-in redirected too many times. Please sign in again.", true)
    }
}

/** Bound wire-decoded bytes even for chunked, compressed, or misreported responses. */
internal fun okhttp3.ResponseBody.readLimitedText(maxBytes: Long): String {
    if (contentLength() > maxBytes) throw SourceException("The server returned an unexpectedly large content response.")
    val input = source()
    if (input.request(maxBytes + 1)) throw SourceException("The server returned an unexpectedly large content response.")
    return string()
}
