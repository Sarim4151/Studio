package com.sarim.studio.model

import kotlinx.serialization.Serializable

@Serializable
enum class AssetRequirementStatus {
    NEEDED,
    SEARCHING,
    FOUND,
    DOWNLOAD_AVAILABLE,
    MANUAL_DOWNLOAD_REQUIRED,
    IMPORTED,
    VALIDATING,
    MATCHED,
    ATTACHED,
    REJECTED,
    REPLACED,
}

@Serializable
enum class AssetRequirementMediaType {
    IMAGE,
    VIDEO,
    AUDIO_FREE_VISUAL,
    TEXTURE,
}

/**
 * External source recommendation for manual acquisition.
 * Strictly separates `sourcePageUrl` from legitimate `directDownloadUrl` and `searchUrl`.
 */
@Serializable
data class AssetSourceCandidate(
    val provider: String,
    val title: String,
    val sourcePageUrl: String,
    val directDownloadUrl: String? = null,
    val searchUrl: String? = null,
    val creator: String = "",
    val licenseId: String = "UNKNOWN",
    val attribution: String = "",
    val recommendationReason: String = "",
)

/**
 * Tracks one visual asset needed by a specific scene across automatic and manual acquisition.
 */
@Serializable
data class SceneAssetRequirement(
    val id: String,
    val sceneId: String,
    val sceneNumber: Int,
    val sceneName: String,
    val mediaType: AssetRequirementMediaType = AssetRequirementMediaType.IMAGE,
    val depiction: String,
    val sceneNeedReason: String,
    val searchKeywords: List<String> = emptyList(),
    val preferredAspectRatio: String = "16:9",
    val minRecommendedResolution: String = "1280x720",
    val preferredFormat: String = "JPEG / PNG",
    val autoDownloadAttempted: Boolean = false,
    val autoFailureReason: String = "",
    val candidates: List<AssetSourceCandidate> = emptyList(),
    val status: AssetRequirementStatus = AssetRequirementStatus.NEEDED,
    val attachedAssetId: String? = null,
    val previousAssetIds: List<String> = emptyList(),
)
