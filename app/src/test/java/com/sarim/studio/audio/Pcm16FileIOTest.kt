package com.sarim.studio.audio

import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Pcm16FileIOTest {
    @Test fun writesAndReadsOnlyRequestedStereoWindow() {
        val output = ByteArrayOutputStream()
        Pcm16FileIO.writeFloatChunk(output, floatArrayOf(0f, 0.25f, -0.5f, 0.75f, 1f, -1f))
        val file = File.createTempFile("studio-pcm-", ".pcm")
        try {
            file.writeBytes(output.toByteArray())
            val window = Pcm16FileIO.readWindow(file, startFrame = 1, frameCount = 2)
            assertEquals(4, window.size)
            assertEquals(-0.5f, window[0], 0.0001f)
            assertEquals(0.75f, window[1], 0.0001f)
            assertEquals(1f, window[2], 0.0001f)
        } finally {
            file.delete()
        }
    }

    @Test fun clampsReadsAtEndOfFile() {
        val output = ByteArrayOutputStream()
        Pcm16FileIO.writeFloatChunk(output, floatArrayOf(0.1f, -0.1f))
        val file = File.createTempFile("studio-pcm-", ".pcm")
        try {
            file.writeBytes(output.toByteArray())
            assertEquals(0, Pcm16FileIO.readWindow(file, 1, 20).size)
            assertTrue(Pcm16FileIO.readWindow(file, 0, 20).size == 2)
        } finally {
            file.delete()
        }
    }
}
