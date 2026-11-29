package com.rachelenglish.companion.data

import com.rachelenglish.companion.domain.RecordingTake
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class RecordingJournalTest {
    @Test fun failedJournalPublicationRemovesTemporaryMetadata() {
        val root = Files.createTempDirectory("recording-journal").toFile()
        try {
            val journal = RecordingJournal(root)
            val audio = java.io.File(journal.directory("student").apply { mkdirs() }, "take.m4a").apply { writeText("audio") }
            val target = java.io.File(audio.path + ".pending.json").apply { mkdirs() }
            java.io.File(target, "prevent-replacement").writeText("existing entry")
            val take = RecordingTake("take", 1, path = audio.path, createdAt = 1, durationMillis = 0)
            assertNotNull(runCatching { journal.write("student", take) }.exceptionOrNull())
            assertFalse(java.io.File(target.path + ".tmp").exists())
            assertTrue(audio.exists())
        } finally { root.deleteRecursively() }
    }
}
