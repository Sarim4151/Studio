package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class TimelineTrack(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: TimelineTrackKind,
    val muted: Boolean = false,
    val locked: Boolean = false,
    val clips: List<TimelineClip> = emptyList(),
    val visible: Boolean = true,
    val volume: Float = 1f,
)

@Serializable
data class ClipCrop(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    init {
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite())
        require(left in 0f..0.95f && top in 0f..0.95f)
        require(right in (left + 0.05f)..1f && bottom in (top + 0.05f)..1f)
    }
}

@Serializable
enum class ClipMaskShape { NONE, RECTANGLE, ROUNDED_RECT, CIRCLE, ELLIPSE }

@Serializable
enum class ClipBlendMode { NORMAL, MULTIPLY, SCREEN, OVERLAY, ADD }

@Serializable
data class ChromaKeySettings(
    val enabled: Boolean = false,
    val keyColorArgb: Int = 0xFF00FF00.toInt(),
    val tolerance: Float = 0.25f,
    val softness: Float = 0.1f,
    val spillSuppression: Float = 0.2f,
) {
    init {
        require(tolerance.isFinite() && tolerance in 0.01f..0.85f)
        require(softness.isFinite() && softness in 0f..0.5f)
        require(spillSuppression.isFinite() && spillSuppression in 0f..1f)
    }
}

@Serializable
data class ClipColorGrade(
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val vignette: Float = 0f,
    val preset: String = "NONE",
) {
    init {
        require(brightness.isFinite() && brightness in -1f..1f)
        require(contrast.isFinite() && contrast in 0.2f..3f)
        require(saturation.isFinite() && saturation in 0f..3f)
        require(warmth.isFinite() && warmth in -1f..1f)
        require(vignette.isFinite() && vignette in 0f..1f)
    }
}

@Serializable
enum class ClipTransitionType {
    NONE, CROSS_DISSOLVE, FADE_BLACK, WIPE_LEFT, WIPE_RIGHT, SLIDE_LEFT, ZOOM_DISSOLVE,
    SLIDE_RIGHT, SLIDE_UP, SLIDE_DOWN, ROTATE_IN, CIRCLE_REVEAL, WIPE_UP, GLITCH_CUT, FLASH_WHITE
}

@Serializable
enum class ClipVisualEffectType {
    NONE, GLITCH, BLUR_SOFT, LIGHT_LEAK, FILM_GRAIN, VIGNETTE, CHROMATIC_SPLIT
}

@Serializable
data class ClipVisualEffect(
    val type: ClipVisualEffectType = ClipVisualEffectType.NONE,
    val intensity: Float = 0.5f,
    val speed: Float = 1f,
) {
    init {
        require(intensity.isFinite() && intensity in 0f..1f)
        require(speed.isFinite() && speed in 0.1f..4f)
    }
}

@Serializable
data class ClipTransition(
    val type: ClipTransitionType = ClipTransitionType.NONE,
    val durationFrames: Int = 12,
) {
    init {
        require(durationFrames in 0..240)
    }
}

@Serializable
data class SpeedRampPoint(
    val localFrame: Int,
    val speed: Float,
) {
    init {
        require(localFrame >= 0)
        require(speed.isFinite() && speed in 0.1f..8f)
    }
}

@Serializable
data class BezierMotionPoint(
    val frame: Int,
    val x: Float,
    val y: Float,
    val controlX: Float = x,
    val controlY: Float = y,
) {
    init {
        require(frame >= 0)
        require(x.isFinite() && y.isFinite() && controlX.isFinite() && controlY.isFinite())
    }
}

@Serializable
data class TimelineClip(
    val id: String = UUID.randomUUID().toString(),
    val layerId: String,
    val startFrame: Int = 0,
    val durationFrames: Int = 24,
    val sourceInFrame: Int = 0,
    val playbackRate: Float = 1f,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    /** Persistable content URI for imported media clips; null for procedural clips. */
    val sourceUri: String? = null,
    val sourceMimeType: String? = null,
    val sourceDurationMs: Long? = null,
    val sourceWidth: Int? = null,
    val sourceHeight: Int? = null,
    val sourceRotationDegrees: Int? = null,
    /** Original keyframe-time offset retained across non-destructive clip splits. */
    val keyframeFrameOffset: Int = 0,
    val keyframes: List<TimelineKeyframe> = emptyList(),
    val audioMix: AudioClipMixSettings = AudioClipMixSettings(),
    /** Stable catalogue reference retained across project save/reopen for export attribution. */
    val assetId: String? = null,
    // Phase 4 non-destructive visual, timing & AI-tracking properties (all defaulted for backward compatibility)
    val crop: ClipCrop = ClipCrop(),
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val maskShape: ClipMaskShape = ClipMaskShape.NONE,
    val blendMode: ClipBlendMode = ClipBlendMode.NORMAL,
    val chromaKey: ChromaKeySettings = ChromaKeySettings(),
    val colorGrade: ClipColorGrade = ClipColorGrade(),
    val transitionIn: ClipTransition = ClipTransition(),
    val reversed: Boolean = false,
    val freezeFrameSourceMs: Long? = null,
    val speedRamp: List<SpeedRampPoint> = emptyList(),
    val aiDecisionId: String? = null,
    val motionPath: List<BezierMotionPoint> = emptyList(),
    val parentClipId: String? = null,
    val groupId: String? = null,
    val parallaxDepth: Float = 1f,
    val visualEffect: ClipVisualEffect = ClipVisualEffect(),
)

@Serializable
data class AudioClipMixSettings(
    val volume: Float = 1f,
    val pan: Float = 0f,
    val fadeInFrames: Int = 0,
    val fadeOutFrames: Int = 0,
    val muted: Boolean = false,
    val targetLufs: Float? = null,
    val duckingGroup: String? = null,
) {
    init {
        require(volume.isFinite() && volume in 0f..2f)
        require(pan.isFinite() && pan in -1f..1f)
        require(fadeInFrames in 0..60000 && fadeOutFrames in 0..60000)
        require(targetLufs == null || (targetLufs.isFinite() && targetLufs in -40f..-5f))
        require(duckingGroup == null || duckingGroup.length <= 64)
    }
}

@Serializable
data class TimelineKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val frame: Int,
    val property: AnimatedProperty,
    val value: Float,
    val easingToNext: KeyframeEasing = KeyframeEasing.LINEAR,
)

@Serializable
enum class TimelineTrackKind {
    VIDEO, IMAGE, TEXT, VECTOR, DRAWING, CHARACTER, AUDIO, EFFECT
}

@Serializable
enum class AnimatedProperty {
    POSITION_X, POSITION_Y, SCALE_X, SCALE_Y, ROTATION_DEGREES, OPACITY, AUDIO_VOLUME, ANCHOR_X, ANCHOR_Y
}

@Serializable
enum class KeyframeEasing {
    LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT
}
