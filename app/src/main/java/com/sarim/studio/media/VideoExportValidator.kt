package com.sarim.studio.media

import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import com.sarim.studio.model.LayerKind

data class VideoExportPreflight(
    val totalFrames: Int,
    val errors: List<String>,
    val warnings: List<String>,
) {
    val canExport: Boolean get() = errors.isEmpty()
}

/** Honest feature gate: never silently drop media types the current renderer cannot composite. */
object VideoExportValidator {
    fun inspect(project: StudioProject, allowAudioTracks: Boolean = false): VideoExportPreflight {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        if (project.id.isBlank()) errors += "The project ID is missing."
        if (project.scenes.isEmpty()) errors += "The project has no scenes."
        val maxDim = maxOf(project.width, project.height)
        val minDim = minOf(project.width, project.height)
        if (project.width < 2 || project.height < 2 || maxDim > 2560 || minDim > 1080 ||
            project.width % 2 != 0 || project.height % 2 != 0
        ) errors += "Export requires even dimensions up to 1080p (1920×1080 or 1080×1920)."
        if (project.framesPerSecond !in 1..60) errors += "Frame rate must be between 1 and 60 fps."
        if (project.scenes.any { it.id.isBlank() }) errors += "Every scene must have a stable non-empty ID."
        if (project.scenes.map { it.id }.distinct().size != project.scenes.size) {
            errors += "Scene IDs must be unique within a project."
        }
        if (project.scenes.any { it.durationFrames <= 0 }) errors += "Every scene must have a positive duration."
        val totalFramesLong = project.scenes.sumOf { it.durationFrames.toLong() }
        if (totalFramesLong !in 1..(project.framesPerSecond.coerceAtLeast(1).toLong() * 60L * 60L * 2L)) {
            errors += "Export duration must be between one frame and two hours."
        }
        project.scenes.forEachIndexed { index, scene ->
            val layerIds = scene.layers.map { it.id }
            val trackIds = scene.tracks.map { it.id }
            if (layerIds.any(String::isBlank) || layerIds.distinct().size != layerIds.size) {
                errors += "Scene ${index + 1} contains missing or duplicate layer IDs."
            }
            if (trackIds.any(String::isBlank) || trackIds.distinct().size != trackIds.size) {
                errors += "Scene ${index + 1} contains missing or duplicate track IDs."
            }
            val layerById = scene.layers.associateBy { it.id }
            scene.images.forEach { image ->
                val path = image.textureRelativePath
                val safePath = path.isNotBlank() && path.length <= 512 &&
                    !path.startsWith('/') && !path.contains(92.toChar()) && !path.any { it.code == 0 } &&
                    !path.split('/').any { it.isBlank() || it == "." || it == ".." } &&
                    !Regex("^[A-Za-z]:").containsMatchIn(path)
                if (!safePath) errors += "Scene ${index + 1} contains an unsafe or invalid image asset path."
                if (image.assetId.isBlank()) errors += "Scene ${index + 1} contains an image without an asset ID."
                if (image.layerId !in layerById || layerById[image.layerId]?.kind != LayerKind.IMAGE) {
                    errors += "Scene ${index + 1} contains an image without a matching image layer."
                }
                if (image.startFrame < 0 || image.endFrameExclusive > scene.durationFrames ||
                    image.endFrameExclusive <= image.startFrame
                ) errors += "Scene ${index + 1} contains an image outside its scene frame range."
            }
            scene.tracks.forEach { track ->
                if (track.clips.map { it.id }.any(String::isBlank) ||
                    track.clips.map { it.id }.distinct().size != track.clips.size
                ) errors += "Scene ${index + 1} track '${track.name}' contains missing or duplicate clip IDs."
                track.clips.forEach { clip ->
                    if (clip.layerId.isBlank() || clip.layerId !in layerById) {
                        errors += "Scene ${index + 1} contains a clip without a matching layer."
                    }
                    if (clip.startFrame < 0 || clip.durationFrames <= 0 || clip.sourceInFrame < 0 ||
                        clip.startFrame.toLong() + clip.durationFrames.toLong() > scene.durationFrames.toLong()
                    ) {
                        errors += "Scene ${index + 1} has a clip with invalid frame bounds or extends beyond the scene."
                    }
                    if (!clip.playbackRate.isFinite() || clip.playbackRate <= 0f) {
                        errors += "Scene ${index + 1} has a clip with an invalid playback rate."
                    }
                    if (!clip.opacity.isFinite() || clip.opacity !in 0f..1f) {
                        errors += "Scene ${index + 1} has a clip with invalid opacity."
                    }
                    if (clip.sourceDurationMs != null && clip.sourceDurationMs <= 0L) {
                        errors += "Scene ${index + 1} has a clip with invalid source duration metadata."
                    }
                    if ((clip.sourceWidth != null && clip.sourceWidth <= 0) ||
                        (clip.sourceHeight != null && clip.sourceHeight <= 0)
                    ) errors += "Scene ${index + 1} has a clip with invalid source dimensions."
                    if (clip.keyframes.map { it.id }.any(String::isBlank) ||
                        clip.keyframes.map { it.id }.distinct().size != clip.keyframes.size
                    ) errors += "Scene ${index + 1} contains missing or duplicate keyframe IDs."
                    if (clip.keyframes.any { it.frame !in 0 until clip.durationFrames || !it.value.isFinite() }) {
                        errors += "Scene ${index + 1} contains a keyframe outside its clip or with a non-finite value."
                    }
                    if (clip.keyframes.groupBy { it.property to it.frame }.any { it.value.size > 1 }) {
                        errors += "Scene ${index + 1} contains conflicting keyframes for the same property and frame."
                    }
                }
                val unsupportedClips = track.clips.filter { clip ->
                    val layer = layerById[clip.layerId]
                    val supportedAudio = allowAudioTracks && track.kind == TimelineTrackKind.AUDIO &&
                        layer?.kind == LayerKind.AUDIO && !clip.sourceUri.isNullOrBlank()
                    val supportedVideo = track.kind == TimelineTrackKind.VIDEO &&
                        layer?.kind == LayerKind.VIDEO && !clip.sourceUri.isNullOrBlank()
                    val supportedProceduralVector = track.kind == TimelineTrackKind.VECTOR &&
                        layer?.kind == LayerKind.VECTOR && clip.sourceUri == null && scene.graphics.isNotEmpty()
                    val supportedSceneImage = track.kind == TimelineTrackKind.IMAGE &&
                        layer?.kind == LayerKind.IMAGE && clip.sourceUri == null &&
                        scene.images.any { it.layerId == clip.layerId }
                    val supportedProceduralText = track.kind == TimelineTrackKind.TEXT &&
                        layer?.kind == LayerKind.TEXT && clip.sourceUri == null &&
                        scene.graphics.any { it.timelineClipId == clip.id && it.visible }
                    !(supportedAudio || supportedVideo || supportedProceduralVector || supportedSceneImage || supportedProceduralText)
                }
                if (unsupportedClips.isNotEmpty()) {
                    errors += "Scene ${index + 1} contains ${track.kind.name.lowercase()} timeline clips; this export path does not support these clip types."
                }
            }
        }
        if (project.scenes.sumOf { it.durationFrames.toLong() } != project.durationFrames.toLong()) {
            warnings += "Scene durations differ from the master project duration; export follows the sum of scene durations."
        }
        warnings += "This export composites sourced VIDEO timeline clips as scene backgrounds beneath procedural graphics, particles, rigged meshes, frame drawings, camera motion and supported color effects. Video clips are not yet interleaved with individual image/vector/character layers; unsupported timeline clip types remain export-blocking."
        return VideoExportPreflight(totalFramesLong.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), errors, warnings)
    }
}
