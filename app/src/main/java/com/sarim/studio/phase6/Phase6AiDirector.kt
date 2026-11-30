package com.sarim.studio.phase6

import com.sarim.studio.ai.DirectorModelProvider
import com.sarim.studio.ai.DirectorPlan
import com.sarim.studio.ai.ProductionBrief
import com.sarim.studio.editor.AnimationDirectorEngine
import com.sarim.studio.editor.SceneModality
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.library.AssetRecommendationIndex
import com.sarim.studio.library.LibraryCategory
import com.sarim.studio.library.UnifiedAssetRegistry
import com.sarim.studio.model.ClipTransitionType
import kotlinx.coroutines.CancellationException
import java.util.UUID

/**
 * Multi-genre Phase 6 AI Director & Edit Planner.
 * Transforms a brief, script, storyboard, and analyzed media report into a validated,
 * inspectable multi-scene/multi-shot DirectorEditPlan using Gemini (when configured) or
 * deterministic offline planning + Phase 5 AssetRecommendationIndex.
 */
object Phase6AiDirector {

    suspend fun createEditPlan(
        config: AutoProductionConfig,
        analysis: MediaAnalysisReport,
        provider: DirectorModelProvider?,
        packManager: AssetPackManager? = null,
    ): DirectorEditPlan {
        val catalog = UnifiedAssetRegistry.collectCatalog(packManager)
        val warnings = mutableListOf<String>()

        // 1. Optional Gemini planning via existing DirectorModelProvider
        val geminiPlan: DirectorPlan? = if (provider != null) {
            try {
                val keyPts = buildKeyPointsFromConfig(config).take(24)
                val brief = ProductionBrief(
                    topic = config.title.take(240),
                    audience = config.targetPlatform.take(120),
                    targetDurationSeconds = config.targetDurationSeconds.coerceIn(15, 7200),
                    language = config.language.take(64),
                    tone = "${config.genre.label}, ${config.visualStyle}".take(160),
                    visualDirection = (config.description.ifBlank { config.visualStyle }).take(240),
                    factualResearchRequired = config.genre == ProductionFormatGenre.DOCUMENTARY ||
                        config.genre == ProductionFormatGenre.EXPLAINER,
                    keyPoints = keyPts,
                )
                provider.createPlan(brief)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                warnings += "Gemini planner unavailable (${err.message ?: err.javaClass.simpleName}); used offline planner."
                null
            }
        } else {
            null
        }

        // 2. Build multi-scene, multi-shot plan
        val recommendedMusic = AssetRecommendationIndex.recommendInstalledAssets(
            catalog, config.genre.label, LibraryCategory.LICENSED_MUSIC, limit = 1,
        ).firstOrNull()?.id
        val recommendedSfx = AssetRecommendationIndex.recommendInstalledAssets(
            catalog, "whoosh impact", LibraryCategory.SOUND_EFFECTS, limit = 2,
        ).map { it.id }

        val scenes = if (geminiPlan != null && geminiPlan.storyboard.isNotEmpty()) {
            val beatById = geminiPlan.script?.narration.orEmpty().associateBy { it.id }
            geminiPlan.storyboard.mapIndexed { sIdx, sbScene ->
                val sceneId = sbScene.id.ifBlank { UUID.randomUUID().toString() }
                val beatText = sbScene.narrationBeatIds.mapNotNull { beatById[it]?.narrationText }.joinToString(" ")
                val shots = sbScene.shots.ifEmpty {
                    listOf(
                        com.sarim.studio.ai.StoryboardShot(
                            description = sbScene.purpose.ifBlank { sbScene.title },
                            durationSeconds = config.pacing.clipSeconds,
                        ),
                    )
                }.mapIndexed { shIdx, sbShot ->
                    buildShotSpec(
                        sceneId = sceneId,
                        orderIndex = shIdx,
                        title = sbScene.title,
                        purpose = sbScene.purpose,
                        narration = beatText.ifBlank { sbShot.description },
                        visualDesc = sbShot.description,
                        visualElements = sbShot.visualElements,
                        durationSeconds = sbShot.durationSeconds.coerceIn(1.5f, 30f),
                        cameraDirection = sbShot.cameraDirection,
                        config = config,
                        analysis = analysis,
                        sfxId = recommendedSfx.getOrNull((sIdx + shIdx) % recommendedSfx.size.coerceAtLeast(1)),
                    )
                }
                PlannedSceneSpec(
                    sceneId = sceneId,
                    title = sbScene.title,
                    purpose = sbScene.purpose,
                    orderIndex = sIdx,
                    shots = shots,
                    musicAssetId = recommendedMusic,
                    locked = sceneId in config.lockedSceneIds,
                )
            }
        } else {
            buildOfflineMultiScenePlan(config, analysis, recommendedMusic, recommendedSfx)
        }

        return DirectorEditPlan(
            title = config.title,
            genre = config.genre,
            logline = geminiPlan?.script?.logline?.ifBlank { config.description.ifBlank { config.title } }
                ?: config.description.ifBlank { "${config.genre.label} production for ${config.title}" },
            scenes = scenes,
            usedGeminiBackend = geminiPlan != null,
            warnings = warnings,
        )
    }

