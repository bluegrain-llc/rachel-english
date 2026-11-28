package com.rachelenglish.companion.data.source

import org.junit.Assert.*
import org.junit.Test

class WistiaVideoResolverTest {
    private val resolver = WistiaVideoResolver
    private val assets = """[
      {"type":"original","ext":"mp4","public":true,"status":2,"width":3840,"height":2160,"size":999999999,"url":"https://media.example.test/master.mp4"},
      {"type":"mp4_video","ext":"mp4","public":true,"status":2,"width":640,"height":360,"size":3000000,"url":"https://media.example.test/small.mp4"},
      {"type":"hd_mp4_video","ext":"mp4","public":true,"status":2,"width":1280,"height":720,"size":8000000,"url":"https://media.example.test/useful.mp4"},
      {"type":"hd_mp4_video","ext":"mp4","public":true,"status":2,"width":1920,"height":1080,"size":22000000,"url":"https://media.example.test/large.mp4"}
    ]"""

    @Test fun choosesUsefulOrdinaryMp4WithoutDownloadingHugeOriginal() {
        val result = resolver.resolve("callback({\"media\":{\"protected\":false,\"assets\":$assets,\"captions\":[{\"language\":\"eng\",\"text\":\"An unaligned transcript\"}]}});")
        assertEquals("https://media.example.test/useful.mp4", result!!.url)
        assertEquals(720, result.height)
        assertEquals(8000000L, result.sizeBytes)
        assertEquals(listOf("eng"), result.captionLanguages)
    }

    @Test fun protectedOrUnknownProtectionDoesNotProduceCacheSource() {
        assertNull(resolver.resolve("{\"media\":{\"protected\":true,\"assets\":$assets}}"))
        assertNull(resolver.resolve("{\"media\":{\"assets\":$assets}}"))
    }

    @Test fun privateOrUnfinishedVariantsAreNotAccepted() {
        assertNull(resolver.resolve("""{"media":{"protected":false,"assets":[{"type":"mp4_video","ext":"mp4","public":false,"status":2,"width":640,"height":360,"url":"https://media.example.test/private.mp4"},{"type":"mp4_video","ext":"mp4","public":true,"status":1,"width":640,"height":360,"url":"https://media.example.test/unfinished.mp4"}]}}"""))
    }

    @Test fun trustedMetadataScriptIsSelectedWithoutExecutingScripts() {
        val result = resolver.metadataScript("""<script src="https://bad.example/embed/medias/fake123.jsonp"></script><script>doSomething()</script><script src="https://fast.wistia.com/embed/medias/synthetic123.jsonp"></script>""")
        assertEquals("https://fast.wistia.com/embed/medias/synthetic123.jsonp", result)
        assertNull(resolver.metadataScript("<script src='https://fast.wistia.com/unrelated.js'></script>"))
    }

    @Test fun captionEndpointUsesOnlyDeclaredSafeLanguageAndKnownMediaPath() {
        assertEquals("https://fast.wistia.com/embed/captions/synthetic123.vtt?language=eng", resolver.captionUrl("https://fast.wistia.com/embed/medias/synthetic123.jsonp", "eng"))
        assertNull(resolver.captionUrl("https://evil.example/embed/medias/synthetic123.jsonp", "eng"))
        assertNull(resolver.captionUrl("https://fast.wistia.com/embed/medias/synthetic123.jsonp", "../../private"))
    }

    @Test fun plainTranscriptDoesNotBecomeInventedTimedCaptions() {
        assertFalse(resolver.isTimedCaption("A plain transcript without timing."))
        assertFalse(resolver.isTimedCaption("WEBVTT\n\nNo timed cues"))
        assertTrue(resolver.isTimedCaption("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nA sample cue\n"))
    }

    @Test fun lowestAvailableHeightIsUsedWhenAllPublicVariantsExceed720p() {
        val result = resolver.resolve("""{"media":{"protected":false,"assets":[{"type":"hd_mp4_video","ext":"mp4","public":true,"status":2,"width":1920,"height":1080,"size":20000000,"url":"https://media.example.test/1080.mp4"},{"type":"hd_mp4_video","ext":"mp4","public":true,"status":2,"width":2560,"height":1440,"size":50000000,"url":"https://media.example.test/1440.mp4"}]}}""")
        assertEquals(1080, result!!.height)
    }
}
