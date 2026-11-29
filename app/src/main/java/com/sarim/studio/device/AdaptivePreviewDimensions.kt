package com.sarim.studio.device

data class PreviewDimensions(val width: Int, val height: Int)

object AdaptivePreviewDimensions {
    fun resolve(viewWidth: Int, viewHeight: Int, maxLongEdge: Int): PreviewDimensions {
        require(viewWidth > 0 && viewHeight > 0) { "Preview viewport dimensions must be positive" }
        require(maxLongEdge > 0) { "Preview long-edge limit must be positive" }
        val scale = minOf(1.0, maxLongEdge.toDouble() / maxOf(viewWidth, viewHeight))
        return PreviewDimensions(
            width = (viewWidth * scale).toInt().coerceAtLeast(1),
            height = (viewHeight * scale).toInt().coerceAtLeast(1),
        )
    }
}
