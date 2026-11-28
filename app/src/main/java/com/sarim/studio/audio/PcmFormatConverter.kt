package com.sarim.studio.audio

import kotlin.math.roundToInt

/** PCM channel conversion helpers. Input is interleaved and already normalized to Float [-1, 1]. */
object PcmFormatConverter {
    fun toStereo(interleaved: FloatArray, channels: Int): FloatArray {
        require(channels in 1..8)
        require(interleaved.size % channels == 0)
        if (channels == 2) return interleaved.copyOf()
        val frames = interleaved.size / channels
        val output = FloatArray(frames * 2)
        for (frame in 0 until frames) {
            val offset = frame * channels
            val left: Float
            val right: Float
            when (channels) {
                1 -> {
                    left = interleaved[offset]
                    right = left
                }
                else -> {
                    // Conventional channel order: L, R, C, LFE, Ls, Rs, ...
                    val center = if (channels > 2) interleaved[offset + 2] * 0.70710677f else 0f
                    val lfe = if (channels > 3) interleaved[offset + 3] * 0.5f else 0f
                    val leftSurround = if (channels > 4) interleaved[offset + 4] * 0.70710677f else 0f
                    val rightSurround = if (channels > 5) interleaved[offset + 5] * 0.70710677f else 0f
                    val leftExtra = if (channels > 6) interleaved[offset + 6] * 0.5f else 0f
                    val rightExtra = if (channels > 7) interleaved[offset + 7] * 0.5f else 0f
                    left = (interleaved[offset] + center + lfe + leftSurround + leftExtra).coerceIn(-1f, 1f)
                    right = (interleaved[offset + 1] + center + lfe + rightSurround + rightExtra).coerceIn(-1f, 1f)
                }
            }
            output[frame * 2] = left.coerceIn(-1f, 1f)
            output[frame * 2 + 1] = right.coerceIn(-1f, 1f)
        }
        return output
    }

    /** Linear interpolation for bounded PCM blocks; use consistent block boundaries in a stream adapter. */
    fun resampleLinear(
        interleaved: FloatArray,
        channels: Int,
        sourceRate: Int,
        targetRate: Int,
    ): FloatArray {
        require(channels in 1..8)
        require(interleaved.size % channels == 0)
        require(sourceRate in 8_000..192_000 && targetRate in 8_000..192_000)
        if (sourceRate == targetRate || interleaved.isEmpty()) return interleaved.copyOf()
        val sourceFrames = interleaved.size / channels
        val targetFrames = (sourceFrames.toDouble() * targetRate / sourceRate).roundToInt().coerceAtLeast(1)
        val output = FloatArray(targetFrames * channels)
        for (frame in 0 until targetFrames) {
            val position = frame.toDouble() * sourceRate / targetRate
            val first = position.toInt().coerceIn(0, sourceFrames - 1)
            val second = (first + 1).coerceAtMost(sourceFrames - 1)
            val fraction = (position - first).toFloat()
            for (channel in 0 until channels) {
                val a = interleaved[first * channels + channel]
                val b = interleaved[second * channels + channel]
                output[frame * channels + channel] = (a + (b - a) * fraction).coerceIn(-1f, 1f)
            }
        }
        return output
    }
}
