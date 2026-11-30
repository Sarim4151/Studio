package com.sarim.studio.media

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.SpeedRampPoint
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
    val localFrame: Int = 0,
    /** 0..1 progress inside the clip's incoming transition; 1f when outside transition. */
    val transitionProgress: Float = 1f,
) {
    /** Clip IDs are only unique within their owning track; decoder state must include both. */
    val decoderKey: String get() = trackId + ":" + clip.id
}

/** Resolves active footage in stable scene track order (earlier tracks are painted first). */
object TimelineMediaResolver {
    /** Integrates piecewise-linear speed ramp points from 0..localFrame into source frame offset. */
    internal fun integrateSpeedRampFrames(
        localFrame: Int,
        baseRate: Float,
        ramp: List<SpeedRampPoint>,
    ): Double {
        if (localFrame <= 0) return 0.0
        if (ramp.isEmpty()) return localFrame.toDouble() * baseRate.toDouble()
        val sorted = ramp.sortedBy { it.localFrame }
        var total = 0.0
        for (f in 0 until localFrame) {
            val speed = sampleSpeedAt(sorted, f, baseRate)
            total += speed.toDouble()
        }
        return total
    }

    private fun sampleSpeedAt(sorted: List<SpeedRampPoint>, frame: Int, fallback: Float): Float {
        if (sorted.isEmpty()) return fallback
        if (frame <= sorted.first().localFrame) return sorted.first().speed
        if (frame >= sorted.last().localFrame) return sorted.last().speed
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (frame in a.localFrame..b.localFrame) {
                val span = (b.localFrame - a.localFrame).coerceAtLeast(1)
                val t = (frame - a.localFrame).toFloat() / span.toFloat()
                return (a.speed + (b.speed - a.speed) * t).coerceIn(0.1f, 8f)
            }
        }
        return fallback
    }

    fun activeVideoClips(scene: StudioScene, timelineFrame: Int, framesPerSecond: Int): List<ResolvedVideoClip> {
        require(framesPerSecond > 0) { "Frame rate must be positive" }
        if (timelineFrame < 0) return emptyList()

        val layersById = scene.layers.associateBy { it.id }
        return scene.tracks.asSequence()
            .filter { it.kind == TimelineTrackKind.VIDEO && !it.muted && it.visible }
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

                    val sourceMs: Long = if (clip.freezeFrameSourceMs != null) {
                        clip.freezeFrameSourceMs.coerceAtLeast(0L)
                    } else {
                        val integratedFrames = integrateSpeedRampFrames(localFrame, rate, clip.speedRamp)
                        val sourceFrame = clip.sourceInFrame.toDouble() + integratedFrames
                        if (!sourceFrame.isFinite() || sourceFrame < 0.0) return@mapNotNull null
                        val forwardMs = (sourceFrame * 1_000.0 / framesPerSecond)
                            .coerceAtMost(Long.MAX_VALUE.toDouble()).toLong()
                        if (clip.reversed) {
                            val totalDurationMs = clip.sourceDurationMs
                                ?: ((clip.durationFrames.toDouble() * rate * 1_000.0 / framesPerSecond).toLong().coerceAtLeast(1L))
                            (totalDurationMs - 1L - forwardMs).coerceIn(0L, (totalDurationMs - 1L).coerceAtLeast(0L))
                        } else {
                            if (clip.sourceDurationMs != null && forwardMs >= clip.sourceDurationMs) {
                                return@mapNotNull null
                            }
                            forwardMs
                        }
                    }

                    val sampledOpacity = TimelineSampler.valueAt(
                        clip.keyframes, AnimatedProperty.OPACITY, localFrame, clip.opacity, clip.keyframeFrameOffset,
                    )
                    val opacity = sampledOpacity.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
                        ?: clip.opacity.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
                    if (opacity <= 0f) return@mapNotNull null

                    val transitionProgress = if (
                        clip.transitionIn.type != ClipTransitionType.NONE &&
                        clip.transitionIn.durationFrames > 0 &&
                        localFrame < clip.transitionIn.durationFrames
                    ) {
                        (localFrame.toFloat() / clip.transitionIn.durationFrames.coerceAtLeast(1)).coerceIn(0f, 1f)
                    } else {
                        1f
                    }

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
                        localFrame = localFrame,
                        transitionProgress = transitionProgress,
                    )
                }
            }
            .toList()
    }
}
