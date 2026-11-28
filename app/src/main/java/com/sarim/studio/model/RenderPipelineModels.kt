package com.sarim.studio.model

import kotlinx.serialization.Serializable

/**
 * Settings shared by every segment of one master video.
 *
 * Voice and visual identity are referenced by stable IDs so a renderer cannot
 * silently choose different defaults for individual segments.
 */
@Serializable
data class VideoContinuityProfile(
    val narratorVoiceId: String,
    val speechModelId: String,
    val speechRate: Float = 1f,
    val speechPitch: Float = 1f,
    val pronunciationProfileId: String = "default",
    val visualStyleId: String,
    val paletteId: String,
    val typographyId: String,
    val soundtrackId: String = "",
    val audioSampleRate: Int = 48_000,
    val audioChannels: Int = 2,
    val seed: Long = 1L,
) {
    init {
        require(narratorVoiceId.isNotBlank())
        require(speechModelId.isNotBlank())
        require(visualStyleId.isNotBlank())
        require(paletteId.isNotBlank())
        require(typographyId.isNotBlank())
        require(speechRate > 0f && speechPitch > 0f)
        require(audioSampleRate > 0 && audioChannels in 1..2)
    }
}

/** Persisted render intent for a complete master video. Frame ranges are half-open. */
@Serializable
data class MasterRenderPlan(
    val projectId: String,
    val totalFrames: Int,
    val framesPerSecond: Int,
    val width: Int,
    val height: Int,
    val targetSegmentFrames: Int,
    val continuity: VideoContinuityProfile,
    val segments: List<RenderSegment>,
) {
    init {
        require(projectId.isNotBlank())
        require(totalFrames > 0 && framesPerSecond > 0)
        require(width > 0 && height > 0 && targetSegmentFrames > 0)
        require(segments.isNotEmpty())
    }
}

@Serializable
data class RenderSegment(
    val index: Int,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val status: RenderSegmentStatus = RenderSegmentStatus.PENDING,
    val outputUri: String = "",
    val checksum: String = "",
) {
    val frameCount: Int get() = endFrameExclusive - startFrame

    init {
        require(index >= 0)
        require(startFrame >= 0 && endFrameExclusive > startFrame)
    }
}

@Serializable
enum class RenderSegmentStatus { PENDING, RENDERING, COMPLETE, FAILED }

/** Checkpoint is updated only after a segment output has been finalized and verified. */
@Serializable
data class RenderCheckpoint(
    val projectId: String,
    val planId: String,
    val completedSegmentIndices: List<Int> = emptyList(),
    val lastUpdatedEpochMs: Long = 0L,
)
