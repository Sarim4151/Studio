package com.sarim.studio.render

import com.sarim.studio.model.RenderSegment

/**
 * Splits a master timeline into bounded, resumable frame ranges.
 * Scene/shot boundaries are preferred near the target size; segments never overlap.
 */
object RenderSegmentPlanner {
    fun plan(
        totalFrames: Int,
        targetSegmentFrames: Int,
        preferredBoundaries: List<Int> = emptyList(),
        boundaryTolerancePercent: Int = 25,
    ): List<RenderSegment> {
        require(totalFrames > 0) { "totalFrames must be positive" }
        require(targetSegmentFrames > 0) { "targetSegmentFrames must be positive" }
        require(boundaryTolerancePercent in 0..100) { "boundaryTolerancePercent must be 0..100" }

        val boundaries = preferredBoundaries.filter { it in 1 until totalFrames }.distinct().sorted()
        val tolerance = (targetSegmentFrames.toLong() * boundaryTolerancePercent / 100L).toInt()
        val result = mutableListOf<RenderSegment>()
        var cursor = 0
        while (cursor < totalFrames) {
            val ideal = (cursor.toLong() + targetSegmentFrames).coerceAtMost(totalFrames.toLong()).toInt()
            if (ideal == totalFrames) {
                result += RenderSegment(result.size, cursor, totalFrames)
                break
            }
            val lower = (ideal - tolerance).coerceAtLeast(cursor + 1)
            val upper = (ideal + tolerance).coerceAtMost(totalFrames)
            val boundary = boundaries.asSequence()
                .filter { it in lower..ideal }
                .minWithOrNull(compareBy<Int> { kotlin.math.abs(it - ideal) }.thenBy { it })
                ?: ideal
            result += RenderSegment(result.size, cursor, boundary)
            cursor = boundary
        }
        return result
    }
}
