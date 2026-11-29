package com.sarim.studio.render

import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineTrackKind

/** Filters linked procedural graphics through their owning clip, track and layer visibility. */
object TimelineLinkedGraphicVisibilityResolver {
    fun visibleGraphics(scene: StudioScene): List<GraphicElement> {
        val layers = scene.layers.associateBy { it.id }
        val linkedClips = scene.tracks.flatMap { track ->
            track.clips.map { clip -> Triple(track, clip, layers[clip.layerId]) }
        }
        return scene.graphics.filter { element ->
            if (!element.visible) return@filter false
            val clipId = element.timelineClipId ?: return@filter true
            linkedClips.any { (track, clip, layer) ->
                clip.id == clipId && !track.muted && clip.visible && clip.opacity > 0f &&
                    layer?.visible == true && layer.kind.name == track.kind.name &&
                    track.kind in setOf(
                        TimelineTrackKind.TEXT, TimelineTrackKind.VECTOR, TimelineTrackKind.IMAGE,
                        TimelineTrackKind.DRAWING, TimelineTrackKind.CHARACTER,
                    )
            }
        }
    }
}
