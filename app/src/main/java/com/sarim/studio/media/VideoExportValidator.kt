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
        if (project.scenes.isEmpty()) errors += "The project has no scenes."
        if (project.width !in 2..1920 || project.height !in 2..1080 ||
            project.width % 2 != 0 || project.height % 2 != 0
        ) errors += "Export requires even dimensions up to 1920×1080."
        if (project.framesPerSecond !in 1..60) errors += "Frame rate must be between 1 and 60 fps."
        if (project.scenes.any { it.durationFrames <= 0 }) errors += "Every scene must have a positive duration."
        val totalFramesLong = project.scenes.sumOf { it.durationFrames.toLong() }
        if (totalFramesLong !in 1..(project.framesPerSecond.coerceAtLeast(1).toLong() * 60L * 60L * 2L)) {
            errors += "Export duration must be between one frame and two hours."
        }
        project.scenes.forEachIndexed { index, scene ->
            val layerIds = scene.layers.map { it.id }.toSet()
            scene.images.forEach { image ->
                val path = image.textureRelativePath
                val safePath = path.isNotBlank() && path.length <= 512 &&
                    !path.startsWith('/') && !path.contains(92.toChar()) && !path.any { it.code == 0 } &&
                    !path.split('/').any { it.isBlank() || it == "." || it == ".." } &&
                    !Regex("^[A-Za-z]:").containsMatchIn(path)
                if (!safePath) errors += "Scene ${index + 1} contains an unsafe or invalid image asset path."
                if (image.layerId !in layerIds || scene.layers.none { it.id == image.layerId && it.kind == LayerKind.IMAGE }) {
                    errors += "Scene ${index + 1} contains an image without a matching image layer."
                }
                if (image.startFrame < 0 || image.endFrameExclusive > scene.durationFrames ||
                    image.endFrameExclusive <= image.startFrame
                ) errors += "Scene ${index + 1} contains an image outside its scene frame range."
            }
            scene.tracks.forEach { track ->
                track.clips.forEach { clip ->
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
                }
                val unsupportedClips = track.clips.filter { clip ->
                    val supportedAudio = allowAudioTracks && track.kind == TimelineTrackKind.AUDIO &&
                        !clip.sourceUri.isNullOrBlank()
                    val supportedVideo = track.kind == TimelineTrackKind.VIDEO &&
                        !clip.sourceUri.isNullOrBlank() &&
                        scene.layers.any { it.id == clip.layerId && it.kind == LayerKind.VIDEO }
                    val supportedProceduralVector = track.kind == TimelineTrackKind.VECTOR &&
                        clip.sourceUri == null && scene.graphics.isNotEmpty() &&
                        scene.layers.any { it.id == clip.layerId && it.kind == LayerKind.VECTOR }
                    val supportedSceneImage = track.kind == TimelineTrackKind.IMAGE &&
                        clip.sourceUri == null && scene.images.any { it.layerId == clip.layerId }
                    !(supportedAudio || supportedVideo || supportedProceduralVector || supportedSceneImage)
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
