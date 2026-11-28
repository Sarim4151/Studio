package com.sarim.studio.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioLoudnessProcessorTest {
    @Test fun measuresRmsAndPeak() {
        val result = AudioLoudnessProcessor.measure(floatArrayOf(0.5f, -0.5f, 0.5f, -0.5f))
        assertEquals(0.5f, result.rms, 0.0001f)
        assertEquals(0.5f, result.samplePeak, 0.0001f)
    }

    @Test fun normalizesQuietSignalTowardTargetWithoutExceedingPeakCeiling() {
        val normalized = AudioLoudnessProcessor.normalizeRms(FloatArray(1000) { 0.05f })
        assertTrue(normalized.maxOrNull()!! <= 0.98f)
        assertTrue(AudioLoudnessProcessor.measure(normalized).dbfs > -19f)
    }

    @Test fun silenceRemainsSilence() {
        val normalized = AudioLoudnessProcessor.normalizeRms(FloatArray(64))
        assertTrue(normalized.all { it == 0f })
    }

    @Test fun sidechainDucksOnlyWhileVoiceSignalIsPresent() {
        val bed = FloatArray(200) { 0.5f }
        val voice = FloatArray(100) { if (it in 10..89) 1f else 0f }
        val output = SidechainDucker.apply(
            bed, voice, sidechainChannels = 1, sampleRate = 8_000,
            threshold = 0.05f, duckAmount = 0.7f, attackMs = 1f, releaseMs = 5f,
        )
        assertTrue(output[40] < bed[40])
        assertTrue(output[0] > output[40])
        assertTrue(output[198] > output[80])
    }
}
