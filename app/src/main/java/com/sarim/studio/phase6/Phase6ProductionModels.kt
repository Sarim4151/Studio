package com.sarim.studio.phase6

import com.sarim.studio.editor.AiAutoEditPacing
import com.sarim.studio.editor.SceneModality
import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ProductionFormatGenre(val label: String, val defaultPacing: AiAutoEditPacing, val defaultColorLut: String) {
    DOCUMENTARY("Documentary", AiAutoEditPacing.BALANCED, "CINEMATIC"),
    EDUCATIONAL("Educational", AiAutoEditPacing.BALANCED, "COOL"),
    CINEMATIC("Cinematic Edit", AiAutoEditPacing.CINEMATIC, "TEAL_ORANGE"),
    STORYTELLING("Character Storytelling", AiAutoEditPacing.BALANCED, "MYTHIC_GOLD"),
    EXPLAINER("Scientific / Tech Explainer", AiAutoEditPacing.FAST, "ARCTIC_BLUE"),
    PROMOTIONAL("Promotional Video", AiAutoEditPacing.FAST, "VIVID"),
    SOCIAL_MEDIA("Social Media / Shorts", AiAutoEditPacing.FAST, "VIVID"),
    MUSIC_VIDEO("Music Video", AiAutoEditPacing.FAST, "CYBER_NEON"),
    GENERAL("General Purpose", AiAutoEditPacing.BALANCED, "NONE"),
}

@Serializable
enum class AutomationDegree(val label: String) {
    ASSISTED("Assisted (Plan + Manual Review)"),
    BALANCED("Balanced (Auto Assemble + Editable)"),
    FULL_AUTO("Full Auto (End-to-End Editable)"),
}

@Serializable
enum class AnimationIntensity(val label: String, val multiplier: Float) {
    SUBTLE("Subtle", 0.5f),
    MODERATE("Moderate", 1.0f),
    DYNAMIC("Dynamic", 1.5f),
}

@Serializable
enum class PreviewQualityPreset(val label: String, val maxWidth: Int) {
    DRAFT_360P("Draft (360p · Low RAM)", 640),
    BALANCED_540P("Balanced (540p)", 960),
    HIGH_720P("High (720p)", 1280),
}

@Serializable
data class AutoProductionConfig(
    val projectId: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String = "",
    val script: String = "",
    val storyboardNotes: List<String> = emptyList(),
    val genre: ProductionFormatGenre = ProductionFormatGenre.GENERAL,
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.LANDSCAPE_16_9,
    val targetPlatform: String = "YouTube",
    val framesPerSecond: Int = 24,
    val targetDurationSeconds: Int = 45,
    val pacing: AiAutoEditPacing = genre.defaultPacing,
    val visualStyle: String = "Clean modern",
    val language: String = "English",
    val includeSubtitles: Boolean = true,
    val includeNarration: Boolean = true,
    val animationIntensity: AnimationIntensity = AnimationIntensity.MODERATE,
    val includeMusicAndSfx: Boolean = true,
    val autoAcquireAssets: Boolean = false,
    val automationDegree: AutomationDegree = AutomationDegree.BALANCED,
    val lockedSceneIds: Set<String> = emptySet(),
    val lockedClipIds: Set<String> = emptySet(),
    val manuallyEditedClipIds: Set<String> = emptySet(),
    val previewQuality: PreviewQualityPreset = PreviewQualityPreset.BALANCED_540P,
) {
    init {
        require(title.isNotBlank()) { "Project title cannot be blank" }
        require(framesPerSecond in 12..60) { "FPS must be between 12 and 60" }
        require(targetDurationSeconds in 5..3600) { "Duration must be between 5s and 3600s" }
    }
}

@Serializable
enum class EvidenceConfidence { VERIFIED_METADATA, ESTIMATED_HEURISTIC, UNCERTAIN }

@Serializable
data class VideoShotBoundary(
    val startMs: Long,
    val endMs: Long,
    val visualActivityScore: Float,
    val confidence: EvidenceConfidence = EvidenceConfidence.ESTIMATED_HEURISTIC,
)

@Serializable
data class AnalyzedVideoAsset(
    val assetId: String,
    val title: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val isPortrait: Boolean,
    val hasAudio: Boolean,
    val qualityIssues: List<String> = emptyList(),
    val isDuplicate: Boolean = false,
    val shotBoundaries: List<VideoShotBoundary> = emptyList(),
    val syncPointsMs: List<Long> = emptyList(),
    val confidence: EvidenceConfidence = EvidenceConfidence.VERIFIED_METADATA,
    val evidenceNote: String = "",
)

@Serializable
data class AnalyzedImageAsset(
    val assetId: String,
    val title: String,
    val width: Int,
    val height: Int,
    val aspectRatio: Float,
    val detectedSubjects: List<String> = emptyList(),
    val qualityIssues: List<String> = emptyList(),
    val isDuplicate: Boolean = false,
    val confidence: EvidenceConfidence = EvidenceConfidence.ESTIMATED_HEURISTIC,
)

