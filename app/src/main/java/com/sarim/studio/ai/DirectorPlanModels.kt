package com.sarim.studio.ai

import kotlinx.serialization.Serializable
import java.util.UUID

/** Persistable production brief used by the future AI director and manual workflow alike. */
@Serializable
data class ProductionBrief(
    val topic: String,
    val audience: String = "General audience",
    val targetDurationSeconds: Int = 600,
    val language: String = "English",
    val tone: String = "Clear, engaging documentary",
    val visualDirection: String = "Cinematic 2D motion graphics",
    val factualResearchRequired: Boolean = true,
    val keyPoints: List<String> = emptyList(),
) {
    init {
        require(topic.isNotBlank() && topic.length <= 240) { "Enter a topic of 240 characters or fewer" }
        require(targetDurationSeconds in 15..7200) { "Duration must be between 15 seconds and 2 hours" }
        require(audience.isNotBlank() && audience.length <= 120) { "Audience must be 1–120 characters" }
        require(language.isNotBlank() && language.length <= 64) { "Language must be 1–64 characters" }
        require(tone.isNotBlank() && tone.length <= 160) { "Tone must be 1–160 characters" }
        require(visualDirection.isNotBlank() && visualDirection.length <= 240) {
            "Visual direction must be 1–240 characters"
        }
        require(keyPoints.size <= 24) { "Use no more than 24 key points" }
        require(keyPoints.all { it.isNotBlank() }) { "Key points cannot be blank" }
        require(keyPoints.none { it.length > 180 }) { "Each key point must be 180 characters or fewer" }
    }
}

@Serializable
data class ProductionScript(
    val title: String,
    val logline: String,
    val narration: List<ScriptBeat>,
    val estimatedDurationSeconds: Int,
    val researchNotes: List<String> = emptyList(),
    val factCheckStatus: FactCheckStatus = FactCheckStatus.NOT_REVIEWED,
    val researchSources: List<ResearchSource> = emptyList(),
    /** User-supplied factual assertions tracked separately from narration prose. */
    val claims: List<ResearchClaim> = emptyList(),
)

@Serializable
data class ResearchSource(
    val title: String,
    val sourceUrl: String,
    val provider: String,
    val snippet: String = "",
    val publishedYear: Int? = null,
    val doi: String? = null,
    /** Bounded excerpt retrieved from the source provider; never treated as a full paper. */
    val excerpt: String = "",
    val retrievedAtEpochMs: Long? = null,
)

@Serializable
data class ScriptBeat(
    val id: String = UUID.randomUUID().toString(),
    val narrationText: String,
    val estimatedStartSeconds: Float,
    val estimatedDurationSeconds: Float,
    val sceneId: String? = null,
    /** Research discovery leads relevant by text overlap; these do not prove a claim. */
    val sourceUrls: List<String> = emptyList(),
)

@Serializable
data class StoryboardScene(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val purpose: String,
    val narrationBeatIds: List<String> = emptyList(),
    val shots: List<StoryboardShot> = emptyList(),
)

@Serializable
data class StoryboardShot(
    val id: String = UUID.randomUUID().toString(),
    val description: String,
    val visualElements: List<String> = emptyList(),
    val cameraDirection: String = "Static",
    val durationSeconds: Float,
    val transitionToNext: String = "Cut",
)

@Serializable
enum class ClaimReviewStatus {
    NOT_REVIEWED,
    SUPPORTED,
    CONTRADICTED,
    INSUFFICIENT_EVIDENCE,
    CONFLICTING_EVIDENCE,
}

@Serializable
enum class ResearchClaimOrigin { USER_KEY_POINT, NARRATION_BEAT }

@Serializable
enum class ClaimCategory { FACTUAL, SPECULATION, INTERPRETATION }

@Serializable
enum class CitationStance { SUPPORTS, CONTRADICTS, CONTEXT }

@Serializable
data class ClaimCitation(
    val sourceUrl: String,
    /** Optional page, section, table, or short quotation locator entered by the reviewer. */
    val locator: String = "",
    val stance: CitationStance = CitationStance.SUPPORTS,
)

