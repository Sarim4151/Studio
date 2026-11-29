package com.sarim.studio.render

import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineLinkedGraphicVisibilityResolverTest {
    private fun scene(trackMuted: Boolean = false, layerVisible: Boolean = true, clipVisible: Boolean = true): StudioScene {
        val clip = TimelineClip(id = "caption", layerId = "text-layer", durationFrames = 12, visible = clipVisible)
        return StudioScene(
            title = "Captions",
            layers = listOf(StudioLayer(id = "text-layer", name = "Captions", kind = LayerKind.TEXT, visible = layerVisible)),
            tracks = listOf(TimelineTrack(id = "text-track", name = "Captions", kind = TimelineTrackKind.TEXT, muted = trackMuted, clips = listOf(clip))),
            graphics = listOf(
                GraphicElement(id = "panel", kind = GraphicElementKind.ROUNDED_RECTANGLE, timelineClipId = "caption", timelineStartFrame = 0, timelineDurationFrames = 12),
                GraphicElement(id = "line", kind = GraphicElementKind.TEXT, text = "Caption", timelineClipId = "caption", timelineStartFrame = 0, timelineDurationFrames = 12),
                GraphicElement(id = "static", kind = GraphicElementKind.TEXT, text = "Unlinked"),
            ),
        )
    }

    @Test fun linkedGraphicsFollowClipTrackAndLayerVisibilityWhileUnlinkedGraphicsRemain() {
        assertEquals(3, TimelineLinkedGraphicVisibilityResolver.visibleGraphics(scene()).size)
        assertEquals(1, TimelineLinkedGraphicVisibilityResolver.visibleGraphics(scene(trackMuted = true)).size)
        assertEquals(1, TimelineLinkedGraphicVisibilityResolver.visibleGraphics(scene(layerVisible = false)).size)
        assertEquals(1, TimelineLinkedGraphicVisibilityResolver.visibleGraphics(scene(clipVisible = false)).size)
        assertTrue(TimelineLinkedGraphicVisibilityResolver.visibleGraphics(scene()).any { it.id == "static" })
    }
}
