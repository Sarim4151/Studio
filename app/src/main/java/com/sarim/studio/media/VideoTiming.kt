package com.sarim.studio.media

import kotlin.math.ceil

/** Converts source duration into timeline frames without truncating the final partial frame. */
object VideoTiming {
    fun framesForDuration(durationMs: Long?, framesPerSecond: Int, fallbackFrames: Int): Int {
        require(framesPerSecond > 0) { "Frame rate must be positive" }
        require(fallbackFrames > 0) { "Fallback duration must be positive" }
        if (durationMs == null || durationMs <= 0L) return fallbackFrames
        val frames = ceil(durationMs.toDouble() * framesPerSecond / 1_000.0)
        return frames.coerceIn(1.0, Int.MAX_VALUE.toDouble()).toInt()
    }
}
