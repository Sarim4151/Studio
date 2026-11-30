package com.sarim.studio.editor

import com.sarim.studio.ai.ProductionBrief
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.CameraKeyframe
import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.DrawingPoint
import com.sarim.studio.model.DrawingStroke
import com.sarim.studio.model.FrameDrawingTrack
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.model.ParticleEmitter
import com.sarim.studio.model.SceneCamera
import com.sarim.studio.model.StudioProject

/**
 * Stage 7 Unified Animation Director:
 * Combines real video/image footage, 2D skeletal characters + lip-sync, frame-by-frame drawings,
 * editable motion graphics (charts/counters/diagrams), 2D camera pan/zoom, particles, and audio
 * into ONE cohesive, editable StudioProject — working with Gemini when configured and cleanly offline without it.
 */
object AnimationDirectorEngine {
    fun directUnifiedProduction(
        project: StudioProject,
        brief: ProductionBrief,
        availableAssets: List<AssetRecord>,
        uriResolver: (AssetRecord) -> String,
        pcmAudioForLipSync: FloatArray? = null,
    ): StudioProject {
        val fps = project.framesPerSecond.coerceAtLeast(1)
        val totalFrames = (brief.targetDurationSeconds.coerceIn(10, 180) * fps)
        val scriptText = brief.keyPoints.joinToString(". ").ifBlank { brief.topic }

        // 1. Base multitrack video/image/titles/captions/audio assembly via AiAutoEditorEngine
        var directed = AiAutoEditorEngine.assembleEditableEdit(
            project = project,
            availableAssets = availableAssets,
            uriResolver = uriResolver,
            config = AiAutoEditConfig(
                topic = brief.topic,
                script = scriptText,
                targetDurationSeconds = brief.targetDurationSeconds,
                includeAutoDucking = true,
                includeHookAndOutro = true,
                cleanMediaOnly = false,
                briefPrompt = brief.visualDirection,
            ),
        )

        val baseScene = directed.scenes.firstOrNull() ?: return directed
        var scene = baseScene.copy(durationFrames = maxOf(baseScene.durationFrames, totalFrames))
        val lower = "${brief.topic} ${brief.visualDirection} ${brief.tone}".lowercase()

        // 2. Add 2D Character Rig (creature, robot, or presenter) + idle/walk/wave + optional audio lip-sync
        val rawRig = when {
            "robot" in lower || "ai" in lower || "tech" in lower -> CharacterAnimationEngine.createRobotRig("Host Bot")
            "animal" in lower || "dog" in lower || "cat" in lower || "creature" in lower -> CharacterAnimationEngine.createQuadrupedRig("Companion")
            "bird" in lower || "flight" in lower || "wing" in lower -> CharacterAnimationEngine.createWingedCreatureRig("Flyer")
            else -> CharacterAnimationEngine.createRobotRig("Studio Presenter")
        }.copy(rootX = 0.18f, rootY = 0.62f, scale = 0.85f)
        val lipSyncedRig = if (pcmAudioForLipSync != null && pcmAudioForLipSync.size >= 2) {
            CharacterAnimationEngine.applyAudioLipSync(rawRig, pcmAudioForLipSync, 44_100, fps)
        } else {
            rawRig
        }
        scene = scene.copy(characterRigs = scene.characterRigs + lipSyncedRig)

        // 3. Add Genuine Frame-by-Frame Sketch Track (animated orbit/wave arc across frames)
        val frame0 = DrawingFrame(
            frame = 0,
            exposureFrames = 6,
            strokes = listOf(
                DrawingStroke(
                    points = listOf(DrawingPoint(0.65f, 0.25f), DrawingPoint(0.75f, 0.20f), DrawingPoint(0.85f, 0.25f)),
                    colorArgb = 0xFF83D9C4.toInt(),
                ),
            ),
        )
        val frame12 = DrawingFrame(
            frame = 12,
            exposureFrames = 6,
            strokes = listOf(
                DrawingStroke(
                    points = listOf(DrawingPoint(0.65f, 0.28f), DrawingPoint(0.75f, 0.16f), DrawingPoint(0.85f, 0.28f)),
                    colorArgb = 0xFFFFC66D.toInt(),
                ),
            ),
        )
        var drawingTrack = FrameDrawingTrack(name = "AI Sketch Layer", frames = listOf(frame0, frame12))
        drawingTrack = FrameDrawingEditor.insertInBetweenFrame(drawingTrack, 0, 12, 6)
        scene = scene.copy(drawingTracks = scene.drawingTracks + drawingTrack)

        // 4. Add Editable Motion Graphics (Diagram / Bar Chart) when explaining concepts or data
        if (brief.keyPoints.size >= 2) {
            scene = MotionGraphicsEngine.addLabeledDiagramConnector(
                scene = scene,
                startFrame = fps * 3,
                durationFrames = minOf(fps * 4, (totalFrames - fps * 3).coerceAtLeast(fps)),
                fromLabel = brief.keyPoints[0].take(22),
                toLabel = brief.keyPoints[1].take(22),
            )
        }

        // 5. Add 2D Camera Pan & Zoom Keyframes + Ambient Particles
        val camera = SceneCamera(
            keyframes = listOf(
                CameraKeyframe(frame = 0, offsetX = 0f, offsetY = 0f, zoom = 1.0f, easingToNext = KeyframeEasing.EASE_IN_OUT),
                CameraKeyframe(frame = totalFrames / 2, offsetX = -0.03f, offsetY = -0.02f, zoom = 1.08f, easingToNext = KeyframeEasing.EASE_IN_OUT),
                CameraKeyframe(frame = (totalFrames - 1).coerceAtLeast(1), offsetX = 0f, offsetY = 0f, zoom = 1.0f),
            ),
        )
        val particles = ParticleEmitter(
            x = 0.5f,
            y = 0.5f,
            emissionRate = 8f,
            lifetimeSeconds = 2.5f,
            durationSeconds = (totalFrames / fps).toFloat(),
            colorArgb = 0x6683D9C4,
        )
        scene = scene.copy(camera = camera, particleEmitters = scene.particleEmitters + particles)

        val auditNotes = buildList {
            addAll(directed.productionAuditNotes)
            add("Unified 2D Animation Director assembled footage (${availableAssets.count { it.type != AssetType.AUDIO }}), 2D character rig, frame-by-frame sketch, motion diagram, camera curve, and particles.")
            if (brief.factualResearchRequired) {
                add("Factual claims remain user-reviewable; verify scientific assertions before publication.")
            }
        }
        return directed.copy(
            scenes = directed.scenes.mapIndexed { idx, s -> if (idx == 0) scene else s },
            productionAuditNotes = auditNotes,
        )
    }
}
