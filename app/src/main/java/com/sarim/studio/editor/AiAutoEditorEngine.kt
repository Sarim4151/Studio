package com.sarim.studio.editor

import com.sarim.studio.model.AiEditDecision
import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.AudioClipMixSettings
import com.sarim.studio.model.ClipColorGrade
import com.sarim.studio.model.ClipTransition
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.SceneImage
import com.sarim.studio.model.SceneImageFit
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import java.util.UUID

enum class AiAutoEditPacing(val label: String, val clipSeconds: Float) {
    FAST("Fast", 2.5f),
    BALANCED("Balanced", 4.5f),
    CINEMATIC("Cinematic", 7.0f),
}

data class AiAutoEditConfig(
    val topic: String,
    val script: String = "",
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.LANDSCAPE_16_9,
    val targetDurationSeconds: Int = 30,
    val pacing: AiAutoEditPacing = AiAutoEditPacing.BALANCED,
    val colorPreset: String = "CINEMATIC",
    val transitionType: ClipTransitionType = ClipTransitionType.CROSS_DISSOLVE,
    val includeTitles: Boolean = true,
    val includeCaptions: Boolean = true,
    val includeAudioSync: Boolean = true,
)

/**
 * Editable, undoable AI Automatic Editing engine.
 * Applies real TimelineEditor mutations (tracks, clips, trims, transitions, titles, captions,
 * color grades, motion presets, and synced audio) and records each decision so the user can
 * inspect, modify, undo, or regenerate individual AI editing choices.
 */
object AiAutoEditorEngine {
    private val colorVariants = listOf("CINEMATIC", "VIVID", "WARM", "COOL", "NOIR", "NONE")
    private val transitionVariants = listOf(
        ClipTransitionType.CROSS_DISSOLVE,
        ClipTransitionType.FADE_BLACK,
        ClipTransitionType.WIPE_LEFT,
        ClipTransitionType.SLIDE_LEFT,
        ClipTransitionType.ZOOM_DISSOLVE,
    )
    private val motionVariants = listOf(
        MotionPreset.ZOOM_IN,
        MotionPreset.PAN_LEFT_TO_RIGHT,
        MotionPreset.ZOOM_OUT,
        MotionPreset.PAN_RIGHT_TO_LEFT,
    )

