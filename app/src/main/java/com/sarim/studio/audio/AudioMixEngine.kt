package com.sarim.studio.audio

import com.sarim.studio.audio.production.AudioDspChain
import com.sarim.studio.audio.production.AudioDspPreset
import com.sarim.studio.audio.production.AudioDspSettings
import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.AudioClipMixSettings
import com.sarim.studio.model.TimelineKeyframe
import com.sarim.studio.render.TimelineSampler
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Deterministic stereo PCM mixer with track-level volume and per-clip AUDIO_VOLUME envelope keyframes.
 * Decode/resample adapters feed bounded PCM chunks; no master-length PCM buffer is required.
 */
object AudioMixEngine {
    data class PcmClip(
        val startFrame: Int,
        val durationFrames: Int,
        val sourceStartSample: Int,
        val interleavedStereo: FloatArray,
        val settings: AudioClipMixSettings = AudioClipMixSettings(),
        val trackMuted: Boolean = false,
        /** Global source sample-frame index represented by the first frame in this PCM block. */
        val sourceBufferStartSample: Int = 0,
        val playbackRate: Float = 1f,
        val trackVolume: Float = 1f,
        val volumeKeyframes: List<TimelineKeyframe> = emptyList(),
        val keyframeFrameOffset: Int = 0,
    ) {
        init {
            require(startFrame >= 0)
            require(durationFrames > 0)
            require(startFrame <= Int.MAX_VALUE - durationFrames)
            require(sourceStartSample >= 0)
            require(sourceBufferStartSample >= 0)
            require(playbackRate.isFinite() && playbackRate in 0.1f..8f)
            require(trackVolume.isFinite() && trackVolume in 0f..2f)
            require(interleavedStereo.size % 2 == 0)
            require(interleavedStereo.all(Float::isFinite))
        }
    }

    data class MixResult(
        val interleavedStereo: FloatArray,
        val clippedSampleCount: Int,
        val peakBeforeLimiter: Float,
    )

    /** Convenience mixer for short previews only; long videos must use mixChunk repeatedly. */
    fun mix(
        clips: List<PcmClip>,
        sampleRate: Int,
        framesPerSecond: Int,
        totalFrames: Int,
        applyLimiter: Boolean = true,
        masterDsp: AudioDspSettings? = null,
    ): MixResult {
        require(totalFrames in 1..(framesPerSecond * 30)) {
            "Whole-buffer mixing is limited to 30 seconds; use mixChunk for long-form output"
        }
        return mixChunk(clips, sampleRate, framesPerSecond, 0, totalFrames, applyLimiter, masterDsp)
    }

