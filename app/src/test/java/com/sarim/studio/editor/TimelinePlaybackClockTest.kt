package com.sarim.studio.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TimelinePlaybackClockTest {
    @Test fun advancesAndLoopsAtTimelineEnd() {
        assertEquals(4, TimelinePlaybackClock.nextFrame(3, 10))
        assertEquals(0, TimelinePlaybackClock.nextFrame(9, 10))
    }

    @Test fun canHoldAtLastFrameWhenLoopingIsDisabled() {
        assertEquals(9, TimelinePlaybackClock.nextFrame(9, 10, loop = false))
    }

    @Test fun computesFrameDurationFromFps() {
        assertEquals(41L, TimelinePlaybackClock.frameDurationMs(24))
        assertEquals(33L, TimelinePlaybackClock.frameDurationMs(30))
    }

    @Test fun rejectsInvalidClockInputs() {
        assertThrows(IllegalArgumentException::class.java) { TimelinePlaybackClock.nextFrame(0, 0) }
        assertThrows(IllegalArgumentException::class.java) { TimelinePlaybackClock.frameDurationMs(0) }
    }
}
