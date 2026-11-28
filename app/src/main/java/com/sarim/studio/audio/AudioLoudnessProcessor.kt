package com.sarim.studio.audio

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

data class RmsLoudness(
    val rms: Float,
    val dbfs: Float,
    val samplePeak: Float,
)

/** Transparent RMS loudness tools. These are not EBU R128 / LUFS measurements. */
object AudioLoudnessProcessor {
    fun measure(interleavedPcm: FloatArray): RmsLoudness {
        require(interleavedPcm.isNotEmpty())
        require(interleavedPcm.all(Float::isFinite))
        var sumSquares = 0.0
        var peak = 0f
        interleavedPcm.forEach { sample ->
            sumSquares += sample.toDouble() * sample
            peak = max(peak, abs(sample))
        }
        val rms = sqrt(sumSquares / interleavedPcm.size).toFloat()
        val dbfs = if (rms <= 0f) Float.NEGATIVE_INFINITY else (20.0 * ln(rms.toDouble()) / ln(10.0)).toFloat()
        return RmsLoudness(rms, dbfs, peak)
    }

    /** Applies constant gain to approach target RMS dBFS, then enforces a sample-peak ceiling. */
    fun normalizeRms(
        interleavedPcm: FloatArray,
        targetDbfs: Float = -18f,
        peakCeiling: Float = 0.98f,
    ): FloatArray {
        require(interleavedPcm.all(Float::isFinite))
        require(targetDbfs in -60f..0f)
        require(peakCeiling in 0.1f..1f)
        if (interleavedPcm.isEmpty()) return interleavedPcm.copyOf()
        val measured = measure(interleavedPcm)
        if (measured.rms <= 0f) return interleavedPcm.copyOf()
        val targetRms = Math.pow(10.0, targetDbfs / 20.0).toFloat()
        var gain = targetRms / measured.rms
        if (measured.samplePeak > 0f) {
            gain = minOf(gain, peakCeiling / measured.samplePeak)
        }
        return FloatArray(interleavedPcm.size) { (interleavedPcm[it] * gain).coerceIn(-peakCeiling, peakCeiling) }
    }
}

/**
 * Applies side-chain ducking to a stereo bed using a mono or stereo side-chain envelope.
 * The attack/release coefficients are calculated from milliseconds and the supplied sample rate.
 */
object SidechainDucker {
    fun apply(
        bedStereo: FloatArray,
        sidechainInterleaved: FloatArray,
        sidechainChannels: Int,
        sampleRate: Int,
        threshold: Float = 0.08f,
        duckAmount: Float = 0.45f,
        attackMs: Float = 15f,
        releaseMs: Float = 280f,
    ): FloatArray {
        require(bedStereo.size % 2 == 0)
        require(sidechainChannels in 1..8 && sidechainInterleaved.size % sidechainChannels == 0)
        require(sampleRate in 8_000..192_000)
        require(threshold in 0.001f..1f && duckAmount in 0f..1f)
        require(attackMs in 1f..500f && releaseMs in 1f..5_000f)
        require(bedStereo.all(Float::isFinite) && sidechainInterleaved.all(Float::isFinite))
        val frames = bedStereo.size / 2
        if (frames == 0 || duckAmount == 0f) return bedStereo.copyOf()
        val sidechainFrames = sidechainInterleaved.size / sidechainChannels
        val attack = kotlin.math.exp(-1.0 / (attackMs * sampleRate / 1000.0)).toFloat()
        val release = kotlin.math.exp(-1.0 / (releaseMs * sampleRate / 1000.0)).toFloat()
        val output = bedStereo.copyOf()
        var envelope = 0f
        for (frame in 0 until frames) {
            var peak = 0f
            if (frame < sidechainFrames) {
                val offset = frame * sidechainChannels
                for (channel in 0 until sidechainChannels) {
                    peak = max(peak, abs(sidechainInterleaved[offset + channel]))
                }
            }
            val coefficient = if (peak > envelope) attack else release
            envelope = coefficient * envelope + (1f - coefficient) * peak
            val amount = ((envelope - threshold) / (1f - threshold)).coerceIn(0f, 1f)
            val gain = 1f - duckAmount * amount
            output[frame * 2] *= gain
            output[frame * 2 + 1] *= gain
        }
        return output
    }
}
