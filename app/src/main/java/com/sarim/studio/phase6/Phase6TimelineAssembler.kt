package com.sarim.studio.phase6

import com.donnclab.kinetiframe.core.actor.rigging.ActorView
import com.sarim.studio.editor.CharacterAnimationEngine
import com.sarim.studio.editor.KinetiFrameRigBridge
import com.sarim.studio.editor.MotionPreset
import com.sarim.studio.editor.SceneModality
import com.sarim.studio.editor.TimelineEditor
import com.sarim.studio.library.AssetApplyParams
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.library.UnifiedAssetRegistry
import com.sarim.studio.model.AiEditDecision
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AudioClipMixSettings
import com.sarim.studio.model.CameraKeyframe
import com.sarim.studio.media.TransparentPngCompositor
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.ClipColorGrade
import com.sarim.studio.model.ClipTransition
import com.sarim.studio.model.ClipVisualEffect
import com.sarim.studio.model.ClipVisualEffectType
import java.io.File
import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.DrawingPoint
import com.sarim.studio.model.DrawingStroke
import com.sarim.studio.model.FrameDrawingTrack
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.render.AnimeCelSceneRenderer
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.ParticleEmitter
import com.sarim.studio.model.SceneAssetRequirement
import com.sarim.studio.model.SceneCamera
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlin.math.cos
import kotlin.math.sin

/**
 * Assembles a validated DirectorEditPlan into an editable multi-scene StudioProject.
 * Uses existing TimelineEditor, CharacterAnimationEngine, KinetiFrameRigBridge,
 * UnifiedAssetRegistry, and SceneAssetRequirement workflows.
 * Never flattens projects or overwrites locked/manually edited elements.
 */
object Phase6TimelineAssembler {

    fun assembleProject(
        baseProject: StudioProject,
        config: AutoProductionConfig,
        plan: DirectorEditPlan,
        availableAssets: List<AssetRecord>,
        uriResolver: (AssetRecord) -> String,
        packManager: AssetPackManager? = null,
        pcmForLipSync: FloatArray? = null,
        existingCheckpoint: ProductionCheckpointState? = null,
        pngCutoutDir: File? = null,
        fileResolver: ((AssetRecord) -> File?)? = null,
        autoConvertImagesToPng: Boolean = true,
    ): AutoProductionResult {
        val validation = Phase6AiDirector.validateEditPlan(plan)
        require(validation.valid) { "Invalid edit plan: ${validation.errors.joinToString("; ")}" }

        val fps = config.framesPerSecond.coerceAtLeast(1)
        val assetsById = availableAssets.associateBy { it.id }
        val catalog = UnifiedAssetRegistry.collectCatalog(packManager, availableAssets)
        val existingScenesById = baseProject.scenes.associateBy { it.id }

        val completedIds = existingCheckpoint?.completedSceneIds?.toMutableSet() ?: mutableSetOf()
        val assembledScenes = mutableListOf<StudioScene>()
        val requirements = mutableListOf<SceneAssetRequirement>()
        val decisions = mutableListOf<AiEditDecision>()

        for (plannedScene in plan.scenes) {
            val existingScene = existingScenesById[plannedScene.sceneId]
            // Preserve locked scenes or already-completed checkpoint scenes untouched
            if (existingScene != null && (plannedScene.locked || plannedScene.sceneId in config.lockedSceneIds || plannedScene.sceneId in completedIds)) {
                assembledScenes += existingScene
                completedIds += plannedScene.sceneId
                continue
            }

            val sceneResult = assembleSingleScene(
                existingScene = existingScene,
                plannedScene = plannedScene,
                config = config,
                fps = fps,
                assetsById = assetsById,
                uriResolver = uriResolver,
                catalog = catalog,
                pcmForLipSync = pcmForLipSync,
                pngCutoutDir = pngCutoutDir,
                fileResolver = fileResolver,
                autoConvertImagesToPng = autoConvertImagesToPng,
            )
            assembledScenes += sceneResult.first
            requirements += sceneResult.second
            decisions += sceneResult.third
            completedIds += plannedScene.sceneId
        }

        val totalFrames = assembledScenes.sumOf { it.durationFrames }.coerceAtLeast(fps * 5)
        var outProject = TimelineEditor.setProjectAspectRatio(
            baseProject.copy(
                title = config.title,
                framesPerSecond = fps,
                durationFrames = totalFrames,
                scenes = assembledScenes,
                assetRequirements = requirements,
                aiEditDecisions = decisions,
            ),
            config.aspectRatio,
        )

        val checkpoint = ProductionCheckpointState(
            projectId = outProject.id,
            status = ProductionRunStatus.COMPLETED,
            completedSceneIds = completedIds,
            pendingSceneIds = emptyList(),
            currentSceneTitle = assembledScenes.lastOrNull()?.title.orEmpty(),
            progressFraction = 1f,
        )

        return AutoProductionResult(
            project = outProject,
            analysisReport = MediaAnalysisReport(),
            editPlan = plan,
            checkpoint = checkpoint,
            missingAssetCount = requirements.size,
            statusMessage = "Assembled ${assembledScenes.size} editable scenes (${requirements.size} missing asset lead(s)).",
        )
    }

