package com.sarim.studio.render

import com.sarim.studio.model.CameraKeyframe
import com.sarim.studio.model.SceneCamera

data class CameraPose(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val zoom: Float = 1f,
    val rotationDegrees: Float = 0f,
)

object CameraSampler {
    fun sample(camera: SceneCamera, frame: Float): CameraPose {
        require(frame.isFinite() && frame >= 0f)
        val keys = camera.keyframes
        if (keys.isEmpty()) return CameraPose()
        if (frame <= keys.first().frame) return keys.first().toPose()
        if (frame >= keys.last().frame) return keys.last().toPose()
        val rightIndex = keys.indexOfFirst { it.frame >= frame }.coerceAtLeast(1)
        val left = keys[rightIndex - 1]
        val right = keys[rightIndex]
        val rawProgress = ((frame - left.frame) / (right.frame - left.frame)).coerceIn(0f, 1f)
        val progress = when (left.easingToNext) {
            com.sarim.studio.model.KeyframeEasing.LINEAR -> rawProgress
            com.sarim.studio.model.KeyframeEasing.EASE_IN -> rawProgress * rawProgress
            com.sarim.studio.model.KeyframeEasing.EASE_OUT -> 1f - (1f - rawProgress) * (1f - rawProgress)
            com.sarim.studio.model.KeyframeEasing.EASE_IN_OUT -> if (rawProgress < 0.5f)
                2f * rawProgress * rawProgress
            else 1f - ((-2f * rawProgress + 2f) * (-2f * rawProgress + 2f)) / 2f
        }
        val delta = ((right.rotationDegrees - left.rotationDegrees + 540f) % 360f) - 180f
        return CameraPose(
            offsetX = lerp(left.offsetX, right.offsetX, progress),
            offsetY = lerp(left.offsetY, right.offsetY, progress),
            zoom = lerp(left.zoom, right.zoom, progress),
            rotationDegrees = left.rotationDegrees + delta * progress,
        )
    }

    private fun CameraKeyframe.toPose() = CameraPose(offsetX, offsetY, zoom, rotationDegrees)
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
