package com.sarim.studio.editor

object TimelinePlaybackClock {
    fun nextFrame(currentFrame: Int, durationFrames: Int, loop: Boolean = true): Int {
        require(durationFrames >= 1)
        require(currentFrame >= 0)
        val lastFrame = durationFrames - 1
        if (currentFrame >= lastFrame) return if (loop) 0 else lastFrame
        return currentFrame + 1
    }

    fun frameDurationMs(framesPerSecond: Int): Long {
        require(framesPerSecond in 1..240)
        return (1000.0 / framesPerSecond).toLong().coerceAtLeast(1L)
    }
}
