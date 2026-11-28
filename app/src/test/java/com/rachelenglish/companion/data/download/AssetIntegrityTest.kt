package com.rachelenglish.companion.data.download

import com.rachelenglish.companion.domain.LocalAsset
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class AssetIntegrityTest {
    @Test fun verifiesDigestAndRejectsSameLengthCorruption() {
        val directory = Files.createTempDirectory("integrity-").toFile()
        try {
            val file = directory.resolve("audio.asset").apply { writeText("original") }
            val asset = LocalAsset("audio", "https://example.com/audio", file.path, file.length(), HttpAssetTransfer.sha256(file))
            assertTrue(AssetIntegrity.isValid(asset, directory))
            file.writeText("modified")
            assertEquals(asset.bytes, file.length())
            assertFalse(AssetIntegrity.isValid(asset, directory))
        } finally { directory.deleteRecursively() }
    }

    @Test fun doesNotReuseFilesFromAnotherAccountDirectory() {
        val first = Files.createTempDirectory("account-a-").toFile()
        val second = Files.createTempDirectory("account-b-").toFile()
        try {
            val file = second.resolve("shared.asset").apply { writeText("synthetic") }
            val asset = LocalAsset("audio", "https://example.com/audio", file.path, file.length(), HttpAssetTransfer.sha256(file))
            assertFalse(AssetIntegrity.isValid(asset, first))
            assertTrue(AssetIntegrity.isValid(asset, second))
        } finally { first.deleteRecursively(); second.deleteRecursively() }
    }

    @Test fun missingOrUnverifiedFilesAreNotReady() {
        val directory = Files.createTempDirectory("integrity-").toFile()
        try {
            val file = directory.resolve("audio.asset").apply { writeText("audio") }
            val asset = LocalAsset("audio", "https://example.com/audio", file.path, file.length())
            assertFalse(AssetIntegrity.isValid(asset, directory))
            file.delete()
            assertFalse(AssetIntegrity.isValid(asset.copy(sha256 = "missing"), directory))
        } finally { directory.deleteRecursively() }
    }
}
