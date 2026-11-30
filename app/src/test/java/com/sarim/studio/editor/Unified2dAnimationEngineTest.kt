package com.sarim.studio.editor

import com.sarim.studio.ai.AnimationProductionPlaybook
import com.sarim.studio.ai.ProductionBrief
import com.sarim.studio.ai.ReferenceKnowledgeStore
import com.sarim.studio.ai.StoryboardScene
import com.sarim.studio.ai.StoryboardShot
import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.BezierMotionPoint
import com.sarim.studio.model.BoneInfluence
import com.sarim.studio.model.CharacterMesh
import com.sarim.studio.model.CharacterMeshVertex
import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.DrawingPoint
import com.sarim.studio.model.DrawingStroke
import com.sarim.studio.model.FrameDrawingTrack
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.LipSyncViseme
import com.sarim.studio.model.RigBoneRole
import com.sarim.studio.model.RigKeyframe
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import com.sarim.studio.render.TimelineSampler
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Unified2dAnimationEngineTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun unifiedTimelineSupportsBezierMotionPathsParentChildHierarchyAndKeyframeCopyPasteMove() {
        val layer = StudioLayer(id = "l1", name = "Anim", kind = LayerKind.IMAGE)
        val parentClip = TimelineClip(id = "parent", layerId = "l1", startFrame = 0, durationFrames = 60)
        val childClip = TimelineClip(id = "child", layerId = "l1", startFrame = 0, durationFrames = 60, parentClipId = "parent")
        val track = TimelineTrack(id = "t1", name = "Anim", kind = TimelineTrackKind.IMAGE, clips = listOf(parentClip, childClip))
        var scene = StudioScene(title = "Hierarchy", durationFrames = 60, layers = listOf(layer), tracks = listOf(track))

        // Bezier motion path on parent
        scene = TimelineEditor.setClipMotionPath(
            scene,
            "t1",
            "parent",
            listOf(
                BezierMotionPoint(frame = 0, x = 0.0f, y = 0.0f, controlX = 0.25f, controlY = 0.5f),
                BezierMotionPoint(frame = 20, x = 0.5f, y = 0.0f),
            ),
        )
        scene = TimelineEditor.setKeyframe(scene, "t1", "child", 10, AnimatedProperty.POSITION_X, 0.1f)
        scene = TimelineEditor.setKeyframe(scene, "t1", "child", 10, AnimatedProperty.ANCHOR_X, 0.5f)
        scene = TimelineEditor.setClipParallaxDepth(scene, "t1", "child", 1.5f)

        val resolvedParent = scene.tracks.single().clips.first { it.id == "parent" }
        val resolvedChild = scene.tracks.single().clips.first { it.id == "child" }
        val (wx, wy) = TimelineSampler.resolveWorldPosition(scene, resolvedChild, 10)
        assertTrue("Child world X should combine parent Bezier X + local X", wx > 0.3f)
        assertTrue("Quadratic Bezier controlY=0.5 should arc world Y > 0.2", wy > 0.2f)

        // Copy, paste, and move keyframes
        val copied = TimelineEditor.copyKeyframes(resolvedChild, 0, 20)
        assertEquals(2, copied.size)
        val pasted = TimelineEditor.pasteKeyframes(scene, "t1", "child", copied, targetStartFrame = 30)
        val moved = TimelineEditor.moveKeyframe(pasted, "t1", "child", fromFrame = 30, toFrame = 40, property = AnimatedProperty.POSITION_X)
        val finalChild = moved.tracks.single().clips.first { it.id == "child" }
        assertTrue(finalChild.keyframes.any { it.frame == 40 && it.property == AnimatedProperty.POSITION_X })
        assertEquals(1.5f, resolvedParent.let { finalChild.parallaxDepth }, 0.001f)
    }

    @Test
    fun motionGraphicsEngineCreatesEditableCountersChartsAndLabeledDiagrams() {
        var scene = StudioScene(title = "Infographics", durationFrames = 120)
        scene = MotionGraphicsEngine.addAnimatedCounter(scene, 0, 48, 0, 100, suffix = "%", steps = 4)
        scene = MotionGraphicsEngine.addAnimatedBarChart(scene, 24, 48, listOf("A" to 30f, "B" to 80f, "C" to 55f), title = "Growth")
        scene = MotionGraphicsEngine.addLabeledDiagramConnector(scene, 48, 48, "Input", "Output")

        assertTrue(scene.graphics.any { it.text == "0%" })
        assertTrue(scene.graphics.any { it.text == "100%" })
        assertTrue(scene.graphics.any { it.text == "Growth" })
        assertTrue(scene.graphics.any { it.text == "Input" } && scene.graphics.any { it.text == "Output" })
        assertTrue(scene.tracks.any { it.kind == TimelineTrackKind.VECTOR && it.clips.size >= 2 })
    }

    @Test
    fun characterAnimationEngineSupportsNonHumanRigsRetargetingAndAudioLipSync() {
        val quad = CharacterAnimationEngine.createQuadrupedRig("Wolf")
        val robot = CharacterAnimationEngine.createRobotRig("Mech")
        val bird = CharacterAnimationEngine.createWingedCreatureRig("Falcon")

        assertEquals(8, quad.bones.size)
        assertTrue(quad.bones.any { it.role == RigBoneRole.TAIL })
        assertTrue(bird.bones.any { it.role == RigBoneRole.LEFT_WING })

        // Animate robot head & retarget onto quadruped head by role
        val animatedRobot = robot.copy(
            bones = robot.bones.map { b ->
                if (b.role == RigBoneRole.HEAD) b.copy(keyframes = listOf(RigKeyframe(0, -10f), RigKeyframe(12, 15f)))
                else b
            },
        )
        val retargetedQuad = CharacterAnimationEngine.retargetPose(animatedRobot, quad)
        val quadHead = retargetedQuad.bones.first { it.role == RigBoneRole.HEAD }
        assertEquals(2, quadHead.keyframes.size)
        assertEquals(15f, quadHead.keyframes.last().rotationDegrees, 0.01f)

        // Audio-reactive lip-sync: quiet first half, loud second half
        val sampleRate = 8_000
        val fps = 20
        val pcm = FloatArray(sampleRate * 2) { idx -> if (idx < sampleRate) 0.01f else 0.45f }
        val synced = CharacterAnimationEngine.applyAudioLipSync(retargetedQuad, pcm, sampleRate, fps)
        assertEquals(20, synced.facialKeyframes.size)
        assertTrue(synced.facialKeyframes.last().mouthOpen > synced.facialKeyframes.first().mouthOpen + 0.3f)
    }

    @Test
    fun frameByFrameAnimationSupportsInBetweenInterpolationAndJsonSequenceRoundTrip() {
        val f0 = DrawingFrame(
            frame = 0,
            exposureFrames = 4,
            strokes = listOf(DrawingStroke(points = listOf(DrawingPoint(0.1f, 0.2f), DrawingPoint(0.2f, 0.2f)))),
        )
        val f10 = DrawingFrame(
            frame = 10,
            exposureFrames = 4,
            strokes = listOf(DrawingStroke(points = listOf(DrawingPoint(0.5f, 0.6f), DrawingPoint(0.6f, 0.6f)))),
        )
        var track = FrameDrawingTrack(name = "Hand Drawn", onionSkinEnabled = true, frames = listOf(f0, f10))
        track = FrameDrawingEditor.insertInBetweenFrame(track, 0, 10, 5)
        val mid = track.frames.first { it.frame == 5 }
        assertEquals(0.3f, mid.strokes.single().points.first().x, 0.01f)
        assertEquals(0.4f, mid.strokes.single().points.first().y, 0.01f)

        // Onion skin sampling at frame 5 sees previous=0 and next=10
        val sample = FrameDrawingEditor.sample(track, 5)
        assertNotNull(sample.current)
        assertEquals(0, sample.previous?.frame)
        assertEquals(10, sample.next?.frame)

        // Portable sequence export/import
        val exported = FrameDrawingEditor.exportSequenceJson(track)
        val reimported = FrameDrawingEditor.importSequenceJson(exported)
        assertEquals(track, reimported)
    }

    @Test
    fun unifiedAnimationDirectorCoexistsAllModalitiesOfflineWithoutGeminiAndPersistsCleanly() {
        val project = StudioProject(title = "Unified Demo", framesPerSecond = 24)
        val brief = ProductionBrief(
            topic = "How Robot Birds Fly",
            targetDurationSeconds = 16,
            visualDirection = "robot bird flight with diagrams and particles",
            keyPoints = listOf("Character bird explains flight", "Animated lift chart comparison", "Frame-by-frame wing sketch orbit", "Real sky footage"),
            factualResearchRequired = true,
        )
        val assets = listOf(
            AssetRecord(
                id = "vid-1", title = "sky_clip.mp4", type = AssetType.VIDEO, mimeType = "video/mp4",
                relativePath = "originals/sky.mp4", byteSize = 2_000_000L, sha256 = "u1", durationMs = 5_000L,
            ),
            AssetRecord(
                id = "aud-1", title = "theme.mp3", type = AssetType.AUDIO, mimeType = "audio/mpeg",
                relativePath = "originals/theme.mp3", byteSize = 400_000L, sha256 = "u2", durationMs = 15_000L,
            ),
        )
        val pcm = FloatArray(44_100) { 0.35f }
        val directed = AnimationDirectorEngine.directUnifiedProduction(
            project = project,
            brief = brief,
            availableAssets = assets,
            uriResolver = { "file:///${it.relativePath}" },
            pcmAudioForLipSync = pcm,
        )
        val scene = directed.scenes.single()
        assertTrue("Video track present", scene.tracks.any { it.kind == TimelineTrackKind.VIDEO && it.clips.isNotEmpty() })
        assertTrue("Audio track present", scene.tracks.any { it.kind == TimelineTrackKind.AUDIO && it.clips.isNotEmpty() })
        assertTrue("Character rig with lip-sync present", scene.characterRigs.isNotEmpty() && scene.characterRigs.single().facialKeyframes.isNotEmpty())
        assertTrue("AI KinetiFrame IK keyframes generated automatically", scene.characterRigs.single().bones.any { it.keyframes.isNotEmpty() })
        assertTrue("Frame-by-frame drawing track present", scene.drawingTracks.isNotEmpty() && scene.drawingTracks.single().frames.size >= 3)
        assertTrue("Motion graphics & labels present", scene.graphics.isNotEmpty())
        assertTrue("2D camera keyframes present", scene.camera.keyframes.size >= 2)
        assertTrue("Particles present", scene.particleEmitters.isNotEmpty())

        // Full project JSON persistence round-trip
        val encoded = json.encodeToString(StudioProject.serializer(), directed)
        val decoded = json.decodeFromString(StudioProject.serializer(), encoded)
        assertEquals(directed, decoded)
    }

    @Test
    fun rhubarbStyleVisemesLottieStickersAndKineticRevealWorkEndToEnd() {
        val bot = CharacterAnimationEngine.createRobotRig("Speaker")
        val sampleRate = 8_000
        val fps = 20
        val samplesPerFrame = sampleRate / fps
        // Frame 0: silence -> X_REST; Frame 1: loud low-ZCR -> A_OPEN/O_ROUND; Frame 2: high-ZCR fricative -> F_TEETH
        val pcm = FloatArray(samplesPerFrame * 3 * 2) { idx ->
            val sampleIdx = idx / 2
            val frame = sampleIdx / samplesPerFrame
            when (frame) {
                0 -> 0.005f
                1 -> 0.6f
                else -> if (sampleIdx % 2 == 0) 0.25f else -0.25f
            }
        }
        val synced = CharacterAnimationEngine.applyAudioLipSync(bot, pcm, sampleRate, fps)
        assertEquals(LipSyncViseme.X_REST, synced.facialKeyframes[0].viseme)
        assertTrue(synced.facialKeyframes[1].viseme in setOf(LipSyncViseme.A_OPEN, LipSyncViseme.O_ROUND))
        assertEquals(LipSyncViseme.F_TEETH, synced.facialKeyframes[2].viseme)

        var scene = StudioScene(title = "Motion", durationFrames = 120)
        val (withLottie, _) = CreativeAssetLibrary.applyItem(scene, "lot_pulse", null, null, 0, 24)
        scene = withLottie
        assertTrue(scene.graphics.any { it.kind == GraphicElementKind.LOTTIE && !it.lottieJson.isNullOrBlank() })

        scene = MotionGraphicsEngine.addKineticTitleReveal(scene, 0, 48, "Stars Ignite Now")
        assertTrue(scene.graphics.any { it.text == "STARS" })
        assertTrue(scene.graphics.any { it.text == "IGNITE" })
    }

    @Test
    fun perSceneChoreographySelectsDistinctModalitiesPerScene() {
        val storyboard = listOf(
            StoryboardScene(title = "Intro", purpose = "Show real space telescope footage", shots = listOf(StoryboardShot(description = "Deep space nebula footage", visualElements = listOf("nebula"), durationSeconds = 4f))),
            StoryboardScene(title = "Host", purpose = "Character explains the concept", shots = listOf(StoryboardShot(description = "Robot character speaking", visualElements = listOf("robot"), durationSeconds = 4f))),
            StoryboardScene(title = "Data", purpose = "Compare growth chart and statistics", shots = listOf(StoryboardShot(description = "Bar chart comparison", visualElements = listOf("chart"), durationSeconds = 4f))),
            StoryboardScene(title = "Sketch", purpose = "Hand-drawn atom orbit trajectory", shots = listOf(StoryboardShot(description = "Frame-by-frame atom sketch", visualElements = listOf("atom"), durationSeconds = 4f))),
        )
        val plan = AnimationDirectorEngine.planPerSceneChoreography(
            storyboard = storyboard,
            brief = ProductionBrief(topic = "Science"),
        )
        assertEquals(4, plan.size)
        assertEquals(SceneModality.VIDEO_FOOTAGE, plan[0].modality)
        assertEquals(SceneModality.RIGGED_CHARACTER, plan[1].modality)
        assertEquals(SceneModality.ANIMATED_CHART_DIAGRAM, plan[2].modality)
        assertEquals(SceneModality.FRAME_BY_FRAME_SKETCH, plan[3].modality)
    }

    @Test
    fun referenceKnowledgeStoreRetrievesRelevantManualExcerpts() {
        assertTrue(AnimationProductionPlaybook.compactPlaybookPrompt.contains("12 Principles of 2D Animation"))
        val tempDir = java.io.File.createTempFile("kb_test", "").apply { delete(); mkdirs() }
        try {
            val store = ReferenceKnowledgeStore(tempDir)
            store.saveTextDocument(
                "animation_manual.md",
                """
                Always use squash and stretch on bouncing characters and ease-in-out timing.

                Keep documentary lower thirds under 5 words with high contrast.
                """.trimIndent(),
            )
            store.saveTextDocument(
                "cooking_notes.txt",
                "Boil water for pasta for eight minutes before draining.",
            )
            val retrieved = store.retrieveRelevantExcerpts("character squash stretch animation timing")
            assertTrue(retrieved.contains("animation_manual.md"))
            assertTrue(retrieved.contains("squash and stretch"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun kinetiFrameIkAndDualQuaternionSkinningIntegrateWithStudioRigs() {
        val robot = CharacterAnimationEngine.createTaviRig("IK Bot")
        val hand = robot.bones.first { it.role == RigBoneRole.RIGHT_ARM_LOWER }
        val posed = KinetiFrameRigBridge.solveChainIkAtFrame(
            rig = robot,
            endBoneId = hand.id,
            targetX = robot.rootX + 0.16f,
            targetY = robot.rootY - 0.14f,
            frame = 12,
        )
        val solvedHand = posed.bones.first { it.id == hand.id }
        assertTrue(solvedHand.keyframes.any { it.frame == 12 })

        val upperArm = posed.bones.first { it.role == RigBoneRole.RIGHT_ARM_UPPER }
        val mesh = CharacterMesh(
            name = "Arm",
            vertices = listOf(
                CharacterMeshVertex(0.5f, 0.5f, listOf(BoneInfluence(upperArm.id, 0.5f), BoneInfluence(hand.id, 0.5f))),
                CharacterMeshVertex(0.6f, 0.55f, listOf(BoneInfluence(hand.id, 1f))),
                CharacterMeshVertex(0.55f, 0.45f, listOf(BoneInfluence(upperArm.id, 1f))),
            ),
            triangleIndices = listOf(0, 1, 2),
        )
        val deformed = KinetiFrameRigBridge.deformCharacterMeshWithKinetiFrame(posed, mesh, 12f)
        assertEquals(6, deformed.size)
        assertTrue(deformed.all { it.isFinite() })
    }

    @Test
    fun kinetiFrameFullFeatureSuiteTaviViewsRootMotionStampsAndArchiveCodecWork() {
        val tavi = CharacterAnimationEngine.createTaviRig("Tavi")
        val withView = KinetiFrameRigBridge.switchActorViewAtFrame(
            tavi,
            12,
            com.donnclab.kinetiframe.core.actor.rigging.ActorView.PROFILE,
        )
        val withMotion = KinetiFrameRigBridge.applyPresetRootMotionProgram(
            withView,
            KinetiFrameRigBridge.RootMotionPresetKind.WALK_ACROSS,
            totalFrames = 48,
            fps = 24,
        )
        val withPerf = KinetiFrameRigBridge.recordFingerPerformanceSample(withMotion, 24, 0.66f, 0.44f)
        val sampled = KinetiFrameRigBridge.sampleCharacterPoseAt(withPerf, 24f)
        assertEquals(com.donnclab.kinetiframe.core.actor.rigging.ActorView.PROFILE, sampled.view)
        assertEquals(0.66f, sampled.rootX, 0.01f)

        var track = FrameDrawingTrack(name = "FX")
        track = FrameDrawingEditor.toggleGridAndRulers(track, grid = true, rulers = true)
        assertTrue(track.gridEnabled && track.rulersEnabled)
        track = FrameDrawingEditor.applyFloodFill(track, 0, 0.5f, 0.5f, 0xFF7B61FF.toInt())
        assertTrue(track.frames.single().strokes.single().filled)
        track = FrameDrawingEditor.applySmudge(track, 0, 0.5f, 0.5f, 0.6f, 0.4f)
        track = FrameDrawingEditor.applyBlur(track, 0, 0.5f, 0.5f)
        assertTrue(track.frames.single().strokes.single().blurRadius > 0f)
        val stamp = FrameDrawingEditor.builtInStampPacks.first().items.first()
        track = FrameDrawingEditor.placeStamp(track, 2, stamp)
        assertTrue(track.frames.any { it.frame == 2 && it.strokes.isNotEmpty() })
        track = FrameDrawingEditor.applyLassoCut(track, 2, 0f, 0f, 1f, 1f)
        assertTrue(track.frames.first { it.frame == 2 }.strokes.isEmpty())

        val kframeJson = KinetiFrameArchiveCodec.exportKframeActor(withPerf, listOf(track))
        val decodedActor = KinetiFrameArchiveCodec.importKframeActor(kframeJson)
        assertEquals("Tavi", decodedActor.rig.name)
        val kpackJson = KinetiFrameArchiveCodec.exportKpack(FrameDrawingEditor.builtInStampPacks.first())
        val decodedPack = KinetiFrameArchiveCodec.importKpack(kpackJson)
        assertEquals(FrameDrawingEditor.builtInStampPacks.first().id, decodedPack.id)
    }

    @Test
    fun bundledKnowledgePackAssetsAreValidAndRetrievable() {
        val candidates = listOf(
            java.io.File("src/main/assets/knowledge"),
            java.io.File("app/src/main/assets/knowledge"),
        )
        val assetsDir = candidates.firstOrNull { it.isDirectory }
            ?: error("Bundled knowledge assets directory not found")
        val mdFiles = assetsDir.listFiles { f -> f.isFile && f.extension.equals("md", ignoreCase = true) }.orEmpty()
        assertTrue(mdFiles.size >= 18)
        val store = ReferenceKnowledgeStore(assetsDir)
        val ikResult = store.retrieveRelevantExcerpts("Tavi TwoBoneIk bounce lip-sync")
        assertTrue(ikResult.contains("01_2d_animation_principles_and_ik.md") || ikResult.contains("05_audio_lipsync_and_export_qa.md"))
        val mythResult = store.retrieveRelevantExcerpts("dark mythology torchlight silhouette pacing")
        assertTrue(mythResult.contains("11_mythology_and_history_visual_direction.md") || mythResult.contains("03_youtube_shorts_and_longform_pacing.md"))
    }
}
