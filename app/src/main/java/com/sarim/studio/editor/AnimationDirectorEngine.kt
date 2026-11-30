package com.sarim.studio.editor

import kotlinx.serialization.Serializable

import com.sarim.studio.ai.DirectorModelProvider
import com.sarim.studio.ai.DirectorPlan
import com.sarim.studio.ai.ProductionBrief
import com.sarim.studio.ai.StoryboardScene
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
import kotlinx.coroutines.CancellationException

@Serializable
enum class SceneModality {
    VIDEO_FOOTAGE,
    RIGGED_CHARACTER,
    ANIMATED_CHART_DIAGRAM,
    FRAME_BY_FRAME_SKETCH,
    HYBRID,
}

data class SceneChoreographyDecision(
    val sceneIndex: Int,
    val sceneTitle: String,
    val modality: SceneModality,
    val rationale: String,
)

/**
 * Stage 7 Unified Animation Director:
 * Uses Gemini (via DirectorModelProvider when configured) or offline deterministic heuristics
 * to decide per-scene choreography (video footage vs. rigged character vs. animated chart/diagram
 * vs. frame-by-frame sketch vs. hybrid), and assembles all elements into one editable StudioProject.
 */
object AnimationDirectorEngine {
    /** Decides per-scene visual/animation modality from Gemini storyboard shots or brief cues. */
    fun planPerSceneChoreography(
        storyboard: List<StoryboardScene>,
        brief: ProductionBrief,
    ): List<SceneChoreographyDecision> {
        val sources = if (storyboard.isNotEmpty()) {
            storyboard.map { scene ->
                val text = (listOf(scene.title, scene.purpose) + scene.shots.flatMap { listOf(it.description) + it.visualElements }).joinToString(" ")
                scene.title to text
            }
        } else {
            val pts = brief.keyPoints.ifEmpty { listOf(brief.topic) }
            pts.mapIndexed { idx, pt -> "Scene ${idx + 1}" to if (brief.keyPoints.isEmpty()) "$pt ${brief.visualDirection}" else pt }
        }
        return sources.mapIndexed { idx, (title, rawText) ->
            val lower = rawText.lowercase()
            val (modality, reason) = when {
                listOf("chart", "graph", "percent", "data", "stat", "diagram", "compare", "timeline").any { it in lower } ->
                    SceneModality.ANIMATED_CHART_DIAGRAM to "Scene describes data/diagrams -> animated chart & labeled connector"
                listOf("character", "host", "robot", "animal", "creature", "bird", "explain", "speak", "narrat").any { it in lower } ->
                    SceneModality.RIGGED_CHARACTER to "Scene benefits from a 2D rigged character with lip-sync"
                listOf("sketch", "hand-drawn", "draw", "orbit", "wave", "trajectory", "frame-by-frame", "biology", "atom").any { it in lower } ->
                    SceneModality.FRAME_BY_FRAME_SKETCH to "Scene calls for custom frame-by-frame animated illustration"
                listOf("footage", "real", "space", "ocean", "nature", "telescope", "documentary", "city", "sky").any { it in lower } ->
                    SceneModality.VIDEO_FOOTAGE to "Scene is best backed by real video/image footage + camera motion"
                else ->
                    SceneModality.HYBRID to "Combines footage, typography, camera motion, and subtle particles"
            }
            SceneChoreographyDecision(idx, title, modality, reason)
        }
    }

