package com.rachelenglish.companion.data.download

import com.rachelenglish.companion.domain.AssetKind
import com.rachelenglish.companion.domain.AssetSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Properties

class HttpAssetTransferTest {
    private lateinit var server: MockWebServer
    private lateinit var directory: File
    @Before fun setup() {
        server = MockWebServer().apply { start() }
        directory = Files.createTempDirectory("asset-transfer-").toFile()
    }
    @After fun cleanup() { server.shutdown(); directory.deleteRecursively() }
    private fun asset(size: Long? = null) = AssetSpec("test-audio", server.url("/audio").toString(), AssetKind.AUDIO, sizeBytes = size)
    private fun partial(bytes: String, total: Long, validator: String = "\"v1\"") {
        val key = DownloadPlanner.stableKey("test-audio")
        File(directory, "$key.part").writeText(bytes)
        File(directory, "$key.properties").outputStream().use { out ->
            Properties().apply { setProperty("validator", validator); setProperty("total", total.toString()) }.store(out, null)
        }
    }

    @Test fun fullGetPublishesOnlyCompleteFileAndDigest() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "audio/mpeg").setBody("audio-bytes"))
        val result = HttpAssetTransfer(directory).download(asset(11))
        assertEquals("audio-bytes", result.file.readText())
        assertEquals(11L, result.bytes)
        assertEquals(HttpAssetTransfer.sha256(result.file), result.sha256)
        assertEquals("GET", server.takeRequest().method)
        assertFalse(directory.listFiles().orEmpty().any { it.extension == "part" })
    }

    @Test fun ignoredRangeRestartsInsteadOfAppending() = runBlocking {
        partial("abc", 6)
        server.enqueue(MockResponse().setHeader("ETag", "\"v2\"").setBody("uvwxyz"))
        val result = HttpAssetTransfer(directory).download(asset(6))
        assertEquals("uvwxyz", result.file.readText())
        assertEquals("bytes=3-", server.takeRequest().getHeader("Range"))
    }

    @Test fun restartingReclaimsOldPartialBeforeCheckingQuota() = runBlocking {
        partial("abc", 6)
        server.enqueue(MockResponse().setHeader("ETag", "\"v2\"").setBody("uvwxyz"))
        val result = HttpAssetTransfer(directory).download(asset(6), checkCapacity = { additional ->
            val occupied = directory.listFiles().orEmpty().filter { it.extension == "part" }.sumOf { it.length() }
            if (occupied + additional > 6) throw StorageLimitException("full")
        })
        assertEquals("uvwxyz", result.file.readText())
    }

    @Test fun cancellingRestartBeforeFirstByteCannotRelabelOldPartial() = runBlocking {
        partial("abc", 6)
        server.enqueue(MockResponse().setHeader("ETag", "\"v2\"").setBody("UVWXYZ"))
        val error = runCatching {
            HttpAssetTransfer(directory).download(asset(6), onProgress = { throw CancellationException("pause before reading") })
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(0L, File(directory, "${DownloadPlanner.stableKey("test-audio")}.part").length())
        server.enqueue(MockResponse().setHeader("ETag", "\"v2\"").setBody("UVWXYZ"))
        val result = HttpAssetTransfer(directory).download(asset(6))
        assertEquals("UVWXYZ", result.file.readText())
        assertEquals("bytes=3-", server.takeRequest().getHeader("Range"))
        assertNull(server.takeRequest().getHeader("Range"))
    }

    @Test fun publishedFileCanBeRecoveredAfterCrashBeforeRepositoryRegistration() = runBlocking {
        server.enqueue(MockResponse().setBody("complete-audio"))
        val first = HttpAssetTransfer(directory).download(asset())
        // A new instance simulates a process restart with no in-memory transfer result.
        val recovered = HttpAssetTransfer(directory).download(asset())
        assertEquals(first.sha256, recovered.sha256)
        assertEquals(first.file.path, recovered.file.path)
        assertEquals(1, server.requestCount)
    }

    @Test fun recoveryRejectsSameLengthCorruptionBeforeRedownloading() = runBlocking {
        server.enqueue(MockResponse().setBody("original"))
        val first = HttpAssetTransfer(directory).download(asset())
        first.file.writeText("modified")
        server.enqueue(MockResponse().setBody("repaired"))
        val repaired = HttpAssetTransfer(directory).download(asset())
        assertEquals("repaired", repaired.file.readText())
        assertEquals(2, server.requestCount)
    }

    @Test fun matchingRangeAppendsAtValidatedOffset() = runBlocking {
        partial("abc", 6)
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 3-5/6").setHeader("ETag", "\"v1\"").setBody("def"))
        val result = HttpAssetTransfer(directory).download(asset(6))
        assertEquals("abcdef", result.file.readText())
        val request = server.takeRequest()
        assertEquals("bytes=3-", request.getHeader("Range"))
        assertEquals("\"v1\"", request.getHeader("If-Range"))
    }

    @Test fun invalidRangeNeverPublishesReadyFile() = runBlocking {
        partial("abc", 6)
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 2-4/6").setBody("def"))
        val error = runCatching { HttpAssetTransfer(directory).download(asset()) }.exceptionOrNull()
        assertNotNull(error)
        assertFalse(directory.listFiles().orEmpty().any { it.extension == "asset" })
    }

    @Test fun changedValidatorForcesFreshRequest() = runBlocking {
        partial("abc", 6)
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 3-5/6").setHeader("ETag", "\"v2\"").setBody("XYZ"))
        server.enqueue(MockResponse().setHeader("ETag", "\"v2\"").setBody("UVWXYZ"))
        val result = HttpAssetTransfer(directory).download(asset(6))
        assertEquals("UVWXYZ", result.file.readText())
        assertNotNull(server.takeRequest().getHeader("Range"))
        assertNull(server.takeRequest().getHeader("Range"))
    }

    @Test fun cancellationPreservesPartialBytesAndNeverPublishes() = runBlocking {
        server.enqueue(MockResponse().setHeader("ETag", "\"v1\"").setBody("a".repeat(200_000)))
        val error = runCatching {
            HttpAssetTransfer(directory).download(asset(), onProgress = { if (it.bytes > 0) throw CancellationException("pause") })
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertTrue(directory.listFiles().orEmpty().any { it.extension == "part" && it.length() > 0 })
        assertFalse(directory.listFiles().orEmpty().any { it.extension == "asset" })
    }

    @Test fun quotaFailureDoesNotPublishPartialPackage() = runBlocking {
        server.enqueue(MockResponse().setBody("large-file"))
        val error = runCatching {
            HttpAssetTransfer(directory).download(asset(), checkCapacity = { throw StorageLimitException("full") })
        }.exceptionOrNull()
        assertTrue(error is StorageLimitException)
        assertFalse(directory.listFiles().orEmpty().any { it.extension == "asset" })
    }

    @Test fun htmlAccessPageIsNotAcceptedAsAudio() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Please sign in</html>"))
        assertNotNull(runCatching { HttpAssetTransfer(directory).download(asset()) }.exceptionOrNull())
        assertFalse(directory.listFiles().orEmpty().any { it.extension == "asset" })
    }

    @Test fun redirectsRecomputeCookiesInsteadOfForwardingCredentials() = runBlocking {
        val second = MockWebServer().apply { start() }
        try {
            second.enqueue(MockResponse().setBody("audio"))
            val destination = second.url("/final").newBuilder().host("127.0.0.1").build()
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", destination.toString()))
            HttpAssetTransfer(directory, cookieForUrl = { if (it.host == "localhost") "session=synthetic" else null }).download(asset())
            assertEquals("session=synthetic", server.takeRequest().getHeader("Cookie"))
            assertNull(second.takeRequest().getHeader("Cookie"))
        } finally { second.shutdown() }
    }

    @Test fun rangeParsingRejectsInvalidOrUnknownBoundaries() {
        assertEquals(Triple(0L, 99L, 100L), HttpAssetTransfer.parseContentRange("bytes 0-99/100"))
        assertNull(HttpAssetTransfer.parseContentRange("bytes 5-2/100"))
        assertNull(HttpAssetTransfer.parseContentRange("bytes 0-100/100"))
        assertNull(HttpAssetTransfer.parseContentRange("bytes 0-99/*"))
    }
}
