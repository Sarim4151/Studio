package com.sarim.studio.render

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Time-based animation helpers. All time values are seconds and output is deterministic. */
object AnimationMath {
    fun progress(timeSeconds: Float, startSeconds: Float, durationSeconds: Float): Float {
        if (durationSeconds <= 0f) return if (timeSeconds < startSeconds) 0f else 1f
        return ((timeSeconds - startSeconds) / durationSeconds).coerceIn(0f, 1f)
    }

    fun lerp(from: Float, to: Float, fraction: Float): Float =
        from + (to - from) * fraction.coerceIn(0f, 1f)

    fun easeInOut(fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f)
        return (1f - cos(PI.toFloat() * t)) / 2f
    }

    fun easeOut(fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f)
        return sin((PI.toFloat() / 2f) * t)
    }
}