@Serializable
data class AudioSegmentInfo(
    val startMs: Long,
    val endMs: Long,
    val kind: String, // SPEECH, SILENCE, MUSIC_OR_SFX
    val rmsLevel: Float,
)

@Serializable
data class AnalyzedAudioAsset(
    val assetId: String,
    val title: String,
    val durationMs: Long,
    val hasSpeech: Boolean,
    val estimatedMusicOrSfx: Boolean,
    val segments: List<AudioSegmentInfo> = emptyList(),
    val transcriptSnippet: String = "",
    val confidence: EvidenceConfidence = EvidenceConfidence.ESTIMATED_HEURISTIC,
)

@Serializable
data class MediaAnalysisReport(
    val analyzedAtEpochMs: Long = System.currentTimeMillis(),
    val videos: List<AnalyzedVideoAsset> = emptyList(),
    val images: List<AnalyzedImageAsset> = emptyList(),
    val audio: List<AnalyzedAudioAsset> = emptyList(),
    val warnings: List<String> = emptyList(),
)

@Serializable
data class PlannedShotSpec(
    val shotId: String = UUID.randomUUID().toString(),
    val sceneId: String,
    val orderIndex: Int,
    val narrativePurpose: String,
    val narrationText: String,
    val visualDescription: String,
    val modality: SceneModality,
    val requiredSubjects: List<String> = emptyList(),
    val selectedAssetIds: List<String> = emptyList(),
    val missingAssetQueries: List<String> = emptyList(),
    val animationStrategy: String = "Camera pan + typography",
    val cameraMovement: String = "Slow Zoom In",
    val motionGraphicsOverlayIds: List<String> = emptyList(),
    val captionText: String = "",
    val transitionType: ClipTransitionType = ClipTransitionType.CROSS_DISSOLVE,
    val transitionDurationFrames: Int = 12,
    val lutPreset: String = "NONE",
    val sfxAssetId: String? = null,
    val durationSeconds: Float = 4f,
    val confidenceScore: Int = 80,
    val unresolvedDecisions: List<String> = emptyList(),
)

@Serializable
data class PlannedSceneSpec(
    val sceneId: String = UUID.randomUUID().toString(),
    val title: String,
    val purpose: String,
    val orderIndex: Int,
    val shots: List<PlannedShotSpec> = emptyList(),
    val musicAssetId: String? = null,
    val locked: Boolean = false,
) {
    val totalDurationSeconds: Float get() = shots.sumOf { it.durationSeconds.toDouble() }.toFloat()
}

@Serializable
data class DirectorEditPlan(
    val planId: String = UUID.randomUUID().toString(),
    val title: String,
    val genre: ProductionFormatGenre,
    val logline: String,
    val scenes: List<PlannedSceneSpec>,
    val usedGeminiBackend: Boolean = false,
    val warnings: List<String> = emptyList(),
)

data class EditPlanValidationResult(
    val valid: Boolean,
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)

@Serializable
enum class ProductionRunStatus {
    IDLE, ANALYZING, PLANNING, ASSEMBLING, PAUSED, COMPLETED, FAILED, CANCELLED
}

@Serializable
data class ProductionCheckpointState(
    val runId: String = UUID.randomUUID().toString(),
    val projectId: String,
    val status: ProductionRunStatus = ProductionRunStatus.IDLE,
    val completedSceneIds: Set<String> = emptySet(),
    val pendingSceneIds: List<String> = emptyList(),
    val currentSceneTitle: String = "",
    val currentShotIndex: Int = 0,
    val progressFraction: Float = 0f,
    val lastError: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

@Serializable
enum class RegenerationScope {
    FULL_SCENE, SINGLE_SHOT, NARRATION_ONLY, CAPTIONS_ONLY, ANIMATION_ONLY, FOOTAGE_ONLY
}

@Serializable
data class RefinementSuggestion(
    val id: String = UUID.randomUUID().toString(),
    val sceneId: String,
    val category: String,
    val description: String,
    val impactNote: String = "",
    val applied: Boolean = false,
)

data class BeforeAfterComparison(
    val sceneId: String,
    val beforeClipCount: Int,
    val afterClipCount: Int,
    val beforeDurationFrames: Int,
    val afterDurationFrames: Int,
    val summary: String,
    val beforeScene: StudioScene,
    val afterScene: StudioScene,
)

data class AutoProductionResult(
    val project: StudioProject,
    val analysisReport: MediaAnalysisReport,
    val editPlan: DirectorEditPlan,
    val checkpoint: ProductionCheckpointState,
    val missingAssetCount: Int,
    val statusMessage: String,
)
