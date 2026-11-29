package com.sarim.studio.editor

import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlin.math.ceil

data class AutoMotionVideoSource(
    val asset: AssetRecord,
    val sourceUri: String,
    val durationMs: Long?,
    val width: Int?,
    val height: Int?,
    val rotationDegrees: Int?,
)

/** Places matching downloaded footage into generated scenes as editable VIDEO timeline clips. */
object AutoMotionVideoAttachment {
    fun attach(project: StudioProject, sources: List<AutoMotionVideoSource>): StudioProject {
        val videos = sources.filter {
            it.asset.type == com.sarim.studio.model.AssetType.VIDEO &&
                it.sourceUri.startsWith("file:") &&
                (it.asset.provider == "Pexels" || it.asset.provider == "Pixabay") &&
                (it.asset.licenseId == "PEXELS-CONTENT-LICENSE" || it.asset.licenseId == "PIXABAY-CONTENT-LICENSE")
        }
        if (videos.isEmpty() || project.scenes.isEmpty()) return project
        val assigned = mutableSetOf<String>()
        var placed = 0
        val updatedScenes = project.scenes.map { scene ->
            val visibleText = scene.graphics.filter {
                it.kind == com.sarim.studio.model.GraphicElementKind.TEXT && it.visible
            }.map { it.text }
            val terms = tokens((listOf(scene.title) + visibleText).joinToString(" "))
            val headlineTerms = tokens(visibleText.getOrNull(1).orEmpty())
            val best = videos.asSequence().filter { it.asset.id !in assigned }
                .map { source ->
                    val assetTerms = tokens(source.asset.title)
                    source to (terms.count { it in assetTerms } + 3 * headlineTerms.count { it in assetTerms })
                }
                .filter { it.second > 0 }
                .maxByOrNull { it.second }?.first
            if (best == null) scene else {
                val layer = StudioLayer(name = "Footage · ${best.asset.title.take(32)}", kind = LayerKind.VIDEO)
                val clipFrames = best.durationMs?.takeIf { it > 0L }?.let {
                    ceil(it.toDouble() * project.framesPerSecond / 1000.0).toLong()
                        .coerceIn(1L, scene.durationFrames.toLong()).toInt()
                } ?: scene.durationFrames
                val track = TimelineTrack(
                    name = layer.name,
                    kind = TimelineTrackKind.VIDEO,
                    clips = listOf(TimelineClip(
                        layerId = layer.id,
                        startFrame = 0,
                        durationFrames = clipFrames,
                        sourceUri = best.sourceUri,
                        assetId = best.asset.id,
                        sourceMimeType = best.asset.mimeType,
                        sourceDurationMs = best.durationMs,
                        sourceWidth = best.width,
                        sourceHeight = best.height,
                        sourceRotationDegrees = best.rotationDegrees,
                    )),
                )
                assigned += best.asset.id
                placed++
                scene.copy(layers = scene.layers + layer, tracks = scene.tracks + track)
            }
        }
        return project.copy(scenes = updatedScenes)
    }

    private fun tokens(value: String): Set<String> =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.toSet()
}
