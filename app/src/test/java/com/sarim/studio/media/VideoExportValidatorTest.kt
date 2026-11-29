package com.sarim.studio.media

import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.SceneImage
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoExportValidatorTest {
    @Test fun acceptsSupportedProceduralProject() {
        val project = StudioProject(
            title = "Procedural", width = 1280, height = 720, framesPerSecond = 24,
            durationFrames = 48, scenes = listOf(StudioScene(title = "Scene", durationFrames = 48)),
        )
        assertTrue(VideoExportValidator.inspect(project).canExport)
    }

    @Test fun refusesUnsupportedAudioVideoAndImageClipsInsteadOfDroppingThem() {
        val kinds = listOf(TimelineTrackKind.AUDIO, TimelineTrackKind.VIDEO, TimelineTrackKind.IMAGE)
        kinds.forEach { kind ->
            val scene = StudioScene(title = "Scene", tracks = listOf(TimelineTrack(
                name = kind.name, kind = kind, clips = listOf(TimelineClip(layerId = "layer", durationFrames = 24)),
            )))
            assertFalse(VideoExportValidator.inspect(StudioProject(title = "Unsupported", scenes = listOf(scene))).canExport)
        }
    }

    @Test fun acceptsSourcedVideoClipsOnVideoLayers() {
        val layer = StudioLayer(id = "video-layer", name = "Footage", kind = LayerKind.VIDEO)
        val clip = TimelineClip(
            layerId = layer.id, durationFrames = 24, sourceUri = "content://media/video/1",
            sourceMimeType = "video/mp4", sourceDurationMs = 5_000L, opacity = 0.8f,
        )
        val scene = StudioScene(
            title = "Footage", durationFrames = 24, layers = listOf(layer),
            tracks = listOf(TimelineTrack(name = "Footage", kind = TimelineTrackKind.VIDEO, clips = listOf(clip))),
        )
        assertTrue(VideoExportValidator.inspect(StudioProject(title = "Video", scenes = listOf(scene))).canExport)
    }

    @Test fun rejectsSourcedVideoClipsWithoutMatchingVideoLayer() {
        val clip = TimelineClip(layerId = "missing", durationFrames = 24, sourceUri = "content://media/video/1")
        val scene = StudioScene(
            title = "Orphan footage",
            tracks = listOf(TimelineTrack(name = "Footage", kind = TimelineTrackKind.VIDEO, clips = listOf(clip))),
        )
        assertFalse(VideoExportValidator.inspect(StudioProject(title = "Invalid video", scenes = listOf(scene))).canExport)
    }

    @Test fun acceptsGeneratedProceduralVectorTrackClips() {
        val layer = StudioLayer(id = "graphics", name = "Auto Motion Graphics", kind = LayerKind.VECTOR)
        val scene = StudioScene(title = "Generated", layers = listOf(layer),
            graphics = listOf(GraphicElement(kind = GraphicElementKind.RECTANGLE)),
            tracks = listOf(TimelineTrack(name = "Graphics", kind = TimelineTrackKind.VECTOR,
                clips = listOf(TimelineClip(layerId = layer.id, durationFrames = 24)))))
        assertTrue(VideoExportValidator.inspect(StudioProject(title = "Generated", scenes = listOf(scene))).canExport)
    }

    @Test fun acceptsProvenanceLinkedSceneImageTimelineClips() {
        val layer = StudioLayer(id = "image-layer", name = "Reference image", kind = LayerKind.IMAGE)
        val image = SceneImage(assetId = "asset-1", layerId = layer.id, textureRelativePath = "originals/image.jpg",
            x = 0.5f, y = 0.2f, width = 0.3f, height = 0.5f, endFrameExclusive = 24)
        val scene = StudioScene(title = "Image", layers = listOf(layer), images = listOf(image),
            tracks = listOf(TimelineTrack(name = "Images", kind = TimelineTrackKind.IMAGE,
                clips = listOf(TimelineClip(layerId = layer.id, durationFrames = 24)))))
        assertTrue(VideoExportValidator.inspect(StudioProject(title = "Image", scenes = listOf(scene))).canExport)
    }

    @Test fun rejectsSceneImagesWithUnsafePathsOrMissingLayers() {
        val unsafeLayer = StudioLayer(id = "image-layer", name = "Image", kind = LayerKind.IMAGE)
        val traversal = SceneImage(
            assetId = "asset", layerId = unsafeLayer.id, textureRelativePath = "originals/../../private.jpg",
            x = 0f, y = 0f, width = 1f, height = 1f, endFrameExclusive = 24,
        )
        val missingLayer = traversal.copy(textureRelativePath = "originals/image.jpg", layerId = "missing")
        val unsafeProject = StudioProject(
            title = "Unsafe", scenes = listOf(StudioScene(title = "Scene", layers = listOf(unsafeLayer), images = listOf(traversal))),
        )
        val missingProject = StudioProject(
            title = "Missing layer", scenes = listOf(StudioScene(title = "Scene", images = listOf(missingLayer))),
        )
        assertFalse(VideoExportValidator.inspect(unsafeProject).canExport)
        assertTrue(VideoExportValidator.inspect(unsafeProject).errors.any { it.contains("unsafe") })
        assertFalse(VideoExportValidator.inspect(missingProject).canExport)
        assertTrue(VideoExportValidator.inspect(missingProject).errors.any { it.contains("matching image layer") })
    }

    @Test fun rejectsSceneImagesThatExtendBeyondSceneDuration() {
        val layer = StudioLayer(id = "image-layer", name = "Image", kind = LayerKind.IMAGE)
        val image = SceneImage(
            assetId = "asset", layerId = layer.id, textureRelativePath = "originals/image.jpg",
            x = 0f, y = 0f, width = 1f, height = 1f, startFrame = 10, endFrameExclusive = 30,
        )
        val project = StudioProject(title = "Out of range", scenes = listOf(
            StudioScene(title = "Scene", durationFrames = 24, layers = listOf(layer), images = listOf(image)),
        ))
        assertFalse(VideoExportValidator.inspect(project).canExport)
    }

    @Test fun segmentedPreflightAllowsSourcedAudioButStillRejectsOtherClipTypes() {
        val audioLayer = StudioLayer(id = "audio", name = "Narration", kind = LayerKind.AUDIO)
        val audio = StudioScene(title = "Audio", layers = listOf(audioLayer), tracks = listOf(TimelineTrack(name = "Narration",
            kind = TimelineTrackKind.AUDIO, clips = listOf(TimelineClip(layerId = "audio", durationFrames = 24,
                sourceUri = "content://audio")))))
        val project = StudioProject(title = "With audio", scenes = listOf(audio))
        assertFalse(VideoExportValidator.inspect(project).canExport)
        assertTrue(VideoExportValidator.inspect(project, allowAudioTracks = true).canExport)
    }

    @Test fun rejectsOddAndOversizedDimensions() {
        assertFalse(VideoExportValidator.inspect(StudioProject(title = "Odd", width = 1279, height = 720)).canExport)
        assertFalse(VideoExportValidator.inspect(StudioProject(title = "4K", width = 3840, height = 2160)).canExport)
    }

    @Test fun rejectsInvalidClipFrameBoundsAndPlaybackRate() {
        val invalid = TimelineClip(layerId = "x", startFrame = -1, durationFrames = 0,
            sourceInFrame = -1, playbackRate = Float.NaN, opacity = 1.5f)
        val project = StudioProject(title = "Invalid", scenes = listOf(StudioScene(title = "Scene",
            tracks = listOf(TimelineTrack(name = "Invalid", kind = TimelineTrackKind.VIDEO,
                clips = listOf(invalid))))))
        val result = VideoExportValidator.inspect(project)
        assertFalse(result.canExport)
        assertTrue(result.errors.any { it.contains("frame bounds") })
        assertTrue(result.errors.any { it.contains("playback rate") })
        assertTrue(result.errors.any { it.contains("opacity") })
    }

    @Test fun rejectsNonFiniteOpacityAndPlaybackRate() {
        val invalid = TimelineClip(layerId = "x", durationFrames = 10, playbackRate = Float.POSITIVE_INFINITY,
            opacity = Float.NaN)
        val project = StudioProject(title = "Invalid", scenes = listOf(StudioScene(title = "Scene",
            tracks = listOf(TimelineTrack(name = "Invalid", kind = TimelineTrackKind.VIDEO,
                clips = listOf(invalid))))))
        assertFalse(VideoExportValidator.inspect(project).canExport)
    }

    @Test fun rejectsDuplicateSceneIdsAndOrphanTimelineClips() {
        val duplicate = StudioScene(id = "same", title = "One", durationFrames = 24)
        val project = StudioProject(title = "Duplicate scenes", scenes = listOf(
            duplicate, duplicate.copy(title = "Two"),
        ))
        assertFalse(VideoExportValidator.inspect(project).canExport)

        val orphan = StudioScene(title = "Orphan", durationFrames = 24, tracks = listOf(
            TimelineTrack(name = "Footage", kind = TimelineTrackKind.VIDEO, clips = listOf(
                TimelineClip(layerId = "missing", durationFrames = 24, sourceUri = "content://video"),
            )),
        ))
        val result = VideoExportValidator.inspect(StudioProject(title = "Orphan clip", scenes = listOf(orphan)))
        assertFalse(result.canExport)
        assertTrue(result.errors.any { it.contains("matching layer") })
    }

    @Test fun rejectsDuplicateAndOutOfRangeKeyframes() {
        val layer = StudioLayer(id = "graphics", name = "Graphics", kind = LayerKind.VECTOR)
        val clip = TimelineClip(
            id = "clip", layerId = layer.id, durationFrames = 24,
            keyframes = listOf(
                com.sarim.studio.model.TimelineKeyframe(id = "kf", frame = 0,
                    property = com.sarim.studio.model.AnimatedProperty.OPACITY, value = 1f),
                com.sarim.studio.model.TimelineKeyframe(id = "kf", frame = 24,
                    property = com.sarim.studio.model.AnimatedProperty.OPACITY, value = Float.NaN),
            ),
        )
        val scene = StudioScene(title = "Keyframes", durationFrames = 24, layers = listOf(layer),
            graphics = listOf(GraphicElement(kind = GraphicElementKind.RECTANGLE)),
            tracks = listOf(TimelineTrack(name = "Graphics", kind = TimelineTrackKind.VECTOR, clips = listOf(clip))))
        val result = VideoExportValidator.inspect(StudioProject(title = "Bad keyframes", scenes = listOf(scene)))
        assertFalse(result.canExport)
        assertTrue(result.errors.any { it.contains("keyframe IDs") })
        assertTrue(result.errors.any { it.contains("outside its clip") })
    }

}
