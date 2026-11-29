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
    /** Decoded from image headers or video metadata without allocating full frames; zero means unknown. */
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    /** Optional description/tags preserved from provider metadata. */
    val description: String = "",
    /** Video or audio duration in milliseconds; zero for static images or unknown duration. */
    val durationMs: Long = 0L,
    /** Optional remote preview thumbnail URL for visual library display. */
    val thumbnailUrl: String = "",
    /** Download lifecycle state (e.g., COMPLETED, FAILED). */
    val downloadStatus: String = "COMPLETED",
    /** Media integrity validation state (e.g., VALIDATED, UNVERIFIED, FAILED). */
    val validationStatus: String = "VALIDATED",
)

@Serializable
enum class AssetType {
    IMAGE, VIDEO, AUDIO, MODEL_3D, TEXTURE, HDRI, ARCHIVE, FONT, OTHER
}
