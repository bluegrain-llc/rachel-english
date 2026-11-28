package com.rachelenglish.companion.data.download

import com.rachelenglish.companion.domain.AssetKind
import com.rachelenglish.companion.domain.AssetSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.TimeUnit

data class TransferProgress(val bytes: Long, val totalBytes: Long?)
data class TransferResult(val file: File, val bytes: Long, val sha256: String)
class HttpTransferException(val statusCode: Int, message: String) : IOException(message)
class StorageLimitException(message: String) : IOException(message)

/** Finite, resumable asset downloads. No credentials are carried between redirect origins. */
class HttpAssetTransfer(
    private val directory: File,
    client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(30, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).build(),
    private val cookieForUrl: (HttpUrl) -> String? = { null },
) {
    private val client = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun download(
        asset: AssetSpec,
        checkCapacity: suspend (additionalBytes: Long) -> Unit = {},
        onProgress: suspend (TransferProgress) -> Unit = {},
    ): TransferResult = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val key = DownloadPlanner.stableKey(asset.id)
        val part = File(directory, "$key.part")
        val metadata = File(directory, "$key.properties")
        val target = File(directory, "$key.asset")
        val readyMetadata = File(directory, "$key.ready.properties")
        if (target.isFile) {
            val ready = readProperties(readyMetadata)
            val bytes = ready.getProperty("bytes")?.toLongOrNull()
            val digest = ready.getProperty("sha256")
            if (bytes != null && bytes > 0 && ready.getProperty("assetId") == asset.id && !digest.isNullOrBlank() &&
                target.length() == bytes && (asset.sizeBytes == null || asset.sizeBytes == bytes) && sha256(target) == digest) {
                onProgress(TransferProgress(bytes, bytes))
                return@withContext TransferResult(target, bytes, digest)
            }
            target.delete()
            readyMetadata.delete()
        }
        var restarted = false
        while (true) {
            currentCoroutineContext().ensureActive()
            val previous = readProperties(metadata)
            var offset = part.takeIf { it.isFile }?.length() ?: 0
            val oldValidator = previous.getProperty("validator")
            // Without a validator the partial bytes cannot safely be associated with the new response.
            if (offset > 0 && oldValidator.isNullOrBlank()) { part.delete(); metadata.delete(); offset = 0 }
            val response = open(asset.url.toHttpUrl(), offset, oldValidator)
            response.use { r ->
                val validator = r.header("ETag")?.takeUnless { it.startsWith("W/") }
                    ?: r.header("Last-Modified")
                if (r.code == 416 && offset > 0) {
                    val serverTotal = Regex("bytes \\*/(\\d+)").matchEntire(r.header("Content-Range").orEmpty())
                        ?.groupValues?.get(1)?.toLongOrNull()
                    if (serverTotal == offset && previous.getProperty("total")?.toLongOrNull() == offset &&
                        validator != null && validator == oldValidator) {
                        return@withContext publish(part, target, metadata, asset, offset)
                    }
                    if (restarted) throw IOException("The source file changed. Retry the download.")
                    part.delete(); metadata.delete(); restarted = true
                    return@use
                }
                if (!r.isSuccessful) throw HttpTransferException(r.code, when (r.code) {
                    401, 403 -> "The Academy file is no longer accessible. Sign in again or refresh the lesson."
                    404 -> "This learning file is no longer available from the Academy."
                    else -> "The file server returned ${r.code}. Try again."
                })
                val body = r.body ?: throw IOException("The file server returned an empty response.")
                val range = if (r.code == 206) parseContentRange(r.header("Content-Range")) else null
                if (r.code == 206 && (range == null || range.first != offset)) {
                    throw IOException("The file server returned an invalid resume position. Retry the download.")
                }
                if (offset > 0 && r.code == 206 && validator != null && validator != oldValidator) {
                    if (restarted) throw IOException("The source file changed repeatedly. Retry later.")
                    part.delete(); metadata.delete(); restarted = true
                    return@use
                }
                // A server may ignore Range or invalidate If-Range. Never append its full response.
                val append = offset > 0 && r.code == 206
                if (!append) offset = 0
                val responseLength = body.contentLength().takeIf { it >= 0 }
                val expectedTotal = range?.third ?: responseLength?.let { offset + it } ?: asset.sizeBytes
                if (range != null && responseLength != null && responseLength != range.second - range.first + 1) {
                    throw IOException("The file server returned an inconsistent byte range.")
                }
                val mediaType = body.contentType()?.toString().orEmpty().lowercase()
                if (asset.kind != AssetKind.IMAGE && mediaType.contains("text/html")) {
                    throw IOException("The file server returned a web page instead of learning media.")
                }
                if (!append) {
                    // Invalidate the old byte identity and reclaim its space before any suspension.
                    if (metadata.exists() && !metadata.delete()) throw IOException("Could not reset download metadata.")
                    FileOutputStream(part).use { it.fd.sync() }
                }
                checkCapacity(expectedTotal?.let { (it - offset).coerceAtLeast(0) } ?: 0)
                val props = Properties().apply {
                    validator?.let { setProperty("validator", it) }
                    expectedTotal?.let { setProperty("total", it.toString()) }
                }
                FileOutputStream(metadata).use { props.store(it, null) }
                var bytes = offset
                onProgress(TransferProgress(bytes, expectedTotal))
                body.byteStream().use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            checkCapacity(count.toLong())
                            output.write(buffer, 0, count)
                            bytes += count
                            onProgress(TransferProgress(bytes, expectedTotal))
                        }
                        output.fd.sync()
                    }
                }
                if (expectedTotal != null && bytes != expectedTotal) {
                    throw IOException("The download was interrupted ($bytes of $expectedTotal bytes).")
                }
                if (asset.sizeBytes != null && bytes != asset.sizeBytes) {
                    part.delete(); metadata.delete()
                    throw IOException("The downloaded file does not match the expected size. Refresh the lesson.")
                }
                currentCoroutineContext().ensureActive()
                return@withContext publish(part, target, metadata, asset, bytes)
            }
        }
        @Suppress("UNREACHABLE_CODE") error("Unreachable transfer state")
    }

    private fun open(initialUrl: HttpUrl, offset: Long, validator: String?): Response {
        var url = initialUrl
        repeat(6) {
            if (!url.isHttps && url.host !in setOf("localhost", "127.0.0.1", "::1")) {
                throw IOException("Learning files must use a secure connection.")
            }
            val request = Request.Builder().url(url)
                .header("User-Agent", USER_AGENT)
                .header("Referer", "https://www.rachelsenglishacademy.com/")
                .header("Accept-Encoding", "identity")
                .apply {
                    cookieForUrl(url)?.takeIf(String::isNotBlank)?.let { header("Cookie", it) }
                    if (offset > 0) {
                        header("Range", "bytes=$offset-")
                        validator?.let { header("If-Range", it) }
                    }
                }.build()
            val response = client.newCall(request).execute()
            if (response.code !in setOf(301, 302, 303, 307, 308)) return response
            val next = response.header("Location")?.let(url::resolve)
            response.close()
            url = next ?: throw IOException("The file server returned an invalid redirect.")
        }
        throw IOException("The file server redirected too many times.")
    }

    private fun publish(part: File, target: File, metadata: File, asset: AssetSpec, bytes: Long): TransferResult {
        if (bytes <= 0 || !part.isFile || part.length() != bytes) throw IOException("The downloaded file is empty or incomplete.")
        val prefix = part.inputStream().use {
            val buffer = ByteArray(64)
            val count = it.read(buffer).coerceAtLeast(0)
            String(buffer, 0, count, Charsets.UTF_8).trimStart().lowercase()
        }
        if (prefix.startsWith("<!doctype html") || prefix.startsWith("<html")) {
            part.delete(); metadata.delete()
            throw IOException("The Academy returned an access page instead of the learning file.")
        }
        if (asset.sizeBytes != null && bytes != asset.sizeBytes) throw IOException("The file size changed during download.")
        val digest = sha256(part)
        if (target.exists() && !target.delete()) throw IOException("Could not replace the local learning file.")
        if (!part.renameTo(target)) throw IOException("Could not save the downloaded learning file.")
        val readyMetadata = File(directory, "${DownloadPlanner.stableKey(asset.id)}.ready.properties")
        FileOutputStream(readyMetadata).use { output ->
            Properties().apply {
                setProperty("assetId", asset.id)
                setProperty("bytes", bytes.toString())
                setProperty("sha256", digest)
            }.store(output, null)
            output.fd.sync()
        }
        metadata.delete()
        return TransferResult(target, bytes, digest)
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.0.0 Mobile Safari/537.36"
        fun parseContentRange(header: String?): Triple<Long, Long, Long>? {
            val match = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(header.orEmpty()) ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            val total = match.groupValues[3].toLongOrNull() ?: return null
            return if (start <= end && end < total) Triple(start, end, total) else null
        }
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > 0) digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        private fun readProperties(file: File): Properties = Properties().apply {
            if (file.isFile) {
                try { file.inputStream().use { load(it) } }
                catch (_: IOException) { clear() }
                catch (_: IllegalArgumentException) { clear() }
            }
        }
    }
}
