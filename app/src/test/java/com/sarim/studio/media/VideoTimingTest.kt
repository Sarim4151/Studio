package com.sarim.studio.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoTimingTest {
    @Test fun roundsPartialFrameUp() {
        assertEquals(241, VideoTiming.framesForDuration(10_001L, 24, 120))
    }

    @Test fun exactDurationUsesExactFrameCount() {
        assertEquals(240, VideoTiming.framesForDuration(10_000L, 24, 120))
    }

    @Test fun unknownDurationUsesSceneFallback() {
        assertEquals(120, VideoTiming.framesForDuration(null, 24, 120))
        assertEquals(120, VideoTiming.framesForDuration(0L, 24, 120))
    }

    @Test fun clampsUnrepresentablyLongSources() {
        assertEquals(Int.MAX_VALUE, VideoTiming.framesForDuration(Long.MAX_VALUE, 120, 120))
    }

    @Test fun rejectsInvalidFrameRatesAndFallbacks() {
        assertThrows(IllegalArgumentException::class.java) {
            VideoTiming.framesForDuration(1_000L, 0, 120)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VideoTiming.framesForDuration(null, 24, 0)
        }
    }
}
