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
        val updatedScenes = project.scenes.map { scene ->
            // Match the scene's main headline, not its repeated topic footer. This prevents
            // unrelated footage from being attached to every chapter of the same project.
            val headline = scene.graphics.filter {
                it.kind == com.sarim.studio.model.GraphicElementKind.TEXT &&
                    it.visible && it.y in 0.28f..0.58f
            }.joinToString(" ") { it.text }
            val headlineTerms = tokens(headline)
            val sectionTerms = tokens(scene.title)
            val best = videos.asSequence().filter { it.asset.id !in assigned }
                .map { source ->
                    val assetTerms = tokens(source.asset.title)
                    source to (4 * headlineTerms.count { it in assetTerms } +
                        sectionTerms.count { it in assetTerms })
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
                scene.copy(layers = scene.layers + layer, tracks = scene.tracks + track)
            }
        }
        return project.copy(scenes = updatedScenes)
    }

    private fun tokens(value: String): Set<String> =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .map { token ->
                when {
                    token.length > 5 && token.endsWith("ies") -> token.dropLast(3) + "y"
                    token.length > 5 && token.endsWith("ae") -> token.dropLast(1)
                    token.length > 4 && token.endsWith("s") -> token.dropLast(1)
                    else -> token
                }
            }.toSet()
}
