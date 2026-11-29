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
                    val sampledOpacity = TimelineSampler.valueAt(
                        clip.keyframes, AnimatedProperty.OPACITY, localFrame, clip.opacity, clip.keyframeFrameOffset,
                    )
                    val opacity = sampledOpacity.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: clip.opacity.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
                    if (opacity <= 0f) return@mapNotNull null
                    fun finiteSample(property: AnimatedProperty, default: Float): Float =
                        TimelineSampler.valueAt(clip.keyframes, property, localFrame, default, clip.keyframeFrameOffset)
                            .takeIf { it.isFinite() }?.coerceIn(-100f, 100f) ?: default
                    fun scaleSample(property: AnimatedProperty): Float =
                        TimelineSampler.valueAt(clip.keyframes, property, localFrame, 1f, clip.keyframeFrameOffset)
                            .takeIf { it.isFinite() }?.coerceIn(0.01f, 10f) ?: 1f
                    ResolvedVideoClip(
                        trackId = track.id,
                        clip = clip,
                        timelineFrame = timelineFrame,
                        sourcePositionMs = sourceMs,
                        positionX = finiteSample(AnimatedProperty.POSITION_X, 0f),
                        positionY = finiteSample(AnimatedProperty.POSITION_Y, 0f),
                        scaleX = scaleSample(AnimatedProperty.SCALE_X),
                        scaleY = scaleSample(AnimatedProperty.SCALE_Y),
                        rotationDegrees = finiteSample(AnimatedProperty.ROTATION_DEGREES, 0f),
                        opacity = opacity,
                    )
                }
            }
            .toList()
    }
}
