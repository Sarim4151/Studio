package com.sarim.studio.audio

import com.sarim.studio.model.AudioClipMixSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioMixEngineTest {
    @Test fun mixesAtTimelineOffsetAndLeavesSilenceBeforeClip() {
        val clip = AudioMixEngine.PcmClip(
            startFrame = 1, durationFrames = 2, sourceStartSample = 0,
            interleavedStereo = FloatArray(16) { 0.25f },
        )
        val result = AudioMixEngine.mix(listOf(clip), sampleRate = 8_000, framesPerSecond = 8, totalFrames = 4)
        assertEquals(0f, result.interleavedStereo[0], 0f)
        assertTrue(result.interleavedStereo[2] > 0f)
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

    @Test fun equalPowerPanIsSymmetricAtCenter() {
        val (left, right) = AudioMixEngine.equalPowerPan(0f)
        assertEquals(left, right, 0.00001f)
    }
}
