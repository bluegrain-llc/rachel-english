package com.rachelenglish.companion.data.download

import com.rachelenglish.companion.domain.LocalAsset
import java.io.File
import java.io.IOException

object AssetIntegrity {
    fun isValid(asset: LocalAsset, accountDirectory: File): Boolean = try {
        val file = File(asset.path)
        asset.bytes > 0 && asset.sha256.isNotBlank() && file.isFile && file.length() == asset.bytes &&
            file.canonicalPath.startsWith(accountDirectory.canonicalPath + File.separator) &&
            HttpAssetTransfer.sha256(file) == asset.sha256
    } catch (_: IOException) { false }
}
