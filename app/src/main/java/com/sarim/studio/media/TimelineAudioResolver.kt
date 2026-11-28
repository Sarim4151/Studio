package com.sarim.studio.media

import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrackKind
import kotlin.math.min

data class ResolvedAudioClip(
    val trackId: String,
    val clip: TimelineClip,
    val timelineFrame: Int,
    val sourcePositionMs: Long,
    val effectiveVolume: Float,
    val pan: Float,
)

/** Resolves all unmuted audio sources contributing at a scene-local playhead frame. */
object TimelineAudioResolver {
    fun activeAudioClips(
        scene: StudioScene,
        timelineFrame: Int,
        framesPerSecond: Int,
    ): List<ResolvedAudioClip> {
        require(framesPerSecond in 1..240)
        if (timelineFrame < 0) return emptyList()
        val layerVisibility = scene.layers.associate { it.id to it.visible }
        return scene.tracks.asSequence()
            .filter { it.kind == TimelineTrackKind.AUDIO && !it.muted }
            .flatMap { track ->
                track.clips.asSequence().mapNotNull { clip ->
                    val localFrame = timelineFrame - clip.startFrame
                    if (clip.sourceUri == null || !clip.visible || clip.audioMix.muted ||
                        localFrame < 0 || localFrame >= clip.durationFrames
                    ) return@mapNotNull null
                    if (layerVisibility[clip.layerId] == false) return@mapNotNull null
                    val rate = clip.playbackRate.takeIf { it.isFinite() && it > 0f } ?: return@mapNotNull null
                    val sourceFrame = clip.sourceInFrame.toDouble() + localFrame.toDouble() * rate
                    if (!sourceFrame.isFinite() || sourceFrame < 0.0) return@mapNotNull null
                    val sourceMs = (sourceFrame * 1_000.0 / framesPerSecond)
                        .coerceAtMost(Long.MAX_VALUE.toDouble()).toLong()
                    if (clip.sourceDurationMs != null && sourceMs >= clip.sourceDurationMs) {
                        return@mapNotNull null
                    }
                    val fadeIn = clip.audioMix.fadeInFrames
                    val fadeOut = clip.audioMix.fadeOutFrames
                    var envelope = 1f
                    if (fadeIn > 0) {
                        envelope = min(envelope, (localFrame.toFloat() / fadeIn).coerceIn(0f, 1f))
                    }
                    if (fadeOut > 0) {
                        val remaining = clip.durationFrames - localFrame
                        val fade = if (fadeOut <= 1) 0f
                            else ((remaining - 1).toFloat() / (fadeOut - 1)).coerceIn(0f, 1f)
                        envelope = min(envelope, fade)
                    }
                    ResolvedAudioClip(
                        trackId = track.id,
                        clip = clip,
                        timelineFrame = timelineFrame,
                        sourcePositionMs = sourceMs,
                        effectiveVolume = clip.audioMix.volume * envelope,
                        pan = clip.audioMix.pan,
                    )
                }
            }
            .toList()
    }
}
