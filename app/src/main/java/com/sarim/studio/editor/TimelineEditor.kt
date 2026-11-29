package com.sarim.studio.editor

import kotlin.math.roundToInt

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineKeyframe
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.render.TimelineSampler

enum class MotionPreset { FADE_IN, FADE_OUT, PAN_LEFT_TO_RIGHT, PAN_RIGHT_TO_LEFT, ZOOM_IN, ZOOM_OUT, ROTATE_IN }

/** Pure immutable timeline operations. UI and future AI director both call these same operations. */
object TimelineEditor {
    /** Converts a horizontal drag distance into scene-frame movement without pixel assumptions. */
    fun frameDeltaForDrag(deltaPixels: Float, timelineWidthPixels: Float, durationFrames: Int): Int {
        require(deltaPixels.isFinite()) { "Drag distance must be finite" }
        require(timelineWidthPixels.isFinite() && timelineWidthPixels > 0f) { "Timeline width must be positive" }
        require(durationFrames >= 1) { "Timeline duration must contain at least one frame" }
        return (deltaPixels / timelineWidthPixels * durationFrames).roundToInt()
    }

    fun addTrack(scene: StudioScene, track: TimelineTrack): StudioScene {
        require(scene.tracks.none { it.id == track.id }) { "Track ID already exists" }
        return scene.copy(tracks = scene.tracks + track)
    }

    /** Converts a project/scene frame into a clip-local frame, or null outside the clip. */
    fun clipLocalFrame(clip: TimelineClip, projectFrame: Int): Int? {
        val localFrame = projectFrame.toLong() - clip.startFrame.toLong()
        return localFrame.takeIf { it >= 0L && it < clip.durationFrames.toLong() }?.toInt()
    }

    fun moveClip(scene: StudioScene, trackId: String, clipId: String, newStartFrame: Int): StudioScene =
        updateClip(scene, trackId, clipId) { clip ->
            val maxStart = (Int.MAX_VALUE.toLong() - clip.durationFrames.coerceAtLeast(1)).coerceAtLeast(0L)
            clip.copy(startFrame = newStartFrame.toLong().coerceIn(0L, maxStart).toInt())
        }

    fun trimClip(scene: StudioScene, trackId: String, clipId: String, newDurationFrames: Int): StudioScene =
        updateClip(scene, trackId, clipId) { clip ->
            val maxDuration = (Int.MAX_VALUE.toLong() - clip.startFrame.coerceAtLeast(0)).coerceAtLeast(1L)
            clip.copy(durationFrames = newDurationFrames.toLong().coerceIn(1L, maxDuration).toInt())
        }

