package com.sarim.studio.editor

import com.sarim.studio.audio.AudioMixEngine
import com.sarim.studio.data.ProjectEditHistory
import com.sarim.studio.media.TimelineMediaResolver
import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.AudioClipMixSettings
import com.sarim.studio.model.ChromaKeySettings
import com.sarim.studio.model.ClipBlendMode
import com.sarim.studio.model.ClipColorGrade
import com.sarim.studio.model.ClipCrop
import com.sarim.studio.model.ClipMaskShape
import com.sarim.studio.model.ClipTransition
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.SpeedRampPoint
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineKeyframe
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4MultitrackAndAiEditorTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun baseScene(): StudioScene {
        val vLayer = StudioLayer(id = "layer-v", name = "Video", kind = LayerKind.VIDEO)
        val tLayer = StudioLayer(id = "layer-t", name = "Text", kind = LayerKind.TEXT)
        val aLayer = StudioLayer(id = "layer-a", name = "Audio", kind = LayerKind.AUDIO)
        val vTrack1 = TimelineTrack(
            id = "track-v1",
            name = "Video 1",
            kind = TimelineTrackKind.VIDEO,
            clips = listOf(
                TimelineClip(
                    id = "clip-v1",
                    layerId = vLayer.id,
                    startFrame = 10,
                    durationFrames = 60,
                    sourceInFrame = 0,
                    playbackRate = 1f,
                    sourceUri = "file:///sample.mp4",
                    sourceMimeType = "video/mp4",
                    sourceDurationMs = 10_000L,
                    assetId = "asset-v1",
                ),
            ),
        )
        val vTrack2 = TimelineTrack(id = "track-v2", name = "Video 2", kind = TimelineTrackKind.VIDEO)
        val tTrack = TimelineTrack(id = "track-t1", name = "Text 1", kind = TimelineTrackKind.TEXT)
        val aTrack = TimelineTrack(id = "track-a1", name = "Audio 1", kind = TimelineTrackKind.AUDIO)
        return StudioScene(
            id = "scene-1",
            title = "Main",
            durationFrames = 240,
            layers = listOf(vLayer, tLayer, aLayer),
            tracks = listOf(vTrack1, vTrack2, tTrack, aTrack),
        )
    }

    @Test
    fun trimClipStartAdvancesSourceInFrameAndDuplicateReplaceMoveTrackWorkNonDestructively() {
        val scene = baseScene()
        // Trim in-point forward by 20 frames -> sourceInFrame advances by 20
        val trimmed = TimelineEditor.trimClipStart(scene, "track-v1", "clip-v1", 30)
        val trimmedClip = trimmed.tracks.first { it.id == "track-v1" }.clips.single()
        assertEquals(30, trimmedClip.startFrame)
        assertEquals(40, trimmedClip.durationFrames)
        assertEquals(20, trimmedClip.sourceInFrame)

        // Duplicate places copy right after original with new ID
        val duplicated = TimelineEditor.duplicateClip(trimmed, "track-v1", "clip-v1")
        val v1Clips = duplicated.tracks.first { it.id == "track-v1" }.clips
        assertEquals(2, v1Clips.size)
        assertEquals(70, v1Clips[1].startFrame)
        assertNotEquals(v1Clips[0].id, v1Clips[1].id)

        // Replace source preserves startFrame, durationFrames, and styling
        val replaced = TimelineEditor.replaceClipSource(
            duplicated,
            "track-v1",
            "clip-v1",
            newSourceUri = "file:///replacement.mp4",
            newAssetId = "asset-v2",
        )
        val repClip = replaced.tracks.first { it.id == "track-v1" }.clips.first { it.id == "clip-v1" }
        assertEquals("file:///replacement.mp4", repClip.sourceUri)
        assertEquals("asset-v2", repClip.assetId)
        assertEquals(30, repClip.startFrame)
        assertEquals(40, repClip.durationFrames)

        // Move clip to compatible video track 2
        val moved = TimelineEditor.moveClipToTrack(replaced, "track-v1", "track-v2", "clip-v1", newStartFrame = 5)
        assertEquals(1, moved.tracks.first { it.id == "track-v1" }.clips.size)
        assertEquals(5, moved.tracks.first { it.id == "track-v2" }.clips.single().startFrame)
    }

    @Test
    fun videoTransformCropMaskBlendChromaKeyColorGradeTransitionsReverseFreezeAndSpeedRampResolveAccurately() {
        var scene = baseScene()
        scene = TimelineEditor.setClipCrop(scene, "track-v1", "clip-v1", ClipCrop(0.1f, 0.1f, 0.9f, 0.9f))
        scene = TimelineEditor.setClipFlip(scene, "track-v1", "clip-v1", flipHorizontal = true, flipVertical = false)
        scene = TimelineEditor.setClipMask(scene, "track-v1", "clip-v1", ClipMaskShape.CIRCLE)
        scene = TimelineEditor.setClipBlendMode(scene, "track-v1", "clip-v1", ClipBlendMode.SCREEN)
        scene = TimelineEditor.setClipChromaKey(scene, "track-v1", "clip-v1", ChromaKeySettings(enabled = true, tolerance = 0.3f))
        scene = TimelineEditor.setClipColorGrade(scene, "track-v1", "clip-v1", ClipColorGrade(brightness = 0.1f, contrast = 1.2f, preset = "CINEMATIC"))
        scene = TimelineEditor.setClipTransitionIn(scene, "track-v1", "clip-v1", ClipTransition(ClipTransitionType.CROSS_DISSOLVE, 12))
        scene = TimelineEditor.applyPipPreset(scene, "track-v1", "clip-v1", PipPreset.TOP_RIGHT)

        // Transition progress at local frame 6 of 12 is 0.5f
        val resolvedMidTransition = TimelineMediaResolver.activeVideoClips(scene, 16, 24).single()
        assertEquals(0.5f, resolvedMidTransition.transitionProgress, 0.01f)
        assertEquals(0.28f, resolvedMidTransition.positionX, 0.01f)
        assertEquals(0.36f, resolvedMidTransition.scaleX, 0.01f)

        // Track visibility OFF hides track from active video clips
        val hiddenTrack = TimelineEditor.setTrackVisible(scene, "track-v1", false)
        assertTrue(TimelineMediaResolver.activeVideoClips(hiddenTrack, 16, 24).isEmpty())

        // Freeze frame locks sourcePositionMs regardless of timeline frame
        val frozen = TimelineEditor.setClipFreezeFrame(scene, "track-v1", "clip-v1", 2500L)
        assertEquals(2500L, TimelineMediaResolver.activeVideoClips(frozen, 15, 24).single().sourcePositionMs)
        assertEquals(2500L, TimelineMediaResolver.activeVideoClips(frozen, 55, 24).single().sourcePositionMs)

        // Reverse playback maps sourcePositionMs backward from sourceDurationMs
        val reversed = TimelineEditor.setClipReversed(scene, "track-v1", "clip-v1", true)
        val earlyMs = TimelineMediaResolver.activeVideoClips(reversed, 12, 24).single().sourcePositionMs
        val laterMs = TimelineMediaResolver.activeVideoClips(reversed, 40, 24).single().sourcePositionMs
        assertTrue("Reversed clip must move backward in source time", laterMs < earlyMs)

        // Speed ramp integrates faster than 1x
        val ramped = TimelineEditor.setClipSpeedRamp(
            scene,
            "track-v1",
            "clip-v1",
            listOf(SpeedRampPoint(0, 2.0f), SpeedRampPoint(30, 2.0f)),
        )
        val rampedMs = TimelineMediaResolver.activeVideoClips(ramped, 22, 24).single().sourcePositionMs
        assertTrue("2x speed ramp should advance ~1000ms in 12 frames at 24fps", rampedMs >= 950L)
    }

    @Test
    fun audioMixEngineAppliesTrackVolumeAndAudioVolumeEnvelopeKeyframes() {
        val sampleRate = 8_000
        val fps = 20
        // 1 second of constant 0.5 stereo tone
        val pcm = FloatArray(sampleRate * 2) { 0.5f }
        val keyframes = listOf(
            TimelineKeyframe(frame = 0, property = AnimatedProperty.AUDIO_VOLUME, value = 0.0f),
            TimelineKeyframe(frame = 19, property = AnimatedProperty.AUDIO_VOLUME, value = 1.0f),
        )
        val clip = AudioMixEngine.PcmClip(
            startFrame = 0,
            durationFrames = 20,
            sourceStartSample = 0,
            interleavedStereo = pcm,
            settings = AudioClipMixSettings(volume = 1f),
            trackVolume = 0.5f,
            volumeKeyframes = keyframes,
        )
        val mixed = AudioMixEngine.mixChunk(listOf(clip), sampleRate, fps, 0, 20)
        val startLevel = kotlin.math.abs(mixed.interleavedStereo[0])
        val endLevel = kotlin.math.abs(mixed.interleavedStereo[mixed.interleavedStereo.size - 2])
        assertTrue("Envelope should start near 0 and rise to track-scaled end level", endLevel > startLevel + 0.1f)
        assertTrue("Track volume 0.5 must cap end amplitude below 0.3", endLevel < 0.3f)
    }

    @Test
    fun styledTextLowerThirdCaptionAspectRatioUndoRedoAndJsonPersistenceRoundTrip() {
        var scene = baseScene()
        scene = TimelineEditor.addLowerThird(scene, "track-t1", "layer-t", "Chapter 1: Orbits", 0, 72)
        scene = TimelineEditor.addCaption(scene, "track-t1", "layer-t", "Planets orbit the Sun.", 72, 48)
        assertEquals(2, scene.graphics.size)
        assertTrue(scene.graphics[0].textStyle.isLowerThird)
        assertTrue(scene.graphics[1].textStyle.isCaption)

        val p1 = StudioProject(title = "Manual Edit", scenes = listOf(scene))
        val p2 = TimelineEditor.setProjectAspectRatio(p1, AspectRatioPreset.PORTRAIT_9_16)
        assertEquals(1080, p2.width)
        assertEquals(1920, p2.height)

        var history = ProjectEditHistory()
        history = history.record(p1, p2)
        val (hAfterUndo, undone) = history.undo(p2)
        assertEquals(1920, undone.width)
        val (_, redone) = hAfterUndo.redo(undone)
        assertEquals(1080, redone.width)

        val encoded = json.encodeToString(StudioProject.serializer(), redone)
        val decoded = json.decodeFromString(StudioProject.serializer(), encoded)
        assertEquals(redone, decoded)
    }

    @Test
    fun aiAutoEditorAssemblesEditableMultitrackProjectAndSupportsPerDecisionUndoAndRegenerate() {
        val base = StudioProject(title = "Space Doc", framesPerSecond = 24)
        val assets = listOf(
            AssetRecord(
                id = "a-vid", title = "nebula_clip.mp4", type = AssetType.VIDEO, mimeType = "video/mp4",
                relativePath = "originals/nebula.mp4", byteSize = 5_000_000L, sha256 = "s1",
                imageWidth = 1280, imageHeight = 720, durationMs = 8_000L,
            ),
            AssetRecord(
                id = "a-img", title = "earth_orbit.jpg", type = AssetType.IMAGE, mimeType = "image/jpeg",
                relativePath = "originals/earth.jpg", byteSize = 400_000L, sha256 = "s2",
                imageWidth = 1920, imageHeight = 1080,
            ),
            AssetRecord(
                id = "a-aud", title = "ambient_bed.mp3", type = AssetType.AUDIO, mimeType = "audio/mpeg",
                relativePath = "originals/bed.mp3", byteSize = 800_000L, sha256 = "s3",
                durationMs = 30_000L,
            ),
        )
        val assembled = AiAutoEditorEngine.assembleEditableEdit(
            project = base,
            availableAssets = assets,
            uriResolver = { "file:///${it.relativePath}" },
            config = AiAutoEditConfig(
                topic = "Deep Space Journey",
                script = "Stars form in nebulae. Planets emerge from dust disks.",
                aspectRatio = AspectRatioPreset.PORTRAIT_9_16,
                targetDurationSeconds = 15,
                pacing = AiAutoEditPacing.BALANCED,
                colorPreset = "CINEMATIC",
            ),
        )
        assertEquals(1080, assembled.width)
        assertEquals(1920, assembled.height)
        assertTrue(assembled.aiEditDecisions.size >= 5)
        assertTrue(assembled.scenes[0].tracks.any { it.kind == TimelineTrackKind.VIDEO && it.clips.isNotEmpty() })
        assertTrue(assembled.scenes[0].tracks.any { it.kind == TimelineTrackKind.AUDIO && it.clips.isNotEmpty() })
        assertTrue(assembled.scenes[0].graphics.size >= 3) // title + 2 captions

        // Regenerate one specific decision
        val vidDecision = assembled.aiEditDecisions.first { it.category == "VIDEO_CLIP" }
        val regenerated = AiAutoEditorEngine.regenerateDecision(assembled, vidDecision.id, variantIndex = 1)
        val updatedClip = regenerated.scenes[0].tracks.first { it.id == vidDecision.trackId }.clips.first { it.id == vidDecision.clipId }
        assertEquals("VIVID", updatedClip.colorGrade.preset)

        // Undo that single decision while preserving other decisions
        val undoneOne = AiAutoEditorEngine.undoDecision(regenerated, vidDecision.id)
        assertFalse(undoneOne.aiEditDecisions.first { it.id == vidDecision.id }.applied)
        assertTrue(undoneOne.scenes[0].tracks.first { it.id == vidDecision.trackId }.clips.none { it.id == vidDecision.clipId })
        assertTrue(undoneOne.aiEditDecisions.count { it.applied } >= 4)
    }

    @Test
    fun handlesLarge100ClipTimelineCleanlyWithoutOverflow() {
        var scene = baseScene()
        for (i in 0 until 100) {
            val clip = TimelineClip(
                id = "bulk-$i",
                layerId = "layer-v",
                startFrame = 100 + i * 24,
                durationFrames = 24,
                sourceUri = "file:///clip_$i.mp4",
                sourceMimeType = "video/mp4",
                sourceDurationMs = 2_000L,
            )
            scene = TimelineEditor.insertClip(scene, "track-v2", clip)
        }
        assertEquals(100, scene.tracks.first { it.id == "track-v2" }.clips.size)
        val activeAtMid = TimelineMediaResolver.activeVideoClips(scene, 100 + 50 * 24 + 5, 24)
        assertEquals(1, activeAtMid.size)
        assertEquals("bulk-50", activeAtMid.single().clip.id)
    }

    @Test
    fun creativeAssetLibraryAppliesRealTransitionsColorGradesTitlesOverlaysAndMasks() {
        var scene = baseScene()
        assertTrue(CreativeAssetLibrary.allItems.size >= 36)

        val (withTr, _) = CreativeAssetLibrary.applyItem(scene, "tr_dissolve", "track-v1", "clip-v1", 10, 24)
        scene = withTr
        assertEquals(ClipTransitionType.CROSS_DISSOLVE, scene.tracks.first { it.id == "track-v1" }.clips.single().transitionIn.type)

        val (withCg, _) = CreativeAssetLibrary.applyItem(scene, "cg_cinematic", "track-v1", "clip-v1", 10, 24)
        scene = withCg
        assertEquals("CINEMATIC", scene.tracks.first { it.id == "track-v1" }.clips.single().colorGrade.preset)

        val (withMask, _) = CreativeAssetLibrary.applyItem(scene, "mp_circle", "track-v1", "clip-v1", 10, 24)
        scene = withMask
        assertEquals(ClipMaskShape.CIRCLE, scene.tracks.first { it.id == "track-v1" }.clips.single().maskShape)

        val (withTitle, _) = CreativeAssetLibrary.applyItem(scene, "txt_typewriter", null, null, 24, 24, customText = "Lab Note")
        scene = withTitle
        assertTrue(scene.graphics.any { it.text == "Lab Note" })

        val (withOverlay, _) = CreativeAssetLibrary.applyItem(scene, "ov_letterbox", null, null, 0, 24)
        scene = withOverlay
        assertTrue(scene.graphics.size >= 3)
    }

    @Test
    fun aiAutoEditorAppliesStyleAutoDuckingEnvelopesOutroAndLetterbox() {
        val base = StudioProject(title = "Ocean Film", framesPerSecond = 24)
        val assets = listOf(
            AssetRecord(
                id = "a-aud-duck", title = "ambient_music.mp3", type = AssetType.AUDIO, mimeType = "audio/mpeg",
                relativePath = "originals/ambient.mp3", byteSize = 500_000L, sha256 = "d1", durationMs = 20_000L,
            ),
        )
        val assembled = AiAutoEditorEngine.assembleEditableEdit(
            project = base,
            availableAssets = assets,
            uriResolver = { "file:///${it.relativePath}" },
            config = AiAutoEditConfig(
                topic = "Deep Ocean",
                script = "Sunlight fades quickly. Life adapts to extreme pressure.",
                style = AiEditStyle.CINEMATIC_MONTAGE,
                targetDurationSeconds = 12,
                includeAutoDucking = true,
                includeHookAndOutro = true,
                includeLetterbox = true,
            ),
        )
        val audioClip = assembled.scenes[0].tracks.first { it.kind == TimelineTrackKind.AUDIO }.clips.single()
        assertTrue("Auto-ducking must create AUDIO_VOLUME keyframes", audioClip.keyframes.any { it.property == AnimatedProperty.AUDIO_VOLUME && it.value <= 0.3f })
        assertTrue("Outro decision should be recorded", assembled.aiEditDecisions.any { it.category == "OUTRO" })
        assertTrue("Framing letterbox decision should be recorded", assembled.aiEditDecisions.any { it.category == "FRAMING" })
    }
}
