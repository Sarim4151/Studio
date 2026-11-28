package com.sarim.studio.editor

import com.sarim.studio.media.NarrationAudioFile
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlin.math.ceil

/** Adds synthesized narration as editable, scene-local audio clips. */
object AutoMotionNarrationAudio {
    fun attach(project: StudioProject, audioFiles: List<NarrationAudioFile>): StudioProject {
        if (audioFiles.isEmpty()) return project
        val byScene = audioFiles.associateBy { it.sceneId }
        val fps = project.framesPerSecond.coerceIn(1, 60)
        val scenes = project.scenes.map { scene ->
            val audio = byScene[scene.id] ?: return@map scene
            val layer = StudioLayer(name = "Generated narration", kind = LayerKind.AUDIO)
            val durationFrames = ceil(audio.durationMs * fps / 1000.0)
                .toInt().coerceAtLeast(1).coerceAtMost(scene.durationFrames.coerceAtLeast(1))
            val clip = TimelineClip(
                layerId = layer.id,
                startFrame = 0,
                durationFrames = durationFrames,
                sourceUri = audio.fileUri,
                sourceMimeType = "audio/wav",
                sourceDurationMs = audio.durationMs,
            )
            val retainedTracks = scene.tracks.filterNot {
                it.kind == TimelineTrackKind.AUDIO && it.name == "Generated narration"
            }
            scene.copy(
                layers = scene.layers.filterNot { it.name == "Generated narration" } + layer,
                tracks = retainedTracks + TimelineTrack(
                    name = "Generated narration",
                    kind = TimelineTrackKind.AUDIO,
                    clips = listOf(clip),
                ),
            )
        }
        return project.copy(scenes = scenes)
    }
}
