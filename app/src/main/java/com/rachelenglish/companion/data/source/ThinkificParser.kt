package com.rachelenglish.companion.data.source

import com.rachelenglish.companion.domain.*
import kotlinx.serialization.json.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Safelist
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

/** Pure parsing boundary. No account data or course content is bundled with the application. */
object ThinkificParser {
    const val ORIGIN = "https://www.rachelsenglishacademy.com"
    private val json = Json { ignoreUnknownKeys = true }
    private val takePath = Regex("/courses/take/([^/?#]+)/[^/?#]+/(\\d+)[^/?#]*")

    data class Student(val accountId: String, val name: String)
    data class Card(
        val slug: String, val sourceUrl: String, val coverUrl: String?,
        val description: String, val collectionIds: Set<String>,
    )
    data class Enrollment(val courseId: Long, val enrollmentId: Long)

    fun student(html: String): Student {
        val marker = Regex("(?:window\\.)?Thinkific\\.current_user\\s*=\\s*").find(html)
            ?: throw SourceException("The Academy session is unavailable. Please sign in again.", true)
        val objectText = balancedObject(html, marker.range.last + 1)
            ?: throw SourceException("Please sign in to your Academy account.", true)
        val user = parseObject(objectText)
        val id = user.long("id") ?: throw SourceException("The Academy did not identify your account. Please sign in again.", true)
        val tenant = user.long("tenant_id")?.toString() ?: "rachels-english-academy"
        return Student("thinkific:$tenant:$id", user.string("first_name").ifBlank { user.string("full_name").substringBefore(' ') })
    }

    fun currentLesson(html: String): Long? {
        val doc = Jsoup.parse(html, ORIGIN)
        val card = doc.selectFirst(".rbt-card a[href*=/courses/take/]")
            ?: doc.selectFirst("a[href*=/courses/take/]")
        return card?.attr("href")?.let { takePath.find(it)?.groupValues?.get(2)?.toLongOrNull() }
    }

    fun collectionLinks(html: String): Map<String, String> {
        val doc = Jsoup.parse(html, ORIGIN)
        val result = linkedMapOf<String, String>()
        for (link in doc.select("a[href*=collection_id]")) {
            val name = when (link.text().trim().lowercase()) {
                "essentials", "essentials program" -> "Essentials"
                "daily plan", "updated daily plan here" -> "Daily Plan"
                "all courses", "courses" -> "All Courses"
                else -> continue
            }
            val id = Regex("[?&]collection_id=(\\d+)").find(link.attr("href"))?.groupValues?.get(1) ?: continue
            result.putIfAbsent(name, id)
        }
        return result
    }

    fun cards(html: String): List<Card> {
        val doc = Jsoup.parse(html, ORIGIN)
        val explicit = doc.select(".course-card")
        val containers = if (explicit.isNotEmpty()) explicit else doc.select(".rbt-card")
        return containers.mapNotNull { container ->
            val link = container.selectFirst("a[href*=/courses/take/]") ?: return@mapNotNull null
            val path = takePath.find(link.attr("href")) ?: return@mapNotNull null
            val cover = container.selectFirst("img[src]")?.attr("src")?.let(::safeUrl)
            Card(path.groupValues[1], safeUrl(link.attr("href")) ?: return@mapNotNull null,
                cover, container.selectFirst("p")?.text().orEmpty(),
                container.attr("data-collections").split(Regex("\\s+")).filter(String::isNotBlank).toSet())
        }.distinctBy { it.slug }
    }

    fun enrolledCourseNames(html: String): Set<String> {
        val marker = Regex("[\"']Courses[\"']\\s*:\\s*").find(html) ?: return emptySet()
        val array = balancedJson(html, marker.range.last + 1, '[', ']') ?: return emptySet()
        return runCatching { json.parseToJsonElement(array).jsonArray.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.map(::normaliseName).toSet() }.getOrDefault(emptySet())
    }