    fun assembleEditableEdit(
        project: StudioProject,
        availableAssets: List<AssetRecord>,
        uriResolver: (AssetRecord) -> String,
        config: AiAutoEditConfig,
    ): StudioProject {
        val fps = project.framesPerSecond.coerceAtLeast(1)
        val totalTargetFrames = (config.targetDurationSeconds.coerceIn(5, 600) * fps)
        var updatedProject = TimelineEditor.setProjectAspectRatio(project, config.aspectRatio)
        val baseScene = updatedProject.scenes.firstOrNull()
            ?: return updatedProject

        var scene = baseScene.copy(durationFrames = maxOf(baseScene.durationFrames, totalTargetFrames))
        val decisions = mutableListOf<AiEditDecision>()

        // Ensure Video, Image, Text, and Audio tracks + layers exist
        fun ensureLayerAndTrack(name: String, layerKind: LayerKind, trackKind: TimelineTrackKind): Pair<String, String> {
            val existingTrack = scene.tracks.firstOrNull { it.kind == trackKind }
            val existingLayer = scene.layers.firstOrNull { it.kind == layerKind }
            val layerId = existingLayer?.id ?: UUID.randomUUID().toString().also { id ->
                scene = TimelineEditor.addLayer(scene, StudioLayer(id = id, name = name, kind = layerKind))
            }
            val trackId = existingTrack?.id ?: UUID.randomUUID().toString().also { id ->
                scene = TimelineEditor.addTrack(scene, TimelineTrack(id = id, name = name, kind = trackKind))
            }
            return layerId to trackId
        }

        val (videoLayerId, videoTrackId) = ensureLayerAndTrack("AI Video", LayerKind.VIDEO, TimelineTrackKind.VIDEO)
        val (imageLayerId, imageTrackId) = ensureLayerAndTrack("AI Overlays", LayerKind.IMAGE, TimelineTrackKind.IMAGE)
        val (textLayerId, textTrackId) = ensureLayerAndTrack("AI Titles & Captions", LayerKind.TEXT, TimelineTrackKind.TEXT)
        val (audioLayerId, audioTrackId) = ensureLayerAndTrack("AI Audio", LayerKind.AUDIO, TimelineTrackKind.AUDIO)

        val validAssets = availableAssets.filter { !it.validationStatus.equals("FAILED", ignoreCase = true) }
        val visualAssets = (validAssets.filter { it.type == AssetType.VIDEO } +
            validAssets.filter { it.type == AssetType.IMAGE })
        val audioAssets = validAssets.filter { it.type == AssetType.AUDIO }

        val clipFrames = (config.pacing.clipSeconds * fps).toInt().coerceIn(fps, totalTargetFrames)
        var cursorFrame = 0

        // 1. Sequence visual clips with pacing, transitions, color grading, and motion presets
        visualAssets.forEachIndexed { index, asset ->
            if (cursorFrame >= totalTargetFrames) return@forEachIndexed
            val remaining = totalTargetFrames - cursorFrame
            val sourceFrames = if (asset.durationMs > 0L) ((asset.durationMs * fps) / 1000L).toInt().coerceAtLeast(fps) else clipFrames
            val duration = minOf(clipFrames, remaining, if (asset.type == AssetType.VIDEO) sourceFrames else clipFrames)
                .coerceAtLeast(1)
            val decisionId = UUID.randomUUID().toString()
            val clipId = UUID.randomUUID().toString()
            val transition = if (index == 0) {
                ClipTransition(ClipTransitionType.FADE_BLACK, durationFrames = minOf(12, duration / 2))
            } else {
                ClipTransition(config.transitionType, durationFrames = minOf(12, duration / 2))
            }
            val colorGrade = ClipColorGrade(preset = config.colorPreset)
            if (asset.type == AssetType.VIDEO) {
                val clip = TimelineClip(
                    id = clipId,
                    layerId = videoLayerId,
                    startFrame = cursorFrame,
                    durationFrames = duration,
                    sourceUri = uriResolver(asset),
                    sourceMimeType = asset.mimeType,
                    sourceDurationMs = asset.durationMs.takeIf { it > 0L },
                    sourceWidth = asset.imageWidth.takeIf { it > 0 },
                    sourceHeight = asset.imageHeight.takeIf { it > 0 },
                    assetId = asset.id,
                    colorGrade = colorGrade,
                    transitionIn = transition,
                    aiDecisionId = decisionId,
                )
                scene = TimelineEditor.insertClip(scene, videoTrackId, clip)
                decisions += AiEditDecision(
                    id = decisionId,
                    category = "VIDEO_CLIP",
                    summary = "Placed video '${asset.title}' (${duration / fps}s, ${config.colorPreset}, ${transition.type.name})",
                    sceneId = scene.id,
                    trackId = videoTrackId,
                    clipId = clipId,
                )
            } else {
                val clip = TimelineClip(
                    id = clipId,
                    layerId = imageLayerId,
                    startFrame = cursorFrame,
                    durationFrames = duration,
                    sourceUri = uriResolver(asset),
                    sourceMimeType = asset.mimeType,
                    sourceWidth = asset.imageWidth.takeIf { it > 0 },
                    sourceHeight = asset.imageHeight.takeIf { it > 0 },
                    assetId = asset.id,
                    colorGrade = colorGrade,
                    transitionIn = transition,
                    aiDecisionId = decisionId,
                )
                scene = TimelineEditor.insertClip(scene, imageTrackId, clip)
                scene = TimelineEditor.applyMotionPreset(scene, imageTrackId, clipId, motionVariants[index % motionVariants.size])
                val sceneImage = SceneImage(
                    assetId = asset.id,
                    layerId = imageLayerId,
                    textureRelativePath = asset.relativePath,
                    x = 0f,
                    y = 0f,
                    width = 1f,
                    height = 1f,
                    startFrame = cursorFrame,
                    endFrameExclusive = cursorFrame + duration,
                    fit = SceneImageFit.COVER,
                    timelineClipId = clipId,
                )
                scene = scene.copy(images = scene.images + sceneImage)
                decisions += AiEditDecision(
                    id = decisionId,
                    category = "IMAGE_CLIP",
                    summary = "Placed image '${asset.title}' with ${motionVariants[index % motionVariants.size].name} (${duration / fps}s)",
                    sceneId = scene.id,
                    trackId = imageTrackId,
                    clipId = clipId,
                )
            }
            cursorFrame += duration
        }

        // 2. Add opening title / lower third
        val titleText = config.topic.trim().ifBlank { updatedProject.title }
        if (config.includeTitles && titleText.isNotBlank()) {
            val titleDecisionId = UUID.randomUUID().toString()
            val titleDuration = minOf(fps * 4, totalTargetFrames)
            val beforeIds = scene.tracks.first { it.id == textTrackId }.clips.map { it.id }.toSet()
            scene = TimelineEditor.addLowerThird(
                scene = scene,
                trackId = textTrackId,
                layerId = textLayerId,
                titleText = titleText,
                startFrame = 0,
                durationFrames = titleDuration,
                aiDecisionId = titleDecisionId,
            )
            val addedClipId = scene.tracks.first { it.id == textTrackId }.clips.firstOrNull { it.id !in beforeIds }?.id
            decisions += AiEditDecision(
                id = titleDecisionId,
                category = "TITLE",
                summary = "Added opening lower-third title '$titleText'",
                sceneId = scene.id,
                trackId = textTrackId,
                clipId = addedClipId,
            )
        }

        // 3. Add timed captions from script or topic
        if (config.includeCaptions) {
            val lines = config.script.split(Regex("[.!?\\n]+"))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .ifEmpty { listOf(titleText) }
            val slotFrames = (totalTargetFrames / lines.size.coerceAtLeast(1)).coerceAtLeast(fps)
            lines.take(12).forEachIndexed { idx, line ->
                val start = idx * slotFrames
                if (start >= totalTargetFrames) return@forEachIndexed
                val dur = minOf(slotFrames, totalTargetFrames - start).coerceAtLeast(1)
                val capDecisionId = UUID.randomUUID().toString()
                val beforeIds = scene.tracks.first { it.id == textTrackId }.clips.map { it.id }.toSet()
                scene = TimelineEditor.addCaption(
                    scene = scene,
                    trackId = textTrackId,
                    layerId = textLayerId,
                    captionText = line.take(72),
                    startFrame = start,
                    durationFrames = dur,
                    aiDecisionId = capDecisionId,
                )
                val addedClipId = scene.tracks.first { it.id == textTrackId }.clips.firstOrNull { it.id !in beforeIds }?.id
                decisions += AiEditDecision(
                    id = capDecisionId,
                    category = "CAPTION",
                    summary = "Synced caption #${idx + 1}: '${line.take(36)}'",
                    sceneId = scene.id,
                    trackId = textTrackId,
                    clipId = addedClipId,
                )
            }
        }

        // 4. Sync background music / voiceover audio with smooth fades
        if (config.includeAudioSync && audioAssets.isNotEmpty()) {
            val audio = audioAssets.first()
            val audioDecisionId = UUID.randomUUID().toString()
            val audioClipId = UUID.randomUUID().toString()
            val duckedVolume = if (config.includeCaptions) 0.5f else 0.85f
            val audioClip = TimelineClip(
                id = audioClipId,
                layerId = audioLayerId,
                startFrame = 0,
                durationFrames = totalTargetFrames,
                sourceUri = uriResolver(audio),
                sourceMimeType = audio.mimeType,
                sourceDurationMs = audio.durationMs.takeIf { it > 0L },
                assetId = audio.id,
                audioMix = AudioClipMixSettings(
                    volume = duckedVolume,
                    fadeInFrames = minOf(fps, totalTargetFrames / 4),
                    fadeOutFrames = minOf(fps, totalTargetFrames / 4),
                ),
                aiDecisionId = audioDecisionId,
            )
            scene = TimelineEditor.insertClip(scene, audioTrackId, audioClip)
            decisions += AiEditDecision(
                id = audioDecisionId,
                category = "AUDIO",
                summary = "Synced audio '${audio.title}' (vol ${(duckedVolume * 100).toInt()}%, fade in/out)",
                sceneId = scene.id,
                trackId = audioTrackId,
                clipId = audioClipId,
            )
        }

        val updatedScenes = updatedProject.scenes.mapIndexed { idx, s -> if (idx == 0) scene else s }
        val finalDuration = updatedScenes.sumOf { it.durationFrames }
        return updatedProject.copy(
            durationFrames = finalDuration,
            scenes = updatedScenes,
            aiEditDecisions = updatedProject.aiEditDecisions + decisions,
            productionAuditNotes = updatedProject.productionAuditNotes +
                "AI Auto-Edit applied ${decisions.size} editable decision(s) (${config.pacing.label} pacing, ${config.aspectRatio.label}).",
        )
    }