    private fun buildKeyPointsFromConfig(config: AutoProductionConfig): List<String> {
        val raw = mutableListOf<String>()
        if (config.storyboardNotes.isNotEmpty()) {
            raw += config.storyboardNotes
        } else if (config.script.isNotBlank()) {
            raw += config.script.split(Regex("[.!?\\n]+")).map { it.trim() }.filter { it.length >= 6 }
        } else if (config.description.isNotBlank()) {
            raw += config.description.split(Regex("[.,;\\n]+")).map { it.trim() }.filter { it.length >= 6 }
        }
        return raw.map { it.take(180) }.filter { it.isNotBlank() }.take(24)
    }

    private fun buildOfflineMultiScenePlan(
        config: AutoProductionConfig,
        analysis: MediaAnalysisReport,
        recommendedMusic: String?,
        recommendedSfx: List<String>,
    ): List<PlannedSceneSpec> {
        val segments = buildKeyPointsFromConfig(config).ifEmpty {
            listOf(
                "Opening hook for ${config.title}",
                "Core visual exploration of ${config.title}",
                "Closing takeaway for ${config.title}",
            )
        }
        // Group segments into scenes (1-3 shots per scene so long projects split cleanly)
        val shotsPerScene = if (config.targetDurationSeconds >= 60) 2 else 1
        val totalTarget = config.targetDurationSeconds.toFloat()
        val shotDur = (totalTarget / segments.size.coerceAtLeast(1)).coerceIn(2.0f, 12.0f)

        val chunked = segments.chunked(shotsPerScene)
        return chunked.mapIndexed { sIdx, group ->
            val sceneId = "scene_${sIdx + 1}"
            val shots = group.mapIndexed { shIdx, segText ->
                buildShotSpec(
                    sceneId = sceneId,
                    orderIndex = shIdx,
                    title = "Scene ${sIdx + 1}",
                    purpose = segText,
                    narration = segText,
                    visualDesc = segText,
                    visualElements = emptyList(),
                    durationSeconds = shotDur,
                    cameraDirection = if ((sIdx + shIdx) % 2 == 0) "Slow Zoom In" else "Pan Left to Right",
                    config = config,
                    analysis = analysis,
                    sfxId = recommendedSfx.getOrNull((sIdx + shIdx) % recommendedSfx.size.coerceAtLeast(1)),
                )
            }
            PlannedSceneSpec(
                sceneId = sceneId,
                title = if (sIdx == 0) "Hook & Intro" else if (sIdx == chunked.lastIndex) "Resolution & Outro" else "Scene ${sIdx + 1}",
                purpose = group.first(),
                orderIndex = sIdx,
                shots = shots,
                musicAssetId = recommendedMusic,
                locked = sceneId in config.lockedSceneIds,
            )
        }
    }

