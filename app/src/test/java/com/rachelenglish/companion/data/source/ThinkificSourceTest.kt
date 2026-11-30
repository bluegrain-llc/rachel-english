package com.rachelenglish.companion.data.source

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicReference

class ThinkificSourceTest {
    @Test fun switchingBrowserAccountsDuringImportCannotMixIdentityAndProgress() = runBlocking {
        val browser = AtomicReference("account-a")
        val headers = Collections.synchronizedList(mutableListOf<String>())
        val cookies = SessionCookies(browser::get, browser::set, { browser.set("") })
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val cookie = request.header("Cookie").orEmpty()
            headers += cookie
            val student = if (cookie == "account-a") 1 else 2
            val body = when (request.url.encodedPath) {
                "/enrollments" -> {
                    if (request.url.query == null) browser.set("account-b")
                    """<script>window.Thinkific.current_user = {"id":$student,"tenant_id":9};</script>
                        <div class="course-card"><a href="/courses/take/shared/texts/100-reading">Shared course</a></div>"""
                }
                "/api/course_player/v2/enrollments" -> """{"enrollments":[{"id":1,"course_id":7}],"user_contents":[{"content_id":100,"completed_at":${if (student == 2) "\"2026-11-30\"" else "null"}}]}"""
                "/api/course_player/v2/courses/shared" -> """{"course":{"id":7,"slug":"shared","name":"Shared"},"contents":[{"id":100,"contentable_id":100,"contentable_type":"HtmlItem","name":"Reading","slug":"100-reading"}]}"""
                else -> error("Unexpected request: ${request.url}")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("text/html".toMediaType())).build()
        }.build()
        val source = ThinkificSource(client, "synthetic-test", cookies)
        val first = source.loadLibrary()
        assertEquals("thinkific:9:1", first.accountId)
        assertTrue(first.courses.single().remoteCompletedIds.isEmpty())
        assertTrue(headers.all { it == "account-a" })
        headers.clear()
        val second = source.loadLibrary()
        assertEquals("thinkific:9:2", second.accountId)
        assertEquals(setOf(100L), second.courses.single().remoteCompletedIds)
        assertTrue(headers.all { it == "account-b" })
    }
}
