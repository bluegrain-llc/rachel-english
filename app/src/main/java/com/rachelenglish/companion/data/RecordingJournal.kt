package com.rachelenglish.companion.data

import com.rachelenglish.companion.domain.RecordingTake
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/** Keep a recoverable identity beside audio until its database entry is durable. */
internal class RecordingJournal(private val filesDir: File) {
    fun directory(account: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(account.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        return File(filesDir, "recordings/$hash")
    }

    fun write(account: String, take: RecordingTake) {
        val file = File(take.path)
        check(file.canonicalPath.startsWith(directory(account).canonicalPath + File.separator))
        val target = File(take.path + ".pending.json")
        val temporary = File(target.path + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(Json.encodeToString(take).toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            if (!temporary.renameTo(target)) throw IOException("Could not preserve recording metadata.")
        } finally {
            temporary.delete()
        }
    }

    fun pending(account: String): List<RecordingTake> = directory(account).walkTopDown()
        .filter { it.isFile && it.name.endsWith(".pending.json") }.map { journal ->
            val take = Json.decodeFromString<RecordingTake>(journal.readText(Charsets.UTF_8))
            val file = File(take.path)
            check(file.canonicalPath.startsWith(directory(account).canonicalPath + File.separator) && journal.path == take.path + ".pending.json")
            take
        }.filter { File(it.path).let { file -> file.isFile && file.length() > 0 } }.toList()

    fun clear(take: RecordingTake) { File(take.path + ".pending.json").delete() }
}
