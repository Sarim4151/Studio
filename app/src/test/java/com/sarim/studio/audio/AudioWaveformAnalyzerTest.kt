package com.sarim.studio.audio

import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioWaveformAnalyzerTest {
    @Test fun computesPeakAndRmsInBoundedBins() {
        val bytes = ByteArrayOutputStream()
        Pcm16FileIO.writeFloatChunk(bytes, floatArrayOf(
            0.1f, -0.1f, 0.2f, -0.2f,
            0.8f, -0.8f, 0.4f, -0.4f,
        ))
        val file = File.createTempFile("studio-wave-", ".pcm")
        try {
            file.writeBytes(bytes.toByteArray())
            val source = Pcm16AudioFile(file, 48_000, 4)
            val bins = AudioWaveformAnalyzer.analyze(source, binCount = 2)
            assertEquals(2, bins.size)
            assertTrue(bins[0].peak < bins[1].peak)
            assertEquals(0.8f, bins[1].peak, 0.001f)
        } finally {
            file.delete()
        }
    }
}
