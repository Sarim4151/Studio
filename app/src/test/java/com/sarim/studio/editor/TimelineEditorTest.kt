package com.sarim.studio.editor

import com.sarim.studio.model.AudioClipMixSettings
import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import com.sarim.studio.model.SceneImage
import com.sarim.studio.model.TimelineKeyframe
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.editor.MotionPreset
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineEditorTest {
    private fun scene(): StudioScene {
        val clip = TimelineClip(layerId = "layer-1", startFrame = 10, durationFrames = 60)
        return StudioScene(title = "Scene", tracks = listOf(
            TimelineTrack(id = "track-1", name = "Video", kind = TimelineTrackKind.VIDEO, clips = listOf(clip)),
        ))
    }

    @Test fun projectFramesConvertToClipLocalFramesOnlyInsideClip() {
        val clip = scene().tracks.single().clips.single()
        assertEquals(0, TimelineEditor.clipLocalFrame(clip, 10))
        assertEquals(14, TimelineEditor.clipLocalFrame(clip, 24))
        assertEquals(59, TimelineEditor.clipLocalFrame(clip, 69))
        assertEquals(null, TimelineEditor.clipLocalFrame(clip, 9))
        assertEquals(null, TimelineEditor.clipLocalFrame(clip, 70))
    }

    @Test fun keyframeEasingCanBeChangedAndKeyframesCanBeRemoved() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val keyed = TimelineEditor.setKeyframe(original, "track-1", clip.id, 12, AnimatedProperty.POSITION_X, 0.4f)
        val eased = TimelineEditor.setKeyframeEasing(keyed, "track-1", clip.id, 12,
            AnimatedProperty.POSITION_X, KeyframeEasing.EASE_IN_OUT)
        assertEquals(KeyframeEasing.EASE_IN_OUT, eased.tracks.single().clips.single().keyframes.single().easingToNext)
        val removed = TimelineEditor.removeKeyframe(eased, "track-1", clip.id, 12, AnimatedProperty.POSITION_X)
        assertTrue(removed.tracks.single().clips.single().keyframes.isEmpty())
    }

    @Test fun motionPresetsCreateClipLocalTransformKeyframes() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val zoomed = TimelineEditor.applyMotionPreset(original, "track-1", clip.id, MotionPreset.ZOOM_IN)
        val keys = zoomed.tracks.single().clips.single().keyframes
        assertEquals(4, keys.size)
        assertEquals(0, keys.minOf { it.frame })
        assertEquals(59, keys.maxOf { it.frame })
        assertEquals(1f, keys.first { it.property == AnimatedProperty.SCALE_X }.value, 0f)
        assertEquals(1.15f, keys.last { it.property == AnimatedProperty.SCALE_X }.value, 0f)
        assertEquals(KeyframeEasing.EASE_IN_OUT, keys.first().easingToNext)
    }

    @Test fun singleFrameMotionPresetDoesNotCreateDuplicatePropertyFrames() {
        val original = scene()
        val clip = original.tracks.single().clips.single().copy(durationFrames = 1)
        val oneFrameScene = original.copy(tracks = listOf(original.tracks.single().copy(clips = listOf(clip))))
        val faded = TimelineEditor.applyMotionPreset(oneFrameScene, "track-1", clip.id, MotionPreset.FADE_IN)
        val keys = faded.tracks.single().clips.single().keyframes
        assertEquals(1, keys.size)
        assertEquals(clip.opacity, keys.single().value, 0f)
    }

    @Test fun clipFrameMathAndMovementRemainSafeNearIntegerLimit() {
        val original = scene()
        val clip = original.tracks.single().clips.single().copy(startFrame = Int.MAX_VALUE - 60, durationFrames = 60)
        val boundaryScene = original.copy(tracks = listOf(original.tracks.single().copy(clips = listOf(clip))))
        assertEquals(59, TimelineEditor.clipLocalFrame(clip, Int.MAX_VALUE - 1))
        assertEquals(null, TimelineEditor.clipLocalFrame(clip, Int.MAX_VALUE))
        val moved = TimelineEditor.moveClip(boundaryScene, "track-1", clip.id, Int.MAX_VALUE)
            .tracks.single().clips.single()
        assertEquals(Int.MAX_VALUE - 60, moved.startFrame)
        assertEquals(Int.MAX_VALUE.toLong(), moved.startFrame.toLong() + moved.durationFrames)
    }

    @Test fun moveAndTrimClipRespectFrameBounds() {
        val original = scene()
        val clip = original.tracks.first().clips.first()
        val moved = TimelineEditor.moveClip(original, "track-1", clip.id, -5)
        val trimmed = TimelineEditor.trimClip(moved, "track-1", clip.id, 0)
        assertEquals(0, trimmed.tracks.first().clips.first().startFrame)
        assertEquals(1, trimmed.tracks.first().clips.first().durationFrames)
        assertEquals(10, original.tracks.first().clips.first().startFrame)
    }

    @Test fun splitClipPreservesTimingSourceOffsetAndKeyframes() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val keyed = TimelineEditor.setKeyframe(original, "track-1", clip.id, 45, AnimatedProperty.OPACITY, 0.4f)
        val split = TimelineEditor.splitClip(keyed, "track-1", clip.id, 30)
        val parts = split.tracks.single().clips
        assertEquals(2, parts.size)
        assertEquals(10, parts[0].startFrame)
        assertEquals(30, parts[0].durationFrames)
        assertEquals(40, parts[1].startFrame)
        assertEquals(30, parts[1].durationFrames)
        assertEquals(45, parts[1].keyframes.single().frame)
        assertEquals(30, parts[1].keyframeFrameOffset)
        assertEquals(1, keyed.tracks.single().clips.size)
    }

    @Test fun splitClipRejectsInvalidSplitPointsAndLockedTracks() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.splitClip(original, "track-1", clip.id, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.splitClip(original, "track-1", clip.id, clip.durationFrames)
        }
        val locked = TimelineEditor.setTrackLocked(original, "track-1", true)
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.splitClip(locked, "track-1", clip.id, 20)
        }
    }

    @Test fun deleteClipRemovesOnlyTheClipAndRespectsTrackLock() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val deleted = TimelineEditor.deleteClip(original, "track-1", clip.id)
        assertEquals(0, deleted.tracks.single().clips.size)
        assertEquals(1, original.tracks.single().clips.size)
        val locked = TimelineEditor.setTrackLocked(original, "track-1", true)
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.deleteClip(locked, "track-1", clip.id)
        }
    }

    private fun imageScene(): StudioScene {
        val base = scene()
        val clip = base.tracks.single().clips.single()
        return base.copy(
            layers = listOf(StudioLayer(id = "layer-1", name = "Image", kind = LayerKind.IMAGE)),
            images = listOf(SceneImage(
                assetId = "asset-1", layerId = "layer-1", textureRelativePath = "assets/image.webp",
                x = 0.1f, y = 0.1f, width = 0.8f, height = 0.8f,
                startFrame = clip.startFrame, endFrameExclusive = clip.startFrame + clip.durationFrames,
                timelineClipId = clip.id,
            )),
        )
    }

    @Test fun graphicTimelineKeyframesFollowClipEditsAndDeletion() {
        val base = scene()
        val clip = base.tracks.single().clips.single()
        val graphic = com.sarim.studio.model.GraphicElement(
            kind = com.sarim.studio.model.GraphicElementKind.RECTANGLE,
            timelineClipId = clip.id,
            timelineStartFrame = clip.startFrame,
            timelineDurationFrames = clip.durationFrames,
        )
        val withGraphic = base.copy(graphics = listOf(graphic))
        val keyed = TimelineEditor.setKeyframe(withGraphic, "track-1", clip.id, 24,
            AnimatedProperty.POSITION_X, 0.35f)
        assertEquals(1, keyed.graphics.single().keyframes.size)
        assertEquals(0.35f, keyed.graphics.single().keyframes.single().value, 0f)
        val moved = TimelineEditor.moveClip(keyed, "track-1", clip.id, 30)
        assertEquals(30, moved.graphics.single().timelineStartFrame)
        assertEquals(60, moved.graphics.single().timelineDurationFrames)
        assertEquals(24, moved.graphics.single().keyframes.single().frame)
        val deleted = TimelineEditor.deleteClip(moved, "track-1", clip.id)
        assertTrue(deleted.graphics.isEmpty())
    }

    @Test fun splittingLinkedGraphicPreservesOriginalKeyframeCurveAcrossBothSegments() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val keyed = TimelineEditor.setKeyframe(original, "track-1", clip.id, 0,
            AnimatedProperty.POSITION_X, 0f)
        val curved = TimelineEditor.setKeyframeEasing(
            TimelineEditor.setKeyframe(keyed, "track-1", clip.id, 59,
                AnimatedProperty.POSITION_X, 1f),
            "track-1", clip.id, 0, AnimatedProperty.POSITION_X, KeyframeEasing.EASE_IN_OUT,
        )
        val sourceKeys = curved.tracks.single().clips.single().keyframes
        val graphic = com.sarim.studio.model.GraphicElement(
            kind = com.sarim.studio.model.GraphicElementKind.RECTANGLE,
            timelineClipId = clip.id,
            timelineStartFrame = clip.startFrame,
            timelineDurationFrames = clip.durationFrames,
            keyframes = sourceKeys,
        )
        val linked = curved.copy(graphics = listOf(graphic))
        val split = TimelineEditor.splitClip(linked, "track-1", clip.id, 30)
        val parts = split.tracks.single().clips
        val leftGraphic = split.graphics.single { it.timelineClipId == parts[0].id }
        val rightGraphic = split.graphics.single { it.timelineClipId == parts[1].id }
        assertEquals(10, leftGraphic.timelineStartFrame)
        assertEquals(30, leftGraphic.timelineDurationFrames)
        assertEquals(40, rightGraphic.timelineStartFrame)
        assertEquals(30, rightGraphic.timelineDurationFrames)
        assertEquals(30, rightGraphic.timelineKeyframeOffsetFrames)
        assertEquals(sourceKeys, rightGraphic.keyframes)
        val originalAtFrame40 = com.sarim.studio.render.TimelineSampler.valueAt(
            sourceKeys, AnimatedProperty.POSITION_X, 40, 0f,
        )
        val rightAtLocalFrame10 = com.sarim.studio.render.TimelineSampler.valueAt(
            rightGraphic.keyframes, AnimatedProperty.POSITION_X,
            10 + rightGraphic.timelineKeyframeOffsetFrames, 0f,
        )
        assertEquals(originalAtFrame40, rightAtLocalFrame10, 0f)

        val editedRight = TimelineEditor.setKeyframe(
            split, "track-1", parts[1].id, 5, AnimatedProperty.POSITION_X, 0.75f,
        )
        val syncedRight = editedRight.graphics.single { it.timelineClipId == parts[1].id }
        assertEquals(30, syncedRight.timelineKeyframeOffsetFrames)
        assertTrue(syncedRight.keyframes.any { it.frame == 35 && it.value == 0.75f })
    }

    @Test fun imageTimelineKeyframesReachTheRenderableSceneImage() {
        val original = imageScene()
        val clip = original.tracks.single().clips.single()
        val updated = TimelineEditor.setKeyframe(
            original, "track-1", clip.id, 24, AnimatedProperty.POSITION_X, 0.65f,
        )
        assertEquals(1, updated.images.single().keyframes.size)
        assertEquals(24, updated.images.single().keyframes.single().frame)
        assertEquals(0.65f, updated.images.single().keyframes.single().value, 0f)
        assertEquals(0, original.images.single().keyframes.size)
    }

    @Test fun movingAndTrimmingImageClipUpdatesItsRenderRange() {
        val original = imageScene()
        val clip = original.tracks.single().clips.single()
        val moved = TimelineEditor.moveClip(original, "track-1", clip.id, 20)
        val trimmed = TimelineEditor.trimClip(moved, "track-1", clip.id, 30)
        assertEquals(20, trimmed.images.single().startFrame)
        assertEquals(50, trimmed.images.single().endFrameExclusive)
    }

    @Test fun splittingImagePreservesOriginalEasedMotionAcrossCut() {
        val original = imageScene()
        val clip = original.tracks.single().clips.single()
        val image = original.images.single().copy(startX = 0f, endX = 1f, startY = 0.1f, endY = 0.9f,
            startScale = 0.8f, endScale = 1.2f)
        val animated = original.copy(images = listOf(image))
        val split = TimelineEditor.splitClip(animated, "track-1", clip.id, 30)
        val left = split.images.first()
        val right = split.images.last()
        val splitProgress = 0.5f
        assertEquals(0f, left.motionProgressStart, 0f)
        assertEquals(splitProgress, left.motionProgressEnd, 0f)
        assertEquals(splitProgress, right.motionProgressStart, 0f)
        assertEquals(1f, right.motionProgressEnd, 0f)
        assertEquals(image.startX, right.startX, 0f)
        assertEquals(image.endX, right.endX, 0f)

        fun originalValue(frame: Int, start: Float, end: Float): Float {
            val p = (frame - image.startFrame).toFloat() / (image.endFrameExclusive - image.startFrame)
            val eased = 1f - (1f - p) * (1f - p)
            return start + (end - start) * eased
        }
        fun splitValue(segment: com.sarim.studio.model.SceneImage, frame: Int, start: Float, end: Float): Float {
            val p = (frame - segment.startFrame).toFloat() / (segment.endFrameExclusive - segment.startFrame)
            val sourceP = segment.motionProgressStart + (segment.motionProgressEnd - segment.motionProgressStart) * p
            val eased = 1f - (1f - sourceP) * (1f - sourceP)
            return start + (end - start) * eased
        }
        for (frame in listOf(10, 20, 39, 40, 50, 69)) {
            val segment = if (frame < 40) left else right
            assertEquals(originalValue(frame, image.startX, image.endX),
                splitValue(segment, frame, image.startX, image.endX), 0.00001f)
            assertEquals(originalValue(frame, image.startY, image.endY),
                splitValue(segment, frame, image.startY, image.endY), 0.00001f)
            assertEquals(originalValue(frame, image.startScale, image.endScale),
                splitValue(segment, frame, image.startScale, image.endScale), 0.00001f)
        }
    }

    @Test fun splittingImageClipCreatesTwoLinkedRenderableSegments() {
        val original = imageScene()
        val clip = original.tracks.single().clips.single()
        val keyed = TimelineEditor.setKeyframe(original, "track-1", clip.id, 45, AnimatedProperty.OPACITY, 0.4f)
        val split = TimelineEditor.splitClip(keyed, "track-1", clip.id, 30)
        assertEquals(2, split.images.size)
        assertEquals(40, split.images[0].endFrameExclusive)
        assertEquals(40, split.images[1].startFrame)
        assertEquals(70, split.images[1].endFrameExclusive)
        assertEquals(45, split.images[1].keyframes.single().frame)
        assertEquals(30, split.images[1].timelineKeyframeOffsetFrames)
        assertEquals(2, split.images.map { it.timelineClipId }.distinct().size)
    }

    @Test fun deletingImageClipAlsoRemovesItsRenderableImage() {
        val original = imageScene()
        val clip = original.tracks.single().clips.single()
        val deleted = TimelineEditor.deleteClip(original, "track-1", clip.id)
        assertTrue(deleted.images.isEmpty())
    }

    @Test fun settingKeyframeReplacesSamePropertyAtFrame() {
        val original = scene()
        val clip = original.tracks.first().clips.first()
        val withFirst = TimelineEditor.setKeyframe(original, "track-1", clip.id, 12, AnimatedProperty.OPACITY, 0.5f)
        val updated = TimelineEditor.setKeyframe(withFirst, "track-1", clip.id, 12, AnimatedProperty.OPACITY, 1f)
        val frames = updated.tracks.first().clips.first().keyframes
        assertEquals(1, frames.size)
        assertEquals(1f, frames.single().value)
    }

    @Test fun keyframeRejectsNonFiniteValues() {
        val original = scene()
        val clip = original.tracks.first().clips.first()
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.setKeyframe(original, "track-1", clip.id, 1, AnimatedProperty.OPACITY, Float.NaN)
        }
    }

    @Test fun trackMuteLockAndClipVisibilityAreImmutableEdits() {
        val original = scene()
        val clip = original.tracks.first().clips.first()
        val muted = TimelineEditor.setTrackMuted(original, "track-1", true)
        val hidden = TimelineEditor.setClipVisible(muted, "track-1", clip.id, false)
        val locked = TimelineEditor.setTrackLocked(hidden, "track-1", true)
        assertEquals(true, muted.tracks.single().muted)
        assertEquals(true, locked.tracks.single().locked)
        assertEquals(false, locked.tracks.single().clips.single().visible)
        assertEquals(false, original.tracks.single().muted)
        assertEquals(true, original.tracks.single().clips.single().visible)
    }

    @Test fun layerVisibilityAndLockCanBeChanged() {
        val original = scene().copy(layers = listOf(
            com.sarim.studio.model.StudioLayer(id = "layer-1", name = "Layer", kind = com.sarim.studio.model.LayerKind.VECTOR),
        ))
        val updated = TimelineEditor.setLayerState(original, "layer-1", visible = false, locked = true)
        assertEquals(false, updated.layers.single().visible)
        assertEquals(true, updated.layers.single().locked)
        assertEquals(true, original.layers.single().visible)
    }

    @Test fun lockedTrackRejectsClipEdits() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val locked = TimelineEditor.setTrackLocked(original, "track-1", true)
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.moveClip(locked, "track-1", clip.id, 40)
        }
        val unlocked = TimelineEditor.setTrackLocked(locked, "track-1", false)
        assertEquals(40, TimelineEditor.moveClip(unlocked, "track-1", clip.id, 40).tracks.single().clips.single().startFrame)
    }

    @Test fun playbackRateIsValidatedAndTrackLockIsRespected() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val updated = TimelineEditor.setPlaybackRate(original, "track-1", clip.id, 1.5f)
        assertEquals(1.5f, updated.tracks.single().clips.single().playbackRate, 0f)
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.setPlaybackRate(original, "track-1", clip.id, 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.setPlaybackRate(original.copy(tracks = original.tracks.map { it.copy(locked = true) }),
                "track-1", clip.id, 2f)
        }
    }

    @Test fun audioMixSettingsArePersistedAsImmutableClipEdits() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val settings = AudioClipMixSettings(volume = 0.7f, pan = -0.4f, fadeInFrames = 12, fadeOutFrames = 24)
        val updated = TimelineEditor.setAudioMix(original, "track-1", clip.id, settings)
        assertEquals(settings, updated.tracks.single().clips.single().audioMix)
        assertEquals(AudioClipMixSettings(), original.tracks.single().clips.single().audioMix)
    }

    @Test fun missingClipFailsClearly() {
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.moveClip(scene(), "track-1", "missing", 0)
        }
    }

    @Test fun keyframesAreClampedToClipLocalFrameRange() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val updated = TimelineEditor.setKeyframe(
            original, "track-1", clip.id, 999, AnimatedProperty.OPACITY, 0.25f,
        )
        assertEquals(59, updated.tracks.single().clips.single().keyframes.single().frame)
    }


    @Test fun dragDistanceMapsToSceneFramesInBothDirections() {
        assertEquals(30, TimelineEditor.frameDeltaForDrag(100f, 200f, 60))
        assertEquals(-15, TimelineEditor.frameDeltaForDrag(-50f, 200f, 60))
        assertEquals(0, TimelineEditor.frameDeltaForDrag(0.1f, 200f, 60))
    }

    @Test fun dragFrameMappingRejectsInvalidGeometry() {
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.frameDeltaForDrag(10f, 0f, 60)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.frameDeltaForDrag(Float.NaN, 200f, 60)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TimelineEditor.frameDeltaForDrag(10f, 200f, 0)
        }
    }


    @Test fun trimmingClipInPointPreservesItsOutPoint() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val trimmed = TimelineEditor.trimClipStart(original, "track-1", clip.id, 25)
            .tracks.single().clips.single()
        assertEquals(25, trimmed.startFrame)
        assertEquals(45, trimmed.durationFrames)
        assertEquals(70, trimmed.startFrame + trimmed.durationFrames)
        assertEquals(10, clip.startFrame)
    }

    @Test fun trimmingClipInPointCannotPassItsOutPoint() {
        val original = scene()
        val clip = original.tracks.single().clips.single()
        val trimmed = TimelineEditor.trimClipStart(original, "track-1", clip.id, 999)
            .tracks.single().clips.single()
        assertEquals(69, trimmed.startFrame)
        assertEquals(1, trimmed.durationFrames)
    }

}