    /** Trims the clip's in-point while preserving its current out-point. */
    fun trimClipStart(scene: StudioScene, trackId: String, clipId: String, newStartFrame: Int): StudioScene =
        updateClip(scene, trackId, clipId) { clip ->
            val endFrame = clip.startFrame.toLong() + clip.durationFrames.toLong()
            val safeStart = newStartFrame.toLong().coerceIn(0L, (endFrame - 1L).coerceAtLeast(0L))
            clip.copy(
                startFrame = safeStart.toInt(),
                durationFrames = (endFrame - safeStart).coerceAtLeast(1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )
        }

    /** Splits a clip at a clip-local frame offset, preserving source timing and local keyframes. */
    fun splitClip(scene: StudioScene, trackId: String, clipId: String, offsetFrames: Int): StudioScene {
        val trackIndex = scene.tracks.indexOfFirst { it.id == trackId }
        require(trackIndex >= 0) { "Track not found" }
        val track = scene.tracks[trackIndex]
        require(!track.locked) { "Track is locked" }
        val clipIndex = track.clips.indexOfFirst { it.id == clipId }
        require(clipIndex >= 0) { "Clip not found" }
        val clip = track.clips[clipIndex]
        require(offsetFrames in 1 until clip.durationFrames) { "Split point must be inside the clip" }
        val sourceAdvance = (offsetFrames.toDouble() * clip.playbackRate.toDouble()).roundToInt()
        val rightSourceIn = (clip.sourceInFrame.toLong() + sourceAdvance.toLong())
            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val left = clip.copy(
            durationFrames = offsetFrames,
            keyframeFrameOffset = clip.keyframeFrameOffset,
        )
        val right = clip.copy(
            id = java.util.UUID.randomUUID().toString(),
            startFrame = (clip.startFrame.toLong() + offsetFrames).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            durationFrames = clip.durationFrames - offsetFrames,
            sourceInFrame = rightSourceIn,
            keyframeFrameOffset = (clip.keyframeFrameOffset.toLong() + offsetFrames.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        )
        val clips = track.clips.toMutableList().also {
            it.removeAt(clipIndex)
            it.add(clipIndex, right)
            it.add(clipIndex, left)
        }
        val splitGraphics = scene.graphics.flatMap { graphic ->
            if (graphic.timelineClipId != clipId) listOf(graphic) else listOf(
                graphic.copy(
                    timelineStartFrame = left.startFrame,
                    timelineDurationFrames = left.durationFrames,
                    visible = left.visible,
                ),
                graphic.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    timelineClipId = right.id,
                    timelineStartFrame = right.startFrame,
                    timelineDurationFrames = right.durationFrames,
                    timelineKeyframeOffsetFrames = (graphic.timelineKeyframeOffsetFrames.toLong() + offsetFrames.toLong())
                        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    visible = right.visible,
                ),
            )
        }
        val splitImages = scene.images.flatMap { image ->
            if (image.timelineClipId != clipId) listOf(image) else {
                val leftEnd = (left.startFrame.toLong() + left.durationFrames).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                val rightEnd = (right.startFrame.toLong() + right.durationFrames).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                val segmentProgress = (offsetFrames.toFloat() / clip.durationFrames.coerceAtLeast(1)).coerceIn(0f, 1f)
                val splitProgress = image.motionProgressStart +
                    (image.motionProgressEnd - image.motionProgressStart) * segmentProgress
                listOf(
                    image.copy(
                        endFrameExclusive = leftEnd,
                        motionProgressEnd = splitProgress,
                        visible = left.visible,
                        timelineKeyframeOffsetFrames = left.keyframeFrameOffset,
                        keyframes = left.keyframes,
                    ),
                    image.copy(
                        id = java.util.UUID.randomUUID().toString(),
                        timelineClipId = right.id,
                        startFrame = right.startFrame,
                        endFrameExclusive = rightEnd,
                        motionProgressStart = splitProgress,
                        visible = right.visible,
                        timelineKeyframeOffsetFrames = right.keyframeFrameOffset,
                        keyframes = right.keyframes,
                    ),
                )
            }
        }
        return scene.copy(
            tracks = scene.tracks.toMutableList().also { it[trackIndex] = track.copy(clips = clips) },
            images = splitImages,
            graphics = splitGraphics,
        )
    }

    /** Removes a clip without deleting its layer, which may still be referenced by other scene content. */
    fun deleteClip(scene: StudioScene, trackId: String, clipId: String): StudioScene {
        val trackIndex = scene.tracks.indexOfFirst { it.id == trackId }
        require(trackIndex >= 0) { "Track not found" }
        val track = scene.tracks[trackIndex]
        require(!track.locked) { "Track is locked" }
        require(track.clips.any { it.id == clipId }) { "Clip not found" }
        return scene.copy(
            tracks = scene.tracks.toMutableList().also { tracks ->
                tracks[trackIndex] = track.copy(clips = track.clips.filterNot { it.id == clipId })
            },
            images = scene.images.filterNot { it.timelineClipId == clipId },
            graphics = scene.graphics.filterNot { it.timelineClipId == clipId },
        )
    }

    fun setClipVisible(scene: StudioScene, trackId: String, clipId: String, visible: Boolean): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(visible = visible) }