    fun catalogueCards(html: String, enrolledNames: Set<String>): List<Card> {
        val names = enrolledNames.map(::normaliseName).toSet()
        val doc = Jsoup.parse(html, ORIGIN)
        return doc.select("a.card--course[href]").mapNotNull { card ->
            val name = normaliseName(card.selectFirst(".card__name")?.text().orEmpty())
            if (name !in names) return@mapNotNull null
            val path = Regex("^/courses/([^/?#]+)$").matchEntire(card.attr("href")) ?: return@mapNotNull null
            Card(path.groupValues[1], safeUrl(card.attr("href")) ?: return@mapNotNull null,
                card.selectFirst("img[src]")?.attr("src")?.let(::safeUrl),
                card.selectFirst(".card__description")?.text().orEmpty(), emptySet())
        }.distinctBy { it.slug }
    }

    fun enrollments(root: JsonObject): List<Enrollment> = root.array("enrollments").mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        Enrollment(item.long("course_id") ?: return@mapNotNull null, item.long("id") ?: 0)
    }.distinctBy { it.courseId }

    fun completedLessonIds(root: JsonObject): Set<Long> = root.array("user_contents").mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        item.long("content_id")?.takeIf { item.string("completed_at").isNotBlank() }
    }.toSet()

    fun course(root: JsonObject, card: Card? = null, collections: List<String> = emptyList(), completed: Set<Long> = emptySet()): Course {
        val item = root.obj("course") ?: throw SourceException("The Academy returned an unsupported course response. Please refresh your library.")
        val id = item.long("id") ?: throw SourceException("Course identity is missing. Please refresh your library.")
        val slug = item.string("slug")
        if (slug.isBlank()) throw SourceException("Course address is missing. Please refresh your library.")
        val chapters = root.array("chapters").mapIndexedNotNull { index, element ->
            val c = element as? JsonObject ?: return@mapIndexedNotNull null
            Chapter(c.long("id") ?: return@mapIndexedNotNull null, plain(c.string("name")), c.int("position") ?: index)
        }.sortedBy { it.position }
        val lessons = root.array("contents").mapIndexedNotNull { index, element ->
            val c = element as? JsonObject ?: return@mapIndexedNotNull null
            if (c.bool("draft") == true) return@mapIndexedNotNull null
            val contentId = c.long("id") ?: return@mapIndexedNotNull null
            val typeName = c.string("contentable_type")
            val type = when (typeName) {
                "Lesson" -> LessonType.VIDEO
                "Audio" -> LessonType.AUDIO
                "HtmlItem" -> LessonType.TEXT
                "Quiz" -> LessonType.QUIZ
                else -> LessonType.EXTERNAL
            }
            val route = when (type) {
                LessonType.VIDEO -> "lessons"
                LessonType.AUDIO -> "audio"
                LessonType.TEXT -> "texts"
                LessonType.QUIZ -> "quizzes"
                LessonType.EXTERNAL -> when (typeName) { "Survey" -> "surveys"; "PdfLesson" -> "pdfs"; "FileItem" -> "downloads"; else -> "multimedia" }
            }
            val resourceId = c.long("contentable_id") ?: (c["contentable"] as? JsonPrimitive)?.longOrNull ?: contentId
            val lessonSlug = c.string("slug").ifBlank { contentId.toString() }
            Lesson(contentId, resourceId, id, c.long("chapter_id") ?: 0, plain(c.string("name")), type,
                c.int("position") ?: index, lessonSlug, "$ORIGIN/courses/take/$slug/$route/$lessonSlug",
                c.obj("meta_data")?.long("duration_in_seconds") ?: 0,
                accessible = c.bool("payment_required") != true && c.bool("is_released") != false && c.bool("under_construction") != true,
                prerequisite = c.bool("prerequisite") == true)
        }
        if (lessons.isEmpty() && root["contents"] !is JsonArray) throw SourceException("This course's curriculum could not be read. Please open the Academy website.")
        return Course(id, slug, plain(item.string("name")), card?.description.orEmpty(), card?.coverUrl,
            collections, chapters, lessons, completed.intersect(lessons.map { it.id }.toSet()))
    }

    fun content(lesson: Lesson, root: JsonObject): LessonContent = when (lesson.type) {
        LessonType.AUDIO -> {
            val audio = root.obj("audio") ?: unsupported()
            val html = sanitize(audio.string("html_description"))
            val url = safeUrl(audio.string("url")) ?: throw SourceException("This audio lesson has no playable source. Open the original lesson.")
            // Preserve the website's export-button setting separately from authorised app-private caching.
            // Direct progressive MP3 is the ordinary format verified in the enrolled browser player.
            val sourceDownload = audio.bool("downloadable") == true
            val isProtected = listOf("protected", "drm_protected", "encrypted").any { audio.bool(it) == true }
            val progressiveMp3 = runCatching { URI(url).path.substringAfterLast('.').equals("mp3", true) }.getOrDefault(false)
            val cacheable = !isProtected && (sourceDownload || progressiveMp3)
            val assets = htmlAssets(html).toMutableList()
            if (cacheable) assets += asset(url, AssetKind.AUDIO)
            LessonContent(lesson.id, html, audioUrl = url, assets = assets.distinctBy { it.id },
                audioDownloadable = cacheable, sourceAudioDownloadEnabled = sourceDownload)
        }
        LessonType.VIDEO -> {
            val video = root.obj("lesson") ?: unsupported()
            val html = sanitize(video.string("html_text"))
            val enabled = video.bool("downloadable") == true
            val download = safeUrl(video.string("download_url"))?.takeIf { enabled }
            val playback = download ?: safeUrl(video.string("video_url")) ?: lesson.sourceUrl
            LessonContent(lesson.id, html, videoUrl = playback, downloadableVideo = download != null,
                assets = (htmlAssets(html) + listOfNotNull(download?.let { asset(it, AssetKind.VIDEO) })).distinctBy { it.id }, sourceVideoDownloadEnabled = enabled)
        }
        LessonType.TEXT -> {
            val item = root.obj("html_item") ?: unsupported()
            val raw = item.string("html_text")
            val doc = Jsoup.parseBodyFragment(raw, ORIGIN)
            val soundboard = soundboard(doc)
            val assets = htmlAssets(sanitize(raw)).toMutableList()
            // Native soundboards replace only the media rows; accompanying teaching notes remain.
            if (soundboard.isNotEmpty()) {
                val captured = soundboard.flatMap { listOfNotNull(it.normalUrl, it.slowUrl) }.toSet()
                doc.select("audio, a[href$=.mp3], a[href*=.mp3?]").filter { audioSource(it) in captured }.forEach(Element::remove)
            }
            LessonContent(lesson.id, sanitize(doc.body().html()), soundboard = soundboard, assets = assets.distinctBy { it.id })
        }
        LessonType.QUIZ -> quizContent(lesson, root)
        LessonType.EXTERNAL -> {
            val external = root.obj("iframe")?.string("source_url")?.let(::safeUrl) ?: lesson.sourceUrl
            LessonContent(lesson.id, externalUrl = external)
        }
    }

    fun quizContent(lesson: Lesson, root: JsonObject): LessonContent {
        val quizObject = root.obj("quiz") ?: unsupported()
        val choiceObjects = root.array("choices").mapNotNull { it as? JsonObject }.associateBy { it.long("id") }
        val preferredOrder = quizObject.array("question_ids").mapNotNull { (it as? JsonPrimitive)?.longOrNull }
        val questionObjects = root.array("questions").mapNotNull { it as? JsonObject }
        val ordered = if (preferredOrder.isNotEmpty()) preferredOrder.mapNotNull { id -> questionObjects.find { it.long("id") == id } }
            else questionObjects.sortedBy { it.int("position") ?: 0 }
        var supported = ordered.isNotEmpty() && (preferredOrder.isEmpty() || ordered.size == preferredOrder.size)
        var practiceSupported = supported
        val assets = mutableListOf<AssetSpec>()
        val questions = ordered.mapNotNull { question ->
            val id = question.long("id") ?: return@mapNotNull null.also { supported = false }
            val display = question.string("display_type")
            if (display !in setOf("radio", "checkbox")) { supported = false; practiceSupported = false }
            val ids = question.array("choice_ids").mapNotNull { (it as? JsonPrimitive)?.longOrNull }
            val rawChoices = if (ids.isEmpty()) choiceObjects.values.filter { it.long("question_id") == id }.sortedBy { it.int("position") ?: 0 }
                else ids.mapNotNull(choiceObjects::get)
            if (rawChoices.isEmpty() || (ids.isNotEmpty() && ids.size != rawChoices.size)) { supported = false; practiceSupported = false }
            val choices = rawChoices.mapNotNull { choice ->
                val choiceId = choice.long("id") ?: return@mapNotNull null.also { supported = false }
                val credited = credit(choice["credited"])
                if (credited == null) supported = false
                val text = sanitize(choice.string("text"))
                assets += htmlAssets(text)
                QuizChoice(choiceId, text, credited)
            }
            if (choices.isEmpty() || choices.size != rawChoices.size) { supported = false; practiceSupported = false }
            if (display == "radio" && choices.count { it.correct == true } != 1) supported = false
            val prompt = sanitize(question.string("prompt"))
            val explanation = sanitize(question.string("text_explanation"))
            assets += htmlAssets(prompt)
            assets += htmlAssets(explanation)
            QuizQuestion(id, prompt, choices, explanation, display == "checkbox")
        }
        if (questions.size != ordered.size) { supported = false; practiceSupported = false }
        if (!practiceSupported) return LessonContent(lesson.id, externalUrl = lesson.sourceUrl)
        return LessonContent(lesson.id, quiz = Quiz(questions, supported, quizObject.int("passing_score")), assets = assets.distinctBy { it.id })
    }

    /** Credit values are plain booleans or the client format base64(<digits>true|false<digits>). */
    fun credit(value: JsonElement?): Boolean? {
        val text = (value as? JsonPrimitive)?.contentOrNull ?: return null
        if (text == "true") return true
        if (text == "false") return false
        val decoded = runCatching { String(Base64.getDecoder().decode(text), Charsets.UTF_8) }.getOrNull() ?: return null
        val match = Regex("^\\d*(true|false)\\d*$").matchEntire(decoded) ?: return null
        return match.groupValues[1] == "true"
    }

    fun soundboard(doc: Document): List<PhraseClip> {
        val phrases = mutableListOf<PhraseClip>()
        val captured = mutableSetOf<String>()
        for (row in doc.select("tr")) {
            val cells = row.select("td")
            if (cells.isEmpty()) continue
            val media = row.select("audio, a[href$=.mp3], a[href*=.mp3?]").mapNotNull(::audioSource).distinct()
            if (media.isEmpty()) continue
            val label = cells.firstOrNull { it.select("audio, a[href$=.mp3], a[href*=.mp3?]").isEmpty() }?.text()?.trim().orEmpty()
            val normal = media.firstOrNull { !isSlow(it) } ?: media.first()
            val slow = media.firstOrNull { isSlow(it) } ?: media.getOrNull(1)
            captured += listOfNotNull(normal, slow)
            phrases += PhraseClip("phrase:${digest(normal)}", label.ifBlank { "Phrase ${phrases.size + 1}" }, normal, slow?.takeIf { it != normal })
        }
        // Some lessons embed individual examples outside a table. Keep those playable as native clips.
        for (audio in doc.select("audio, a[href$=.mp3], a[href*=.mp3?]")) {
            val url = audioSource(audio) ?: continue
            if (url in captured) continue
            captured += url
            val label = audio.parent()?.text()?.replace(Regex("If you are reading this.*", RegexOption.IGNORE_CASE), "")?.trim().orEmpty()
            phrases += PhraseClip("phrase:${digest(url)}", label.take(100).ifBlank { "Audio example ${phrases.size + 1}" }, normalUrl = url)
        }
        return phrases.distinctBy { it.id }
    }

    fun sanitize(raw: String): String {
        val doc = Jsoup.parseBodyFragment(raw, ORIGIN)
        doc.select("script, style, iframe, object, embed, form, input, button, link, meta, base").remove()
        for (element in doc.select("[src]")) {
            val url = safeUrl(element.attr("src"))
            if (url != null) element.attr("src", url) else element.removeAttr("src")
        }
        doc.select("[srcset]").removeAttr("srcset")
        for (link in doc.select("a[href]")) {
            val href = link.attr("href")
            val url = safeUrl(href)
            if (url != null) link.attr("href", url)
            else if (href.startsWith("mailto:")) link.attr("href", href)
            else link.removeAttr("href")
        }
        // Retain simple teaching layout styles, but never network URLs or executable CSS.
        for (element in doc.select("[style]")) {
            val styles = element.attr("style").split(';').map(String::trim).filter { statement ->
                val property = statement.substringBefore(':').trim().lowercase()
                val value = statement.substringAfter(':', "").trim()
                property in setOf("color", "background-color", "font-weight", "font-style", "text-decoration", "text-align", "width", "height", "max-width", "font-size", "border", "border-color", "border-width", "vertical-align") &&
                    value.isNotBlank() && !Regex("url\\s*\\(|expression|javascript|@|[<>]", RegexOption.IGNORE_CASE).containsMatchIn(value)
            }
            if (styles.isEmpty()) element.removeAttr("style") else element.attr("style", styles.joinToString(";"))
        }
        val safe = Safelist.relaxed().addTags("audio", "source", "video", "span", "div", "figure", "figcaption")
            .addAttributes(":all", "style")
            .addAttributes("audio", "src", "controls", "preload")
            .addAttributes("video", "src", "controls", "preload", "poster")
            .addAttributes("source", "src", "type")
            .addAttributes("img", "src", "alt", "width", "height")
            .addProtocols("audio", "src", "https").addProtocols("source", "src", "https")
            .addProtocols("video", "src", "https").addProtocols("video", "poster", "https")
        return Jsoup.clean(doc.body().html(), ORIGIN, safe, Document.OutputSettings().prettyPrint(false))
    }

    fun htmlAssets(html: String): List<AssetSpec> {
        val doc = Jsoup.parseBodyFragment(html, ORIGIN)
        val assets = mutableListOf<AssetSpec>()
        for (image in doc.select("img[src], video[poster]")) {
            val url = safeUrl(if (image.tagName() == "video") image.attr("poster") else image.attr("src")) ?: continue
            assets += asset(url, AssetKind.IMAGE)
        }
        for (audio in doc.select("audio")) audioSource(audio)?.let { assets += asset(it, AssetKind.AUDIO) }
        // Inline video does not carry download permission; keep it online unless explicitly enabled by lesson metadata.
        return assets.distinctBy { it.id }
    }

    fun safeUrl(value: String): String? {
        if (value.isBlank()) return null
        return runCatching {
            val resolved = URI(ORIGIN + "/").resolve(value.trim().replace(" ", "%20"))
            if (resolved.scheme !in setOf("https", "http") || resolved.host.isNullOrBlank() || resolved.userInfo != null) return null
            val host = resolved.host.lowercase()
            if (host == "localhost" || host.endsWith(".localhost") || host == "0.0.0.0" || host == "::1" ||
                host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("169.254.") ||
                Regex("172\\.(1[6-9]|2\\d|3[01])\\..*").matches(host)) return null
            val secure = if (resolved.scheme == "http") "https" + resolved.toASCIIString().removePrefix("http") else resolved.toASCIIString()
            secure.substringBefore('#')
        }.getOrNull()
    }

    fun asset(url: String, kind: AssetKind): AssetSpec = AssetSpec("${kind.name.lowercase()}:${digest(url)}", url, kind)
    fun parseObject(text: String): JsonObject = try { json.parseToJsonElement(text).jsonObject } catch (_: Exception) {
        throw SourceException("The Academy response could not be read. Refresh the library or open the original lesson.")
    }
    private fun audioSource(element: Element): String? = when (element.tagName()) {
        "a" -> safeUrl(element.attr("href"))
        else -> safeUrl(element.attr("src")) ?: element.selectFirst("source[src]")?.let { safeUrl(it.attr("src")) }
    }
    private fun isSlow(url: String) = Regex("slow|slomo|slow.motion", RegexOption.IGNORE_CASE).containsMatchIn(url)
    private fun plain(value: String): String = Jsoup.parseBodyFragment(value).text()
    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun unsupported(): Nothing = throw SourceException("This lesson format is not supported yet. Open the original lesson online.")
    private fun normaliseName(value: String) = value.trim().replace(Regex("\\s+"), " ").lowercase()
    private fun balancedObject(text: String, offset: Int): String? = balancedJson(text, offset, '{', '}')
    private fun balancedJson(text: String, offset: Int, opening: Char, closing: Char): String? {
        var start = offset
        while (start < text.length && text[start].isWhitespace()) start++
        if (start >= text.length || text[start] != opening) return null
        var depth = 0; var quoted = false; var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (quoted) {
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false
            } else when (c) { '"' -> quoted = true; opening -> depth++; closing -> { depth--; if (depth == 0) return text.substring(start, i + 1) } }
        }
        return null
    }
}

internal fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())