@Serializable
data class ResearchClaim(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val narrationBeatId: String? = null,
    /** Explicit citations selected by a human; beat source leads are not citations. */
    val citations: List<ClaimCitation> = emptyList(),
    val reviewStatus: ClaimReviewStatus = ClaimReviewStatus.NOT_REVIEWED,
    val reviewerNote: String = "",
    val origin: ResearchClaimOrigin = ResearchClaimOrigin.USER_KEY_POINT,
    /** Automated lexical evidence candidates; never a fact-check verdict. */
    val evidenceMatches: List<ClaimEvidenceMatch> = emptyList(),
    /** Distinguishes factual assertions from speculative or interpretive narration. */
    val category: ClaimCategory = ClaimCategory.FACTUAL,
    /** 0-100 heuristic confidence for category assignment; never a factual truth score. */
    val classificationConfidence: Int = 50,
    /** True when classification cues are weak or mixed and require human inspection. */
    val classificationUncertain: Boolean = false,
    /** Transparent explanation of why this category/uncertainty was assigned. */
    val classificationRationale: String = "",
)

@Serializable
data class ClaimEvidenceMatch(
    val sourceUrl: String,
    val sourceTitle: String,
    val matchedTerms: List<String>,
    val missingTerms: List<String>,
    val coveragePercent: Int,
)

@Serializable
enum class FactCheckStatus { NOT_REVIEWED, IN_PROGRESS, NEEDS_REVISION, REVIEWED }

@Serializable
enum class DirectorActionType {
    SEARCH_ASSETS, IMPORT_ASSET, CREATE_SCENE, ADD_LAYER, ADD_TRACK, ADD_CLIP,
    SET_KEYFRAME, SET_CAMERA, CREATE_NARRATION, SET_AUDIO, SET_EFFECT, BUILD_RENDER_PLAN
}

@Serializable
enum class DirectorActionStatus { PROPOSED, APPROVED, RUNNING, SUCCEEDED, FAILED, REJECTED }

@Serializable
data class DirectorAction(
    val id: String = UUID.randomUUID().toString(),
    val type: DirectorActionType,
    val targetId: String? = null,
    val parametersJson: String,
    val rationale: String,
    val status: DirectorActionStatus = DirectorActionStatus.PROPOSED,
    val requiresApproval: Boolean = false,
    val errorMessage: String? = null,
    val attemptCount: Int = 0,
    val executedAtEpochMs: Long? = null,
    val resultSummary: String? = null,
    val createdEntityId: String? = null,
    val lastErrorRetryable: Boolean = false,
)

@Serializable
enum class Phase2Stage {
    RESEARCH,
    DIRECTOR_PLANNING,
    SCENE_ALIGNMENT,
    EVIDENCE_LINKING,
    STORYBOARD_VALIDATION,
    ACTION_EXECUTION,
}

@Serializable
enum class Phase2StageStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED_RETRYABLE,
    FAILED_PERMANENT,
    FALLBACK_COMPLETED,
}

@Serializable
data class Phase2StageRecord(
    val stage: Phase2Stage,
    val status: Phase2StageStatus = Phase2StageStatus.PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class Phase2WorkflowState(
    val stages: List<Phase2StageRecord> = emptyList(),
    val researchStatus: String? = null,
    val usedDeterministicFallback: Boolean = false,
    val completedActionIds: List<String> = emptyList(),
    val lastValidationErrorCount: Int = 0,
    val lastValidationWarningCount: Int = 0,
) {
    fun statusOf(stage: Phase2Stage): Phase2StageStatus =
        stages.firstOrNull { it.stage == stage }?.status ?: Phase2StageStatus.PENDING

    fun withStage(
        stage: Phase2Stage,
        status: Phase2StageStatus,
        attempts: Int = (stages.firstOrNull { it.stage == stage }?.attempts ?: 0),
        lastError: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Phase2WorkflowState {
        val record = Phase2StageRecord(
            stage = stage,
            status = status,
            attempts = attempts.coerceAtLeast(0),
            lastError = lastError?.take(500),
            updatedAtEpochMs = nowMs,
        )
        return copy(stages = stages.filterNot { it.stage == stage } + record)
    }
}

/** AI output is a proposal. Execution is delegated to validated app tools, not arbitrary generated code. */
@Serializable
data class DirectorPlan(
    val id: String = UUID.randomUUID().toString(),
    val brief: ProductionBrief,
    val script: ProductionScript? = null,
    val storyboard: List<StoryboardScene> = emptyList(),
    val actions: List<DirectorAction> = emptyList(),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val workflowState: Phase2WorkflowState = Phase2WorkflowState(),
)
