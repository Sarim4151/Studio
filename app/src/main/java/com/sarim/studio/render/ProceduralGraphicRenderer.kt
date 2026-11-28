package com.sarim.studio.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind

/**
 * Small deterministic Canvas renderer for Studio-native procedural elements.
 * Coordinates and dimensions are normalized to the composition size (0..1).
 * It deliberately renders directly to the supplied Canvas instead of allocating
 * a full-frame bitmap for every element.
 */
class ProceduralGraphicRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.LEFT
    }
    private val rect = RectF()

    fun render(canvas: Canvas, elements: List<GraphicElement>, width: Int, height: Int, timeSeconds: Float) {
        if (width <= 0 || height <= 0) return
        val saveCount = canvas.save()
        canvas.scale(width.toFloat(), height.toFloat())
        elements.forEach { element -> drawElement(canvas, element, timeSeconds) }
        canvas.restoreToCount(saveCount)
    }

    private fun drawElement(canvas: Canvas, element: GraphicElement, timeSeconds: Float) {
        if (!element.visible) return
        val localProgress = AnimationMath.progress(timeSeconds, element.startSeconds, element.durationSeconds)
        val eased = when (element.easing) {
            "easeInOut" -> AnimationMath.easeInOut(localProgress)
            "easeOut" -> AnimationMath.easeOut(localProgress)
            else -> localProgress
        }
        val x = AnimationMath.lerp(element.startX, element.endX, eased)
        val y = AnimationMath.lerp(element.startY, element.endY, eased)
        val alpha = AnimationMath.lerp(element.startAlpha, element.endAlpha, eased).coerceIn(0f, 1f)
        paint.color = element.colorArgb
        paint.alpha = (alpha * 255f).toInt()
        paint.strokeWidth = element.strokeWidth.coerceAtLeast(0.001f)
        paint.style = if (element.filled) Paint.Style.FILL else Paint.Style.STROKE

        when (element.kind) {
            GraphicElementKind.RECTANGLE -> {
                rect.set(x, y, x + element.width, y + element.height)
                canvas.drawRect(rect, paint)
            }
            GraphicElementKind.ROUNDED_RECTANGLE -> {
                rect.set(x, y, x + element.width, y + element.height)
                canvas.drawRoundRect(rect, element.cornerRadius, element.cornerRadius, paint)
            }
            GraphicElementKind.ELLIPSE -> {
                canvas.drawOval(x, y, x + element.width, y + element.height, paint)
            }
            GraphicElementKind.LINE -> {
                canvas.drawLine(x, y, x + element.width, y + element.height, paint)
            }
            GraphicElementKind.TEXT -> {
                paint.style = Paint.Style.FILL
                paint.textSize = element.textSize.coerceAtLeast(0.01f)
                canvas.drawText(element.text, x, y + paint.textSize, paint)
            }
        }
    }
}
