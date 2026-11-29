package com.sarim.studio.model

import com.sarim.studio.data.RemoteAssetResult
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioProjectTest {
    @Test
    fun projectRoundTripsThroughJson() {
        val project = StudioProject(
            title = "MWI Documentary",
            scenes = listOf(
                StudioScene(
                    title = "Quantum Superposition",
                    graphics = listOf(
                        GraphicElement(
                            kind = GraphicElementKind.ELLIPSE,
                            x = 0.2f,
                            y = 0.3f,
                            width = 0.4f,
                            height = 0.4f,
                        ),
                    ),
                ),
            ),
        )
        val format = Json { encodeDefaults = true }
        val encoded = format.encodeToString(StudioProject.serializer(), project)
        val restored = format.decodeFromString(StudioProject.serializer(), encoded)
        assertEquals(project, restored)
    }

    @Test
    fun projectDefaultsToLandscapeAndTwentyFourFps() {
        val project = StudioProject(title = "Test")
        assertEquals(1920, project.width)
        assertEquals(1080, project.height)
        assertEquals(24, project.framesPerSecond)
    }

    @Test
    fun newProjectDefaultSceneMatchesMasterDuration() {
        val project = StudioProject(title = "New project")
        assertEquals(project.durationFrames, project.scenes.sumOf { it.durationFrames })
    }

    @Test
    fun olderSceneDocumentsCanOmitGraphicsAndParticles() {
        val scene = Json.decodeFromString<StudioScene>("""{"title":"Legacy scene"}""")
        assertTrue(scene.graphics.isEmpty())
        assertTrue(scene.images.isEmpty())
        assertTrue(scene.particleEmitters.isEmpty())
        assertTrue(scene.characterRigs.isEmpty())
        assertTrue(scene.drawingTracks.isEmpty())
        assertTrue(scene.camera.keyframes.isEmpty())
        assertTrue(scene.effects.isEmpty())
    }

    @Test
    fun sceneImageLayersPersistWithProvenanceAndAnimation() {
        val image = SceneImage(
            assetId = "asset-123",
            layerId = "image-layer",
            textureRelativePath = "originals/abc123.jpg",
            x = 0.55f, y = 0.18f, width = 0.35f, height = 0.55f,
            startFrame = 12, endFrameExclusive = 120,
            startX = 0.62f, startY = 0.2f, endX = 0.55f, endY = 0.18f,
            fit = SceneImageFit.COVER,
        )
        val project = StudioProject(title = "Image motion", scenes = listOf(
            StudioScene(title = "Scene", images = listOf(image)),
        ))
        val format = Json { encodeDefaults = true }
        val restored = format.decodeFromString<StudioProject>(
            format.encodeToString(StudioProject.serializer(), project),
        )
        assertEquals(image, restored.scenes.single().images.single())
    }

    @Test
    fun particleEmittersRoundTripInsideScene() {
        val emitter = ParticleEmitter(name = "Dust", x = 0.42f, y = 0.78f,
            emissionRate = 18f, lifetimeSeconds = 2.4f, seed = 99)
        val project = StudioProject(title = "Particle test",
            scenes = listOf(StudioScene(title = "Scene", particleEmitters = listOf(emitter))))
        val format = Json { encodeDefaults = true }
        val restored = format.decodeFromString<StudioProject>(
            format.encodeToString(StudioProject.serializer(), project))
        assertEquals(emitter, restored.scenes.single().particleEmitters.single())
    }


    @Test
    fun characterRigPersistsInsideScene() {
        val rig = CharacterRig.humanoidPreset()
        val project = StudioProject(title = "Rig test",
            scenes = listOf(StudioScene(title = "Character", characterRigs = listOf(rig))))
        val format = Json { encodeDefaults = true }
        val restored = format.decodeFromString<StudioProject>(
            format.encodeToString(StudioProject.serializer(), project))
        assertEquals(rig, restored.scenes.single().characterRigs.single())
    }

    @Test
    fun frameDrawingTracksPersistInsideScene() {
        val stroke = DrawingStroke(points = listOf(DrawingPoint(0.1f, 0.2f), DrawingPoint(0.4f, 0.5f)))
        val track = FrameDrawingTrack(
            styleId = "ink-anime",
            identityReferenceAssetIds = listOf("character-reference"),
            frames = listOf(DrawingFrame(frame = 0, exposureFrames = 6, strokes = listOf(stroke))),
        )
        val project = StudioProject(title = "Frame animation",
            scenes = listOf(StudioScene(title = "Drawings", drawingTracks = listOf(track))))
        val format = Json { encodeDefaults = true }
        val restored = format.decodeFromString<StudioProject>(
            format.encodeToString(StudioProject.serializer(), project))
        assertEquals(track, restored.scenes.single().drawingTracks.single())
    }

    @Test
    fun sceneCameraAndEffectsPersist() {
        val camera = SceneCamera(listOf(
            CameraKeyframe(frame = 0, zoom = 1f),
            CameraKeyframe(frame = 24, offsetX = 0.2f, zoom = 1.5f, rotationDegrees = 12f),
        ))
        val effect = SceneEffect(type = SceneEffectType.SEPIA, startFrame = 10, endFrame = 80, intensity = 0.6f)
        val project = StudioProject(title = "Camera and effects",
            scenes = listOf(StudioScene(title = "Scene", camera = camera, effects = listOf(effect))))
        val format = Json { encodeDefaults = true }
        val restored = format.decodeFromString<StudioProject>(
            format.encodeToString(StudioProject.serializer(), project))
        assertEquals(camera, restored.scenes.single().camera)
        assertEquals(effect, restored.scenes.single().effects.single())
    }

    @Test
    fun weightedCharacterMeshPersistsInsideRig() {
        val rig = CharacterRig.humanoidPreset()
        val mesh = com.sarim.studio.render.CharacterMeshFactory.rightArmMesh(rig, 1920, 1080)!!
        val withMesh = rig.copy(meshes = listOf(mesh))
        val project = StudioProject(title = "Weighted skin", scenes = listOf(
            StudioScene(title = "Character", characterRigs = listOf(withMesh)),
        ))
        val format = Json { encodeDefaults = true }
        val restored = format.decodeFromString<StudioProject>(format.encodeToString(StudioProject.serializer(), project))
        assertEquals(mesh, restored.scenes.single().characterRigs.single().meshes.single())
    }

    @Test
    fun assetProvenanceRoundTrips() {
        val asset = AssetRecord(
            title = "Nebula",
            type = AssetType.IMAGE,
            mimeType = "image/jpeg",
            relativePath = "originals/nebula.jpg",
            byteSize = 1234,
            sha256 = "a".repeat(64),
            provider = "NASA",
            sourceUrl = "https://example.org/nebula",
            licenseId = "NASA-MEDIA-TERMS-REVIEW",
        )
        val format = Json { encodeDefaults = true }
        val encoded = format.encodeToString(AssetRecord.serializer(), asset)
        val restored = format.decodeFromString(AssetRecord.serializer(), encoded)
        assertEquals(asset, restored)
    }

    @Test
    fun remoteAssetSearchResultCanBePersistedForBackgroundDownload() {
        val result = RemoteAssetResult(
            id = "commons-file-1",
            title = "Galaxy",
            provider = "Wikimedia Commons",
            previewUrl = "https://example.org/thumb.jpg",
            downloadUrl = "https://example.org/original.jpg",
            sourcePageUrl = "https://example.org/source",
            mimeType = "image/jpeg",
            creator = "Example creator",
            licenseId = "CC BY-SA 4.0",
        )
        val encoded = Json.encodeToString(RemoteAssetResult.serializer(), result)
        assertEquals(result, Json.decodeFromString(RemoteAssetResult.serializer(), encoded))
    }
    @Test
    fun projectPersistsContinuityProfileAndRenderPlan() {
        val profile = VideoContinuityProfile(
            narratorVoiceId = "narrator-main",
            speechModelId = "local-voice-v1",
            visualStyleId = "documentary-cinematic",
            paletteId = "quantum-indigo",
            typographyId = "studio-sans",
            soundtrackId = "mwi-score",
        )
        val segments = com.sarim.studio.render.RenderSegmentPlanner.plan(21_600, 7_200)
        val plan = MasterRenderPlan(
            projectId = "project-1",
            totalFrames = 21_600,
            framesPerSecond = 24,
            width = 1920,
            height = 1080,
            targetSegmentFrames = 7_200,
            continuity = profile,
            segments = segments,
        )
        val project = StudioProject(title = "Long documentary", continuityProfile = profile, renderPlan = plan)
        val restored = Json.decodeFromString<StudioProject>(
            Json.encodeToString(StudioProject.serializer(), project),
        )
        assertEquals(profile, restored.continuityProfile)
        assertEquals(plan, restored.renderPlan)
    }

    @Test
    fun importedVideoClipSourcePersistsWithProject() {
        val clip = TimelineClip(
            layerId = "video-layer",
            durationFrames = 240,
            sourceUri = "content://media/external/video/media/42",
            assetId = "catalogue-asset-42",
            sourceMimeType = "video/mp4",
            sourceDurationMs = 10_000L,
            sourceWidth = 3840,
            sourceHeight = 2160,
            sourceRotationDegrees = 90,
        )
        val track = TimelineTrack(name = "Video 1", kind = TimelineTrackKind.VIDEO, clips = listOf(clip))
        val scene = StudioScene(title = "Opening", tracks = listOf(track))
        val project = StudioProject(title = "Video edit", scenes = listOf(scene))
        val format = Json { encodeDefaults = true }
        val restored = format.decodeFromString<StudioProject>(
            format.encodeToString(StudioProject.serializer(), project),
        )
        assertEquals(clip, restored.scenes.single().tracks.single().clips.single())
    }

    @Test
    fun legacyTimelineClipDefaultsMediaSourceToNull() {
        val clip = Json.decodeFromString<TimelineClip>(
            """{"layerId":"legacy-layer","durationFrames":48}""",
        )
        assertEquals(null, clip.sourceUri)
        assertEquals(null, clip.assetId)
        assertEquals(null, clip.sourceMimeType)
        assertEquals(null, clip.sourceDurationMs)
        assertEquals(null, clip.sourceWidth)
        assertEquals(null, clip.sourceHeight)
        assertEquals(null, clip.sourceRotationDegrees)
    }

    @Test
    fun audioClipMixSettingsPersistAndLegacyClipsUseDefaults() {
        val clip = TimelineClip(
            layerId = "audio-layer",
            durationFrames = 240,
            sourceUri = "content://media/external/audio/media/7",
            sourceMimeType = "audio/mpeg",
            audioMix = AudioClipMixSettings(volume = 0.75f, pan = -0.25f,
                fadeInFrames = 24, fadeOutFrames = 48, muted = true),
        )
        val project = StudioProject(title = "Audio mix", scenes = listOf(
            StudioScene(title = "Sound", tracks = listOf(
                TimelineTrack(name = "Music", kind = TimelineTrackKind.AUDIO, clips = listOf(clip)),
            )),
        ))
        val restored = Json.decodeFromString<StudioProject>(
            Json.encodeToString(StudioProject.serializer(), project),
        )
        assertEquals(clip.audioMix, restored.scenes.single().tracks.single().clips.single().audioMix)
        val legacy = Json.decodeFromString<TimelineClip>(
            """{"layerId":"legacy-audio","durationFrames":24}""",
        )
        assertEquals(AudioClipMixSettings(), legacy.audioMix)
    }

    @Test
    fun legacyProjectDefaultsContinuityAndRenderPlanToNull() {
        val restored = Json.decodeFromString<StudioProject>("""{"title":"Legacy project"}""")
        assertEquals(null, restored.continuityProfile)
        assertEquals(null, restored.renderPlan)
    }


    @Test
    fun directorBriefPersistsInsideProject() {
        val brief = com.sarim.studio.ai.ProductionBrief(
            topic = "Many-Worlds Interpretation",
            audience = "Curious beginners",
            targetDurationSeconds = 900,
            visualDirection = "Layered cinematic diagrams",
        )
        val plan = com.sarim.studio.ai.DirectorPlan(brief = brief)
        val format = Json { encodeDefaults = true }
        val project = StudioProject(title = "Quantum documentary", directorPlan = plan)
        val restored = format.decodeFromString<StudioProject>(
            format.encodeToString(StudioProject.serializer(), project),
        )
        assertEquals(plan, restored.directorPlan)
    }


    @Test
    fun projectAuditNotesAndTimelineAssetIdsSurviveSaveAndReopen() {
        val clip = TimelineClip(
            layerId = "video-layer", durationFrames = 48,
            sourceUri = "content://media/video/1", assetId = "asset-video-1",
        )
        val project = StudioProject(
            title = "Audited production",
            productionAuditNotes = listOf(
                "Skipped asset 'unknown.png': licence is unknown.",
                "Procedural visuals were used as a fallback.",
            ),
            scenes = listOf(StudioScene(title = "Scene", tracks = listOf(
                TimelineTrack(name = "Footage", kind = TimelineTrackKind.VIDEO, clips = listOf(clip)),
            ))),
        )
        val encoded = Json { encodeDefaults = true }.encodeToString(StudioProject.serializer(), project)
        val restored = Json.decodeFromString<StudioProject>(encoded)
        assertEquals(project.productionAuditNotes, restored.productionAuditNotes)
        assertEquals("asset-video-1", restored.scenes.single().tracks.single().clips.single().assetId)
    }

    @Test
    fun legacyProjectDefaultsProductionAuditNotesToEmpty() {
        val restored = Json.decodeFromString<StudioProject>("""{"title":"Legacy project"}""")
        assertTrue(restored.productionAuditNotes.isEmpty())
    }

}
