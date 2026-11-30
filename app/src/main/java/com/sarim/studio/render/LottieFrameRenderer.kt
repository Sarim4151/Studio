package com.sarim.studio.render

import android.graphics.Canvas
import android.graphics.RectF
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import java.util.concurrent.ConcurrentHashMap

/**
 * Deterministic, frame-accurate Lottie vector renderer for Canvas preview and MP4 export.
 * Caches parsed compositions by key so 6GB devices never re-parse JSON per frame.
 */
object LottieFrameRenderer {
    private val cache = ConcurrentHashMap<String, LottieComposition>()

    fun drawLottie(
        canvas: Canvas,
        cacheKey: String,
        lottieJson: String,
        bounds: RectF,
        progress: Float,
        alpha: Float,
    ): Boolean {
        if (lottieJson.isBlank() || bounds.width() <= 0f || bounds.height() <= 0f) return false
        val composition = cache[cacheKey] ?: runCatching {
            LottieCompositionFactory.fromJsonStringSync(lottieJson, cacheKey).value
        }.getOrNull()?.also { cache[cacheKey] = it } ?: return false

        val drawable = LottieDrawable().apply {
            this.composition = composition
            setBounds(0, 0, bounds.width().toInt().coerceAtLeast(1), bounds.height().toInt().coerceAtLeast(1))
            this.progress = progress.coerceIn(0f, 1f)
            this.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        }
        val save = canvas.save()
        canvas.translate(bounds.left, bounds.top)
        drawable.draw(canvas)
        canvas.restoreToCount(save)
        return true
    }
}
