package com.sarim.studio.editor

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineKeyframe
import com.sarim.studio.model.TimelineTrack

/** Pure immutable timeline operations. UI and future AI director both call these same operations. */
object TimelineEditor {
    fun addTrack(scene: StudioScene, track: TimelineTrack): StudioScene {
        require(scene.tracks.none { it.id == track.id }) { "Track ID already exists" }
        return scene.copy(tracks = scene.tracks + track)
    }

    fun moveClip(scene: StudioScene, trackId: String, clipId: String, newStartFrame: Int): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(startFrame = newStartFrame.coerceAtLeast(0)) }

    fun trimClip(scene: StudioScene, trackId: String, clipId: String, newDurationFrames: Int): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(durationFrames = newDurationFrames.coerceAtLeast(1)) }

    fun setKeyframe(
        scene: StudioScene,
        trackId: String,
        clipId: String,
        frame: Int,
        property: AnimatedProperty,
        value: Float,
    ): StudioScene {
        require(value.isFinite()) { "Keyframe value must be finite" }
        return updateClip(scene, trackId, clipId) { clip ->
            val replacement = TimelineKeyframe(frame = frame.coerceAtLeast(0), property = property, value = value)
            val updated = clip.keyframes.filterNot { it.frame == replacement.frame && it.property == property } + replacement
            clip.copy(keyframes = updated.sortedWith(compareBy(TimelineKeyframe::frame, { it.property.ordinal })))
        }
    }

    fun reorderTrack(scene: StudioScene, trackId: String, newIndex: Int): StudioScene {
        val oldIndex = scene.tracks.indexOfFirst { it.id == trackId }
        require(oldIndex >= 0) { "Track not found" }
        val tracks = scene.tracks.toMutableList()
        val track = tracks.removeAt(oldIndex)
        tracks.add(newIndex.coerceIn(0, tracks.size), track)
        return scene.copy(tracks = tracks)
    }

    fun addLayer(scene: StudioScene, layer: StudioLayer): StudioScene {
        require(scene.layers.none { it.id == layer.id }) { "Layer ID already exists" }
        return scene.copy(layers = scene.layers + layer)
    }

    private fun updateClip(
        scene: StudioScene,
        trackId: String,
        clipId: String,
        update: (TimelineClip) -> TimelineClip,
    ): StudioScene {
        val trackIndex = scene.tracks.indexOfFirst { it.id == trackId }
        require(trackIndex >= 0) { "Track not found" }
        val track = scene.tracks[trackIndex]
        require(track.clips.any { it.id == clipId }) { "Clip not found" }
        val updatedTrack = track.copy(clips = track.clips.map { if (it.id == clipId) update(it) else it })
        return scene.copy(tracks = scene.tracks.toMutableList().also { it[trackIndex] = updatedTrack })
    }
}
