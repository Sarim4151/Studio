package com.sarim.studio.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderSegmentPlannerTest {
    @Test
    fun fifteenMinuteVideoAt24FpsBecomesThreeFiveMinuteSegments() {
        val segments = RenderSegmentPlanner.plan(totalFrames = 15 * 60 * 24, targetSegmentFrames = 5 * 60 * 24)
        assertEquals(3, segments.size)
        assertEquals(listOf(0, 7200, 14400), segments.map { it.startFrame })
        assertEquals(listOf(7200, 14400, 21600), segments.map { it.endFrameExclusive })
    }

    @Test
    fun prefersNearbySceneBoundary() {
        val segments = RenderSegmentPlanner.plan(
            totalFrames = 1_000,
            targetSegmentFrames = 400,
            preferredBoundaries = listOf(390, 790),
        )
        assertEquals(listOf(390, 790, 1_000), segments.map { it.endFrameExclusive })
    }

    @Test
    fun segmentsAreContiguousAndCoverEveryFrameExactlyOnce() {
        val segments = RenderSegmentPlanner.plan(1_037, 300, listOf(280, 610, 900))
        assertEquals(0, segments.first().startFrame)
        assertEquals(1_037, segments.last().endFrameExclusive)
        segments.zipWithNext().forEach { (left, right) ->
            assertEquals(left.endFrameExclusive, right.startFrame)
        }
        assertEquals(1_037, segments.sumOf { it.frameCount })
        assertTrue(segments.all { it.frameCount > 0 })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroDuration() {
        RenderSegmentPlanner.plan(0, 100)
    }
}
