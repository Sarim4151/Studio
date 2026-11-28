package com.sarim.studio.audio

import com.sarim.studio.model.AudioClipMixSettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Deterministic stereo PCM mixer. Decoding, encoding and URI access are deliberately separate:
 * Android MediaCodec/MediaExtractor adapters can feed decoded interleaved PCM into this core.
 */
object AudioMixEngine {
    data class PcmClip(
        val startFrame: Int,
        val durationFrames: Int,
        val sourceStartSample: Int,
        val interleavedStereo: FloatArray,
        val settings: AudioClipMixSettings = AudioClipMixSettings(),
        val trackMuted: Boolean = false,
    ) {
        init {
            require(startFrame >= 0)
            require(durationFrames > 0)
            require(sourceStartSample >= 0)
            require(interleavedStereo.size % 2 == 0)
            require(interleavedStereo.all(Float::isFinite))
        }
    }

    data class MixResult(
        val interleavedStereo: FloatArray,
        val clippedSampleCount: Int,
        val peakBeforeLimiter: Float,
    )

    fun mix(
        clips: List<PcmClip>,
        sampleRate: Int,
        framesPerSecond: Int,
        totalFrames: Int,
        applyLimiter: Boolean = true,
    ): MixResult {
        require(sampleRate in 8_000..192_000)
        require(framesPerSecond in 1..240)
        require(totalFrames > 0)
        val samplesPerFrame = sampleRate.toDouble() / framesPerSecond
        val outputFrames = (totalFrames.toDouble() * samplesPerFrame).toInt()
        require(outputFrames in 1..(sampleRate * 60 * 60 * 4)) { "Mix output exceeds four-hour safety limit" }
        val output = FloatArray(outputFrames * 2)

        clips.forEach { clip ->
            if (clip.trackMuted || clip.settings.muted) return@forEach
            val start = (clip.startFrame * samplesPerFrame).toInt()
            val end = min(outputFrames, ((clip.startFrame + clip.durationFrames) * samplesPerFrame).toInt())
            val fadeInSamples = (clip.settings.fadeInFrames * samplesPerFrame).toInt()
            val fadeOutSamples = (clip.settings.fadeOutFrames * samplesPerFrame).toInt()
            val panAngle = (clip.settings.pan + 1f) * (PI / 4.0)
            val leftPan = cos(panAngle).toFloat() * 1.41421356f
            val rightPan = sin(panAngle).toFloat() * 1.41421356f
            for (outFrame in start until end) {
                val localFrame = outFrame - start
                val sourceFrame = clip.sourceStartSample + localFrame
                val sourceIndex = sourceFrame * 2
                if (sourceIndex + 1 >= clip.interleavedStereo.size) break
                val clipLength = end - start
                var envelope = 1f
                if (fadeInSamples > 0) envelope = min(envelope, (localFrame.toFloat() / fadeInSamples).coerceIn(0f, 1f))
                if (fadeOutSamples > 0) {
                    val remaining = clipLength - localFrame
                    val fadeOutGain = if (fadeOutSamples <= 1) 0f
                        else ((remaining - 1).toFloat() / (fadeOutSamples - 1)).coerceIn(0f, 1f)
                    envelope = min(envelope, fadeOutGain)
                }
                val gain = clip.settings.volume * envelope
                output[outFrame * 2] += clip.interleavedStereo[sourceIndex] * gain * leftPan
                output[outFrame * 2 + 1] += clip.interleavedStereo[sourceIndex + 1] * gain * rightPan
            }
        }

        var peak = 0f
        var clipped = 0
        output.forEach { if (kotlin.math.abs(it) > peak) peak = kotlin.math.abs(it) }
        if (applyLimiter) {
            output.indices.forEach { i ->
                val sample = output[i]
                if (sample > 1f || sample < -1f) clipped++
                // A bounded, transparent hard ceiling. Loudness normalization is a separate pass.
                output[i] = sample.coerceIn(-1f, 1f)
            }
        } else {
            output.forEach { if (it > 1f || it < -1f) clipped++ }
        }
        return MixResult(output, clipped, peak)
    }

    fun equalPowerPan(pan: Float): Pair<Float, Float> {
        require(pan.isFinite() && pan in -1f..1f)
        val angle = (pan + 1f) * (PI / 4.0)
        return cos(angle).toFloat() * 1.41421356f to sin(angle).toFloat() * 1.41421356f
    }
}
