package com.sarim.studio.phase6

import com.sarim.studio.editor.KinetiFrameRigBridge
import com.sarim.studio.editor.MotionPreset
import com.sarim.studio.editor.TimelineEditor
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.library.UnifiedAssetRegistry
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.ClipTransition
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Stages 7 & 8: Editing Intelligence, Selective Regeneration, Scene Alternatives,
 * Lock/Manual-Edit Preservation, and Crash-Safe Checkpoint Recovery.
 */
object Phase6RefinementEngine {

    fun suggestRefinements(
        project: StudioProject,
        config: AutoProductionConfig,
    ): List<RefinementSuggestion> {
        val suggestions = mutableListOf<RefinementSuggestion>()
        project.scenes.forEach { scene ->
            if (scene.id in config.lockedSceneIds) return@forEach
            val videoClips = scene.tracks.filter { it.kind == TimelineTrackKind.VIDEO }.flatMap { it.clips }
            val textClips = scene.tracks.filter { it.kind == TimelineTrackKind.TEXT }.flatMap { it.clips }
            val audioClips = scene.tracks.filter { it.kind == TimelineTrackKind.AUDIO }.flatMap { it.clips }

            if (videoClips.any { it.transitionIn.type == ClipTransitionType.NONE }) {
                suggestions += RefinementSuggestion(
                    sceneId = scene.id,
                    category = "Transitions",
                    description = "Add smooth transitions to hard-cut clips in '${scene.title}'",
                    impactNote = "Updates only transitionIn on unlocked video clips.",
                )
            }
            if (config.includeSubtitles && textClips.isEmpty()) {
                suggestions += RefinementSuggestion(
                    sceneId = scene.id,
                    category = "Captions",
                    description = "Add synchronized caption track to '${scene.title}'",
                    impactNote = "Inserts editable caption clips without touching video tracks.",
                )
            }
            if (config.includeMusicAndSfx && audioClips.isEmpty()) {
                suggestions += RefinementSuggestion(
                    sceneId = scene.id,
                    category = "Audio",
                    description = "Add ducked ambient music/SFX bed to '${scene.title}'",
                    impactNote = "Adds audio track without altering visual timing.",
                )
            }
        }
        return suggestions
    }

    fun applyRefinement(
        project: StudioProject,
        suggestion: RefinementSuggestion,
        config: AutoProductionConfig,
        packManager: AssetPackManager? = null,
    ): StudioProject {
        val scene = project.scenes.firstOrNull { it.id == suggestion.sceneId } ?: return project
        if (scene.id in config.lockedSceneIds) return project
        val fps = project.framesPerSecond.coerceAtLeast(1)

        val updatedScene = when (suggestion.category) {
            "Transitions" -> scene.copy(
                tracks = scene.tracks.map { tr ->
                    if (tr.kind != TimelineTrackKind.VIDEO) tr else tr.copy(
                        clips = tr.clips.map { cl ->
                            if (cl.id in config.lockedClipIds || cl.id in config.manuallyEditedClipIds) cl
                            else cl.copy(transitionIn = ClipTransition(ClipTransitionType.CROSS_DISSOLVE, (fps * 0.4f).toInt().coerceAtLeast(6)))
                        },
                    )
                },
            )
            "Captions" -> {
                var next = scene
                val layer = next.layers.firstOrNull { it.kind == LayerKind.TEXT }
                    ?: StudioLayer(name = "AI Captions", kind = LayerKind.TEXT).also { next = TimelineEditor.addLayer(next, it) }
                val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
                    ?: TimelineTrack(name = "AI Captions", kind = TimelineTrackKind.TEXT).also { next = TimelineEditor.addTrack(next, it) }
                TimelineEditor.addCaption(next, track.id, layer.id, scene.title, 0, scene.durationFrames.coerceAtLeast(fps * 2))
            }
            "Audio" -> {
                val catalog = UnifiedAssetRegistry.collectCatalog(packManager)
                val bgm = catalog.firstOrNull { it.id == "mus_ambient_drone" } ?: return project
                UnifiedAssetRegistry.applyAsset(scene, bgm, null, null, 0, fps).first
            }
            else -> scene
        }

        return project.copy(
            scenes = project.scenes.map { if (it.id == scene.id) updatedScene else it },
        )
    }

