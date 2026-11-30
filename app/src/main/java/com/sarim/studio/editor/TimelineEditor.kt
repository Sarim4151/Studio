package com.sarim.studio.editor

import kotlin.math.roundToInt
import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.model.BezierMotionPoint
import com.sarim.studio.model.ChromaKeySettings
import com.sarim.studio.model.ClipBlendMode
import com.sarim.studio.model.ClipColorGrade
import com.sarim.studio.model.ClipCrop
import com.sarim.studio.model.ClipMaskShape
import com.sarim.studio.model.ClipTransition
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.model.SpeedRampPoint
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TextAlignment
import com.sarim.studio.model.TextAnimationPreset
import com.sarim.studio.model.TextStyleSettings
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineKeyframe
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.render.TimelineSampler
import java.util.UUID

enum class MotionPreset { FADE_IN, FADE_OUT, PAN_LEFT_TO_RIGHT, PAN_RIGHT_TO_LEFT, ZOOM_IN, ZOOM_OUT, ROTATE_IN }

enum class PipPreset { FULLSCREEN, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, CENTER_SMALL }

/** Pure immutable timeline operations. Manual UI and AI Automatic Editor both call these same operations. */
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

    fun insertClip(scene: StudioScene, trackId: String, clip: TimelineClip): StudioScene {
        val trackIndex = scene.tracks.indexOfFirst { it.id == trackId }
        require(trackIndex >= 0) { "Track not found" }
        val track = scene.tracks[trackIndex]
        require(!track.locked) { "Track is locked" }
        require(track.clips.none { it.id == clip.id }) { "Clip ID already exists on track" }
        val updatedTrack = track.copy(clips = (track.clips + clip).sortedBy { it.startFrame })
        val updatedDuration = maxOf(scene.durationFrames, clip.startFrame + clip.durationFrames)
        return scene.copy(
            durationFrames = updatedDuration,
            tracks = scene.tracks.toMutableList().also { it[trackIndex] = updatedTrack },
        )
    }

    /** Clones a clip (plus linked images/graphics) and places the copy immediately after the original. */
    fun duplicateClip(scene: StudioScene, trackId: String, clipId: String): StudioScene {
        val trackIndex = scene.tracks.indexOfFirst { it.id == trackId }
        require(trackIndex >= 0) { "Track not found" }
        val track = scene.tracks[trackIndex]
        require(!track.locked) { "Track is locked" }
        val clip = track.clips.firstOrNull { it.id == clipId } ?: throw IllegalArgumentException("Clip not found")
        val newStart = (clip.startFrame.toLong() + clip.durationFrames.toLong())
            .coerceAtMost((Int.MAX_VALUE - clip.durationFrames.coerceAtLeast(1)).toLong()).toInt()
        val copyId = UUID.randomUUID().toString()
        val duplicate = clip.copy(id = copyId, startFrame = newStart)
        val extraGraphics = scene.graphics.filter { it.timelineClipId == clipId }.map { graphic ->
            graphic.copy(
                id = UUID.randomUUID().toString(),
                timelineClipId = copyId,
                timelineStartFrame = newStart,
                timelineDurationFrames = duplicate.durationFrames,
            )
        }
        val extraImages = scene.images.filter { it.timelineClipId == clipId }.map { image ->
            image.copy(
                id = UUID.randomUUID().toString(),
                timelineClipId = copyId,
                startFrame = newStart,
                endFrameExclusive = newStart + duplicate.durationFrames,
            )
        }
        val updatedTrack = track.copy(clips = (track.clips + duplicate).sortedBy { it.startFrame })
        return scene.copy(
            durationFrames = maxOf(scene.durationFrames, newStart + duplicate.durationFrames),
            tracks = scene.tracks.toMutableList().also { it[trackIndex] = updatedTrack },
            graphics = scene.graphics + extraGraphics,
            images = scene.images + extraImages,
        )
    }

    /** Non-destructively replaces a clip's media source while preserving timing, keyframes, color grade, and transitions. */
    fun replaceClipSource(
        scene: StudioScene,
        trackId: String,
        clipId: String,
        newSourceUri: String,
        newMimeType: String? = null,
        newAssetId: String? = null,
        newDurationMs: Long? = null,
        newWidth: Int? = null,
        newHeight: Int? = null,
    ): StudioScene {
        require(newSourceUri.isNotBlank()) { "Replacement media URI cannot be blank" }
        return updateClip(scene, trackId, clipId) { clip ->
            clip.copy(
                sourceUri = newSourceUri,
                sourceMimeType = newMimeType ?: clip.sourceMimeType,
                assetId = newAssetId ?: clip.assetId,
                sourceDurationMs = newDurationMs ?: clip.sourceDurationMs,
                sourceWidth = newWidth ?: clip.sourceWidth,
                sourceHeight = newHeight ?: clip.sourceHeight,
                sourceInFrame = 0,
            )
        }
    }

    /** Moves a clip from one compatible unlocked track to another. */
    fun moveClipToTrack(
        scene: StudioScene,
        fromTrackId: String,
        toTrackId: String,
        clipId: String,
        newStartFrame: Int? = null,
    ): StudioScene {
        if (fromTrackId == toTrackId) {
            return if (newStartFrame != null) moveClip(scene, fromTrackId, clipId, newStartFrame) else scene
        }
        val fromIdx = scene.tracks.indexOfFirst { it.id == fromTrackId }
        val toIdx = scene.tracks.indexOfFirst { it.id == toTrackId }
        require(fromIdx >= 0 && toIdx >= 0) { "Track not found" }
        val fromTrack = scene.tracks[fromIdx]
        val toTrack = scene.tracks[toIdx]
        require(!fromTrack.locked && !toTrack.locked) { "Track is locked" }
        require(fromTrack.kind == toTrack.kind) { "Destination track kind must match source track kind" }
        val clip = fromTrack.clips.firstOrNull { it.id == clipId } ?: throw IllegalArgumentException("Clip not found")
        val moved = if (newStartFrame != null) clip.copy(startFrame = newStartFrame.coerceAtLeast(0)) else clip
        val tracks = scene.tracks.toMutableList()
        tracks[fromIdx] = fromTrack.copy(clips = fromTrack.clips.filterNot { it.id == clipId })
        tracks[toIdx] = toTrack.copy(clips = (toTrack.clips + moved).sortedBy { it.startFrame })
        return scene.copy(tracks = tracks)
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

    /** Trims the clip's in-point while preserving its current out-point and advancing sourceInFrame accurately. */
    fun trimClipStart(scene: StudioScene, trackId: String, clipId: String, newStartFrame: Int): StudioScene =
        updateClip(scene, trackId, clipId) { clip ->
            val endFrame = clip.startFrame.toLong() + clip.durationFrames.toLong()
            val safeStart = newStartFrame.toLong().coerceIn(0L, (endFrame - 1L).coerceAtLeast(0L))
            val deltaFrames = safeStart - clip.startFrame.toLong()
            val sourceAdvance = (deltaFrames.toDouble() * clip.playbackRate.toDouble()).roundToInt()
            val nextSourceIn = (clip.sourceInFrame.toLong() + sourceAdvance.toLong())
                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            clip.copy(
                startFrame = safeStart.toInt(),
                durationFrames = (endFrame - safeStart).coerceAtLeast(1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                sourceInFrame = nextSourceIn,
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
            id = UUID.randomUUID().toString(),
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
                    id = UUID.randomUUID().toString(),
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
                        id = UUID.randomUUID().toString(),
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

    fun setClipOpacity(scene: StudioScene, trackId: String, clipId: String, opacity: Float): StudioScene {
        require(opacity.isFinite() && opacity in 0f..1f)
        return updateClip(scene, trackId, clipId) { it.copy(opacity = opacity) }
    }

    fun setPlaybackRate(scene: StudioScene, trackId: String, clipId: String, rate: Float): StudioScene {
        require(rate.isFinite() && rate in 0.1f..8f) { "Playback rate must be between 0.1× and 8×" }
        return updateClip(scene, trackId, clipId) { it.copy(playbackRate = rate) }
    }

    fun setClipCrop(scene: StudioScene, trackId: String, clipId: String, crop: ClipCrop): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(crop = crop) }

    fun setClipFlip(
        scene: StudioScene,
        trackId: String,
        clipId: String,
        flipHorizontal: Boolean? = null,
        flipVertical: Boolean? = null,
    ): StudioScene = updateClip(scene, trackId, clipId) {
        it.copy(
            flipHorizontal = flipHorizontal ?: it.flipHorizontal,
            flipVertical = flipVertical ?: it.flipVertical,
        )
    }

    fun setClipMask(scene: StudioScene, trackId: String, clipId: String, mask: ClipMaskShape): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(maskShape = mask) }

    fun setClipBlendMode(scene: StudioScene, trackId: String, clipId: String, blendMode: ClipBlendMode): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(blendMode = blendMode) }

    fun setClipChromaKey(scene: StudioScene, trackId: String, clipId: String, settings: ChromaKeySettings): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(chromaKey = settings) }

    fun setClipColorGrade(scene: StudioScene, trackId: String, clipId: String, grade: ClipColorGrade): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(colorGrade = grade) }

    fun setClipTransitionIn(scene: StudioScene, trackId: String, clipId: String, transition: ClipTransition): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(transitionIn = transition) }

    fun setClipReversed(scene: StudioScene, trackId: String, clipId: String, reversed: Boolean): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(reversed = reversed) }

    fun setClipFreezeFrame(scene: StudioScene, trackId: String, clipId: String, sourceMs: Long?): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(freezeFrameSourceMs = sourceMs?.coerceAtLeast(0L)) }

    fun setClipSpeedRamp(scene: StudioScene, trackId: String, clipId: String, points: List<SpeedRampPoint>): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(speedRamp = points.sortedBy { pt -> pt.localFrame }) }

    /** Applies a Picture-in-Picture position & scale preset via keyframes at frame 0. */
    fun applyPipPreset(scene: StudioScene, trackId: String, clipId: String, preset: PipPreset): StudioScene {
        val (posX, posY, scale) = when (preset) {
            PipPreset.FULLSCREEN -> Triple(0f, 0f, 1f)
            PipPreset.TOP_LEFT -> Triple(-0.28f, -0.26f, 0.36f)
            PipPreset.TOP_RIGHT -> Triple(0.28f, -0.26f, 0.36f)
            PipPreset.BOTTOM_LEFT -> Triple(-0.28f, 0.26f, 0.36f)
            PipPreset.BOTTOM_RIGHT -> Triple(0.28f, 0.26f, 0.36f)
            PipPreset.CENTER_SMALL -> Triple(0f, 0f, 0.48f)
        }
        var updated = setKeyframe(scene, trackId, clipId, 0, AnimatedProperty.POSITION_X, posX)
        updated = setKeyframe(updated, trackId, clipId, 0, AnimatedProperty.POSITION_Y, posY)
        updated = setKeyframe(updated, trackId, clipId, 0, AnimatedProperty.SCALE_X, scale)
        return setKeyframe(updated, trackId, clipId, 0, AnimatedProperty.SCALE_Y, scale)
    }

    /** Inserts a styled text clip (title, lower third, or caption) linked to a real GraphicElement. */
    fun addStyledTextClip(
        scene: StudioScene,
        trackId: String,
        layerId: String,
        text: String,
        startFrame: Int,
        durationFrames: Int,
        x: Float = 0.08f,
        y: Float = 0.78f,
        textSize: Float = 0.052f,
        colorArgb: Int = 0xFFFFFFFF.toInt(),
        style: TextStyleSettings = TextStyleSettings(),
        aiDecisionId: String? = null,
    ): StudioScene {
        val clipId = UUID.randomUUID().toString()
        val safeStart = startFrame.coerceAtLeast(0)
        val safeDuration = durationFrames.coerceAtLeast(1)
        val clip = TimelineClip(
            id = clipId,
            layerId = layerId,
            startFrame = safeStart,
            durationFrames = safeDuration,
            aiDecisionId = aiDecisionId,
        )
        val graphic = GraphicElement(
            kind = GraphicElementKind.TEXT,
            x = x,
            y = y,
            startX = x,
            startY = y,
            endX = x,
            endY = y,
            colorArgb = colorArgb,
            text = text,
            textSize = textSize,
            timelineClipId = clipId,
            timelineStartFrame = safeStart,
            timelineDurationFrames = safeDuration,
            textStyle = style,
        )
        val withClip = insertClip(scene, trackId, clip)
        return withClip.copy(graphics = withClip.graphics + graphic)
    }

    fun addLowerThird(
        scene: StudioScene,
        trackId: String,
        layerId: String,
        titleText: String,
        startFrame: Int,
        durationFrames: Int,
        aiDecisionId: String? = null,
    ): StudioScene = addStyledTextClip(
        scene = scene,
        trackId = trackId,
        layerId = layerId,
        text = titleText,
        startFrame = startFrame,
        durationFrames = durationFrames,
        x = 0.06f,
        y = 0.78f,
        textSize = 0.048f,
        colorArgb = 0xFFFFFFFF.toInt(),
        style = TextStyleSettings(
            bold = true,
            alignment = TextAlignment.LEFT,
            shadowEnabled = true,
            backgroundColorArgb = 0xCC161826.toInt(),
            backgroundPadding = 0.016f,
            animation = TextAnimationPreset.SLIDE_UP,
            isLowerThird = true,
        ),
        aiDecisionId = aiDecisionId,
    )

    fun addCaption(
        scene: StudioScene,
        trackId: String,
        layerId: String,
        captionText: String,
        startFrame: Int,
        durationFrames: Int,
        aiDecisionId: String? = null,
    ): StudioScene = addStyledTextClip(
        scene = scene,
        trackId = trackId,
        layerId = layerId,
        text = captionText,
        startFrame = startFrame,
        durationFrames = durationFrames,
        x = 0.5f,
        y = 0.86f,
        textSize = 0.040f,
        colorArgb = 0xFFFFF7D6.toInt(),
        style = TextStyleSettings(
            bold = true,
            alignment = TextAlignment.CENTER,
            outlineColorArgb = 0xFF000000.toInt(),
            outlineWidth = 0.004f,
            backgroundColorArgb = 0xB8000000.toInt(),
            backgroundPadding = 0.012f,
            animation = TextAnimationPreset.FADE_IN,
            isCaption = true,
        ),
        aiDecisionId = aiDecisionId,
    )

    fun setProjectAspectRatio(project: StudioProject, preset: AspectRatioPreset): StudioProject =
        project.copy(width = preset.width, height = preset.height)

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

    fun setTrackVisible(scene: StudioScene, trackId: String, visible: Boolean): StudioScene =
        updateTrack(scene, trackId) { it.copy(visible = visible) }

    fun setTrackVolume(scene: StudioScene, trackId: String, volume: Float): StudioScene {
        require(volume.isFinite() && volume in 0f..2f) { "Track volume must be between 0 and 2" }
        return updateTrack(scene, trackId) { it.copy(volume = volume) }
    }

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
            AnimatedProperty.AUDIO_VOLUME -> clip.audioMix.volume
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

    fun copyKeyframes(clip: TimelineClip, startFrame: Int = 0, endFrame: Int = Int.MAX_VALUE): List<TimelineKeyframe> =
        clip.keyframes.filter { it.frame in startFrame..endFrame }

    fun pasteKeyframes(
        scene: StudioScene,
        trackId: String,
        clipId: String,
        copied: List<TimelineKeyframe>,
        targetStartFrame: Int,
    ): StudioScene {
        if (copied.isEmpty()) return scene
        val minFrame = copied.minOf { it.frame }
        var updated = scene
        copied.forEach { key ->
            val destFrame = (targetStartFrame + (key.frame - minFrame)).coerceAtLeast(0)
            updated = setKeyframe(updated, trackId, clipId, destFrame, key.property, key.value)
        }
        return updated
    }

    fun moveKeyframe(
        scene: StudioScene,
        trackId: String,
        clipId: String,
        fromFrame: Int,
        toFrame: Int,
        property: AnimatedProperty,
    ): StudioScene = updateClip(scene, trackId, clipId) { clip ->
        val safeFrom = fromFrame + clip.keyframeFrameOffset
        val safeTo = (toFrame.coerceIn(0, (clip.durationFrames - 1).coerceAtLeast(0)) + clip.keyframeFrameOffset)
        val existing = clip.keyframes.firstOrNull { it.frame == safeFrom && it.property == property } ?: return@updateClip clip
        val remaining = clip.keyframes.filterNot { (it.frame == safeFrom || it.frame == safeTo) && it.property == property }
        clip.copy(keyframes = (remaining + existing.copy(frame = safeTo)).sortedWith(compareBy(TimelineKeyframe::frame, { it.property.ordinal })))
    }

    fun setClipParent(scene: StudioScene, trackId: String, clipId: String, parentClipId: String?): StudioScene {
        require(parentClipId != clipId) { "A clip cannot parent itself" }
        return updateClip(scene, trackId, clipId) { it.copy(parentClipId = parentClipId) }
    }

    fun setClipMotionPath(scene: StudioScene, trackId: String, clipId: String, path: List<BezierMotionPoint>): StudioScene =
        updateClip(scene, trackId, clipId) { it.copy(motionPath = path.sortedBy { pt -> pt.frame }) }

    fun setClipParallaxDepth(scene: StudioScene, trackId: String, clipId: String, depth: Float): StudioScene {
        require(depth.isFinite() && depth in 0f..3f)
        return updateClip(scene, trackId, clipId) { it.copy(parallaxDepth = depth) }
    }
}