    fun setPlaybackRate(scene: StudioScene, trackId: String, clipId: String, rate: Float): StudioScene {
        require(rate.isFinite() && rate in 0.1f..8f) { "Playback rate must be between 0.1× and 8×" }
        return updateClip(scene, trackId, clipId) { it.copy(playbackRate = rate) }
    }

    fun setAudioMix(
        scene: StudioScene,
        trackId: String,
        clipId: String,
        settings: com.sarim.studio.model.AudioClipMixSettings,
    ): StudioScene = updateClip(scene, trackId, clipId) { it.copy(audioMix = settings) }

    fun setTrackMuted(scene: StudioScene, trackId: String, muted: Boolean): StudioScene =
        updateTrack(scene, trackId) { it.copy(muted = muted) }

    fun setTrackLocked(scene: StudioScene, trackId: String, locked: Boolean): StudioScene =
        updateTrack(scene, trackId) { it.copy(locked = locked) }

    fun setLayerState(scene: StudioScene, layerId: String, visible: Boolean? = null, locked: Boolean? = null): StudioScene {
        require(scene.layers.any { it.id == layerId }) { "Layer not found" }
        return scene.copy(layers = scene.layers.map { layer ->
            if (layer.id == layerId) layer.copy(
                visible = visible ?: layer.visible,
                locked = locked ?: layer.locked,
            ) else layer
        })
    }

    private fun updateTrack(scene: StudioScene, trackId: String, update: (TimelineTrack) -> TimelineTrack): StudioScene {
        require(scene.tracks.any { it.id == trackId }) { "Track not found" }
        return scene.copy(tracks = scene.tracks.map { if (it.id == trackId) update(it) else it })
    }

    fun keyframeValueAt(clip: TimelineClip, localFrame: Int, property: AnimatedProperty): Float {
        val defaultValue = when (property) {
            AnimatedProperty.SCALE_X, AnimatedProperty.SCALE_Y -> 1f
            AnimatedProperty.OPACITY -> clip.opacity
            else -> 0f
        }
        return TimelineSampler.valueAt(clip.keyframes, property, localFrame, defaultValue, clip.keyframeFrameOffset)
    }

    fun setKeyframeEasing(
        scene: StudioScene, trackId: String, clipId: String, frame: Int,
        property: AnimatedProperty, easing: KeyframeEasing,
    ): StudioScene = updateClip(scene, trackId, clipId) { clip ->
        clip.copy(keyframes = clip.keyframes.map { key ->
            if (key.frame == frame + clip.keyframeFrameOffset && key.property == property) key.copy(easingToNext = easing) else key
        })
    }

    fun removeKeyframe(
        scene: StudioScene, trackId: String, clipId: String, frame: Int, property: AnimatedProperty,
    ): StudioScene = updateClip(scene, trackId, clipId) { clip ->
        clip.copy(keyframes = clip.keyframes.filterNot { it.frame == frame + clip.keyframeFrameOffset && it.property == property })
    }