    fun assembleSingleScene(
        existingScene: StudioScene?,
        plannedScene: PlannedSceneSpec,
        config: AutoProductionConfig,
        fps: Int,
        assetsById: Map<String, AssetRecord>,
        uriResolver: (AssetRecord) -> String,
        catalog: List<com.sarim.studio.library.LibraryAssetMetadata>,
        pcmForLipSync: FloatArray?,
        pngCutoutDir: File? = null,
        fileResolver: ((AssetRecord) -> File?)? = null,
        autoConvertImagesToPng: Boolean = true,
    ): Triple<StudioScene, List<SceneAssetRequirement>, List<AiEditDecision>> {
        val totalSceneFrames = (plannedScene.totalDurationSeconds * fps).toInt().coerceAtLeast(fps * 2)

        // Preserve any locked or manually-edited clips from existingScene
        val preservedClipsByTrackKind = existingScene?.tracks?.associate { track ->
            track.kind to track.clips.filter { it.id in config.lockedClipIds || it.id in config.manuallyEditedClipIds }
        }.orEmpty()

        val videoLayer = StudioLayer(name = "AI Video", kind = LayerKind.VIDEO)
        val textLayer = StudioLayer(name = "AI Captions & Titles", kind = LayerKind.TEXT)
        val audioLayer = StudioLayer(name = "AI Audio", kind = LayerKind.AUDIO)

        var scene = StudioScene(
            id = plannedScene.sceneId,
            title = plannedScene.title,
            durationFrames = totalSceneFrames,
            layers = listOf(videoLayer, textLayer, audioLayer),
            tracks = listOf(
                TimelineTrack(name = "Video", kind = TimelineTrackKind.VIDEO, clips = preservedClipsByTrackKind[TimelineTrackKind.VIDEO].orEmpty()),
                TimelineTrack(name = "Titles & Captions", kind = TimelineTrackKind.TEXT, clips = preservedClipsByTrackKind[TimelineTrackKind.TEXT].orEmpty()),
                TimelineTrack(name = "Audio", kind = TimelineTrackKind.AUDIO, clips = preservedClipsByTrackKind[TimelineTrackKind.AUDIO].orEmpty()),
            ),
        )

        val requirements = mutableListOf<SceneAssetRequirement>()
        val decisions = mutableListOf<AiEditDecision>()
        var cursorFrame = 0

        for (shot in plannedScene.shots) {
            val shotFrames = (shot.durationSeconds * fps).toInt().coerceAtLeast(fps)
            val matchedRecord = shot.selectedAssetIds.firstOrNull()?.let { assetsById[it] }

            val genreVfx = when (config.genre) {
                ProductionFormatGenre.STORYTELLING -> ClipVisualEffect(ClipVisualEffectType.VIGNETTE, 0.55f)
                ProductionFormatGenre.DOCUMENTARY -> ClipVisualEffect(ClipVisualEffectType.FILM_GRAIN, 0.35f)
                ProductionFormatGenre.MUSIC_VIDEO -> ClipVisualEffect(ClipVisualEffectType.CHROMATIC_SPLIT, 0.5f)
                ProductionFormatGenre.PROMOTIONAL, ProductionFormatGenre.CINEMATIC -> ClipVisualEffect(ClipVisualEffectType.LIGHT_LEAK, 0.4f)
                else -> ClipVisualEffect(ClipVisualEffectType.VIGNETTE, 0.25f)
            }

            // Full-scene 2D Anime Cel-Shaded animation layer (painterly background + blinking/talking cel character + parallax props)
            if (cursorFrame == 0 && scene.graphics.none { it.kind == GraphicElementKind.ANIME_CEL_SCENE }) {
                val cueText = "${config.title} ${config.description} ${plannedScene.title} ${shot.visualDescription} ${shot.narrationText}"
                val animeEnv = AnimeCelSceneRenderer.pickEnvironmentForTopic(cueText, plannedScene.orderIndex)
                val animeAction = AnimeCelSceneRenderer.pickActionForScene(animeEnv, plannedScene.orderIndex)
                val animeElement = GraphicElement(
                    kind = GraphicElementKind.ANIME_CEL_SCENE,
                    x = 0f,
                    y = 0f,
                    width = 1f,
                    height = 1f,
                    text = AnimeCelSceneRenderer.buildSpec(animeEnv, animeAction, plannedScene.orderIndex),
                    timelineStartFrame = 0,
                    timelineDurationFrames = totalSceneFrames,
                )
                scene = scene.copy(graphics = listOf(animeElement) + scene.graphics)
                decisions += AiEditDecision(
                    category = "Anime 2D Cel Animation",
                    summary = "Animated full cel-shaded 2D scene (${animeEnv.name} · ${animeAction.name}) with blinking, lip-sync & 2.5D parallax",
                    sceneId = scene.id,
                )
            }

            if (matchedRecord != null) {
                // Auto-convert opaque images into soft-feathered transparent PNG cutouts so they blend naturally
                var effectiveUri = uriResolver(matchedRecord)
                var effectiveMime = matchedRecord.mimeType
                if (autoConvertImagesToPng && matchedRecord.type == AssetType.IMAGE && pngCutoutDir != null && fileResolver != null) {
                    val srcFile = fileResolver(matchedRecord)
                    if (srcFile != null && srcFile.isFile) {
                        runCatching {
                            val cutout = TransparentPngCompositor.ensureTransparentPng(srcFile, pngCutoutDir)
                            effectiveUri = cutout.pngFile.toURI().toString()
                            effectiveMime = "image/png"
                            decisions += AiEditDecision(
                                category = "PNG Cutout",
                                summary = "Auto-converted '${matchedRecord.title}' to transparent PNG for seamless background integration",
                                sceneId = scene.id,
                            )
                        }
                    }
                }
                val clip = TimelineClip(
                    id = "clip_${shot.shotId}",
                    layerId = videoLayer.id,
                    startFrame = cursorFrame,
                    durationFrames = shotFrames,
                    sourceUri = effectiveUri,
                    sourceMimeType = effectiveMime,
                    sourceDurationMs = matchedRecord.durationMs.takeIf { it > 0L },
                    sourceWidth = matchedRecord.imageWidth.takeIf { it > 0 },
                    sourceHeight = matchedRecord.imageHeight.takeIf { it > 0 },
                    assetId = matchedRecord.id,
                    transitionIn = ClipTransition(shot.transitionType, shot.transitionDurationFrames.coerceIn(0, shotFrames / 2)),
                    colorGrade = ClipColorGrade(preset = shot.lutPreset),
                    visualEffect = genreVfx,
                )
                val vTrackId = scene.tracks.first { it.kind == TimelineTrackKind.VIDEO }.id
                scene = scene.copy(
                    tracks = scene.tracks.map { tr -> if (tr.id == vTrackId) tr.copy(clips = tr.clips + clip) else tr },
                )
                val chosenMotion = when (shot.orderIndex % 4) {
                    0 -> MotionPreset.ZOOM_IN
                    1 -> MotionPreset.PAN_LEFT_TO_RIGHT
                    2 -> MotionPreset.ROTATE_IN
                    else -> MotionPreset.ZOOM_OUT
                }
                scene = TimelineEditor.applyMotionPreset(scene, vTrackId, clip.id, chosenMotion)
                if (effectiveMime == "image/png") {
                    val midFrame = (shotFrames / 2).coerceAtLeast(1)
                    val path = listOf(
                        com.sarim.studio.model.BezierMotionPoint(0, -0.04f, 0.03f, -0.02f, 0.01f),
                        com.sarim.studio.model.BezierMotionPoint(midFrame, 0.0f, -0.02f, 0.02f, -0.03f),
                        com.sarim.studio.model.BezierMotionPoint((shotFrames - 1).coerceAtLeast(2), 0.03f, 0.01f, 0.03f, 0.01f),
                    )
                    scene = scene.copy(
                        tracks = scene.tracks.map { tr ->
                            if (tr.id != vTrackId) tr else tr.copy(
                                clips = tr.clips.map { cl -> if (cl.id == clip.id) cl.copy(motionPath = path) else cl },
                            )
                        },
                    )
                }
                decisions += AiEditDecision(
                    category = "Footage & Grade",
                    summary = "Placed '${matchedRecord.title}' with ${shot.transitionType.name} and ${shot.lutPreset} LUT",
                    sceneId = scene.id,
                    trackId = vTrackId,
                    clipId = clip.id,
                )
            } else if (shot.missingAssetQueries.isNotEmpty()) {
                requirements += SceneAssetRequirement(
                    id = "req_${shot.shotId}",
                    sceneId = scene.id,
                    sceneNumber = plannedScene.orderIndex + 1,
                    sceneName = scene.title,
                    mediaType = com.sarim.studio.model.AssetRequirementMediaType.VIDEO,
                    depiction = shot.missingAssetQueries.first(),
                    sceneNeedReason = shot.narrativePurpose,
                    searchKeywords = shot.requiredSubjects,
                    preferredAspectRatio = config.aspectRatio.label,
                )
            }

            // Modality-specific genuine visual & animation generation
            when (shot.modality) {
                SceneModality.RIGGED_CHARACTER -> {
                    if (scene.characterRigs.isEmpty()) {
                        val cue = "${config.title} ${shot.visualDescription} ${shot.narrationText}".lowercase()
                        val baseRig = when {
                            listOf("bird", "eagle", "wing", "fly", "icarus", "dragon", "angel").any { it in cue } ->
                                CharacterAnimationEngine.createWingedCreatureRig("Winged Actor")
                            listOf("wolf", "lion", "dog", "cat", "horse", "animal", "beast", "creature").any { it in cue } ->
                                CharacterAnimationEngine.createQuadrupedRig("Creature Actor")
                            listOf("robot", "ai", "tech", "bot", "cyber", "machine", "computer").any { it in cue } ->
                                CharacterAnimationEngine.createRobotRig("Tech Bot")
                            else -> CharacterAnimationEngine.createTaviRig("Tavi")
                        }.copy(rootX = 0.26f, rootY = 0.64f, scale = 0.88f)
                        val lipSynced = if (pcmForLipSync != null && pcmForLipSync.size >= 2) {
                            CharacterAnimationEngine.applyAudioLipSync(baseRig, pcmForLipSync, 44_100, fps)
                        } else baseRig
                        // Automatic 4-way ActorView choreography (FRONT hook -> THREE_QUARTER explainer)
                        val withViews = KinetiFrameRigBridge.switchActorViewAtFrame(
                            KinetiFrameRigBridge.switchActorViewAtFrame(lipSynced, 0, ActorView.FRONT),
                            (totalSceneFrames / 3).coerceAtLeast(6),
                            ActorView.THREE_QUARTER,
                        )
                        val motionPreset = when {
                            listOf("space", "myth", "god", "fly", "dream", "float", "cosmos").any { it in cue } ->
                                KinetiFrameRigBridge.RootMotionPresetKind.HOVER_FLOAT
                            listOf("walk", "journey", "travel", "path", "move").any { it in cue } ->
                                KinetiFrameRigBridge.RootMotionPresetKind.WALK_ACROSS
                            listOf("jump", "action", "leap", "energy").any { it in cue } ->
                                KinetiFrameRigBridge.RootMotionPresetKind.JUMP_ARC
                            cursorFrame == 0 -> KinetiFrameRigBridge.RootMotionPresetKind.WAVE_GREET
                            else -> KinetiFrameRigBridge.RootMotionPresetKind.PRESENT_BOUNCE
                        }
                        val withMotion = KinetiFrameRigBridge.applyPresetRootMotionProgram(
                            withViews, motionPreset, totalSceneFrames, fps,
                        )
                        val posed = KinetiFrameRigBridge.applyAutomaticAiGesturePose(
                            withMotion, totalSceneFrames, fps, energeticMotion = config.animationIntensity != AnimationIntensity.SUBTLE,
                        )
                        scene = scene.copy(characterRigs = scene.characterRigs + posed)
                        decisions += AiEditDecision(
                            category = "2D Character Animation",
                            summary = "Animated ${baseRig.name} (${motionPreset.name}) + 4-way view + KinetiFrame IK",
                            sceneId = scene.id,
                        )
                    }
                    // Layer subtle particles & Lottie highlight behind/around animated characters
                    if (scene.particleEmitters.isEmpty()) {
                        val ptId = if (config.genre == ProductionFormatGenre.STORYTELLING) "pt_embers" else "pt_dust_motes"
                        catalog.firstOrNull { it.id == ptId }?.let { pt ->
                            scene = UnifiedAssetRegistry.applyAsset(scene, pt, null, null, 0, fps, AssetApplyParams(durationSeconds = plannedScene.totalDurationSeconds.coerceAtLeast(2f), intensity = 0.45f)).first
                        }
                    }
                }
                SceneModality.ANIMATED_CHART_DIAGRAM -> {
                    val flowAsset = catalog.firstOrNull { it.id == "mg_arrow_flow" }
                    if (flowAsset != null) {
                        scene = UnifiedAssetRegistry.applyAsset(
                            scene, flowAsset, null, null, cursorFrame, fps, AssetApplyParams(durationSeconds = shot.durationSeconds),
                        ).first
                        decisions += AiEditDecision(category = "Motion Graphics", summary = "Added animated diagram flow bar", sceneId = scene.id)
                    }
                }
                SceneModality.FRAME_BY_FRAME_SKETCH -> {
                    // Genuine progressive multi-frame strokes (distinct geometry per frame, never static repeats)
                    val frameCount = (shotFrames / 2).coerceIn(6, 24)
                    val frames = (0 until frameCount).map { idx ->
                        val t = idx.toFloat() / (frameCount - 1).coerceAtLeast(1)
                        val pts = (0..6).map { p ->
                            val u = (p.toFloat() / 6f) * t
                            DrawingPoint(0.2f + 0.6f * u, 0.55f - 0.18f * sin(u * Math.PI).toFloat())
                        }
                        DrawingFrame(
                            frame = cursorFrame + idx * 2,
                            strokes = listOf(DrawingStroke(points = pts, colorArgb = 0xFF83D9C4.toInt(), width = 0.008f)),
                        )
                    }
                    scene = scene.copy(drawingTracks = scene.drawingTracks + FrameDrawingTrack(name = "AI Sketch Arc", frames = frames))
                    decisions += AiEditDecision(category = "Frame-by-Frame", summary = "Generated $frameCount progressive sketch frames", sceneId = scene.id)
                }
                SceneModality.HYBRID, SceneModality.VIDEO_FOOTAGE -> {
                    // Add mood-matched particles + Lottie vector accent + lower third so scenes never look plain
                    if (scene.particleEmitters.isEmpty()) {
                        val particleId = when {
                            "myth" in config.title.lowercase() || "fire" in config.title.lowercase() || config.genre == ProductionFormatGenre.STORYTELLING -> "pt_embers"
                            "snow" in config.title.lowercase() || "ice" in config.title.lowercase() -> "pt_snow"
                            config.genre == ProductionFormatGenre.PROMOTIONAL || config.genre == ProductionFormatGenre.SOCIAL_MEDIA -> "pt_sparks"
                            else -> "pt_dust_motes"
                        }
                        catalog.firstOrNull { it.id == particleId }?.let { ptAsset ->
                            scene = UnifiedAssetRegistry.applyAsset(
                                scene, ptAsset, null, null, cursorFrame, fps,
                                AssetApplyParams(durationSeconds = shot.durationSeconds.coerceAtLeast(2f), intensity = 0.55f * config.animationIntensity.multiplier.coerceAtMost(1f)),
                            ).first
                        }
                    }
                    if (cursorFrame == 0) {
                        val lottieId = if (config.genre == ProductionFormatGenre.EXPLAINER) "lot_orbit" else "lot_spark"
                        catalog.firstOrNull { it.id == lottieId }?.let { lotAsset ->
                            scene = UnifiedAssetRegistry.applyAsset(scene, lotAsset, null, null, 0, fps).first
                        }
                        catalog.firstOrNull { it.id == "txt_lower_third" }?.let { ltAsset ->
                            scene = UnifiedAssetRegistry.applyAsset(
                                scene, ltAsset, null, null, 0, fps,
                                AssetApplyParams(customText = plannedScene.title.take(32)),
                            ).first
                        }
                    }
                }
            }

            // Captions / subtitles (automatically use burned-in KARAOKE word highlighting!)
            if (config.includeSubtitles && shot.captionText.isNotBlank()) {
                val tTrackId = scene.tracks.first { it.kind == TimelineTrackKind.TEXT }.id
                scene = TimelineEditor.addCaption(scene, tTrackId, textLayer.id, shot.captionText, cursorFrame, shotFrames)
                scene = scene.copy(
                    graphics = scene.graphics.map { g ->
                        if (g.textStyle.isCaption) {
                            g.copy(textStyle = g.textStyle.copy(animation = com.sarim.studio.model.TextAnimationPreset.KARAOKE))
                        } else g
                    },
                )
            }

            // Shot SFX from Phase 5 starter audio
            if (config.includeMusicAndSfx && shot.sfxAssetId != null) {
                val sfxAsset = catalog.firstOrNull { it.id == shot.sfxAssetId }
                if (sfxAsset != null) {
                    scene = UnifiedAssetRegistry.applyAsset(scene, sfxAsset, null, null, cursorFrame, fps).first
                }
            }

            cursorFrame += shotFrames
        }

        // Camera animation scaled by AnimationIntensity
        val zoomDelta = 0.08f * config.animationIntensity.multiplier
        scene = scene.copy(
            camera = SceneCamera(
                keyframes = listOf(
                    CameraKeyframe(0, zoom = 1f, easingToNext = KeyframeEasing.EASE_IN_OUT),
                    CameraKeyframe((totalSceneFrames - 1).coerceAtLeast(1), zoom = 1f + zoomDelta, easingToNext = KeyframeEasing.EASE_IN_OUT),
                ),
            ),
        )

        // Scene-level background music bed with auto-ducking
        if (config.includeMusicAndSfx && plannedScene.musicAssetId != null) {
            val musicAsset = catalog.firstOrNull { it.id == plannedScene.musicAssetId }
            if (musicAsset != null) {
                scene = UnifiedAssetRegistry.applyAsset(scene, musicAsset, null, null, 0, fps).first
            }
        }

        return Triple(scene, requirements, decisions)
    }
}
