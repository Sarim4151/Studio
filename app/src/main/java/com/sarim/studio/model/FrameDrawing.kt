package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class DrawingPoint(val x: Float, val y: Float) {
    init { require(x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f) }
}

@Serializable
enum class DrawingToolKind {
    BRUSH, ERASER, FILL, LASSO_CUT, SMUDGE, BLUR, STAMP
}

@Serializable
data class DrawingStroke(
    val id: String = UUID.randomUUID().toString(),
    val points: List<DrawingPoint>,
    val colorArgb: Int = 0xFFFFFFFF.toInt(),
    val width: Float = 0.004f,
    val opacity: Float = 1f,
    val filled: Boolean = false,
    val blurRadius: Float = 0f,
) {
    init {
        require(id.isNotBlank())
        require(points.isNotEmpty() && points.size <= 4096)
        require(width.isFinite() && width in 0.0005f..0.08f)
        require(opacity.isFinite() && opacity in 0f..1f)
    }
}

@Serializable
data class DrawingFrame(
    val id: String = UUID.randomUUID().toString(),
    val frame: Int,
    val exposureFrames: Int = 1,
    val strokes: List<DrawingStroke> = emptyList(),
    val prompt: String? = null,
    val generatedByModel: String? = null,
) {
    init {
        require(id.isNotBlank())
        require(frame >= 0)
        require(exposureFrames in 1..600)
        require(strokes.size <= 2000)
    }
}

@Serializable
data class FrameDrawingTrack(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Frame Drawing",
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val onionSkinEnabled: Boolean = true,
    val styleId: String = "default",
    val paletteArgb: List<Int> = listOf(0xFFFFFFFF.toInt(), 0xFFFFC857.toInt(), 0xFF72D6C9.toInt()),
    val identityReferenceAssetIds: List<String> = emptyList(),
    val deterministicSeed: Long = 1L,
    val frames: List<DrawingFrame> = emptyList(),
    val gridEnabled: Boolean = false,
    val gridSpacing: Float = 0.1f,
    val rulersEnabled: Boolean = false,
) {
    init {
        require(id.isNotBlank() && name.isNotBlank() && styleId.isNotBlank())
        require(opacity.isFinite() && opacity in 0f..1f)
        require(paletteArgb.size in 1..32)
        require(identityReferenceAssetIds.size <= 64 && identityReferenceAssetIds.all { it.isNotBlank() })
        require(frames.size <= 10000)
        require(frames.map { it.frame }.distinct().size == frames.size)
        require(frames == frames.sortedBy { it.frame })
    }
}

@Serializable
data class StampPackItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val strokes: List<DrawingStroke>,
) {
    init {
        require(id.isNotBlank() && name.isNotBlank())
        require(strokes.isNotEmpty())
    }
}

@Serializable
data class StampPack(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val items: List<StampPackItem>,
) {
    init {
        require(id.isNotBlank() && name.isNotBlank())
        require(items.isNotEmpty())
    }
}