    fun applyMotionPreset(
        scene: StudioScene, trackId: String, clipId: String, preset: MotionPreset,
    ): StudioScene = updateClip(scene, trackId, clipId) { clip ->
        val last = (clip.durationFrames - 1).coerceAtLeast(0)
        val generated = when (preset) {
            MotionPreset.FADE_IN -> listOf(
                TimelineKeyframe(frame = 0, property = AnimatedProperty.OPACITY, value = 0f, easingToNext = KeyframeEasing.EASE_OUT),
                TimelineKeyframe(frame = last, property = AnimatedProperty.OPACITY, value = clip.opacity),
            )
            MotionPreset.FADE_OUT -> listOf(
                TimelineKeyframe(frame = 0, property = AnimatedProperty.OPACITY, value = clip.opacity, easingToNext = KeyframeEasing.EASE_IN),
                TimelineKeyframe(frame = last, property = AnimatedProperty.OPACITY, value = 0f),
            )
            MotionPreset.PAN_LEFT_TO_RIGHT, MotionPreset.PAN_RIGHT_TO_LEFT -> {
                val from = if (preset == MotionPreset.PAN_LEFT_TO_RIGHT) -0.15f else 0.15f
                listOf(
                    TimelineKeyframe(frame = 0, property = AnimatedProperty.POSITION_X, value = from, easingToNext = KeyframeEasing.EASE_IN_OUT),
                    TimelineKeyframe(frame = last, property = AnimatedProperty.POSITION_X, value = -from),
                )
            }
            MotionPreset.ZOOM_IN, MotionPreset.ZOOM_OUT -> {
                val from = if (preset == MotionPreset.ZOOM_IN) 1f else 1.15f
                val to = if (preset == MotionPreset.ZOOM_IN) 1.15f else 1f
                listOf(
                    TimelineKeyframe(frame = 0, property = AnimatedProperty.SCALE_X, value = from, easingToNext = KeyframeEasing.EASE_IN_OUT),
                    TimelineKeyframe(frame = last, property = AnimatedProperty.SCALE_X, value = to),
                    TimelineKeyframe(frame = 0, property = AnimatedProperty.SCALE_Y, value = from, easingToNext = KeyframeEasing.EASE_IN_OUT),
                    TimelineKeyframe(frame = last, property = AnimatedProperty.SCALE_Y, value = to),
                )
            }
            MotionPreset.ROTATE_IN -> listOf(
                TimelineKeyframe(frame = 0, property = AnimatedProperty.ROTATION_DEGREES, value = -8f, easingToNext = KeyframeEasing.EASE_OUT),
                TimelineKeyframe(frame = last, property = AnimatedProperty.ROTATION_DEGREES, value = 0f),
            )
        }
        val normalizedGenerated = if (last == 0) generated.groupBy { it.property }.values.map { it.last() } else generated
        val replaced = normalizedGenerated.map { it.property }.toSet()
        clip.copy(keyframes = (clip.keyframes.filterNot { it.property in replaced && it.frame in 0..last } + normalizedGenerated)
            .sortedWith(compareBy(TimelineKeyframe::frame, { it.property.ordinal })))
    }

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
            val safeFrame = frame.coerceIn(0, (clip.durationFrames - 1).coerceAtLeast(0))
            val storedFrame = (safeFrame.toLong() + clip.keyframeFrameOffset.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val replacement = TimelineKeyframe(frame = storedFrame, property = property, value = value)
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
        require(!track.locked) { "Track is locked" }
        require(track.clips.any { it.id == clipId }) { "Clip not found" }
        val updatedClip = update(track.clips.first { it.id == clipId })
        val updatedTrack = track.copy(clips = track.clips.map { if (it.id == clipId) updatedClip else it })
        val updatedGraphics = scene.graphics.map { graphic ->
            if (graphic.timelineClipId != clipId) graphic else graphic.copy(
                timelineStartFrame = updatedClip.startFrame.coerceAtLeast(0),
                timelineDurationFrames = updatedClip.durationFrames.coerceAtLeast(1),
                visible = updatedClip.visible,
                keyframes = updatedClip.keyframes,
                timelineKeyframeOffsetFrames = updatedClip.keyframeFrameOffset,
            )
        }
        val updatedImages = scene.images.map { image ->
            if (image.timelineClipId != clipId) image else {
                val safeStart = updatedClip.startFrame.coerceIn(0, Int.MAX_VALUE - 1)
                val endFrame = (safeStart.toLong() + updatedClip.durationFrames.coerceAtLeast(1).toLong())
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(safeStart + 1)
                image.copy(
                    startFrame = safeStart,
                    endFrameExclusive = endFrame,
                    visible = updatedClip.visible,
                    keyframes = updatedClip.keyframes,
                    timelineKeyframeOffsetFrames = updatedClip.keyframeFrameOffset,
                )
            }
        }
        return scene.copy(
            tracks = scene.tracks.toMutableList().also { it[trackIndex] = updatedTrack },
            images = updatedImages,
            graphics = updatedGraphics,
        )
    }
}
