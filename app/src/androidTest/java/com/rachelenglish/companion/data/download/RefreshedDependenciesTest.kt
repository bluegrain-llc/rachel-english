package com.rachelenglish.companion.data.download

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rachelenglish.companion.data.AcademyRepository
import com.rachelenglish.companion.data.source.AcademySource
import com.rachelenglish.companion.data.source.ThinkificParser
import com.rachelenglish.companion.domain.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RefreshedDependenciesTest {
    @Test fun refreshingExpiredSlowClipAlsoDownloadsTheRotatedNormalClipBeforeReady() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val account = "rotated-dependencies-${UUID.randomUUID()}"
        val database = "$account.db"
        var contentLoads = 0
        val source = object : AcademySource {
            override fun hasSession() = true
            override suspend fun loadLibrary() = Library(account, "Synthetic student", listOf(
                Course(1, "test", "Test", lessons = listOf(
                    Lesson(10, 10, 1, 1, "Soundboard", LessonType.TEXT, 0, "10-board", "https://example.test/lesson"),
                )),
            ))
            override suspend fun loadContent(lesson: Lesson): LessonContent {
                val version = if (contentLoads++ == 0) "old" else "new"
                val normal = "https://example.test/$version-normal.mp3"
                val slow = "https://example.test/$version-slow.mp3"
                return LessonContent(10, soundboard = listOf(PhraseClip("phrase", "Practice", normal, slow)),
                    assets = listOf(normal, slow).map { ThinkificParser.asset(it, AssetKind.AUDIO) })
            }
        }
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            requests += path
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (path == "/old-slow.mp3") 403 else 200).message("Synthetic")
                .body("synthetic audio bytes".toResponseBody()).build()
        }.build()
        val repository = AcademyRepository(context, source, database)
        val directory = File(context.filesDir, "downloads/${DownloadPlanner.stableKey(account)}")
        try {
            repository.initialise(); repository.refresh()
            repository.updateLocal { it.copy(wifiOnly = false, downloads = listOf(DownloadTask("test-plan", 1, listOf(10)))) }
            val downloads = CourseDownloads(context, repository) { HttpAssetTransfer(it, client) }
            assertEquals(DownloadOutcome.RETRY, downloads.perform("test-plan", account, 0))
            assertNotEquals(DownloadStatus.READY, repository.state.value.local.downloads.single().status)
            assertNull(repository.localFile("https://example.test/new-normal.mp3"))
            assertEquals(DownloadOutcome.COMPLETE, downloads.perform("test-plan", account, 1))
            assertEquals(DownloadStatus.READY, repository.state.value.local.downloads.single().status)
            assertFalse(DownloadPlanner.hasMissingDependencies(repository.state.value.local.downloads.single(), repository.state.value))
            assertNotNull(repository.localFile("https://example.test/new-normal.mp3"))
            assertNotNull(repository.localFile("https://example.test/new-slow.mp3"))
            assertEquals(listOf("/old-normal.mp3", "/old-slow.mp3", "/new-slow.mp3", "/new-normal.mp3"), requests)
        } finally {
            repository.close(); context.deleteDatabase(database); directory.deleteRecursively()
        }
    }
}