    /**
     * Mixes a half-open timeline frame range into one bounded PCM block.
     * The caller writes each block to an encoder/muxer and releases it before requesting the next.
     */
    fun mixChunk(
        clips: List<PcmClip>,
        sampleRate: Int,
        framesPerSecond: Int,
        startFrame: Int,
        frameCount: Int,
        applyLimiter: Boolean = true,
        masterDsp: AudioDspSettings? = null,
    ): MixResult {
        require(sampleRate in 8_000..192_000)
        require(framesPerSecond in 1..240)
        require(startFrame >= 0 && startFrame <= Int.MAX_VALUE - frameCount)
        require(frameCount in 1..(framesPerSecond * 10))
        val startSample = sampleIndex(startFrame, sampleRate, framesPerSecond)
        val endSample = sampleIndex(startFrame + frameCount, sampleRate, framesPerSecond)
        val outputSampleFrames = endSample - startSample
        require(outputSampleFrames > 0)
        require(outputSampleFrames <= sampleRate * 10)
        val output = FloatArray(outputSampleFrames * 2)

        clips.forEach { clip ->
            if (clip.trackMuted || clip.settings.muted || clip.trackVolume <= 0f) return@forEach
            val clipStart = sampleIndex(clip.startFrame, sampleRate, framesPerSecond)
            val clipEnd = sampleIndex(clip.startFrame + clip.durationFrames, sampleRate, framesPerSecond)
            val overlapStart = maxOf(startSample, clipStart)
            val overlapEnd = minOf(endSample, clipEnd)
            if (overlapStart >= overlapEnd) return@forEach
            val fadeInSamples = sampleIndex(clip.settings.fadeInFrames, sampleRate, framesPerSecond)
            val fadeOutSamples = sampleIndex(clip.settings.fadeOutFrames, sampleRate, framesPerSecond)
            val (leftPan, rightPan) = equalPowerPan(clip.settings.pan)
            val audioKeys = clip.volumeKeyframes.filter { it.property == AnimatedProperty.AUDIO_VOLUME }
            for (globalSample in overlapStart until overlapEnd) {
                val localSample = globalSample - clipStart
                val sourcePosition = clip.sourceStartSample.toDouble() +
                    localSample.toDouble() * clip.playbackRate
                if (sourcePosition < clip.sourceBufferStartSample) continue
                val blockPosition = sourcePosition - clip.sourceBufferStartSample
                val firstSourceFrame = kotlin.math.floor(blockPosition).toInt()
                if (firstSourceFrame < 0) continue
                val sourceFrameCount = clip.interleavedStereo.size / 2
                if (firstSourceFrame >= sourceFrameCount) break
                val secondSourceFrame = (firstSourceFrame + 1).coerceAtMost(sourceFrameCount - 1)
                val fraction = (blockPosition - firstSourceFrame).toFloat()
                val firstIndex = firstSourceFrame * 2
                val secondIndex = secondSourceFrame * 2
                val clipLength = clipEnd - clipStart
                var envelope = 1f
                if (fadeInSamples > 0) {
                    val fadeInGain = if (fadeInSamples <= 1) 1f
                        else (localSample.toFloat() / (fadeInSamples - 1)).coerceIn(0f, 1f)
                    envelope = min(envelope, fadeInGain)
                }
                if (fadeOutSamples > 0) {
                    val remaining = clipLength - localSample
                    val fadeOutGain = if (fadeOutSamples <= 1) 0f
                        else ((remaining - 1).toFloat() / (fadeOutSamples - 1)).coerceIn(0f, 1f)
                    envelope = min(envelope, fadeOutGain)
                }
                val clipVolume = if (audioKeys.isEmpty()) {
                    clip.settings.volume
                } else {
                    val localTimelineFrame = (localSample.toLong() * framesPerSecond / sampleRate).toInt()
                    TimelineSampler.valueAt(
                        audioKeys,
                        AnimatedProperty.AUDIO_VOLUME,
                        localTimelineFrame,
                        clip.settings.volume,
                        clip.keyframeFrameOffset,
                    ).takeIf { it.isFinite() }?.coerceIn(0f, 2f) ?: clip.settings.volume
                }
                val gain = clipVolume * clip.trackVolume * envelope
                val destinationIndex = (globalSample - startSample) * 2
                val sourceLeft = clip.interleavedStereo[firstIndex] +
                    (clip.interleavedStereo[secondIndex] - clip.interleavedStereo[firstIndex]) * fraction
                val sourceRight = clip.interleavedStereo[firstIndex + 1] +
                    (clip.interleavedStereo[secondIndex + 1] - clip.interleavedStereo[firstIndex + 1]) * fraction
                output[destinationIndex] += sourceLeft * gain * leftPan
                output[destinationIndex + 1] += sourceRight * gain * rightPan
            }
        }

        val finalOutput = if (masterDsp != null && masterDsp.preset != AudioDspPreset.NONE) {
            AudioDspChain.processStereo(output, sampleRate, masterDsp)
        } else output
        var peak = 0f
        var clipped = 0
        finalOutput.forEach { if (abs(it) > peak) peak = abs(it) }
        if (applyLimiter) {
            finalOutput.indices.forEach { i ->
                val sample = finalOutput[i]
                if (sample > 1f || sample < -1f) clipped++
                finalOutput[i] = sample.coerceIn(-1f, 1f)
            }
        } else {
            finalOutput.forEach { if (it > 1f || it < -1f) clipped++ }
        }
        return MixResult(finalOutput, clipped, peak)
    }

    private fun sampleIndex(frame: Int, sampleRate: Int, framesPerSecond: Int): Int =
        (frame.toLong() * sampleRate / framesPerSecond).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    fun equalPowerPan(pan: Float): Pair<Float, Float> {
        require(pan.isFinite() && pan in -1f..1f)
        val angle = (pan + 1f) * (PI / 4.0)
        return cos(angle).toFloat() to sin(angle).toFloat()
    }
}
