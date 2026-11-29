package com.sarim.studio.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.sarim.studio.model.StudioScene
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Decodes timeline video clips one frame at a time and paints them as the scene's footage
 * background. Frames are decoded at a bounded output-related resolution and recycled immediately.
 * The renderer invokes this between its first/background graphic and foreground image/vector,
 * drawing and character content. A unified layer stack is still needed for arbitrary z-order.
 */
class VideoFrameCompositor(context: Context, private val maxCachedDecoders: Int = 1) : AutoCloseable {
    private val appContext = context.applicationContext
    private val retrievers = LinkedHashMap<String, MediaMetadataRetriever>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun drawBackground(
        canvas: Canvas,
        scene: StudioScene,
        timelineFrame: Int,
        framesPerSecond: Int,
        width: Int,
        height: Int,
    ) {
        val active = TimelineMediaResolver.activeVideoClips(scene, timelineFrame, framesPerSecond)
        val activeIds = active.mapTo(mutableSetOf()) { it.decoderKey }
        retrievers.keys.filter { it !in activeIds }.forEach { staleId ->
            retrievers.remove(staleId)?.let { stale -> runCatching { stale.release() } }
        }
        // The scene renderer invokes this callback while its canvas is normalized to 0..1.
        // Cancel that scale so the footage compositor can draw in output-pixel coordinates,
        // while preserving the active camera transform.
        val save = canvas.save()
        canvas.scale(1f / width, 1f / height)
        try {
        active.forEach { resolved ->
            val clip = resolved.clip
            val uri = Uri.parse(clip.sourceUri ?: error("Active video clip has no source URI"))
            val retriever = retrievers[resolved.decoderKey] ?: run {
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
            val coverScale = maxOf(width.toDouble() / orientedWidth, height.toDouble() / orientedHeight)
            val pixelCapScale = sqrt(4_194_304.0 / (sourceWidth.toDouble() * sourceHeight.toDouble()))
            val scale = minOf(coverScale, pixelCapScale).coerceAtLeast(0.01)
            val decodeWidth = ceil(sourceWidth * scale).toInt().coerceAtLeast(1)
            val decodeHeight = ceil(sourceHeight * scale).toInt().coerceAtLeast(1)
            val frame = retriever.getScaledFrameAtTime(
                resolved.sourcePositionMs.coerceAtMost(Long.MAX_VALUE / 1_000L) * 1_000L,
                MediaMetadataRetriever.OPTION_CLOSEST,
                decodeWidth,
                decodeHeight,
            ) ?: error("Could not decode video frame for clip ${clip.id}")
            try {
                drawCover(canvas, frame, width, height, resolved.opacity, clip.sourceRotationDegrees ?: 0, resolved.positionX, resolved.positionY, resolved.scaleX, resolved.scaleY, resolved.rotationDegrees)
            } finally {
                if (!frame.isRecycled) frame.recycle()
            }
        }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun drawCover(
        canvas: Canvas,
        bitmap: Bitmap,
        width: Int,
        height: Int,
        opacity: Float,
        sourceRotationDegrees: Int,
        positionX: Float,
        positionY: Float,
        scaleX: Float,
        scaleY: Float,
        animatedRotationDegrees: Float,
    ) {
        if (opacity <= 0f || bitmap.isRecycled) return
        val rotation = ((sourceRotationDegrees % 360) + 360) % 360
        val quarterTurn = rotation == 90 || rotation == 270
        val drawWidth = if (quarterTurn) height else width
        val drawHeight = if (quarterTurn) width else height
        val targetAspect = drawWidth.toFloat() / drawHeight.coerceAtLeast(1)
        val sourceAspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
        val source = if (sourceAspect > targetAspect) {
            val cropWidth = (bitmap.height * targetAspect).toInt().coerceIn(1, bitmap.width)
            val left = (bitmap.width - cropWidth) / 2
            Rect(left, 0, left + cropWidth, bitmap.height)
        } else {
            val cropHeight = (bitmap.width / targetAspect).toInt().coerceIn(1, bitmap.height)
            val top = (bitmap.height - cropHeight) / 2
            Rect(0, top, bitmap.width, top + cropHeight)
        }
        val destination = RectF(
            -drawWidth * 0.5f, -drawHeight * 0.5f,
            drawWidth * 0.5f, drawHeight * 0.5f,
        )
        paint.alpha = (opacity.coerceIn(0f, 1f) * 255f).toInt()
        val save = canvas.save()
        canvas.translate(width * 0.5f + positionX * width, height * 0.5f + positionY * height)
        canvas.scale(scaleX.coerceIn(0.01f, 10f), scaleY.coerceIn(0.01f, 10f))
        canvas.rotate(rotation.toFloat() + animatedRotationDegrees)
        canvas.drawBitmap(bitmap, source, destination, paint)
        canvas.restoreToCount(save)
        paint.alpha = 255
    }

    override fun close() {
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
    }
}