    private fun buildShotSpec(
        sceneId: String,
        orderIndex: Int,
        title: String,
        purpose: String,
        narration: String,
        visualDesc: String,
        visualElements: List<String>,
        durationSeconds: Float,
        cameraDirection: String,
        config: AutoProductionConfig,
        analysis: MediaAnalysisReport,
        sfxId: String?,
    ): PlannedShotSpec {
        val combined = "$title $purpose $visualDesc ${visualElements.joinToString(" ")}".lowercase()
        val modality = when {
            listOf("chart", "graph", "percent", "stat", "diagram", "compare", "timeline", "data").any { it in combined } ->
                SceneModality.ANIMATED_CHART_DIAGRAM
            listOf("sketch", "draw", "orbit", "trajectory", "frame-by-frame", "arrow", "wave", "atom", "physics").any { it in combined } ->
                SceneModality.FRAME_BY_FRAME_SKETCH
            listOf("character", "tavi", "host", "robot", "creature", "bird", "story", "dialogue", "myth", "god", "hero", "explain", "welcome").any { it in combined } ||
                config.genre in setOf(ProductionFormatGenre.STORYTELLING, ProductionFormatGenre.EXPLAINER, ProductionFormatGenre.EDUCATIONAL) ->
                SceneModality.RIGGED_CHARACTER
            analysis.videos.isNotEmpty() ->
                SceneModality.VIDEO_FOOTAGE
            else ->
                SceneModality.HYBRID
        }

        val keywords = ("${config.title} $visualDesc").split(Regex("[^a-zA-Z0-9]+"))
            .filter { it.length >= 4 }
            .distinct()
            .take(6)
        val matchedAsset = MediaIntelligenceAnalyzer.findBestMatchingAssetId(
            report = analysis,
            keywords = keywords,
            preferVideo = modality == SceneModality.VIDEO_FOOTAGE,
        )
        val selected = listOfNotNull(matchedAsset)
        // Always request a topic-matched background image when no local visual is matched so animated scenes have rich scenery!
        val missingQueries = if (matchedAsset == null) {
            listOf("${config.title} ${keywords.take(3).joinToString(" ")} background".trim().take(64))
        } else emptyList()

        val transition = when (config.genre) {
            ProductionFormatGenre.SOCIAL_MEDIA, ProductionFormatGenre.PROMOTIONAL -> ClipTransitionType.SLIDE_LEFT
            ProductionFormatGenre.CINEMATIC, ProductionFormatGenre.DOCUMENTARY -> ClipTransitionType.CROSS_DISSOLVE
            ProductionFormatGenre.MUSIC_VIDEO -> ClipTransitionType.GLITCH_CUT
            else -> ClipTransitionType.FADE_BLACK
        }

        val unresolved = if (missingQueries.isNotEmpty()) {
            listOf("Missing visual footage for: ${missingQueries.first()}")
        } else emptyList()

        return PlannedShotSpec(
            sceneId = sceneId,
            orderIndex = orderIndex,
            narrativePurpose = purpose,
            narrationText = narration,
            visualDescription = visualDesc,
            modality = modality,
            requiredSubjects = keywords,
            selectedAssetIds = selected,
            missingAssetQueries = missingQueries,
            animationStrategy = when (modality) {
                SceneModality.RIGGED_CHARACTER -> "2D Character Rig + KinetiFrame IK + Lip-Sync"
                SceneModality.ANIMATED_CHART_DIAGRAM -> "Animated Chart + Motion Graphics Callout"
                SceneModality.FRAME_BY_FRAME_SKETCH -> "Multi-frame Progressive Sketch Strokes"
                SceneModality.VIDEO_FOOTAGE -> "Video/Image Clip + Camera Motion + LUT"
                SceneModality.HYBRID -> "Hybrid Backdrop + Typography + Particles + Camera"
            },
            cameraMovement = cameraDirection,
            motionGraphicsOverlayIds = if (modality == SceneModality.ANIMATED_CHART_DIAGRAM) listOf("mg_arrow_flow") else emptyList(),
            captionText = if (config.includeSubtitles) narration.take(90) else "",
            transitionType = transition,
            transitionDurationFrames = (config.framesPerSecond * 0.4f).toInt().coerceIn(4, 24),
            lutPreset = config.genre.defaultColorLut,
            sfxAssetId = if (config.includeMusicAndSfx) sfxId else null,
            durationSeconds = durationSeconds,
            confidenceScore = if (matchedAsset != null) 88 else 65,
            unresolvedDecisions = unresolved,
        )
    }

    fun validateEditPlan(plan: DirectorEditPlan): EditPlanValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        if (plan.title.isBlank()) errors += "Plan title cannot be blank."
        if (plan.scenes.isEmpty()) errors += "Plan must contain at least one scene."
        plan.scenes.forEach { scene ->
            if (scene.shots.isEmpty()) errors += "Scene '${scene.title}' has no shots."
            scene.shots.forEach { shot ->
                if (shot.durationSeconds <= 0f) errors += "Shot '${shot.shotId}' has invalid duration ${shot.durationSeconds}s."
                if (shot.missingAssetQueries.isNotEmpty()) {
                    warnings += "Shot '${shot.shotId}' needs manual/online asset acquisition: ${shot.missingAssetQueries.joinToString()}"
                }
            }
        }
        return EditPlanValidationResult(valid = errors.isEmpty(), errors = errors, warnings = warnings)
    }
}
