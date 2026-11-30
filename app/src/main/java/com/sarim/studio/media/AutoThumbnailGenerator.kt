package com.sarim.studio.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.phase6.ProductionFormatGenre
import java.io.File
import java.io.FileOutputStream

/**
 * Upgrade 4 — One-Tap YouTube / Shorts Thumbnail Generator.
 * Composes a crisp 1280x720 (16:9) or 720x1280 (9:16) PNG thumbnail with genre gradient,
 * optional transparent PNG subject cutout, accent glow, and high-contrast headline text.
 */
object AutoThumbnailGenerator {

    fun dimensionsFor(aspectRatio: AspectRatioPreset): Pair<Int, Int> = when (aspectRatio) {
        AspectRatioPreset.PORTRAIT_9_16 -> 720 to 1280
        AspectRatioPreset.SQUARE_1_1 -> 1080 to 1080
        AspectRatioPreset.SOCIAL_4_5 -> 960 to 1200
        else -> 1280 to 720
    }

    fun paletteFor(genre: ProductionFormatGenre): Triple<Int, Int, Int> = when (genre) {
        ProductionFormatGenre.STORYTELLING -> Triple(0xFF140D1B.toInt(), 0xFF3A1C28.toInt(), 0xFFE5A93C.toInt())
        ProductionFormatGenre.EXPLAINER, ProductionFormatGenre.EDUCATIONAL -> Triple(0xFF0C1628.toInt(), 0xFF1B3358.toInt(), 0xFF38BDF8.toInt())
        ProductionFormatGenre.MUSIC_VIDEO -> Triple(0xFF120B24.toInt(), 0xFF3A125C.toInt(), 0xFFFF5C8A.toInt())
        ProductionFormatGenre.PROMOTIONAL, ProductionFormatGenre.SOCIAL_MEDIA -> Triple(0xFF101828.toInt(), 0xFF282058.toInt(), 0xFF83D9C4.toInt())
        else -> Triple(0xFF0E1320.toInt(), 0xFF1F2B44.toInt(), 0xFF7B61FF.toInt())
    }

    fun generateThumbnailPng(
        title: String,
        genre: ProductionFormatGenre,
        aspectRatio: AspectRatioPreset,
        outputFile: File,
        subjectCutoutPng: File? = null,
    ): File {
        val (w, h) = dimensionsFor(aspectRatio)
        val (bgTop, bgBottom, accent) = paletteFor(genre)
        outputFile.parentFile?.mkdirs()

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            // 1. Rich gradient backdrop
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), bgTop, bgBottom, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

            // 2. Subtle accent radial glow
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(65, Color.red(accent), Color.green(accent), Color.blue(accent))
            }
            canvas.drawCircle(w * 0.75f, h * 0.42f, minOf(w, h) * 0.44f, glowPaint)

            // 3. Optional transparent PNG subject cutout on right/center
            if (subjectCutoutPng != null && subjectCutoutPng.isFile) {
                runCatching {
                    val sub = BitmapFactory.decodeFile(subjectCutoutPng.absolutePath)
                    if (sub != null) {
                        try {
                            val targetH = h * 0.78f
                            val scale = targetH / sub.height.coerceAtLeast(1)
                            val drawW = sub.width * scale
                            val left = if (w >= h) w * 0.56f else (w - drawW) * 0.5f
                            val top = h - targetH
                            canvas.drawBitmap(sub, null, RectF(left, top, left + drawW, top + targetH), Paint(Paint.ANTI_ALIAS_FLAG))
                        } finally {
                            sub.recycle()
                        }
                    }
                }
            }

            // 4. Genre badge pill
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
            val padX = w * 0.06f
            val badgeTop = h * 0.14f
            canvas.drawRoundRect(RectF(padX, badgeTop, padX + w * 0.34f, badgeTop + h * 0.075f), 20f, 20f, badgePaint)
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = h * 0.036f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(genre.label.uppercase().take(16), padX + 20f, badgeTop + h * 0.052f, badgeTextPaint)

            // 5. Bold high-contrast headline (wrapped up to 3 lines)
            val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = h * 0.095f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(12f, 0f, 6f, Color.argb(180, 0, 0, 0))
            }
            val words = title.trim().ifBlank { "STUDIO PRODUCTION" }.uppercase().split(Regex("\\s+"))
            val lines = words.chunked(2).take(3).map { it.joinToString(" ") }
            var y = h * 0.38f
            for (line in lines) {
                canvas.drawText(line, padX, y, headlinePaint)
                y += h * 0.115f
            }

            FileOutputStream(outputFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            return outputFile
        } finally {
            bitmap.recycle()
        }
    }
}