    /** Undoes one specific AI editing decision without discarding the user's other edits. */
    fun undoDecision(project: StudioProject, decisionId: String): StudioProject {
        val decision = project.aiEditDecisions.firstOrNull { it.id == decisionId && it.applied }
            ?: return project
        val updatedScenes = project.scenes.map { scene ->
            if (scene.id != decision.sceneId) scene
            else if (decision.trackId != null && decision.clipId != null) {
                val track = scene.tracks.firstOrNull { it.id == decision.trackId }
                if (track != null && !track.locked && track.clips.any { it.id == decision.clipId }) {
                    TimelineEditor.deleteClip(scene, decision.trackId, decision.clipId)
                } else scene
            } else scene
        }
        val updatedDecisions = project.aiEditDecisions.map {
            if (it.id == decisionId) it.copy(applied = false, summary = "${it.summary} [Undone]") else it
        }
        return project.copy(scenes = updatedScenes, aiEditDecisions = updatedDecisions)
    }

    /** Regenerates a single clip-level AI decision by cycling its transition, color grade, and motion preset. */
    fun regenerateDecision(project: StudioProject, decisionId: String, variantIndex: Int): StudioProject {
        val decision = project.aiEditDecisions.firstOrNull { it.id == decisionId && it.applied }
            ?: return project
        val trackId = decision.trackId ?: return project
        val clipId = decision.clipId ?: return project
        val safeIdx = variantIndex.coerceAtLeast(0)
        val nextColor = colorVariants[safeIdx % colorVariants.size]
        val nextTransition = transitionVariants[safeIdx % transitionVariants.size]
        val nextMotion = motionVariants[safeIdx % motionVariants.size]
        val updatedScenes = project.scenes.map { scene ->
            if (scene.id != decision.sceneId) scene else {
                val track = scene.tracks.firstOrNull { it.id == trackId }
                if (track == null || track.locked || track.clips.none { it.id == clipId }) scene else {
                    var s = TimelineEditor.setClipColorGrade(scene, trackId, clipId, ClipColorGrade(preset = nextColor))
                    s = TimelineEditor.setClipTransitionIn(s, trackId, clipId, ClipTransition(nextTransition, 12))
                    if (track.kind == TimelineTrackKind.IMAGE) {
                        s = TimelineEditor.applyMotionPreset(s, trackId, clipId, nextMotion)
                    }
                    s
                }
            }
        }
        val updatedDecisions = project.aiEditDecisions.map {
            if (it.id == decisionId) {
                it.copy(summary = "Regenerated (${nextColor}, ${nextTransition.name})")
            } else it
        }
        return project.copy(scenes = updatedScenes, aiEditDecisions = updatedDecisions)
    }
}
