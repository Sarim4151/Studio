package com.sarim.studio.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Yuv420ConverterTest {
    @Test fun emitsExpected420BufferSizeForBothLayouts() {
        val pixels = IntArray(16) { 0xff336699.toInt() }
        assertEquals(24, Yuv420Converter.convert(pixels, 4, 4, Yuv420Converter.Layout.PLANAR).size)
        assertEquals(24, Yuv420Converter.convert(pixels, 4, 4, Yuv420Converter.Layout.SEMI_PLANAR).size)
    }

    @Test fun lumaIsStableForUniformColour() {
        val pixels = IntArray(4) { 0xffff0000.toInt() }
        val yuv = Yuv420Converter.convert(pixels, 2, 2, Yuv420Converter.Layout.PLANAR)
        assertTrue(yuv.take(4).all { (it.toInt() and 0xff) == 82 })
    }

    @Test fun hdBt709LumaUsesTheSelectedMatrix() {
        val pixels = IntArray(4) { 0xffff0000.toInt() }
        val yuv = Yuv420Converter.convert(
            pixels, 2, 2, Yuv420Converter.Layout.PLANAR, Yuv420Converter.Standard.BT709,
        )
        assertTrue(yuv.take(4).all { (it.toInt() and 0xff) == 63 })
    }

    @Test fun rejectsOddDimensions() {
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            Yuv420Converter.convert(IntArray(6), 3, 2, Yuv420Converter.Layout.PLANAR)
        }
        assertTrue(error.message!!.contains("width"))
    }
}
