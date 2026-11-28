package com.sarim.studio.audio

import com.sarim.studio.model.AudioClipMixSettings
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTimelineMixerTest {
    @Test fun readsOnlyTimelineWindowFromDisk() {
        val bytes = ByteArrayOutputStream()
        Pcm16FileIO.writeFloatChunk(bytes, FloatArray(8_000) { 0.5f })
        val file = File.createTempFile("studio-mix-", ".pcm")
        try {
            file.writeBytes(bytes.toByteArray())
            val source = Pcm16AudioFile(file, sampleRate = 8_000, frameCount = 4_000)
            val clip = FileBackedAudioClip(
                startFrame = 0, durationFrames = 2, sourceStartSample = 0, source = source,
            )
            val secondTimelineSecond = AudioTimelineMixer.mixChunk(
                listOf(clip), sampleRate = 8_000, framesPerSecond = 8,
                startFrame = 1, frameCount = 1,
            )
            assertTrue(secondTimelineSecond.interleavedStereo.first() > 0.3f)
            assertEquals(2_000, secondTimelineSecond.interleavedStereo.size)
        } finally {
            file.delete()
        }
    }

    @Test fun supportsAcceleratedSourcePlaybackRate() {
        val bytes = ByteArrayOutputStream()
        Pcm16FileIO.writeFloatChunk(bytes, FloatArray(16_000) { 0.25f })
        val file = File.createTempFile("studio-rate-", ".pcm")
        try {
            file.writeBytes(bytes.toByteArray())
            val source = Pcm16AudioFile(file, 8_000, 8_000)
            val clip = FileBackedAudioClip(
                startFrame = 0, durationFrames = 4, sourceStartSample = 0,
                source = source, playbackRate = 2f,
            )
            val result = AudioTimelineMixer.mixChunk(listOf(clip), 8_000, 8, 1, 1)
            assertTrue(result.interleavedStereo.first() > 0.1f)
        } finally {
            file.delete()
        }
    }

    @Test fun mutedFileClipProducesSilence() {
        val bytes = ByteArrayOutputStream()
        Pcm16FileIO.writeFloatChunk(bytes, FloatArray(2_000) { 0.5f })
        val file = File.createTempFile("studio-mix-", ".pcm")
        try {
            file.writeBytes(bytes.toByteArray())
            val source = Pcm16AudioFile(file, 8_000, 1_000)
            val clip = FileBackedAudioClip(
                0, 1, 0, source, AudioClipMixSettings(muted = true),
            )
            val result = AudioTimelineMixer.mixChunk(listOf(clip), 8_000, 8, 0, 1)
            assertTrue(result.interleavedStereo.all { it == 0f })
        } finally {
            file.delete()
        }
    }
}
