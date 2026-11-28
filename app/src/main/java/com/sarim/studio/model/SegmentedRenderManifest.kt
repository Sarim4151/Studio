package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** Durable session manifest for resumable segmented video production. */
@Serializable
data class SegmentedRenderManifest(
    val projectId: String,
    val projectFingerprint: String,
    val planId: String = UUID.randomUUID().toString(),
    val width: Int,
    val height: Int,
    val framesPerSecond: Int,
    val totalFrames: Int,
    val targetSegmentFrames: Int,
    val segments: List<RenderSegment>,
    val checkpoint: RenderCheckpoint,
)
