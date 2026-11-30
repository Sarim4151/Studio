package com.sarim.studio.audio

import com.sarim.studio.model.AudioClipMixSettings
import com.sarim.studio.model.TimelineKeyframe

data class FileBackedAudioClip(
    val startFrame: Int,
    val durationFrames: Int,
    val sourceStartSample: Int,
    val source: Pcm16AudioFile,
    val settings: AudioClipMixSettings = AudioClipMixSettings(),
    val trackMuted: Boolean = false,
    val playbackRate: Float = 1f,
    val trackVolume: Float = 1f,
    val volumeKeyframes: List<TimelineKeyframe> = emptyList(),
    val keyframeFrameOffset: Int = 0,
)

/** Loads only the source windows needed by one bounded timeline mix block. */
object AudioTimelineMixer {
    fun mixChunk(
        clips: List<FileBackedAudioClip>,
        sampleRate: Int,
        framesPerSecond: Int,
        startFrame: Int,
        frameCount: Int,
        applyLimiter: Boolean = true,
    ): AudioMixEngine.MixResult {
        require(sampleRate in 8_000..192_000)
        require(framesPerSecond in 1..240)
        require(startFrame >= 0 && startFrame <= Int.MAX_VALUE - frameCount)
        require(frameCount in 1..(framesPerSecond * 10))
        val outputStart = sampleIndex(startFrame, sampleRate, framesPerSecond)
        val outputEnd = sampleIndex(startFrame + frameCount, sampleRate, framesPerSecond)
        val windows = clips.mapNotNull { clip ->
            require(clip.source.sampleRate == sampleRate) {
                "PCM source must be decoded to the mix sample rate before timeline mixing"
            }
            require(clip.startFrame >= 0 && clip.durationFrames > 0 && clip.sourceStartSample >= 0)
            require(clip.playbackRate.isFinite() && clip.playbackRate in 0.1f..8f)
            if (clip.trackMuted || clip.settings.muted) return@mapNotNull null
            val clipStart = sampleIndex(clip.startFrame, sampleRate, framesPerSecond)
            val clipEnd = sampleIndex(clip.startFrame + clip.durationFrames, sampleRate, framesPerSecond)
            val overlapStart = maxOf(outputStart, clipStart)
            val overlapEnd = minOf(outputEnd, clipEnd)
            if (overlapStart >= overlapEnd) return@mapNotNull null
            val sourceOffset = ((overlapStart - clipStart).toDouble() * clip.playbackRate).toLong()
            val sourceStart = clip.sourceStartSample.toLong() + sourceOffset
            require(sourceStart <= Int.MAX_VALUE.toLong())
            val sourceStartSample = sourceStart.toInt()
            val sourceFrames = kotlin.math.ceil((overlapEnd - overlapStart) * clip.playbackRate.toDouble())
                .toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt() + 1
            val pcmWindow = Pcm16FileIO.readWindow(clip.source.file, sourceStartSample.toLong(), sourceFrames)
            AudioMixEngine.PcmClip(
                startFrame = clip.startFrame,
                durationFrames = clip.durationFrames,
                sourceStartSample = clip.sourceStartSample,
                interleavedStereo = pcmWindow,
                settings = clip.settings,
                trackMuted = clip.trackMuted,
                sourceBufferStartSample = sourceStartSample,
                playbackRate = clip.playbackRate,
                trackVolume = clip.trackVolume,
                volumeKeyframes = clip.volumeKeyframes,
                keyframeFrameOffset = clip.keyframeFrameOffset,
            )
        }
        return AudioMixEngine.mixChunk(
            windows, sampleRate, framesPerSecond, startFrame, frameCount, applyLimiter,
        )
    }

    private fun sampleIndex(frame: Int, sampleRate: Int, framesPerSecond: Int): Long =
        frame.toLong() * sampleRate / framesPerSecond
}
