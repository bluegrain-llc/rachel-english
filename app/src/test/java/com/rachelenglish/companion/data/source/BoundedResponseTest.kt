package com.rachelenglish.companion.data.source

import okhttp3.MediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.*
import org.junit.Test

class BoundedResponseTest {
    @Test fun unknownLengthResponseStopsReadingAtTheLimit() {
        var consumed = 0L
        val input = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long {
                val count = minOf(byteCount, 10_000_000L - consumed)
                if (count == 0L) return -1
                sink.write(ByteArray(count.toInt()))
                consumed += count
                return count
            }
            override fun timeout() = Timeout.NONE
            override fun close() {}
        }.buffer()
        val body = object : ResponseBody() {
            override fun contentType(): MediaType? = null
            override fun contentLength() = -1L
            override fun source() = input
        }
        body.use {
            assertTrue(runCatching { it.readLimitedText(1024) }.exceptionOrNull() is SourceException)
            assertTrue("Read $consumed bytes", consumed <= 1024 + 8192)
        }
    }

    @Test fun exactLimitIsAcceptedAndUtf8IsCountedInBytes() {
        "abcd".toResponseBody().use { assertEquals("abcd", it.readLimitedText(4)) }
        "ééé".toResponseBody().use {
            assertTrue(runCatching { it.readLimitedText(4) }.exceptionOrNull() is SourceException)
        }
    }
}
