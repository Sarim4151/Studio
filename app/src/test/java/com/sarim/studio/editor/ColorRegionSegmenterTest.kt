package com.sarim.studio.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ColorRegionSegmenterTest {
    @Test fun selectsOnlyTheSeedConnectedComponentAndTracesItsContour() {
        val width = 8
        val height = 7
        val background = 0xff101010.toInt()
        val foreground = 0xffe0a040.toInt()
        val pixels = IntArray(width * height) { background }
        for (y in 1..3) for (x in 1..3) pixels[y * width + x] = foreground
        for (y in 1..2) for (x in 6..7) pixels[y * width + x] = foreground

        val result = ColorRegionSegmenter.selectRegion(width, height, pixels, 2, 2, tolerance = 0)
        assertEquals(9, result.selectedPixelCount)
        assertTrue(result.polygon.size in 4..12)
        ArtworkDecomposer.validatePolygon(result.polygon)
    }

    @Test fun followsConcaveConnectedRegions() {
        val width = 6
        val height = 6
        val pixels = IntArray(width * height) { 0xff000000.toInt() }
        val foreground = 0xffffffff.toInt()
        for (y in 1..4) for (x in 1..2) pixels[y * width + x] = foreground
        for (x in 1..4) pixels[4 * width + x] = foreground

        val result = ColorRegionSegmenter.selectRegion(width, height, pixels, 1, 1, tolerance = 0)
        assertEquals(10, result.selectedPixelCount)
        assertTrue(result.polygon.size >= 5)
        val area = result.polygon.indices.sumOf { index ->
            val a = result.polygon[index]
            val b = result.polygon[(index + 1) % result.polygon.size]
            a.x.toDouble() * b.y - b.x.toDouble() * a.y
        } * 0.5
        assertEquals(10.0 / 36.0, kotlin.math.abs(area), 0.0001)
        ArtworkDecomposer.validatePolygon(result.polygon)
    }

    @Test fun toleranceIncludesSimilarAdjacentPixels() {
        val pixels = intArrayOf(0xff101010.toInt(), 0xff181010.toInt(), 0xff401010.toInt())
        val result = ColorRegionSegmenter.selectRegion(3, 1, pixels, 0, 0, tolerance = 10)
        assertEquals(2, result.selectedPixelCount)
    }

    @Test fun rejectsTransparentSeedsAndOversizedSelections() {
        assertThrows(IllegalArgumentException::class.java) {
            ColorRegionSegmenter.selectRegion(1, 1, intArrayOf(0x00101010), 0, 0)
        }
        val pixels = IntArray(16) { 0xff101010.toInt() }
        assertThrows(IllegalArgumentException::class.java) {
            ColorRegionSegmenter.selectRegion(4, 4, pixels, 0, 0, tolerance = 0, maxPixels = 4)
        }
    }
}
