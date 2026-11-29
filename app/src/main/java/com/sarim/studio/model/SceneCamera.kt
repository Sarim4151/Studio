package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class CameraKeyframe(
    val frame: Int,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val zoom: Float = 1f,
    val rotationDegrees: Float = 0f,
    val easingToNext: KeyframeEasing = KeyframeEasing.LINEAR,
) {
    init {
        require(frame >= 0)
        require(offsetX.isFinite() && offsetX in -2f..2f)
        require(offsetY.isFinite() && offsetY in -2f..2f)
        require(zoom.isFinite() && zoom in 0.1f..8f)
        require(rotationDegrees.isFinite())
    }
}

@Serializable
data class SceneCamera(
    val keyframes: List<CameraKeyframe> = emptyList(),
) {
    init {
        require(keyframes.map { it.frame }.distinct().size == keyframes.size)
        require(keyframes == keyframes.sortedBy { it.frame })
    }
}

@Serializable
enum class SceneEffectType { GRAYSCALE, SEPIA, INVERT, BRIGHTNESS, CONTRAST }

@Serializable
data class SceneEffect(
    val id: String = UUID.randomUUID().toString(),
    val type: SceneEffectType,
    val startFrame: Int = 0,
    val endFrame: Int = 240,
    val intensity: Float = 1f,
    val enabled: Boolean = true,
) {
    init {
        require(id.isNotBlank())
        require(startFrame >= 0 && endFrame > startFrame)
        require(intensity.isFinite() && intensity in 0f..1f)
    }
}
