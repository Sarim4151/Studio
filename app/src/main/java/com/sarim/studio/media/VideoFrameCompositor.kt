package com.sarim.studio.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.sarim.studio.model.ChromaKeySettings
import com.sarim.studio.model.ClipBlendMode
import com.sarim.studio.model.ClipColorGrade
import com.sarim.studio.model.ClipCrop
import com.sarim.studio.model.ClipMaskShape
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.ClipVisualEffect
import com.sarim.studio.model.ClipVisualEffectType
import com.sarim.studio.model.StudioScene
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Decodes timeline video clips one frame at a time and composites them with crop, flip, PiP,
 * mask clipping, blend modes, color grading, chroma key, transitions, and missing-media recovery.
 * Frames are decoded at a bounded output-related resolution and recycled immediately for 6 GB RAM safety.
 */
class VideoFrameCompositor(context: Context, private val maxCachedDecoders: Int = 1) : AutoCloseable {
    private val appContext = context.applicationContext
    private val retrievers = LinkedHashMap<String, MediaMetadataRetriever>()
    private val previewFrameCache = LinkedHashMap<String, Bitmap>(12, 0.75f, true)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(34, 24, 38)
        style = Paint.Style.FILL
    }
    private val placeholderTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 198, 109)
        textAlign = Paint.Align.CENTER
    }

    fun drawBackground(
        canvas: Canvas,
        scene: StudioScene,
        timelineFrame: Int,
        framesPerSecond: Int,
        width: Int,
        height: Int,
        isPreview: Boolean = false,
    ) {
        val active = TimelineMediaResolver.activeVideoClips(scene, timelineFrame, framesPerSecond)
        val activeIds = active.mapTo(mutableSetOf()) { it.decoderKey }
        retrievers.keys.filter { it !in activeIds }.forEach { staleId ->
            retrievers.remove(staleId)?.let { stale -> runCatching { stale.release() } }
        }
        val save = canvas.save()
        canvas.scale(1f / width, 1f / height)
        try {
            active.forEach { resolved ->
                val clip = resolved.clip
                val uri = runCatching { Uri.parse(clip.sourceUri ?: "") }.getOrNull()
                if (uri == null || clip.sourceUri.isNullOrBlank()) {
                    drawMissingMediaSlate(canvas, width, height, clip.id)
                    return@forEach
                }
                val retriever = try {
                    retrievers[resolved.decoderKey] ?: run {
                        while (retrievers.size >= maxCachedDecoders.coerceIn(1, 2)) {
                            val oldestKey = retrievers.keys.firstOrNull() ?: break
                            retrievers.remove(oldestKey)?.let { old -> runCatching { old.release() } }
                        }
                        val created = MediaMetadataRetriever()
                        try {
                            created.setDataSource(appContext, uri)
                            retrievers[resolved.decoderKey] = created
                            created
                        } catch (failure: Throwable) {
                            runCatching { created.release() }
                            throw failure
                        }
                    }
                } catch (_: Throwable) {
                    drawMissingMediaSlate(canvas, width, height, clip.id)
                    return@forEach
                }
                val rotation = ((clip.sourceRotationDegrees ?: 0) % 360 + 360) % 360
                val quarterTurn = rotation == 90 || rotation == 270
                val sourceWidth = clip.sourceWidth?.takeIf { it > 0 }
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?.takeIf { it > 0 }
                    ?: width
                val sourceHeight = clip.sourceHeight?.takeIf { it > 0 }
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?.takeIf { it > 0 }
                    ?: height
                val orientedWidth = if (quarterTurn) sourceHeight else sourceWidth
                val orientedHeight = if (quarterTurn) sourceWidth else sourceHeight
                val maxPixels = if (isPreview) 921_600.0 else 4_194_304.0
                val coverScale = maxOf(width.toDouble() / orientedWidth, height.toDouble() / orientedHeight)
                val pixelCapScale = sqrt(maxPixels / (sourceWidth.toDouble() * sourceHeight.toDouble()))
                val scale = minOf(coverScale, pixelCapScale).coerceAtLeast(0.01)
                val decodeWidth = ceil(sourceWidth * scale).toInt().coerceAtLeast(1)
                val decodeHeight = ceil(sourceHeight * scale).toInt().coerceAtLeast(1)
                if (isPreview) {
                    val bucketMs = (resolved.sourcePositionMs / 80L) * 80L
                    val cacheKey = "${resolved.decoderKey}:$bucketMs:${clip.chromaKey.enabled}"
                    val cached = previewFrameCache[cacheKey]?.takeIf { !it.isRecycled }
                    val frame = cached ?: run {
                        val rawFrame = runCatching {
                            retriever.getScaledFrameAtTime(
                                bucketMs.coerceAtMost(Long.MAX_VALUE / 1_000L) * 1_000L,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                decodeWidth,
                                decodeHeight,
                            )
                        }.getOrNull()
                        if (rawFrame == null) {
                            drawMissingMediaSlate(canvas, width, height, clip.id)
                            return@forEach
                        }
                        val processed = if (clip.chromaKey.enabled) {
                            applyChromaKey(rawFrame, clip.chromaKey).also {
                                if (it !== rawFrame && !rawFrame.isRecycled) rawFrame.recycle()
                            }
                        } else rawFrame
                        while (previewFrameCache.size >= 8) {
                            val oldest = previewFrameCache.keys.firstOrNull() ?: break
                            previewFrameCache.remove(oldest)?.let { old -> if (!old.isRecycled) old.recycle() }
                        }
                        previewFrameCache[cacheKey] = processed
                        processed
                    }
                    drawCompositedClip(canvas, frame, width, height, resolved)
                } else {
                    val rawFrame = runCatching {
                        retriever.getScaledFrameAtTime(
                            resolved.sourcePositionMs.coerceAtMost(Long.MAX_VALUE / 1_000L) * 1_000L,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            decodeWidth,
                            decodeHeight,
                        )
                    }.getOrNull()
                    if (rawFrame == null) {
                        drawMissingMediaSlate(canvas, width, height, clip.id)
                        return@forEach
                    }
                    val frame = if (clip.chromaKey.enabled) {
                        applyChromaKey(rawFrame, clip.chromaKey).also {
                            if (it !== rawFrame && !rawFrame.isRecycled) rawFrame.recycle()
                        }
                    } else {
                        rawFrame
                    }
                    try {
                        drawCompositedClip(canvas, frame, width, height, resolved)
                    } finally {
                        if (!frame.isRecycled) frame.recycle()
                    }
                }
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun drawMissingMediaSlate(canvas: Canvas, width: Int, height: Int, clipId: String) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), placeholderPaint)
        placeholderTextPaint.textSize = (min(width, height) * 0.045f).coerceIn(18f, 54f)
        canvas.drawText(
            "Missing media (${clipId.take(8)}) — open Missing Assets to relink",
            width * 0.5f,
            height * 0.5f,
            placeholderTextPaint,
        )
    }

    private fun drawCompositedClip(
        canvas: Canvas,
        bitmap: Bitmap,
        width: Int,
        height: Int,
        resolved: ResolvedVideoClip,
    ) {
        val clip = resolved.clip
        val t = resolved.transitionProgress.coerceIn(0f, 1f)
        val transitionType = clip.transitionIn.type
        val effectiveOpacity = when (transitionType) {
            ClipTransitionType.CROSS_DISSOLVE, ClipTransitionType.FADE_BLACK,
            ClipTransitionType.ZOOM_DISSOLVE, ClipTransitionType.FLASH_WHITE ->
                resolved.opacity * t
            else -> resolved.opacity
        }
        if (effectiveOpacity <= 0f || bitmap.isRecycled) return

        val rotation = (((clip.sourceRotationDegrees ?: 0) % 360) + 360) % 360
        val quarterTurn = rotation == 90 || rotation == 270
        val drawWidth = if (quarterTurn) height else width
        val drawHeight = if (quarterTurn) width else height

        // Apply normalized ClipCrop before aspect-cover crop
        val crop: ClipCrop = clip.crop
        val cropL = (bitmap.width * crop.left).toInt().coerceIn(0, bitmap.width - 1)
        val cropT = (bitmap.height * crop.top).toInt().coerceIn(0, bitmap.height - 1)
        val cropR = (bitmap.width * crop.right).toInt().coerceIn(cropL + 1, bitmap.width)
        val cropB = (bitmap.height * crop.bottom).toInt().coerceIn(cropT + 1, bitmap.height)
        val croppedW = (cropR - cropL).coerceAtLeast(1)
        val croppedH = (cropB - cropT).coerceAtLeast(1)

        val targetAspect = drawWidth.toFloat() / drawHeight.coerceAtLeast(1)
        val sourceAspect = croppedW.toFloat() / croppedH.toFloat()
        val source = if (sourceAspect > targetAspect) {
            val fitW = (croppedH * targetAspect).toInt().coerceIn(1, croppedW)
            val left = cropL + (croppedW - fitW) / 2
            Rect(left, cropT, left + fitW, cropB)
        } else {
            val fitH = (croppedW / targetAspect).toInt().coerceIn(1, croppedH)
            val top = cropT + (croppedH - fitH) / 2
            Rect(cropL, top, cropR, top + fitH)
        }
        val destination = RectF(
            -drawWidth * 0.5f, -drawHeight * 0.5f,
            drawWidth * 0.5f, drawHeight * 0.5f,
        )

        val extraSlideX = when (transitionType) {
            ClipTransitionType.SLIDE_LEFT -> (1f - t) * width
            ClipTransitionType.SLIDE_RIGHT -> -(1f - t) * width
            ClipTransitionType.GLITCH_CUT -> if (t < 0.85f) (((t * 37f).toInt() % 3) - 1) * width * 0.04f * (1f - t) else 0f
            else -> 0f
        }
        val extraSlideY = when (transitionType) {
            ClipTransitionType.SLIDE_UP -> (1f - t) * height
            ClipTransitionType.SLIDE_DOWN -> -(1f - t) * height
            else -> 0f
        }
        val extraZoom = when (transitionType) {
            ClipTransitionType.ZOOM_DISSOLVE -> 1.12f - 0.12f * t
            ClipTransitionType.ROTATE_IN -> 0.82f + 0.18f * t
            else -> 1f
        }
        val extraRotate = if (transitionType == ClipTransitionType.ROTATE_IN) (1f - t) * -28f else 0f
        val flipSX = if (clip.flipHorizontal) -1f else 1f
        val flipSY = if (clip.flipVertical) -1f else 1f

        paint.alpha = (effectiveOpacity.coerceIn(0f, 1f) * 255f).toInt()
        paint.colorFilter = buildColorGradeFilter(clip.colorGrade)
        paint.xfermode = buildBlendXfermode(clip.blendMode)

        val save = canvas.save()
        try {
            if (transitionType == ClipTransitionType.WIPE_LEFT && t < 1f) {
                canvas.clipRect(0f, 0f, width * t, height.toFloat())
            } else if (transitionType == ClipTransitionType.WIPE_RIGHT && t < 1f) {
                canvas.clipRect(width * (1f - t), 0f, width.toFloat(), height.toFloat())
            } else if (transitionType == ClipTransitionType.WIPE_UP && t < 1f) {
                canvas.clipRect(0f, height * (1f - t), width.toFloat(), height.toFloat())
            } else if (transitionType == ClipTransitionType.CIRCLE_REVEAL && t < 1f) {
                val maxR = kotlin.math.hypot(width.toDouble(), height.toDouble()).toFloat() * 0.6f
                val revealPath = Path().apply { addCircle(width * 0.5f, height * 0.5f, (maxR * t).coerceAtLeast(1f), Path.Direction.CW) }
                canvas.clipPath(revealPath)
            }
            canvas.translate(
                width * 0.5f + resolved.positionX * width + extraSlideX,
                height * 0.5f + resolved.positionY * height + extraSlideY,
            )
            canvas.scale(
                resolved.scaleX.coerceIn(0.01f, 10f) * flipSX * extraZoom,
                resolved.scaleY.coerceIn(0.01f, 10f) * flipSY * extraZoom,
            )
            canvas.rotate(rotation.toFloat() + resolved.rotationDegrees + extraRotate)
            applyMaskClip(canvas, destination, clip.maskShape)
            canvas.drawBitmap(bitmap, source, destination, paint)
            drawVisualEffectOverlay(canvas, destination, clip.visualEffect, resolved.localFrame)
            if (transitionType == ClipTransitionType.FLASH_WHITE && t < 0.6f) {
                val flashPaint = Paint().apply {
                    color = android.graphics.Color.argb(((1f - t / 0.6f) * 190f).toInt().coerceIn(0, 255), 255, 255, 255)
                }
                canvas.drawRect(destination, flashPaint)
            }
        } finally {
            canvas.restoreToCount(save)
            paint.alpha = 255
            paint.colorFilter = null
            paint.xfermode = null
        }
    }

    private fun drawVisualEffectOverlay(
        canvas: Canvas,
        bounds: RectF,
        effect: ClipVisualEffect,
        localFrame: Int,
    ) {
        if (effect.type == ClipVisualEffectType.NONE || effect.intensity <= 0.01f) return
        val intensity = effect.intensity.coerceIn(0f, 1f)
        val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (effect.type) {
            ClipVisualEffectType.VIGNETTE -> {
                fxPaint.style = Paint.Style.STROKE
                fxPaint.strokeWidth = min(bounds.width(), bounds.height()) * 0.22f
                fxPaint.color = android.graphics.Color.argb((intensity * 150f).toInt().coerceIn(0, 220), 8, 10, 18)
                canvas.drawRect(bounds, fxPaint)
            }
            ClipVisualEffectType.LIGHT_LEAK -> {
                fxPaint.color = android.graphics.Color.argb((intensity * 95f).toInt().coerceIn(0, 180), 255, 168, 76)
                val cx = bounds.left + bounds.width() * (0.2f + 0.15f * kotlin.math.sin(localFrame * 0.08 * effect.speed).toFloat())
                canvas.drawCircle(cx, bounds.top + bounds.height() * 0.2f, bounds.width() * 0.35f, fxPaint)
            }
            ClipVisualEffectType.GLITCH -> {
                val bands = 4
                val phase = (localFrame * effect.speed).toInt()
                fxPaint.color = android.graphics.Color.argb((intensity * 110f).toInt().coerceIn(0, 180), 56, 220, 255)
                for (b in 0 until bands) {
                    val y = bounds.top + (((phase * 31 + b * 73) % 100) / 100f) * bounds.height()
                    canvas.drawRect(bounds.left, y, bounds.right, (y + bounds.height() * 0.03f).coerceAtMost(bounds.bottom), fxPaint)
                }
            }
            ClipVisualEffectType.FILM_GRAIN -> {
                fxPaint.color = android.graphics.Color.argb((intensity * 65f).toInt().coerceIn(0, 140), 230, 225, 215)
                val seed = localFrame * 17
                for (i in 0 until 18) {
                    val gx = bounds.left + (((seed + i * 53) % 97) / 97f) * bounds.width()
                    val gy = bounds.top + (((seed + i * 89) % 83) / 83f) * bounds.height()
                    canvas.drawCircle(gx, gy, 2.2f, fxPaint)
                }
            }
            ClipVisualEffectType.CHROMATIC_SPLIT -> {
                fxPaint.style = Paint.Style.STROKE
                fxPaint.strokeWidth = 6f * intensity + 2f
                fxPaint.color = android.graphics.Color.argb((intensity * 120f).toInt(), 255, 60, 110)
                canvas.drawRect(bounds.left + 4f, bounds.top, bounds.right, bounds.bottom, fxPaint)
            }
            ClipVisualEffectType.BLUR_SOFT -> {
                fxPaint.color = android.graphics.Color.argb((intensity * 55f).toInt(), 240, 245, 255)
                canvas.drawRect(bounds, fxPaint)
            }
            ClipVisualEffectType.NONE -> Unit
        }
    }

    private fun applyMaskClip(canvas: Canvas, bounds: RectF, mask: ClipMaskShape) {
        if (mask == ClipMaskShape.NONE || mask == ClipMaskShape.RECTANGLE) return
        val path = Path()
        when (mask) {
            ClipMaskShape.ROUNDED_RECT -> {
                val radius = min(bounds.width(), bounds.height()) * 0.14f
                path.addRoundRect(bounds, radius, radius, Path.Direction.CW)
            }
            ClipMaskShape.CIRCLE -> {
                val radius = min(bounds.width(), bounds.height()) * 0.5f
                path.addCircle(bounds.centerX(), bounds.centerY(), radius, Path.Direction.CW)
            }
            ClipMaskShape.ELLIPSE -> path.addOval(bounds, Path.Direction.CW)
            else -> return
        }
        canvas.clipPath(path)
    }

    private fun buildBlendXfermode(mode: ClipBlendMode): PorterDuffXfermode? = when (mode) {
        ClipBlendMode.NORMAL -> null
        ClipBlendMode.MULTIPLY -> PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        ClipBlendMode.SCREEN -> PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        ClipBlendMode.OVERLAY -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
        ClipBlendMode.ADD -> PorterDuffXfermode(PorterDuff.Mode.ADD)
    }

    override fun close() {
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
        previewFrameCache.values.forEach { if (!it.isRecycled) it.recycle() }
        previewFrameCache.clear()
    }

    companion object {
        /** Builds an Android ColorMatrixColorFilter for per-clip color grading and presets. */
        fun buildColorGradeFilter(grade: ClipColorGrade): ColorMatrixColorFilter? {
            val preset = grade.preset.uppercase()
            var brightness = grade.brightness
            var contrast = grade.contrast
            var saturation = grade.saturation
            var warmth = grade.warmth
            when (preset) {
                "VIVID" -> { contrast *= 1.14f; saturation *= 1.32f }
                "WARM" -> { warmth += 0.25f; saturation *= 1.08f }
                "COOL" -> { warmth -= 0.25f; contrast *= 1.05f }
                "NOIR" -> { saturation = 0f; contrast *= 1.28f }
                "CINEMATIC" -> { contrast *= 1.18f; saturation *= 0.88f; warmth += 0.08f }
                "TEAL_ORANGE" -> { contrast *= 1.22f; saturation *= 1.16f; warmth += 0.14f }
                "MATTE_FILM" -> { brightness += 0.05f; contrast *= 0.88f; saturation *= 0.82f }
                "CYBER_NEON" -> { contrast *= 1.32f; saturation *= 1.42f; warmth -= 0.18f }
                "MYTHIC_GOLD" -> { contrast *= 1.24f; saturation *= 0.94f; warmth += 0.34f }
                "ARCTIC_BLUE" -> { contrast *= 1.10f; saturation *= 0.90f; warmth -= 0.32f }
            }
            if (brightness == 0f && contrast == 1f && saturation == 1f && warmth == 0f) return null
            val satMatrix = ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 3f)) }
            val c = contrast.coerceIn(0.2f, 3f)
            val translate = (-0.5f * c + 0.5f + brightness) * 255f
            val rScale = (1f + warmth * 0.18f).coerceIn(0.6f, 1.4f)
            val bScale = (1f - warmth * 0.18f).coerceIn(0.6f, 1.4f)
            val gradeMatrix = ColorMatrix(
                floatArrayOf(
                    c * rScale, 0f, 0f, 0f, translate,
                    0f, c, 0f, 0f, translate,
                    0f, 0f, c * bScale, 0f, translate,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            satMatrix.postConcat(gradeMatrix)
            return ColorMatrixColorFilter(satMatrix)
        }

        /** Memory-bounded chroma key pass on an already-scaled decoded video bitmap. */
        fun applyChromaKey(source: Bitmap, settings: ChromaKeySettings): Bitmap {
            if (!settings.enabled || source.isRecycled) return source
            val w = source.width
            val h = source.height
            if (w <= 0 || h <= 0) return source
            val out = source.copy(Bitmap.Config.ARGB_8888, true) ?: return source
            val pixels = IntArray(w * h)
            out.getPixels(pixels, 0, w, 0, 0, w, h)
            val keyR = Color.red(settings.keyColorArgb) / 255f
            val keyG = Color.green(settings.keyColorArgb) / 255f
            val keyB = Color.blue(settings.keyColorArgb) / 255f
            val tol = settings.tolerance
            val soft = settings.softness.coerceAtLeast(0.001f)
            val spill = settings.spillSuppression
            for (i in pixels.indices) {
                val px = pixels[i]
                val a = Color.alpha(px)
                if (a == 0) continue
                var r = Color.red(px) / 255f
                var g = Color.green(px) / 255f
                var b = Color.blue(px) / 255f
                val dr = r - keyR
                val dg = g - keyG
                val db = b - keyB
                val dist = sqrt(dr * dr + dg * dg + db * db) / 1.73205f
                val alphaFactor = when {
                    dist <= tol -> 0f
                    dist >= tol + soft -> 1f
                    else -> ((dist - tol) / soft).coerceIn(0f, 1f)
                }
                if (spill > 0f && keyG > keyR && keyG > keyB && g > maxOf(r, b)) {
                    g -= (g - maxOf(r, b)) * spill
                }
                val newA = (a * alphaFactor).toInt().coerceIn(0, 255)
                pixels[i] = Color.argb(
                    newA,
                    (r * 255f).toInt().coerceIn(0, 255),
                    (g * 255f).toInt().coerceIn(0, 255),
                    (b * 255f).toInt().coerceIn(0, 255),
                )
            }
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            return out
        }
    }
}
