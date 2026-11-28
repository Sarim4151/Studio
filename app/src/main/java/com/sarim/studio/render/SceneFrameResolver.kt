package com.sarim.studio.render

import com.sarim.studio.model.StudioScene

data class SceneFramePosition(
    val scene: StudioScene,
    val sceneIndex: Int,
    val sceneStartFrame: Int,
    val localFrame: Int,
)

/** Maps a master-timeline frame to the scene-local frame used by preview and export. */
object SceneFrameResolver {
    fun resolve(scenes: List<StudioScene>, globalFrame: Int): SceneFramePosition {
        require(scenes.isNotEmpty()) { "A project must contain at least one scene" }
        require(scenes.all { it.durationFrames > 0 }) { "Scene durations must be positive" }
        val totalFrames = scenes.sumOf { it.durationFrames.toLong() }
        require(totalFrames <= Int.MAX_VALUE.toLong()) { "Master timeline exceeds supported frame range" }
        val clamped = globalFrame.coerceIn(0, totalFrames.toInt() - 1)
        var start = 0
        scenes.forEachIndexed { index, scene ->
            val end = start + scene.durationFrames
            if (clamped < end) return SceneFramePosition(scene, index, start, clamped - start)
            start = end
        }
        error("Could not resolve master timeline frame")
    }
}
