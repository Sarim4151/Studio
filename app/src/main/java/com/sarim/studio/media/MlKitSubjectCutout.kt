package com.sarim.studio.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * On-device AI Subject Segmentation via Google ML Kit for real-world photos with complex
 * backgrounds (people, animals, objects). Falls back automatically to TransparentPngCompositor's
 * border flood-fill + feathering if ML Kit model isn't ready yet or on non-Play devices.
 */
object MlKitSubjectCutout {

    suspend fun ensureSmartTransparentPng(
        sourceFile: File,
        outputDir: File,
        maxDimension: Int = 1024,
    ): TransparentPngCompositor.ConversionResult = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        val baseName = sourceFile.nameWithoutExtension.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val destPng = File(outputDir, "${baseName}_mlcutout.png")
        if (destPng.isFile && destPng.length() > 64L) {
            return@withContext TransparentPngCompositor.ConversionResult(destPng, wasConverted = false, transparentPixelPercent = 0.5f)
        }

        val mlResult = runCatching {
            segmentWithMlKit(sourceFile, destPng, maxDimension)
        }.getOrNull()

        if (mlResult != null) {
            return@withContext mlResult
        }

        // Seamless deterministic fallback (solid/uniform backdrops)
        TransparentPngCompositor.ensureTransparentPng(sourceFile, outputDir, maxDimension)
    }

    private suspend fun segmentWithMlKit(
        sourceFile: File,
        destPng: File,
        maxDimension: Int,
    ): TransparentPngCompositor.ConversionResult? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        val rawW = bounds.outWidth.coerceAtLeast(1)
        val rawH = bounds.outHeight.coerceAtLeast(1)
        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > maxDimension) {
            sampleSize *= 2
        }

        val bitmap = BitmapFactory.decodeFile(
            sourceFile.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: return null

        val segmenter = SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder()
                .enableForegroundBitmap()
                .build(),
        )
        try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val deferred = CompletableDeferred<Bitmap?>()
            segmenter.process(inputImage)
                .addOnSuccessListener { result -> deferred.complete(result.foregroundBitmap) }
                .addOnFailureListener { deferred.complete(null) }

            val fgBitmap = withTimeout(12_000L) { deferred.await() } ?: return null
            FileOutputStream(destPng).use { fos ->
                fgBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            return TransparentPngCompositor.ConversionResult(
                pngFile = destPng,
                wasConverted = true,
                transparentPixelPercent = 0.5f,
            )
        } finally {
            bitmap.recycle()
            runCatching { segmenter.close() }
        }
    }
}
