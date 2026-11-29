package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class AssetRecord(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val type: AssetType,
    val mimeType: String,
    val relativePath: String,
    val byteSize: Long,
    val sha256: String,
    val importedAtEpochMs: Long = System.currentTimeMillis(),
    val sourceUrl: String = "",
    val provider: String = "Local import",
    val creator: String = "",
    val licenseId: String = "UNKNOWN",
    val licenseUrl: String = "",
    val attribution: String = "",
    val restrictions: String = "",
    /** Decoded from image headers without allocating a full bitmap; zero means unknown. */
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
)

@Serializable
enum class AssetType {
    IMAGE, VIDEO, AUDIO, MODEL_3D, TEXTURE, HDRI, ARCHIVE, FONT, OTHER
}
