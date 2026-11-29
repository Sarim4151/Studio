package com.sarim.studio.media

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrackKind
import com.sarim.studio.render.TimelineSampler

data class ResolvedVideoClip(
    val trackId: String,
    val clip: TimelineClip,
    val timelineFrame: Int,
    val sourcePositionMs: Long,
    val positionX: Float,
    val positionY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotationDegrees: Float,
    val opacity: Float,
) {
    /** Clip IDs are only unique within their owning track; decoder state must include both. */
    val decoderKey: String get() = trackId + ":" + clip.id
}

/** Resolves active footage in stable scene track order (earlier tracks are painted first). */
object TimelineMediaResolver {
    fun activeVideoClips(scene: StudioScene, timelineFrame: Int, framesPerSecond: Int): List<ResolvedVideoClip> {
        require(framesPerSecond > 0) { "Frame rate must be positive" }
        if (timelineFrame < 0) return emptyList()

        val layersById = scene.layers.associateBy { it.id }
        return scene.tracks.asSequence()
            .filter { it.kind == TimelineTrackKind.VIDEO && !it.muted }
            .flatMap { track ->
                track.clips.asSequence().mapNotNull { clip ->
                    val localFrame = timelineFrame - clip.startFrame
                    if (clip.sourceUri.isNullOrBlank() || !clip.visible ||
                        localFrame < 0 || localFrame >= clip.durationFrames
                    ) {
                        return@mapNotNull null
                    }
                    val layer = layersById[clip.layerId] ?: return@mapNotNull null
                    if (!layer.visible || layer.kind != LayerKind.VIDEO) return@mapNotNull null

                    val rate = clip.playbackRate.takeIf { it.isFinite() && it > 0f }
                        ?: return@mapNotNull null
                    val sourceFrame = clip.sourceInFrame.toDouble() + localFrame.toDouble() * rate
                    if (!sourceFrame.isFinite() || sourceFrame < 0.0) return@mapNotNull null
                    val sourceMs = (sourceFrame * 1_000.0 / framesPerSecond)
                        .coerceAtMost(Long.MAX_VALUE.toDouble()).toLong()
                    if (clip.sourceDurationMs != null && sourceMs >= clip.sourceDurationMs) {
                        return@mapNotNull null
                    }
                    val opacity = TimelineSampler.valueAt(
                        clip.keyframes, AnimatedProperty.OPACITY, localFrame, clip.opacity, clip.keyframeFrameOffset,
                    ).coerceIn(0f, 1f)
                    if (opacity <= 0f) return@mapNotNull null
                    ResolvedVideoClip(
                        trackId = track.id,
                        clip = clip,
                        timelineFrame = timelineFrame,
                        sourcePositionMs = sourceMs,
                        positionX = TimelineSampler.valueAt(
                            clip.keyframes, AnimatedProperty.POSITION_X, localFrame, 0f, clip.keyframeFrameOffset,
                        ),
                        positionY = TimelineSampler.valueAt(
                            clip.keyframes, AnimatedProperty.POSITION_Y, localFrame, 0f, clip.keyframeFrameOffset,
                        ),
                        scaleX = TimelineSampler.valueAt(
                            clip.keyframes, AnimatedProperty.SCALE_X, localFrame, 1f, clip.keyframeFrameOffset,
                        ),
                        scaleY = TimelineSampler.valueAt(
                            clip.keyframes, AnimatedProperty.SCALE_Y, localFrame, 1f, clip.keyframeFrameOffset,
                        ),
                        rotationDegrees = TimelineSampler.valueAt(
                            clip.keyframes, AnimatedProperty.ROTATION_DEGREES, localFrame, 0f, clip.keyframeFrameOffset,
                        ),
                        opacity = opacity,
                    )
                }
            }
            .toList()
    }
}
