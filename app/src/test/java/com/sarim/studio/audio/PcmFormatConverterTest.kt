package com.sarim.studio.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmFormatConverterTest {
    @Test fun monoIsDuplicatedToStereo() {
        val stereo = PcmFormatConverter.toStereo(floatArrayOf(-0.5f, 0f, 0.5f), 1)
        assertEquals(6, stereo.size)
        assertEquals(-0.5f, stereo[0], 0f)
        assertEquals(-0.5f, stereo[1], 0f)
    }

    @Test fun stereoPassesThroughWithoutMutation() {
        val source = floatArrayOf(0.1f, -0.1f, 0.3f, -0.3f)
        val converted = PcmFormatConverter.toStereo(source, 2)
        assertTrue(source.contentEquals(converted))
    }

    @Test fun multichannelIsDownmixedWithBoundedOutput() {
        val source = floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f)
        val converted = PcmFormatConverter.toStereo(source, 6)
        assertEquals(2, converted.size)
        assertTrue(converted.all { it in -1f..1f })
    }

    @Test fun resamplingProducesExpectedFrameCount() {
        val source = floatArrayOf(0f, 1f, 0f, -1f)
        val converted = PcmFormatConverter.resampleLinear(source, 1, 8_000, 16_000)
        assertEquals(8, converted.size)
        assertEquals(0f, converted.first(), 0f)
    }
}