    /** Calls Gemini (when provider != null) to plan storyboard + per-scene choreography, with offline fallback. */
    suspend fun directWithGeminiOrOffline(
        project: StudioProject,
        brief: ProductionBrief,
        provider: DirectorModelProvider?,
        availableAssets: List<AssetRecord>,
        uriResolver: (AssetRecord) -> String,
        pcmAudioForLipSync: FloatArray? = null,
    ): StudioProject {
        val geminiPlan: DirectorPlan? = if (provider != null) {
            try {
                provider.createPlan(brief)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null

        val enrichedProject = if (geminiPlan != null) {
            project.copy(directorPlan = geminiPlan)
        } else {
            project
        }
        return directUnifiedProduction(
            project = enrichedProject,
            brief = brief,
            availableAssets = availableAssets,
            uriResolver = uriResolver,
            pcmAudioForLipSync = pcmAudioForLipSync,
            storyboardOverride = geminiPlan?.storyboard.orEmpty(),
        )
    }

    fun directUnifiedProduction(
        project: StudioProject,
        brief: ProductionBrief,
        availableAssets: List<AssetRecord>,
        uriResolver: (AssetRecord) -> String,
        pcmAudioForLipSync: FloatArray? = null,
        storyboardOverride: List<StoryboardScene> = emptyList(),
    ): StudioProject {
        val fps = project.framesPerSecond.coerceAtLeast(1)
        val totalFrames = (brief.targetDurationSeconds.coerceIn(10, 180) * fps)
        val scriptText = project.directorPlan?.script?.narration
            ?.joinToString(". ") { it.narrationText }
            ?.takeIf { it.isNotBlank() }
            ?: brief.keyPoints.joinToString(". ").ifBlank { brief.topic }

        val choreography = planPerSceneChoreography(
            storyboard = storyboardOverride.ifEmpty { project.directorPlan?.storyboard.orEmpty() },
            brief = brief,
        )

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
                cleanMediaOnly = true,
                briefPrompt = brief.visualDirection,
            ),
        )

        val baseScene = directed.scenes.firstOrNull() ?: return directed
        var scene = baseScene.copy(durationFrames = maxOf(baseScene.durationFrames, totalFrames))
        val lower = "${brief.topic} ${brief.visualDirection} ${brief.tone}".lowercase()
        val modalities = choreography.map { it.modality }.toSet()

        // Execute only the per-scene modalities chosen by choreography!
        if (SceneModality.RIGGED_CHARACTER in modalities || SceneModality.HYBRID in modalities) {
            val rawRig = when {
                "animal" in lower || "dog" in lower || "cat" in lower || "creature" in lower -> CharacterAnimationEngine.createQuadrupedRig("Companion")
                "bird" in lower || "flight" in lower || "wing" in lower -> CharacterAnimationEngine.createWingedCreatureRig("Flyer")
                "robot" in lower || "bot" in lower || "mech" in lower -> CharacterAnimationEngine.createRobotRig("Studio Bot")
                else -> CharacterAnimationEngine.createTaviRig("Tavi")
            }.copy(rootX = 0.18f, rootY = 0.62f, scale = 0.85f)
            val lipSyncedRig = if (pcmAudioForLipSync != null && pcmAudioForLipSync.size >= 2) {
                CharacterAnimationEngine.applyAudioLipSync(rawRig, pcmAudioForLipSync, 44_100, fps)
            } else rawRig
            val viewSwitchedRig = KinetiFrameRigBridge.switchActorViewAtFrame(
                KinetiFrameRigBridge.switchActorViewAtFrame(lipSyncedRig, 0, com.donnclab.kinetiframe.core.actor.rigging.ActorView.FRONT),
                (totalFrames / 3).coerceAtLeast(1),
                com.donnclab.kinetiframe.core.actor.rigging.ActorView.THREE_QUARTER,
            )
            val rootMotionRig = KinetiFrameRigBridge.applyPresetRootMotionProgram(
                rig = viewSwitchedRig,
                preset = if ("walk" in lower || "flight" in lower) KinetiFrameRigBridge.RootMotionPresetKind.WALK_ACROSS else KinetiFrameRigBridge.RootMotionPresetKind.PRESENT_BOUNCE,
                totalFrames = totalFrames,
                fps = fps,
            )
            val ikAnimatedRig = KinetiFrameRigBridge.applyAutomaticAiGesturePose(
                rig = rootMotionRig,
                totalFrames = totalFrames,
                fps = fps,
                energeticMotion = true,
            )
            scene = scene.copy(characterRigs = scene.characterRigs + ikAnimatedRig)
        }

        if (SceneModality.FRAME_BY_FRAME_SKETCH in modalities) {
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
            val accentStamp = FrameDrawingEditor.builtInStampPacks.firstOrNull()?.items?.firstOrNull()
            if (accentStamp != null) {
                drawingTrack = FrameDrawingEditor.placeStamp(drawingTrack, 6, accentStamp, centerX = 0.78f, centerY = 0.22f, scale = 0.22f)
            }
            scene = scene.copy(drawingTracks = scene.drawingTracks + drawingTrack)
        }

        if (SceneModality.ANIMATED_CHART_DIAGRAM in modalities && brief.keyPoints.size >= 2) {
            scene = MotionGraphicsEngine.addLabeledDiagramConnector(
                scene = scene,
                startFrame = fps * 3,
                durationFrames = minOf(fps * 4, (totalFrames - fps * 3).coerceAtLeast(fps)),
                fromLabel = brief.keyPoints[0].take(22),
                toLabel = brief.keyPoints[1].take(22),
            )
        }

        val camera = SceneCamera(
            keyframes = listOf(
                CameraKeyframe(frame = 0, offsetX = 0f, offsetY = 0f, zoom = 1.0f, easingToNext = KeyframeEasing.EASE_IN_OUT),
                CameraKeyframe(frame = totalFrames / 2, offsetX = -0.03f, offsetY = -0.02f, zoom = 1.08f, easingToNext = KeyframeEasing.EASE_IN_OUT),
                CameraKeyframe(frame = (totalFrames - 1).coerceAtLeast(1), offsetX = 0f, offsetY = 0f, zoom = 1.0f),
            ),
        )
        val particles = if (SceneModality.HYBRID in modalities || "space" in lower || "particle" in lower) {
            listOf(
                ParticleEmitter(
                    x = 0.5f,
                    y = 0.5f,
                    emissionRate = 8f,
                    lifetimeSeconds = 2.5f,
                    durationSeconds = (totalFrames / fps).toFloat(),
                    colorArgb = 0x6683D9C4,
                ),
            )
        } else emptyList()
        scene = scene.copy(camera = camera, particleEmitters = scene.particleEmitters + particles)

        val choreographyNotes = choreography.map { "Scene ${it.sceneIndex + 1} (${it.sceneTitle}): ${it.modality.name} — ${it.rationale}" }
        val auditNotes = buildList {
            addAll(directed.productionAuditNotes)
            addAll(choreographyNotes)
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
