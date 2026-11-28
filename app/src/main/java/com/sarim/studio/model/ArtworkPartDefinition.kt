package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** A normalized point on the source artwork image, in [0,1] coordinates. */
@Serializable
data class ArtworkMaskPoint(val x: Float, val y: Float) {
    init { require(x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f) }
}

/**
 * One manually or model-segmented visible artwork part. The polygon is stored in source-image
 * coordinates so it can be rebuilt, edited, and re-bound without losing the original.
 */
@Serializable
data class ArtworkPartDefinition(
    val id: String = UUID.randomUUID().toString(),
    val meshId: String = UUID.randomUUID().toString(),
    val name: String,
    val sourceAssetId: String,
    val textureRelativePath: String,
    val assignedBoneId: String,
    val zOrder: Int,
    val polygon: List<ArtworkMaskPoint>,
) {
    init {
        require(name.isNotBlank() && sourceAssetId.isNotBlank() && assignedBoneId.isNotBlank())
        require(textureRelativePath.isNotBlank() && !textureRelativePath.startsWith("/") &&
            !textureRelativePath.contains("..") && !textureRelativePath.contains("\\"))
        require(polygon.size in 3..500)
        require(polygon.distinct().size >= 3)
    }
}
