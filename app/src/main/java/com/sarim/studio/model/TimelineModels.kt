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
)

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
    POSITION_X, POSITION_Y, SCALE_X, SCALE_Y, ROTATION_DEGREES, OPACITY
}

@Serializable
enum class KeyframeEasing {
    LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT
}
