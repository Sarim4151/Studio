package com.sarim.studio.media

import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrackKind

data class ResolvedVideoClip(
    val trackId: String,
    val clip: TimelineClip,
    val timelineFrame: Int,
    val sourcePositionMs: Long,
)

/** Resolves video clips that should contribute a frame at a scene-local playhead position. */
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
                    if (clip.sourceUri.isNullOrBlank() || !clip.visible || clip.opacity <= 0f ||
                        localFrame < 0 || localFrame >= clip.durationFrames
                    ) {
                        return@mapNotNull null
                    }
                    // A clip without a real, visible VIDEO layer is malformed. Treating a missing
                    // layer as visible allowed orphaned clips to leak into preview/export callers.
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
                    ResolvedVideoClip(
                        trackId = track.id,
                        clip = clip,
                        timelineFrame = timelineFrame,
                        sourcePositionMs = sourceMs,
                    )
                }
            }
            .toList()
    }
}
