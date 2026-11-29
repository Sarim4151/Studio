package com.sarim.studio.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptivePreviewDimensionsTest {
    @Test fun doesNotUpscaleSmallViewport() {
        assertEquals(PreviewDimensions(720, 480), AdaptivePreviewDimensions.resolve(720, 480, 960))
    }

    @Test fun capsLongEdgeAndPreservesViewportAspect() {
        val result = AdaptivePreviewDimensions.resolve(1080, 2400, 960)
        assertEquals(432, result.width)
        assertEquals(960, result.height)
        assertTrue(result.width <= 960 && result.height <= 960)
    }

    @Test fun rejectsInvalidDimensions() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            AdaptivePreviewDimensions.resolve(0, 480, 960)
        }
    }
}
