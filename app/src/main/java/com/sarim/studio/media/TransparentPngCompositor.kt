package com.sarim.studio.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Automatically ensures overlay images are transparent PNGs so subjects blend naturally
 * into scene backgrounds instead of appearing as pasted rectangular boxes.
 * Memory-bounded (<= 1024px) for 6GB RAM Android devices.
 */
object TransparentPngCompositor {

    data class ConversionResult(
        val pngFile: File,
        val wasConverted: Boolean,
        val transparentPixelPercent: Float,
    )

    /**
     * Pure-Kotlin RGBA pixel-array background remover with border flood-fill + soft edge feathering.
     * Samples the 4 corners to detect uniform/near-uniform backdrops, removes connected background
     * pixels, and feathers 1-pixel edge halos so overlays blend cleanly into any scene.
     */
    fun removeBackgroundToAlphaArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        colorTolerance: Float = 42f,
        featherBand: Float = 26f,
    ): Pair<IntArray, Float> {
        require(width > 0 && height > 0 && pixels.size == width * height)
        val out = pixels.copyOf()

        // If border already has >= 15% transparent pixels, preserve existing alpha untouched
        var borderTransparent = 0
        var borderTotal = 0
        for (x in 0 until width) {
            if (((out[x] ushr 24) and 0xFF) < 200) borderTransparent++
            if (((out[(height - 1) * width + x] ushr 24) and 0xFF) < 200) borderTransparent++
            borderTotal += 2
        }
        if (borderTotal > 0 && borderTransparent.toFloat() / borderTotal >= 0.15f) {
            val transparentCount = out.count { ((it ushr 24) and 0xFF) < 200 }
            return out to (transparentCount.toFloat() / out.size)
        }

        // Sample average backdrop color from the 4 corners
        val corners = intArrayOf(
            out[0],
            out[width - 1],
            out[(height - 1) * width],
            out[(height - 1) * width + (width - 1)],
        )
        val bgR = corners.map { (it shr 16) and 0xFF }.average().toFloat()
        val bgG = corners.map { (it shr 8) and 0xFF }.average().toFloat()
        val bgB = corners.map { it and 0xFF }.average().toFloat()

        fun colorDist(argb: Int): Float {
            val dr = ((argb shr 16) and 0xFF) - bgR
            val dg = ((argb shr 8) and 0xFF) - bgG
            val db = (argb and 0xFF) - bgB
            return sqrt(dr * dr + dg * dg + db * db)
        }

        // Flood-fill from all 4 borders to remove only exterior background (never punching holes inside subject)
        val visited = BooleanArray(out.size)
        val queue = IntArray(out.size)
        var head = 0
        var tail = 0
        val maxThreshold = colorTolerance + featherBand

        fun enqueueIfBg(idx: Int) {
            if (visited[idx]) return
            val d = colorDist(out[idx])
            if (d <= maxThreshold) {
                visited[idx] = true
                queue[tail++] = idx
            }
        }

        for (x in 0 until width) {
            enqueueIfBg(x)
            enqueueIfBg((height - 1) * width + x)
        }
        for (y in 0 until height) {
            enqueueIfBg(y * width)
            enqueueIfBg(y * width + (width - 1))
        }

        var transparentCount = 0
        while (head < tail) {
            val idx = queue[head++]
            val argb = out[idx]
            val d = colorDist(argb)
            val newAlpha = if (d <= colorTolerance) {
                0
            } else {
                (((d - colorTolerance) / featherBand.coerceAtLeast(1f)) * 255f).toInt().coerceIn(0, 255)
            }
            if (newAlpha < 200) transparentCount++
            out[idx] = (newAlpha shl 24) or (argb and 0x00FFFFFF)

            val x = idx % width
            val y = idx / width
            if (x > 0) enqueueIfBg(idx - 1)
            if (x + 1 < width) enqueueIfBg(idx + 1)
            if (y > 0) enqueueIfBg(idx - width)
            if (y + 1 < height) enqueueIfBg(idx + width)
        }

        return out to (transparentCount.toFloat() / out.size)
    }

    /**
     * Loads [sourceFile] (downsampled to <= 1024px), converts opaque JPEGs/WebPs/PNGs into
     * a transparent cutout PNG cached in [outputDir], and returns the resulting PNG file.
     */
    fun ensureTransparentPng(
        sourceFile: File,
        outputDir: File,
        maxDimension: Int = 1024,
    ): ConversionResult {
        outputDir.mkdirs()
        val baseName = sourceFile.nameWithoutExtension.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val destPng = File(outputDir, "${baseName}_cutout.png")
        if (destPng.isFile && destPng.length() > 64L) {
            return ConversionResult(destPng, wasConverted = false, transparentPixelPercent = 0.5f)
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        val rawW = bounds.outWidth.coerceAtLeast(1)
        val rawH = bounds.outHeight.coerceAtLeast(1)
        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > maxDimension) {
            sampleSize *= 2
        }

        val decoded = BitmapFactory.decodeFile(
            sourceFile.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: error("Could not decode image for PNG cutout: ${sourceFile.name}")

        try {
            val w = decoded.width
            val h = decoded.height
            val pixels = IntArray(w * h)
            decoded.getPixels(pixels, 0, w, 0, 0, w, h)
            val (processed, ratio) = removeBackgroundToAlphaArgb(pixels, w, h)
            val outBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                outBitmap.setPixels(processed, 0, w, 0, 0, w, h)
                FileOutputStream(destPng).use { fos ->
                    outBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
            } finally {
                outBitmap.recycle()
            }
            return ConversionResult(destPng, wasConverted = true, transparentPixelPercent = ratio)
        } finally {
            decoded.recycle()
        }
    }
}
