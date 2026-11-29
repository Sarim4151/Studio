package com.sarim.studio.render

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineKeyframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineSamplerTest {
    @Test
    fun clipActivityUsesAbsoluteProjectFrames() {
        val clip = TimelineClip(layerId = "layer", startFrame = 30, durationFrames = 60)
        assertFalse(TimelineSampler.isActive(clip, 29))
        assertTrue(TimelineSampler.isActive(clip, 30))
        assertTrue(TimelineSampler.isActive(clip, 89))
        assertFalse(TimelineSampler.isActive(clip, 90))
    }

    @Test
    fun keyframesInterpolateDeterministically() {
        val points = listOf(
            TimelineKeyframe(frame = 0, property = AnimatedProperty.POSITION_X, value = 0f),
            TimelineKeyframe(frame = 20, property = AnimatedProperty.POSITION_X, value = 100f),
        )
        assertEquals(50f, TimelineSampler.valueAt(points, AnimatedProperty.POSITION_X, 10, -1f))
        assertEquals(0f, TimelineSampler.valueAt(points, AnimatedProperty.POSITION_X, -2, -1f))
        assertEquals(100f, TimelineSampler.valueAt(points, AnimatedProperty.POSITION_X, 30, -1f))
    }

    @Test
    fun easingIsAppliedBetweenKeyframes() {
        val points = listOf(
            TimelineKeyframe(
                frame = 0,
                property = AnimatedProperty.OPACITY,
                value = 0f,
                easingToNext = KeyframeEasing.EASE_IN,
            ),
            TimelineKeyframe(frame = 10, property = AnimatedProperty.OPACITY, value = 1f),
        )
        assertEquals(0.25f, TimelineSampler.valueAt(points, AnimatedProperty.OPACITY, 5, 0f))
    }

    @Test
    fun keyframeFrameOffsetPreservesOriginalEasedCurveAcrossSplit() {
        val points = listOf(
            TimelineKeyframe(frame = 0, property = AnimatedProperty.POSITION_X, value = 0f,
                easingToNext = KeyframeEasing.EASE_IN_OUT),
            TimelineKeyframe(frame = 59, property = AnimatedProperty.POSITION_X, value = 1f),
        )
        val original = TimelineSampler.valueAt(points, AnimatedProperty.POSITION_X, 35, 0f)
        val rightSegment = TimelineSampler.valueAt(points, AnimatedProperty.POSITION_X, 5, 0f, frameOffset = 30)
        assertEquals(original, rightSegment, 0f)
    }

    @Test
    fun sourceFrameAccountsForPlaybackRate() {
        val clip = TimelineClip(layerId = "video", startFrame = 12, sourceInFrame = 8, playbackRate = 2f)
        assertEquals(18, TimelineSampler.sourceFrame(clip, 17))
    }
}
