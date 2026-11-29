package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class SceneImageFit { CONTAIN, COVER, STRETCH }

/** A provenance-linked image layer composited by the scene renderer. Coordinates are normalized. */
@Serializable
data class SceneImage(
    val id: String = UUID.randomUUID().toString(),
    val assetId: String,
    val layerId: String,
    val textureRelativePath: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val startFrame: Int = 0,
    val endFrameExclusive: Int,
    val startX: Float = x,
    val startY: Float = y + 0.025f,
    val endX: Float = x,
    val endY: Float = y,
    val startScale: Float = 0.96f,
    val endScale: Float = 1f,
    /** Original animation progress interval retained when a clip is split. */
    val motionProgressStart: Float = 0f,
    val motionProgressEnd: Float = 1f,
    val opacity: Float = 1f,
    val rotationDegrees: Float = 0f,
    val fit: SceneImageFit = SceneImageFit.CONTAIN,
    val visible: Boolean = true,
    /** Timeline clip that owns this renderable image, when attached through the editor. */
    val timelineClipId: String? = null,
    /** Original keyframe-time offset retained when the owning clip is split. */
    val timelineKeyframeOffsetFrames: Int = 0,
    /** Clip-local animation shared with the owning timeline clip. */
    val keyframes: List<TimelineKeyframe> = emptyList(),
) {
    init {
        require(id.isNotBlank() && assetId.isNotBlank() && layerId.isNotBlank() && textureRelativePath.isNotBlank())
        require(x.isFinite() && y.isFinite() && width.isFinite() && height.isFinite())
        require(width > 0f && height > 0f && width <= 4f && height <= 4f)
        require(startFrame >= 0 && endFrameExclusive > startFrame)
        require(startX.isFinite() && startY.isFinite() && endX.isFinite() && endY.isFinite())
        require(startScale.isFinite() && startScale in 0.01f..8f)
        require(endScale.isFinite() && endScale in 0.01f..8f)
        require(motionProgressStart.isFinite() && motionProgressStart in 0f..1f)
        require(motionProgressEnd.isFinite() && motionProgressEnd in motionProgressStart..1f)
        require(opacity.isFinite() && opacity in 0f..1f)
        require(rotationDegrees.isFinite())
    }
}
