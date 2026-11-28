package com.sarim.studio.editor

import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind

/**
 * Adds bounded, deterministic accent movements across a scene's duration.
 * This prevents long scenes from concentrating all visible motion in the opening second.
 */
object AutoMotionChoreography {
    fun ambientAccents(
        durationSeconds: Float,
        primaryColor: Int,
        secondaryColor: Int,
        phase: Int = 0,
    ): List<GraphicElement> {
        require(durationSeconds.isFinite() && durationSeconds >= 0f)
        if (durationSeconds < 2.0f) return emptyList()

        val firstStart = 1.25f
        val interval = 2.4f
        val maxCount = (((durationSeconds - firstStart - 0.35f) / interval).toInt() + 1)
            .coerceIn(0, 18)

        return (0 until maxCount).mapNotNull { index ->
            val start = firstStart + index * interval
            val animationDuration = minOf(1.1f, durationSeconds - start)
            if (animationDuration < 0.3f) return@mapNotNull null

            val lane = (index + phase).mod(3)
            val row = (index * 2 + phase).mod(5)
            val x = 0.57f + lane * 0.105f
            val y = 0.36f + row * 0.075f
            val color = if ((index + phase) % 2 == 0) primaryColor else secondaryColor

            GraphicElement(
                kind = if (index % 3 == 2) GraphicElementKind.LINE else GraphicElementKind.ELLIPSE,
                x = x,
                y = y,
                width = if (index % 3 == 2) 0.075f else 0.016f,
                height = if (index % 3 == 2) 0f else 0.016f,
                startX = x + 0.035f,
                startY = y + 0.018f,
                endX = x,
                endY = y,
                startSeconds = start,
                durationSeconds = animationDuration,
                startAlpha = 0f,
                endAlpha = 0.58f,
                colorArgb = color,
                filled = index % 3 != 2,
                easing = "easeOut",
            )
        }
    }
}
