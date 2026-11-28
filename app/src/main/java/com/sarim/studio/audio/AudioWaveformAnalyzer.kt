package com.sarim.studio.audio

import kotlin.math.abs
import kotlin.math.sqrt

data class WaveformBin(val peak: Float, val rms: Float)

/** Generates compact waveform summaries from disk-backed PCM without loading the full clip. */
object AudioWaveformAnalyzer {
    fun analyze(
        source: Pcm16AudioFile,
        binCount: Int,
        startFrame: Long = 0L,
        frameCount: Long = (source.frameCount - startFrame).coerceAtLeast(0L),
    ): List<WaveformBin> {
        require(binCount in 1..20_000)
        require(startFrame >= 0L && frameCount >= 0L)
        if (frameCount == 0L) return List(binCount) { WaveformBin(0f, 0f) }
        return List(binCount) { index ->
            val from = startFrame + frameCount * index / binCount
            val until = startFrame + frameCount * (index + 1) / binCount
            val count = (until - from).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val samples = Pcm16FileIO.readWindow(source.file, from, count)
            if (samples.isEmpty()) WaveformBin(0f, 0f) else {
                var peak = 0f
                var sum = 0.0
                samples.forEach { sample ->
                    val magnitude = abs(sample)
                    if (magnitude > peak) peak = magnitude
                    sum += sample.toDouble() * sample
                }
                WaveformBin(peak, sqrt(sum / samples.size).toFloat())
            }
        }
    }
}
