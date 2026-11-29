package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class GraphicElement(
    val id: String = UUID.randomUUID().toString(),
    val kind: GraphicElementKind,
    val x: Float = 0.1f,
    val y: Float = 0.1f,
    val width: Float = 0.25f,
    val height: Float = 0.25f,
    val startX: Float = x,
    val startY: Float = y,
    val endX: Float = x,
    val endY: Float = y,
    val startSeconds: Float = 0f,
    val durationSeconds: Float = 1f,
    val startAlpha: Float = 1f,
    val endAlpha: Float = 1f,
    val colorArgb: Int = 0xFFFFFFFF.toInt(),
    val strokeWidth: Float = 0.004f,
    val cornerRadius: Float = 0.02f,
    val text: String = "",
    val textSize: Float = 0.04f,
    val filled: Boolean = true,
    val visible: Boolean = true,
    val easing: String = "linear",
    /** Owning timeline clip; null preserves legacy time-based animation. */
    val timelineClipId: String? = null,
    val timelineStartFrame: Int = 0,
    val timelineDurationFrames: Int = 0,
    /** Offset into the original keyframe curve after a timeline split. */
    val timelineKeyframeOffsetFrames: Int = 0,
    val keyframes: List<TimelineKeyframe> = emptyList(),
)

@Serializable
enum class GraphicElementKind {
    RECTANGLE, ROUNDED_RECTANGLE, ELLIPSE, LINE, TEXT
}
