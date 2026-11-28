package com.sarim.studio.editor

import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.DrawingPoint
import com.sarim.studio.model.DrawingStroke
import com.sarim.studio.model.FrameDrawingTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameDrawingEditorTest {
    private fun stroke() = DrawingStroke(points = listOf(DrawingPoint(0.1f, 0.2f), DrawingPoint(0.4f, 0.6f)))

    @Test fun samplesHeldExposureAndOnionNeighbours() {
        val track = FrameDrawingTrack(frames = listOf(
            DrawingFrame(frame = 0, exposureFrames = 8, strokes = listOf(stroke())),
            DrawingFrame(frame = 12, exposureFrames = 1, strokes = listOf(stroke())),
            DrawingFrame(frame = 24, exposureFrames = 4, strokes = listOf(stroke())),
        ))
        val held = FrameDrawingEditor.sample(track, 6)
        assertEquals(0, held.current?.frame)
        assertEquals(12, held.next?.frame)
        val gap = FrameDrawingEditor.sample(track, 18)
        assertNull(gap.current)
        assertEquals(12, gap.previous?.frame)
        assertEquals(24, gap.next?.frame)
    }

    @Test fun duplicateFrameCreatesIndependentStrokeIdsAndSortedTimeline() {
        val track = FrameDrawingTrack(frames = listOf(DrawingFrame(frame = 0, strokes = listOf(stroke()))))
        val duplicated = FrameDrawingEditor.duplicateFrame(track, 0, 8)
        assertEquals(listOf(0, 8), duplicated.frames.map { it.frame })
        assertNotEquals(track.frames.single().id, duplicated.frames.last().id)
        assertNotEquals(track.frames.single().strokes.single().id, duplicated.frames.last().strokes.single().id)
    }

    @Test fun upsertAndExposurePreserveOtherFrames() {
        val track = FrameDrawingTrack(frames = listOf(DrawingFrame(frame = 0), DrawingFrame(frame = 10)))
        val updated = FrameDrawingEditor.setExposure(track, 0, 6)
        assertEquals(6, updated.frames.first().exposureFrames)
        assertEquals(10, updated.frames.last().frame)
    }

    @Test fun addsStrokeAtRequestedFrame() {
        val updated = FrameDrawingEditor.addStroke(FrameDrawingTrack(), 5, stroke())
        assertEquals(5, updated.frames.single().frame)
        assertEquals(1, updated.frames.single().strokes.size)
    }
}