    /**
     * Selective regeneration at scene, shot, or component level while strictly preserving
     * locked scenes, locked clips, manually edited clips, and neighboring scenes.
     */
    fun regenerateSelection(
        project: StudioProject,
        sceneId: String,
        scope: RegenerationScope,
        config: AutoProductionConfig,
        plan: DirectorEditPlan,
        availableAssets: List<AssetRecord>,
        uriResolver: (AssetRecord) -> String,
        packManager: AssetPackManager? = null,
        shotId: String? = null,
        authorizeOverwriteManual: Boolean = false,
    ): Pair<StudioProject, BeforeAfterComparison?> {
        val existingScene = project.scenes.firstOrNull { it.id == sceneId } ?: return project to null
        if (sceneId in config.lockedSceneIds) {
            return project to null
        }

        val effectiveConfig = if (authorizeOverwriteManual) {
            config.copy(manuallyEditedClipIds = emptySet())
        } else config

        val plannedScene = plan.scenes.firstOrNull { it.sceneId == sceneId }
            ?: return project to null
        val fps = project.framesPerSecond.coerceAtLeast(1)
        val assetsById = availableAssets.associateBy { it.id }
        val catalog = UnifiedAssetRegistry.collectCatalog(packManager, availableAssets)

        val regeneratedScene = when (scope) {
            RegenerationScope.FULL_SCENE -> {
                Phase6TimelineAssembler.assembleSingleScene(
                    existingScene = existingScene,
                    plannedScene = plannedScene,
                    config = effectiveConfig,
                    fps = fps,
                    assetsById = assetsById,
                    uriResolver = uriResolver,
                    catalog = catalog,
                    pcmForLipSync = null,
                ).first
            }
            RegenerationScope.SINGLE_SHOT -> {
                val targetShot = plannedScene.shots.firstOrNull { it.shotId == shotId } ?: plannedScene.shots.firstOrNull()
                    ?: return project to null
                val targetClipId = "clip_${targetShot.shotId}"
                if (targetClipId in effectiveConfig.lockedClipIds || targetClipId in effectiveConfig.manuallyEditedClipIds) {
                    return project to null
                }
                existingScene.copy(
                    tracks = existingScene.tracks.map { tr ->
                        if (tr.kind != TimelineTrackKind.VIDEO) tr else tr.copy(
                            clips = tr.clips.map { cl ->
                                if (cl.id != targetClipId) cl else cl.copy(
                                    transitionIn = ClipTransition(ClipTransitionType.ZOOM_DISSOLVE, (fps * 0.5f).toInt().coerceAtLeast(6)),
                                )
                            },
                        )
                    },
                )
            }
            RegenerationScope.CAPTIONS_ONLY -> {
                var next = existingScene.copy(
                    tracks = existingScene.tracks.map { tr ->
                        if (tr.kind != TimelineTrackKind.TEXT) tr else tr.copy(
                            clips = tr.clips.filter { it.id in effectiveConfig.lockedClipIds || it.id in effectiveConfig.manuallyEditedClipIds },
                        )
                    },
                )
                val tLayer = next.layers.firstOrNull { it.kind == LayerKind.TEXT }
                    ?: StudioLayer(name = "AI Captions", kind = LayerKind.TEXT).also { next = TimelineEditor.addLayer(next, it) }
                val tTrack = next.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
                    ?: TimelineTrack(name = "AI Captions", kind = TimelineTrackKind.TEXT).also { next = TimelineEditor.addTrack(next, it) }
                var cursor = 0
                plannedScene.shots.forEach { sh ->
                    val dur = (sh.durationSeconds * fps).toInt().coerceAtLeast(fps)
                    if (sh.captionText.isNotBlank()) {
                        next = TimelineEditor.addCaption(next, tTrack.id, tLayer.id, sh.captionText, cursor, dur)
                    }
                    cursor += dur
                }
                next
            }
            RegenerationScope.ANIMATION_ONLY -> {
                val updatedRigs = existingScene.characterRigs.map { rig ->
                    KinetiFrameRigBridge.applyAutomaticAiGesturePose(rig, existingScene.durationFrames.coerceAtLeast(24), fps, energeticMotion = true)
                }
                var next = existingScene.copy(characterRigs = updatedRigs)
                val vTrack = next.tracks.firstOrNull { it.kind == TimelineTrackKind.VIDEO }
                if (vTrack != null) {
                    vTrack.clips.forEach { cl ->
                        if (cl.id !in effectiveConfig.lockedClipIds && cl.id !in effectiveConfig.manuallyEditedClipIds) {
                            next = TimelineEditor.applyMotionPreset(next, vTrack.id, cl.id, MotionPreset.ZOOM_OUT)
                        }
                    }
                }
                next
            }
            RegenerationScope.NARRATION_ONLY -> {
                existingScene.copy(
                    tracks = existingScene.tracks.map { tr ->
                        if (tr.kind != TimelineTrackKind.AUDIO) tr else tr.copy(
                            clips = tr.clips.filter { it.id in effectiveConfig.lockedClipIds || it.id in effectiveConfig.manuallyEditedClipIds },
                        )
                    },
                )
            }
            RegenerationScope.FOOTAGE_ONLY -> {
                Phase6TimelineAssembler.assembleSingleScene(
                    existingScene = existingScene,
                    plannedScene = plannedScene,
                    config = effectiveConfig.copy(includeSubtitles = false, includeMusicAndSfx = false),
                    fps = fps,
                    assetsById = assetsById,
                    uriResolver = uriResolver,
                    catalog = catalog,
                    pcmForLipSync = null,
                ).first
            }
        }

        val comparison = BeforeAfterComparison(
            sceneId = sceneId,
            beforeClipCount = existingScene.tracks.sumOf { it.clips.size },
            afterClipCount = regeneratedScene.tracks.sumOf { it.clips.size },
            beforeDurationFrames = existingScene.durationFrames,
            afterDurationFrames = regeneratedScene.durationFrames,
            summary = "Regenerated ${scope.name.lowercase().replace('_', ' ')} for '${existingScene.title}'.",
            beforeScene = existingScene,
            afterScene = regeneratedScene,
        )
        val updatedProject = project.copy(
            scenes = project.scenes.map { if (it.id == sceneId) regeneratedScene else it },
        )
        return updatedProject to comparison
    }

