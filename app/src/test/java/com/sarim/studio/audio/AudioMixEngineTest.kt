package com.sarim.studio.audio

import com.sarim.studio.model.AudioClipMixSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioMixEngineTest {
    @Test fun mixesAtTimelineOffsetAndLeavesSilenceBeforeClip() {
        val clip = AudioMixEngine.PcmClip(
            startFrame = 1, durationFrames = 2, sourceStartSample = 0,
            interleavedStereo = FloatArray(200) { 0.25f },
        )
        val result = AudioMixEngine.mix(listOf(clip), sampleRate = 8_000, framesPerSecond = 240, totalFrames = 4)
        assertEquals(0f, result.interleavedStereo[0], 0f)
        assertTrue(result.interleavedStereo[66] > 0f)
    }

    @Test fun muteAndTrackMuteProduceSilence() {
        val pcm = FloatArray(16) { 0.5f }
        val clipMuted = AudioMixEngine.PcmClip(0, 2, 0, pcm, AudioClipMixSettings(muted = true))
        val trackMuted = AudioMixEngine.PcmClip(0, 2, 0, pcm, trackMuted = true)
        val result = AudioMixEngine.mix(listOf(clipMuted, trackMuted), 8_000, 8, 2)
        assertTrue(result.interleavedStereo.all { it == 0f })
    }

    @Test fun fadesStartAndEndAtZero() {
        val clip = AudioMixEngine.PcmClip(
            0, 4, 0, FloatArray(8_000) { 0.5f },
            AudioClipMixSettings(fadeInFrames = 1, fadeOutFrames = 1),
        )
        val result = AudioMixEngine.mix(listOf(clip), 8_000, 8, 4)
        assertEquals(0f, result.interleavedStereo[0], 0f)
        assertEquals(0f, result.interleavedStereo[result.interleavedStereo.lastIndex - 1], 0f)
    }

    @Test fun panMovesEnergyToRequestedSide() {
        val pcm = FloatArray(32) { 0.5f }
        val left = AudioMixEngine.mix(
            listOf(AudioMixEngine.PcmClip(0, 2, 0, pcm, AudioClipMixSettings(pan = -1f))),
            8_000, 8, 2,
        ).interleavedStereo
        val right = AudioMixEngine.mix(
            listOf(AudioMixEngine.PcmClip(0, 2, 0, pcm, AudioClipMixSettings(pan = 1f))),
            8_000, 8, 2,
        ).interleavedStereo
        assertTrue(left[0] > left[1])
        assertTrue(right[1] > right[0])
    }

    @Test fun limiterBoundsSummedClipsAndReportsPeak() {
        val pcm = FloatArray(16) { 0.9f }
        val clips = listOf(
            AudioMixEngine.PcmClip(0, 2, 0, pcm),
            AudioMixEngine.PcmClip(0, 2, 0, pcm),
        )
        val result = AudioMixEngine.mix(clips, 8_000, 8, 2)
        assertTrue(result.peakBeforeLimiter > 1f)
        assertTrue(result.clippedSampleCount > 0)
        assertTrue(result.interleavedStereo.all { it in -1f..1f })
    }

    @Test fun consecutiveChunksMatchSinglePreviewMix() {
        val pcm = FloatArray(8_000) { if (it % 2 == 0) 0.2f else -0.2f }
        val clip = AudioMixEngine.PcmClip(
            startFrame = 0, durationFrames = 4, sourceStartSample = 0,
            interleavedStereo = pcm,
            settings = AudioClipMixSettings(fadeInFrames = 1, fadeOutFrames = 1),
        )
        val whole = AudioMixEngine.mix(listOf(clip), 8_000, 8, 4).interleavedStereo
        val first = AudioMixEngine.mixChunk(listOf(clip), 8_000, 8, 0, 2).interleavedStereo
        val second = AudioMixEngine.mixChunk(listOf(clip), 8_000, 8, 2, 2).interleavedStereo
        assertTrue(whole.contentEquals(first + second))
    }

    @Test fun interpolatesFractionalSourcePositionsForSlowPlayback() {
        val pcm = FloatArray(400) { (it / 2) * 0.01f }
        val clip = AudioMixEngine.PcmClip(
            startFrame = 0, durationFrames = 1, sourceStartSample = 0,
            interleavedStereo = pcm, playbackRate = 0.5f,
        )
        val result = AudioMixEngine.mixChunk(listOf(clip), 8_000, 240, 0, 1)
        assertTrue(result.interleavedStereo[2] > 0f)
        assertTrue(result.interleavedStereo[2] < result.interleavedStereo[4])
    }

    @Test fun mixesFromAWindowedSourcePcmBlock() {
        val sourceWindow = FloatArray(2_000) { 0.4f }
        val clip = AudioMixEngine.PcmClip(
            startFrame = 0,
            durationFrames = 2,
            sourceStartSample = 0,
            interleavedStereo = sourceWindow,
            sourceBufferStartSample = 1_000,
        )
        val secondTimelineSecond = AudioMixEngine.mixChunk(
            listOf(clip), sampleRate = 8_000, framesPerSecond = 8,
            startFrame = 1, frameCount = 1,
        )
        assertTrue(secondTimelineSecond.interleavedStereo[0] > 0f)
    }

    @Test fun wholeBufferHelperRejectsLongFormAllocation() {
        val exception = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            AudioMixEngine.mix(emptyList(), 48_000, 24, 24 * 60)
        }
        assertTrue(exception.message!!.contains("mixChunk"))
    }

    @Test fun equalPowerPanIsSymmetricAtCenter() {
        val (left, right) = AudioMixEngine.equalPowerPan(0f)
        assertEquals(left, right, 0.00001f)
    }
}
