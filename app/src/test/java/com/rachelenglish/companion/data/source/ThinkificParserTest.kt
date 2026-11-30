package com.rachelenglish.companion.data.source

import com.rachelenglish.companion.domain.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class ThinkificParserTest {
    @Test fun extraAudioInASoundboardRowStillHasPlaybackControlsAndDownloadAssets() {
        val content = ThinkificParser.content(lesson(LessonType.TEXT), obj("""{"html_item":{"html_text":"<table><tr><td>Practice</td><td><audio src='https://media.example.test/normal.mp3'></audio><audio src='https://media.example.test/slow.mp3'></audio><a href='https://media.example.test/extra.mp3'>Extra example</a></td></tr></table>"}}"""))
        val expected = setOf("normal.mp3", "slow.mp3", "extra.mp3")
        assertEquals(expected, content.soundboard.flatMap { listOfNotNull(it.normalUrl, it.slowUrl) }.map { it.substringAfterLast('/') }.toSet())
        assertEquals(expected, com.rachelenglish.companion.data.download.DownloadPlanner.assets(content, false).map { it.url.substringAfterLast('/') }.toSet())
        assertFalse(content.html.contains("<audio"))
    }

    @Test fun standaloneMp3LinksRemainPlayableBesideEmbeddedSoundboards() {
        val content = ThinkificParser.content(lesson(LessonType.TEXT), obj("""{"html_item":{"html_text":"<p>Listen <audio src='https://media.example.test/example.mp3'></audio></p><p><a href='https://media.example.test/extra.mp3?token=one'>Extra practice</a></p>"}}"""))
        assertEquals(setOf("https://media.example.test/example.mp3", "https://media.example.test/extra.mp3?token=one"), content.soundboard.map { it.normalUrl }.toSet())
        assertTrue(com.rachelenglish.companion.data.download.DownloadPlanner.assets(content, false).any { it.url.endsWith("extra.mp3?token=one") })
    }

    private val parser = ThinkificParser
    private fun obj(value: String) = parser.parseObject(value)
    private fun lesson(type: LessonType) = Lesson(11, 91, 7, 5, "Practice", type, 0, "11-practice", "${ThinkificParser.ORIGIN}/courses/take/synthetic/texts/11-practice")

    @Test fun studentIdentityUsesStableTenantAndUserRatherThanEmail() {
        val student = parser.student("<script>window.Thinkific.current_user = {\"id\":42,\"tenant_id\":9,\"first_name\":\"A } student\",\"email\":\"unused@example.test\"}; window.Thinkific.current_user.roles=[];</script>")
        assertEquals("thinkific:9:42", student.accountId)
        assertEquals("A } student", student.name)
    }

    @Test fun missingAuthenticationIsNotAnEmptySuccessfulLibrary() {
        try {
            parser.student("<script>window.Thinkific.current_user = null;</script>")
            fail("Missing user must require authentication")
        } catch (error: SourceException) { assertTrue(error.authenticationRequired) }
    }

    @Test fun coursePreservesResourceIdentityOrderAndRestrictions() {
        val course = parser.course(obj("""{
          "course":{"id":7,"slug":"Unit5","name":"Unit Five"},
          "chapters":[{"id":5,"name":"Part 2","position":1},{"id":4,"name":"Part 1","position":0}],
          "contents":[
            {"id":11,"contentable_id":91,"contentable_type":"Audio","name":"Exercise","chapter_id":5,"position":2,"slug":"11-exercise","is_released":true},
            {"id":12,"contentable_id":92,"contentable_type":"Iframe","name":"Form","chapter_id":4,"position":0,"slug":"12-form","payment_required":true},
            {"id":13,"contentable_id":93,"contentable_type":"Lesson","name":"Draft","draft":true}]
        }"""), completed=setOf(11,999))
        assertEquals("Unit5", course.slug)
        assertEquals(listOf(4L,5L), course.chapters.map { it.id })
        assertEquals(91L, course.lessons.first().resourceId)
        assertEquals(11L, course.lessons.first().id)
        assertEquals(listOf(12L,11L), course.orderedLessons().map { it.id })
        assertFalse(course.lessons.last().accessible)
        assertEquals(LessonType.EXTERNAL, course.lessons.last().type)
        assertEquals(setOf(11L), course.remoteCompletedIds)
        assertTrue(course.lessons.last().sourceUrl.contains("/multimedia/12-form"))
    }

    @Test fun onlyCompletedRemoteRecordsCountAsCompletion() {
        val root = obj("""{"user_contents":[{"content_id":1,"completed_at":null},{"content_id":2,"completed_at":"2026-01-01"},{"content_id":3,"viewed_at":"2026-01-01"}]}""")
        assertEquals(setOf(2L), parser.completedLessonIds(root))
    }

    @Test fun courseCardsRespectThemeCollectionMetadata() {
        val cards = parser.cards("""<div class="course-card" data-collections="100 200"><div class="rbt-card"><img src="//cdn.example.test/cover.jpg"><p>A real source description</p><a href="/courses/take/Unit5/audio/11-exercise">Resume</a></div></div>""")
        assertEquals(1, cards.size)
        assertEquals("Unit5", cards.first().slug)
        assertEquals(setOf("100","200"), cards.first().collectionIds)
        assertEquals("https://cdn.example.test/cover.jpg", cards.first().coverUrl)
    }

    @Test fun soundboardPairsOriginalNormalAndSlowAssetsAndAvoidsDuplicateHtmlPlayer() {
        val root = obj("""{"html_item":{"html_text":"<p>Teaching notes.</p><table><tr><th>Phrase</th><th>Audio</th><th>Slow</th></tr><tr><td>Sample phrase</td><td><audio src='https://media.example.test/phrase.mp3'></audio></td><td><audio><source src='https://media.example.test/phrase-slow.mp3'></audio></td></tr></table><img src='/illustration.png'>"}}""")
        val content = parser.content(lesson(LessonType.TEXT), root)
        assertEquals(1, content.soundboard.size)
        assertEquals("Sample phrase", content.soundboard.first().label)
        assertEquals("https://media.example.test/phrase-slow.mp3", content.soundboard.first().slowUrl)
        assertEquals(2, content.assets.count { it.kind == AssetKind.AUDIO })
        assertEquals(1, content.assets.count { it.kind == AssetKind.IMAGE })
        assertTrue(content.html.contains("Teaching notes"))
        assertFalse(content.html.contains("<audio"))
        assertTrue(content.html.contains("<table"))
    }

    @Test fun sanitizationRetainsTeachingMediaWithoutScriptsOrExternalCss() {
        val html = parser.sanitize("""<p onclick="steal()" style="color:#123456;background-image:url(https://bad.example/pixel)">Teaching text</p><script>bad()</script><iframe src="https://bad.example/frame"></iframe><audio src="/clip.mp3" controls></audio><img src="javascript:bad()"><a href="javascript:bad()">Click</a>""")
        assertTrue(html.contains("Teaching text"))
        assertTrue(html.contains("color:#123456"))
        assertTrue(html.contains("https://www.rachelsenglishacademy.com/clip.mp3"))
        assertFalse(html.contains("onclick"))
        assertFalse(html.contains("<script"))
        assertFalse(html.contains("<iframe"))
        assertFalse(html.contains("javascript:"))
        assertFalse(html.contains("bad.example"))
    }

    @Test fun soundboardsPreserveTeachingNotesAndImagesInsideTheSameTable() {
        val root = obj("""{"html_item":{"html_text":"<table><tr><td>Remember this pronunciation.</td><td><img src='https://media.example.test/note.png'></td></tr><tr><td>Sample phrase</td><td><audio src='https://media.example.test/phrase.mp3'></audio><p>Repeat three times.</p></td></tr></table>"}}""")
        val content = parser.content(lesson(LessonType.TEXT), root)
        assertEquals(1, content.soundboard.size)
        assertTrue(content.html.contains("Remember this pronunciation."))
        assertTrue(content.html.contains("Repeat three times."))
        assertTrue(content.html.contains("note.png"))
        assertFalse(content.html.contains("<audio"))
    }

    @Test fun websiteExportFlagsAreSeparateFromOrdinaryPrivatePlaybackCapability() {
        val audio = parser.content(lesson(LessonType.AUDIO), obj("""{"audio":{"url":"https://media.example.test/audio.mp3","downloadable":false,"html_description":"<p>Notes</p>"}}"""))
        assertNotNull(audio.audioUrl)
        assertTrue(audio.audioDownloadable)
        assertFalse(audio.sourceAudioDownloadEnabled)
        assertTrue(audio.assets.any { it.kind == AssetKind.AUDIO && it.url == audio.audioUrl })
        val video = parser.content(lesson(LessonType.VIDEO), obj("""{"lesson":{"video_url":"/player/11","downloadable":false,"download_url":"https://media.example.test/exposed.mp4","html_text":"<p>Notes</p>"}}"""))
        assertFalse(video.downloadableVideo)
        assertTrue(video.assets.none { it.kind == AssetKind.VIDEO })
        assertEquals("${ThinkificParser.ORIGIN}/player/11", video.videoUrl)
    }

    @Test fun enabledMediaProducesActualDownloadAsset() {
        val audio = parser.content(lesson(LessonType.AUDIO), obj("""{"audio":{"url":"https://media.example.test/audio.mp3","downloadable":true}}"""))
        assertEquals(audio.audioUrl, audio.assets.single().url)
        assertTrue(audio.sourceAudioDownloadEnabled)
        val video = parser.content(lesson(LessonType.VIDEO), obj("""{"lesson":{"video_url":"/player/11","downloadable":true,"download_url":"https://media.example.test/approved.mp4"}}"""))
        assertTrue(video.downloadableVideo)
        assertEquals("https://media.example.test/approved.mp4", video.assets.single().url)
    }

    @Test fun unknownOrExplicitlyProtectedAudioDoesNotClaimPrivateOfflineCapability() {
        val unknown = parser.content(lesson(LessonType.AUDIO), obj("""{"audio":{"url":"https://media.example.test/stream.m3u8","downloadable":false}}"""))
        assertFalse(unknown.audioDownloadable)
        assertTrue(unknown.assets.none { it.kind == AssetKind.AUDIO })
        val protectedContent = parser.content(lesson(LessonType.AUDIO), obj("""{"audio":{"url":"https://media.example.test/encoded.mp3","downloadable":false,"protected":true}}"""))
        assertFalse(protectedContent.audioDownloadable)
        assertTrue(protectedContent.assets.none { it.kind == AssetKind.AUDIO })
    }

    @Test fun creditDecodingAcceptsOnlyVerifiedUnambiguousFormat() {
        val encoded = Base64.getEncoder().encodeToString("7true99".toByteArray())
        assertEquals(true, parser.credit(JsonPrimitive(encoded)))
        assertEquals(false, parser.credit(JsonPrimitive(false)))
        assertNull(parser.credit(JsonPrimitive(Base64.getEncoder().encodeToString("maybe true".toByteArray()))))
        assertNull(parser.credit(JsonPrimitive("unexpected")))
    }

    @Test fun quizRetainsQuestionOrderAndIncludesAudioInAllChoiceDependencies() {
        val root = obj("""{
          "quiz":{"question_ids":[21],"passing_score":80},
          "questions":[{"id":21,"display_type":"radio","prompt":"<audio src='https://media.example.test/prompt.mp3'></audio>","choice_ids":[32,31],"text_explanation":"<img src='https://media.example.test/explain.png'>"}],
          "choices":[{"id":31,"text":"Wrong","credited":"false"},{"id":32,"text":"<audio src='https://media.example.test/choice.mp3'></audio>","credited":"true"}]
        }""")
        val content = parser.content(lesson(LessonType.QUIZ), root)
        assertTrue(content.quiz!!.gradingSupported)
        assertEquals(listOf(32L,31L), content.quiz!!.questions.single().choices.map { it.id })
        assertEquals(2, content.assets.count { it.kind == AssetKind.AUDIO })
        assertEquals(1, content.assets.count { it.kind == AssetKind.IMAGE })
        assertTrue(content.quiz!!.questions.single().promptHtml.contains("<audio"))
    }

    @Test fun unknownQuizTypeOrCreditCannotClaimLocalGrade() {
        val content = parser.content(lesson(LessonType.QUIZ), obj("""{"quiz":{"question_ids":[21]},"questions":[{"id":21,"display_type":"essay","prompt":"Say something","choice_ids":[31]}],"choices":[{"id":31,"text":"Anything","credited":"unknown"}]}"""))
        assertNull(content.quiz)
        assertEquals(lesson(LessonType.QUIZ).sourceUrl, content.externalUrl)
    }

    @Test fun knownChoiceQuizWithUnknownCreditPreservesPracticeWithoutClaimingGrade() {
        val content = parser.content(lesson(LessonType.QUIZ), obj("""{"quiz":{"question_ids":[21]},"questions":[{"id":21,"display_type":"radio","prompt":"Choose","choice_ids":[31]}],"choices":[{"id":31,"text":"Answer","credited":"unknown"}]}"""))
        assertNotNull(content.quiz)
        assertFalse(content.quiz!!.gradingSupported)
    }

    @Test fun catalogueDiscoveryMatchesOnlyActuallyEnrolledCourseNames() {
        val names = parser.enrolledCourseNames("""<script>var traits = {'Courses': ["Resource Library", "Stress 1:  Overview"]};</script>""")
        val cards = parser.catalogueCards("""<a class="card--course" href="/courses/resources"><h3 class="card__name">Resource Library</h3></a><a class="card--course" href="/courses/stress"><h3 class="card__name">Stress 1: Overview</h3></a><a class="card--course" href="/courses/not-enrolled"><h3 class="card__name">Unrelated course</h3></a>""", names)
        assertEquals(listOf("resources", "stress"), cards.map { it.slug })
    }

    @Test fun unsafeMediaAddressesAreRejectedAndHttpsUpgradePreservesEscapedPaths() {
        assertNull(parser.safeUrl("file:///etc/passwd"))
        assertNull(parser.safeUrl("http://127.0.0.1/private"))
        assertNull(parser.safeUrl("https://user:password@example.test/clip"))
        assertEquals("https://media.example.test/a%20b.mp3", parser.safeUrl("http://media.example.test/a%20b.mp3"))
    }
}
