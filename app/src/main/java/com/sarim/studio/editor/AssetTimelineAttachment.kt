package com.sarim.studio.editor

import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.SceneImage
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlin.math.max
import kotlin.math.ceil

/** Converts a catalogue asset into a real editable scene layer and timeline clip. */
object AssetTimelineAttachment {
    fun attach(
        project: StudioProject,
        asset: AssetRecord,
        sourceUri: String,
        durationMs: Long? = null,
        sourceWidth: Int? = null,
        sourceHeight: Int? = null,
        sourceRotationDegrees: Int? = null,
    ): StudioProject {
        require(sourceUri.isNotBlank())
        val scene = project.scenes.firstOrNull() ?: error("Project has no scene")
        val (trackKind, layerKind, label) = when (asset.type) {
            AssetType.IMAGE, AssetType.TEXTURE -> Triple(TimelineTrackKind.IMAGE, LayerKind.IMAGE, "Image")
            AssetType.VIDEO -> Triple(TimelineTrackKind.VIDEO, LayerKind.VIDEO, "Video")
            AssetType.AUDIO -> Triple(TimelineTrackKind.AUDIO, LayerKind.AUDIO, "Audio")
            else -> error("This asset type cannot be placed on the timeline yet")
        }
        val layer = StudioLayer(name = "$label · ${asset.title.take(36)}", kind = layerKind)
        val track = TimelineTrack(id = layer.id, name = layer.name, kind = trackKind)
        val duration = if (asset.type == AssetType.IMAGE || asset.type == AssetType.TEXTURE) {
            scene.durationFrames
        } else {
            ceil((durationMs?.takeIf { it > 0L } ?: 0L).toDouble() * project.framesPerSecond / 1_000.0)
                .toLong().coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                .takeIf { durationMs != null && durationMs > 0L } ?: scene.durationFrames
        }
        val clip = TimelineClip(
            layerId = layer.id,
            durationFrames = duration,
            // Images are rendered from their provenance-linked SceneImage path; a source URI
            // would classify this as an unsupported external-media clip in export preflight.
            sourceUri = if (asset.type == AssetType.IMAGE || asset.type == AssetType.TEXTURE) null else sourceUri,
            assetId = asset.id,
            sourceMimeType = asset.mimeType.takeIf { it.isNotBlank() }
                ?: when (asset.type) {
                    AssetType.VIDEO -> "video/mp4"
                    AssetType.AUDIO -> "audio/mpeg"
                    else -> "image/*"
                },
            sourceDurationMs = durationMs?.takeIf { it > 0L },
            sourceWidth = sourceWidth?.takeIf { it > 0 },
            sourceHeight = sourceHeight?.takeIf { it > 0 },
            sourceRotationDegrees = sourceRotationDegrees,
        )
        var updatedScene = TimelineEditor.addLayer(scene, layer)
        updatedScene = TimelineEditor.addTrack(updatedScene, track.copy(clips = listOf(clip)))
        if (asset.type == AssetType.IMAGE || asset.type == AssetType.TEXTURE) {
            updatedScene = updatedScene.copy(images = updatedScene.images + SceneImage(
                assetId = asset.id,
                layerId = layer.id,
                textureRelativePath = asset.relativePath,
                x = 0.05f, y = 0.05f, width = 0.9f, height = 0.9f,
                endFrameExclusive = scene.durationFrames,
                timelineClipId = clip.id,
            ))
        }
        updatedScene = updatedScene.copy(durationFrames = max(scene.durationFrames, duration))
        val updatedScenes = project.scenes.map { if (it.id == scene.id) updatedScene else it }
        val updatedMasterDuration = max(
            project.durationFrames.toLong(),
            updatedScenes.sumOf { it.durationFrames.toLong() },
        ).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        return project.copy(
            scenes = updatedScenes,
            durationFrames = updatedMasterDuration,
        )
    }
}
