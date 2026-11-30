package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class TextAlignment { LEFT, CENTER, RIGHT }

@Serializable
enum class TextAnimationPreset { NONE, FADE_IN, SLIDE_UP, POP_IN, TYPEWRITER, KARAOKE }

@Serializable
data class TextStyleSettings(
    val fontFamily: String = "SANS",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val alignment: TextAlignment = TextAlignment.LEFT,
    val outlineColorArgb: Int = 0xFF000000.toInt(),
    val outlineWidth: Float = 0f,
    val shadowEnabled: Boolean = false,
    val backgroundColorArgb: Int = 0x00000000,
    val backgroundPadding: Float = 0.012f,
    val animation: TextAnimationPreset = TextAnimationPreset.NONE,
    val isLowerThird: Boolean = false,
    val isCaption: Boolean = false,
    val karaokeHighlightColorArgb: Int = 0xFFFFD166.toInt(),
)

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
    val textStyle: TextStyleSettings = TextStyleSettings(),
    val lottieJson: String? = null,
)

@Serializable
enum class GraphicElementKind {
    RECTANGLE, ROUNDED_RECTANGLE, ELLIPSE, LINE, TEXT, LOTTIE, ANIME_CEL_SCENE
}
