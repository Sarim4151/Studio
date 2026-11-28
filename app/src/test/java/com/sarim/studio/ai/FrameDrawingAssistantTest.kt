package com.sarim.studio.ai

import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.DrawingPoint
import com.sarim.studio.model.DrawingStroke
import com.sarim.studio.model.FrameDrawingTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FrameDrawingAssistantTest {
    @Test fun requestCarriesStyleIdentityAndAdjacentFrameContext() {
        val track = FrameDrawingTrack(
            styleId = "ink-anime",
            identityReferenceAssetIds = listOf("character-ref-1"),
            frames = listOf(DrawingFrame(frame = 0), DrawingFrame(frame = 12)),
        )
        val request = FrameDrawingAssistant.request(track, 6, "Draw the character turning left")
        assertEquals("ink-anime", request.styleId)
        assertEquals(listOf("character-ref-1"), request.identityReferenceAssetIds)
        assertEquals(0, request.previousFrame?.frame)
        assertEquals(12, request.nextFrame?.frame)
    }

    @Test fun responseRejectsMissingModelOrPromptProvenance() {
        val request = FrameDrawingAssistant.request(FrameDrawingTrack(), 4, "Continue")
        val invalid = DrawingFrame(frame = 4, prompt = "Different prompt", generatedByModel = "provider/model")
        assertThrows(IllegalArgumentException::class.java) {
            FrameDrawingAssistant.validateResponse(request, FrameDrawingResponse(invalid, "provider", "model"))
        }
        val missingModel = invalid.copy(prompt = "Continue", generatedByModel = null)
        assertThrows(IllegalArgumentException::class.java) {
            FrameDrawingAssistant.validateResponse(request, FrameDrawingResponse(missingModel, "provider", "model"))
        }
    }

    @Test fun responseRequiresMatchingFrameAndModelProvenance() {
        val request = FrameDrawingAssistant.request(FrameDrawingTrack(), 4, "Continue")
        val frame = DrawingFrame(frame = 4, generatedByModel = "provider/model", prompt = "Continue",
            strokes = listOf(DrawingStroke(points = listOf(DrawingPoint(0.2f, 0.2f)))))
        FrameDrawingAssistant.validateResponse(request, FrameDrawingResponse(frame, "provider", "model"))
        assertThrows(IllegalArgumentException::class.java) {
            FrameDrawingAssistant.validateResponse(request, FrameDrawingResponse(frame.copy(frame = 5), "provider", "model"))
        }
    }
}