    fun generateSceneAlternative(
        project: StudioProject,
        sceneId: String,
        config: AutoProductionConfig,
    ): BeforeAfterComparison? {
        val existingScene = project.scenes.firstOrNull { it.id == sceneId } ?: return null
        val fps = project.framesPerSecond.coerceAtLeast(1)
        var alt = existingScene.copy(
            tracks = existingScene.tracks.map { tr ->
                if (tr.kind != TimelineTrackKind.VIDEO) tr else tr.copy(
                    clips = tr.clips.map { cl ->
                        if (cl.id in config.lockedClipIds || cl.id in config.manuallyEditedClipIds) cl
                        else cl.copy(
                            transitionIn = ClipTransition(ClipTransitionType.SLIDE_RIGHT, (fps * 0.4f).toInt().coerceAtLeast(6)),
                        )
                    },
                )
            },
        )
        val vTrack = alt.tracks.firstOrNull { it.kind == TimelineTrackKind.VIDEO }
        if (vTrack != null) {
            vTrack.clips.forEach { cl ->
                if (cl.id !in config.lockedClipIds && cl.id !in config.manuallyEditedClipIds) {
                    alt = TimelineEditor.applyMotionPreset(alt, vTrack.id, cl.id, MotionPreset.PAN_RIGHT_TO_LEFT)
                }
            }
        }
        return BeforeAfterComparison(
            sceneId = sceneId,
            beforeClipCount = existingScene.tracks.sumOf { it.clips.size },
            afterClipCount = alt.tracks.sumOf { it.clips.size },
            beforeDurationFrames = existingScene.durationFrames,
            afterDurationFrames = alt.durationFrames,
            summary = "Alternative version: Slide Right + Pan Right-to-Left on '${existingScene.title}'",
            beforeScene = existingScene,
            afterScene = alt,
        )
    }
}

/** Disk-backed checkpoint store for pause/resume and crash recovery during long productions. */
class ProductionCheckpointStore(private val rootDir: File) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        rootDir.mkdirs()
    }

    fun save(state: ProductionCheckpointState) {
        val file = File(rootDir, "checkpoint_${state.projectId}.json")
        file.writeText(json.encodeToString(state))
    }

    fun load(projectId: String): ProductionCheckpointState? {
        val file = File(rootDir, "checkpoint_$projectId.json")
        if (!file.isFile) return null
        return runCatching { json.decodeFromString<ProductionCheckpointState>(file.readText()) }.getOrNull()
    }

    fun clear(projectId: String) {
        File(rootDir, "checkpoint_$projectId.json").delete()
    }
}
