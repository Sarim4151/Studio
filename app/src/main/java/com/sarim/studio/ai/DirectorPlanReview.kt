package com.sarim.studio.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

enum class ValidationSeverity { ERROR, WARNING }

data class PlanValidationIssue(
    val severity: ValidationSeverity,
    val code: String,
    val message: String,
    val targetId: String? = null,
)

data class PlanValidationReport(
    val issues: List<PlanValidationIssue>,
) {
    val errors: List<PlanValidationIssue> get() = issues.filter { it.severity == ValidationSeverity.ERROR }
    val warnings: List<PlanValidationIssue> get() = issues.filter { it.severity == ValidationSeverity.WARNING }
    val isValid: Boolean get() = errors.isEmpty()
}

/** Pure review operations. A plan can be edited/reviewed without ever executing model output. */
object DirectorPlanReview {
    /** Attach an explicit source citation; candidate beat links are never promoted automatically. */
    fun attachClaimCitation(
        script: ProductionScript,
        claimId: String,
        sourceUrl: String,
        locator: String = "",
        stance: CitationStance = CitationStance.SUPPORTS,
    ): ProductionScript {
        require(sourceUrl.startsWith("https://", ignoreCase = true)) { "Citation URLs must use HTTPS" }
        val source = script.researchSources.firstOrNull { it.sourceUrl == sourceUrl }
            ?: throw IllegalArgumentException("Citation source is not in this project's research library")
        require(ResearchRepository.isTrustedSource(source)) {
            "Citation source must use a recognized HTTPS research provider"
        }
        require(script.claims.any { it.id == claimId }) { "Claim not found" }
        val claims = script.claims.map { claim ->
            if (claim.id != claimId) claim else {
                val updatedCitations = claim.citations.filterNot { it.sourceUrl == sourceUrl } +
                    ClaimCitation(sourceUrl, locator.trim().take(240), stance)
                val hasSupport = updatedCitations.any { it.stance == CitationStance.SUPPORTS }
                val hasContradiction = updatedCitations.any { it.stance == CitationStance.CONTRADICTS }
                val nextStatus = when {
                    hasSupport && hasContradiction -> ClaimReviewStatus.CONFLICTING_EVIDENCE
                    else -> ClaimReviewStatus.NOT_REVIEWED
                }
                claim.copy(
                    citations = updatedCitations,
                    reviewStatus = nextStatus,
                )
            }
        }
        return withClaimReviewStatus(script.copy(claims = claims))
    }

    fun removeClaimCitation(
        script: ProductionScript,
        claimId: String,
        sourceUrl: String,
    ): ProductionScript {
        require(script.claims.any { it.id == claimId }) { "Claim not found" }
        val claims = script.claims.map { claim ->
            if (claim.id != claimId) claim else {
                val remaining = claim.citations.filterNot { it.sourceUrl == sourceUrl }
                val nextStatus = when {
                    remaining.isEmpty() && claim.reviewStatus == ClaimReviewStatus.SUPPORTED ->
                        ClaimReviewStatus.NOT_REVIEWED
                    remaining.none { it.stance == CitationStance.SUPPORTS } &&
                        claim.reviewStatus == ClaimReviewStatus.SUPPORTED ->
                        ClaimReviewStatus.NOT_REVIEWED
                    else -> claim.reviewStatus
                }
                claim.copy(citations = remaining, reviewStatus = nextStatus)
            }
        }
        return withClaimReviewStatus(script.copy(claims = claims))
    }

    fun setClaimReviewStatus(
        script: ProductionScript,
        claimId: String,
        status: ClaimReviewStatus,
        reviewerNote: String = "",
    ): ProductionScript {
        val target = script.claims.firstOrNull { it.id == claimId }
            ?: throw IllegalArgumentException("Claim not found")
        if (status == ClaimReviewStatus.SUPPORTED) {
            require(target.citations.any { it.stance == CitationStance.SUPPORTS }) {
                "A claim needs at least one explicit supporting citation before it can be marked supported"
            }
            require(target.citations.none { it.stance == CitationStance.CONTRADICTS }) {
                "A claim with contradicting citations cannot be marked supported"
            }
        }
        val claims = script.claims.map { claim ->
            if (claim.id == claimId) claim.copy(
                reviewStatus = status,
                reviewerNote = reviewerNote.trim().take(1000),
            ) else claim
        }
        return withClaimReviewStatus(script.copy(claims = claims))
    }

    fun withClaimReviewStatus(script: ProductionScript): ProductionScript {
        val factualClaims = script.claims.filter { it.category == ClaimCategory.FACTUAL }
        val requiredClaims = if (factualClaims.isNotEmpty()) factualClaims else script.claims
        val status = when {
            script.claims.isEmpty() -> FactCheckStatus.NOT_REVIEWED
            script.claims.any {
                it.reviewStatus == ClaimReviewStatus.CONTRADICTED ||
                    it.reviewStatus == ClaimReviewStatus.CONFLICTING_EVIDENCE
            } -> FactCheckStatus.NEEDS_REVISION
            requiredClaims.all {
                it.reviewStatus == ClaimReviewStatus.SUPPORTED &&
                    it.citations.any { citation -> citation.stance == CitationStance.SUPPORTS } &&
                    it.citations.none { citation -> citation.stance == CitationStance.CONTRADICTS }
            } -> FactCheckStatus.REVIEWED
            script.claims.any {
                it.reviewStatus != ClaimReviewStatus.NOT_REVIEWED || it.citations.isNotEmpty()
            } -> FactCheckStatus.IN_PROGRESS
            else -> FactCheckStatus.NOT_REVIEWED
        }
        return script.copy(factCheckStatus = status)
    }

    fun approveAction(plan: DirectorPlan, actionId: String): DirectorPlan =
        updateAction(plan, actionId) { action ->
            require(action.status == DirectorActionStatus.PROPOSED) { "Only proposed actions can be approved" }
            action.copy(status = DirectorActionStatus.APPROVED)
        }

    fun rejectAction(plan: DirectorPlan, actionId: String): DirectorPlan =
        updateAction(plan, actionId) { action ->
            require(action.status == DirectorActionStatus.PROPOSED) { "Only proposed actions can be rejected" }
            action.copy(status = DirectorActionStatus.REJECTED)
        }

    /** Re-queues a retryable failed action for bounded retry without allowing infinite loops. */
    fun retryFailedAction(
        plan: DirectorPlan,
        actionId: String,
        maxAttempts: Int = 3,
    ): DirectorPlan {
        require(maxAttempts in 1..5) { "maxAttempts must be between 1 and 5" }
        return updateAction(plan, actionId) { action ->
            require(action.status == DirectorActionStatus.FAILED) { "Only failed actions can be retried" }
            require(action.lastErrorRetryable) { "Permanent action failures cannot be retried automatically" }
            require(action.attemptCount < maxAttempts) {
                "Action has reached the maximum retry limit ($maxAttempts attempts)"
            }
            action.copy(status = DirectorActionStatus.APPROVED)
        }
    }

    fun validate(plan: DirectorPlan): List<String> =
        validateReport(plan, requireStoryboard = false).errors.map(PlanValidationIssue::message)

    fun validateStoryboard(plan: DirectorPlan): PlanValidationReport =
        validateReport(plan, requireStoryboard = true)

    fun validateReport(
        plan: DirectorPlan,
        requireStoryboard: Boolean = false,
    ): PlanValidationReport {
        val issues = mutableListOf<PlanValidationIssue>()
        fun error(code: String, message: String, targetId: String? = null) {
            issues += PlanValidationIssue(ValidationSeverity.ERROR, code, message, targetId)
        }
        fun warning(code: String, message: String, targetId: String? = null) {
            issues += PlanValidationIssue(ValidationSeverity.WARNING, code, message, targetId)
        }

        if (plan.brief.topic.isBlank()) error("BRIEF_TOPIC_MISSING", "Production topic is missing")
        if (plan.brief.targetDurationSeconds !in 15..7200) {
            error("BRIEF_DURATION_OUT_OF_RANGE", "Target duration is outside supported limits")
        }

        val script = plan.script
        val storyboardSceneIds = plan.storyboard.map(StoryboardScene::id).toSet()
        if (script != null) {
            if (script.title.isBlank() || script.title.length > 160) {
                error("SCRIPT_TITLE_INVALID", "Script title is empty or too long")
            }
            if (script.logline.length > 1000) {
                error("SCRIPT_LOGLINE_TOO_LONG", "Script logline is too long")
            }
            if (script.researchNotes.size > 50 || script.researchNotes.any { it.length > 1000 }) {
                error("RESEARCH_NOTES_LIMIT", "Script research notes exceed the supported limits")
            }
            if (script.researchSources.size > 50 || script.researchSources.any {
                it.title.isBlank() || it.title.length > 300 || it.sourceUrl.length > 2048 ||
                    it.snippet.length > 1000 || it.excerpt.length > 10_000 ||
                    !ResearchRepository.isTrustedSource(it)
            }) {
                error("RESEARCH_SOURCE_UNTRUSTED", "Script research sources contain an untrusted URL or exceed the supported limits")
            }
            if (script.researchSources.map(ResearchSource::sourceUrl).distinct().size != script.researchSources.size) {
                error("RESEARCH_SOURCE_DUPLICATE", "Script contains duplicate research source URLs")
            }
            if (script.claims.size > 224) {
                error("CLAIM_LIMIT_EXCEEDED", "Script contains too many tracked claims")
            }
            if (script.narration.isEmpty()) {
                error("SCRIPT_NO_BEATS", "Script has no narration beats")
            }
            if (script.estimatedDurationSeconds !in 1..7200) {
                error("SCRIPT_DURATION_OUT_OF_RANGE", "Script duration is outside supported limits")
            }
            val sourceUrls = script.researchSources.map(ResearchSource::sourceUrl).toSet()
            script.narration.forEachIndexed { index, beat ->
                if (beat.narrationText.isBlank() || beat.narrationText.length > 5000 || beat.id.isBlank() || beat.id.length > 128) {
                    error("BEAT_INVALID", "Narration beat ${index + 1} is empty or exceeds the supported limits", beat.id)
                }
                if (beat.sourceUrls.size > 12 || beat.sourceUrls.any { it.length > 2048 }) {
                    error("BEAT_SOURCE_LIMIT", "Narration beat ${index + 1} has too many or oversized source links", beat.id)
                }
                if (beat.sourceUrls.any { it !in sourceUrls }) {
                    error("BEAT_SOURCE_UNTRUSTED", "Narration beat ${index + 1} references a source outside the trusted research library", beat.id)
                }
                if (beat.sourceUrls.distinct().size != beat.sourceUrls.size) {
                    error("BEAT_SOURCE_DUPLICATE", "Narration beat ${index + 1} contains duplicate source links", beat.id)
                }
                if (!beat.estimatedStartSeconds.isFinite() || beat.estimatedStartSeconds < 0f) {
                    error("BEAT_START_INVALID", "Narration beat ${index + 1} has an invalid start time", beat.id)
                }
                if (!beat.estimatedDurationSeconds.isFinite() || beat.estimatedDurationSeconds <= 0f) {
                    error("BEAT_DURATION_INVALID", "Narration beat ${index + 1} has an invalid duration", beat.id)
                }
                if (plan.storyboard.isNotEmpty() && beat.sceneId != null && beat.sceneId !in storyboardSceneIds) {
                    error("BEAT_SCENE_MISMATCH", "Narration beat ${index + 1} references a missing storyboard scene", beat.id)
                }
            }
            val duplicateClaimIds = script.claims.groupBy(ResearchClaim::id).filterValues { it.size > 1 }.keys
            if (duplicateClaimIds.isNotEmpty()) {
                error("CLAIM_DUPLICATE_ID", "Script contains duplicate claim IDs")
            }
            val duplicateBeatIds = script.narration.groupBy(ScriptBeat::id).filterValues { it.size > 1 }.keys
            if (duplicateBeatIds.isNotEmpty()) {
                error("BEAT_DUPLICATE_ID", "Script contains duplicate narration beat IDs")
            }
            val beatIds = script.narration.map(ScriptBeat::id).toSet()
            script.narration.forEachIndexed { index, beat ->
                if (beat.estimatedStartSeconds + beat.estimatedDurationSeconds > script.estimatedDurationSeconds + 1f) {
                    error("BEAT_EXCEEDS_DURATION", "Narration beat ${index + 1} extends beyond the estimated script duration", beat.id)
                }
            }
            script.claims.forEachIndexed { index, claim ->
                if (claim.text.isBlank() || claim.text.length > 1000 || claim.id.isBlank() || claim.id.length > 128) {
                    error("CLAIM_INVALID", "Research claim ${index + 1} is empty or too long", claim.id)
                }
                if (claim.citations.size > 20) {
                    error("CLAIM_CITATION_LIMIT", "Research claim ${index + 1} has too many citations", claim.id)
                }
                if (claim.evidenceMatches.size > 5) {
                    error("CLAIM_MATCH_LIMIT", "Research claim ${index + 1} has too many evidence matches", claim.id)
                }
                claim.evidenceMatches.forEach { match ->
                    if (match.sourceUrl.length > 2048 || match.sourceUrl !in sourceUrls ||
                        match.sourceTitle.isBlank() || match.sourceTitle.length > 300 ||
                        match.matchedTerms.size > 100 || match.missingTerms.size > 100 ||
                        match.matchedTerms.any { it.length > 100 } || match.missingTerms.any { it.length > 100 } ||
                        match.coveragePercent !in 0..100
                    ) {
                        error("CLAIM_MATCH_INVALID", "Research claim ${index + 1} has invalid evidence match metadata", claim.id)
                    }
                }
                if (claim.reviewerNote.length > 1000) {
                    error("CLAIM_NOTE_TOO_LONG", "Research claim ${index + 1} has an oversized reviewer note", claim.id)
                }
                if (claim.narrationBeatId != null && claim.narrationBeatId !in beatIds) {
                    error("CLAIM_MISSING_BEAT", "Research claim ${index + 1} references a missing narration beat", claim.id)
                }
                if (claim.reviewStatus == ClaimReviewStatus.SUPPORTED &&
                    claim.citations.none { it.stance == CitationStance.SUPPORTS }
                ) {
                    error("CLAIM_SUPPORTED_WITHOUT_CITATION", "Supported claim ${index + 1} has no explicit citation", claim.id)
                }
                if (claim.reviewStatus == ClaimReviewStatus.SUPPORTED &&
                    claim.citations.any { it.stance == CitationStance.CONTRADICTS }
                ) {
                    error("CLAIM_CONFLICTING_CITATIONS", "Supported claim ${index + 1} has a contradicting citation", claim.id)
                }
                claim.citations.forEach { citation ->
                    if (!citation.sourceUrl.startsWith("https://", true) || citation.sourceUrl !in sourceUrls) {
                        error("CLAIM_CITATION_UNTRUSTED", "Research claim ${index + 1} has a citation outside the project research library", claim.id)
                    }
                    if (citation.locator.length > 240) {
                        error("CLAIM_LOCATOR_TOO_LONG", "Research claim ${index + 1} has an oversized citation locator", claim.id)
                    }
                }
                if (claim.category == ClaimCategory.FACTUAL && claim.evidenceMatches.isEmpty() && claim.citations.isEmpty()) {
                    warning("CLAIM_UNLINKED_FACTUAL", "Factual claim ${index + 1} has no matched evidence leads or citations yet", claim.id)
                }
            }
            if (script.factCheckStatus == FactCheckStatus.REVIEWED &&
                (script.claims.isEmpty() || script.claims.any {
                    it.category == ClaimCategory.FACTUAL &&
                        (it.reviewStatus != ClaimReviewStatus.SUPPORTED ||
                            it.citations.none { c -> c.stance == CitationStance.SUPPORTS } ||
                            it.citations.any { c -> c.stance == CitationStance.CONTRADICTS })
                } || script.claims.any {
                    it.reviewStatus == ClaimReviewStatus.CONTRADICTED ||
                        it.reviewStatus == ClaimReviewStatus.CONFLICTING_EVIDENCE
                })
            ) {
                error("SCRIPT_REVIEWED_INVALID", "Script cannot be marked reviewed until every tracked claim is supported and cited")
            }
            if (script.claims.any { it.reviewStatus == ClaimReviewStatus.CONFLICTING_EVIDENCE }) {
                warning("SCRIPT_CONFLICTING_CLAIMS", "Script contains claims with conflicting evidence that require resolution")
            }
        }

        if (plan.script != null && plan.storyboard.isEmpty()) {
            if (requireStoryboard) {
                error("STORYBOARD_MISSING", "Storyboard is missing for a plan with a production script")
            } else {
                warning("STORYBOARD_MISSING", "Script has no storyboard scenes yet")
            }
        }

        if (plan.storyboard.size > 120) {
            error("STORYBOARD_TOO_MANY_SCENES", "Storyboard contains too many scenes")
        }
        val shotCount = plan.storyboard.sumOf { it.shots.size }
        if (shotCount > 600) {
            error("STORYBOARD_TOO_MANY_SHOTS", "Storyboard contains too many shots")
        }
        val duplicateSceneIds = plan.storyboard.groupBy(StoryboardScene::id).filterValues { it.size > 1 }.keys
        if (duplicateSceneIds.isNotEmpty()) {
            error("STORYBOARD_DUPLICATE_SCENE_IDS", "Storyboard contains duplicate scene IDs")
        }
        val duplicateShotIds = plan.storyboard.flatMap { it.shots }.groupBy(StoryboardShot::id)
            .filterValues { it.size > 1 }.keys
        if (duplicateShotIds.isNotEmpty()) {
            error("STORYBOARD_DUPLICATE_SHOT_IDS", "Storyboard contains duplicate shot IDs")
        }
        val validBeatIds = plan.script?.narration.orEmpty().map(ScriptBeat::id).toSet()
        plan.storyboard.forEachIndexed { sceneIndex, scene ->
            if (scene.title.isBlank() || scene.title.length > 120 || scene.id.isBlank() || scene.id.length > 128) {
                error("SCENE_INVALID", "Storyboard scene ${sceneIndex + 1} has an invalid title or ID", scene.id)
            }
            if (scene.purpose.isBlank() || scene.purpose.length > 1000) {
                error("SCENE_PURPOSE_INVALID", "Storyboard scene ${sceneIndex + 1} has an invalid purpose", scene.id)
            }
            if (scene.narrationBeatIds.size > 200) {
                error("SCENE_BEAT_LIMIT", "Storyboard scene ${sceneIndex + 1} references too many narration beats", scene.id)
            }
            if (scene.narrationBeatIds.distinct().size != scene.narrationBeatIds.size) {
                error("SCENE_DUPLICATE_BEAT_IDS", "Storyboard scene ${sceneIndex + 1} references duplicate narration beat IDs", scene.id)
            }
            if (plan.script != null && scene.narrationBeatIds.any { it !in validBeatIds }) {
                error("SCENE_MISSING_BEAT", "Storyboard scene ${sceneIndex + 1} references a missing narration beat", scene.id)
            }
            if (scene.shots.isEmpty()) {
                error("SCENE_NO_SHOTS", "Storyboard scene ${sceneIndex + 1} contains no shots", scene.id)
            }
            scene.shots.forEachIndexed { shotIndex, shot ->
                if (shot.description.isBlank() || shot.description.length > 1000 || shot.id.isBlank() || shot.id.length > 128) {
                    error("SHOT_INVALID", "Scene ${sceneIndex + 1}, shot ${shotIndex + 1} has an invalid description or ID", shot.id)
                }
                if (shot.visualElements.any { it.isBlank() }) {
                    error("SHOT_BLANK_VISUAL_ELEMENT", "Scene ${sceneIndex + 1}, shot ${shotIndex + 1} contains a blank visual element", shot.id)
                }
                if (shot.visualElements.size > 20 || shot.visualElements.any { it.length > 160 } ||
                    shot.cameraDirection.length > 120 || shot.transitionToNext.length > 80
                ) {
                    error("SHOT_METADATA_LIMIT", "Scene ${sceneIndex + 1}, shot ${shotIndex + 1} exceeds the visual metadata limits", shot.id)
                }
                if (!shot.durationSeconds.isFinite() || shot.durationSeconds <= 0f) {
                    error("SHOT_DURATION_INVALID", "Scene ${sceneIndex + 1}, shot ${shotIndex + 1} has invalid duration", shot.id)
                } else if (shot.durationSeconds < 0.5f || shot.durationSeconds > 120f) {
                    warning("SHOT_EXTREME_DURATION", "Scene ${sceneIndex + 1}, shot ${shotIndex + 1} has an unusual duration (${shot.durationSeconds}s)", shot.id)
                }
                if (shot.visualElements.isEmpty()) {
                    warning("SHOT_EMPTY_VISUAL_ELEMENTS", "Scene ${sceneIndex + 1}, shot ${shotIndex + 1} specifies no visual elements", shot.id)
                }
                if (shot.cameraDirection.isBlank()) {
                    warning("SHOT_BLANK_CAMERA", "Scene ${sceneIndex + 1}, shot ${shotIndex + 1} has a blank camera direction", shot.id)
                }
                if (shot.transitionToNext.isBlank()) {
                    warning("SHOT_BLANK_TRANSITION", "Scene ${sceneIndex + 1}, shot ${shotIndex + 1} has a blank transition", shot.id)
                }
            }
        }
        if (plan.script != null && plan.storyboard.isNotEmpty()) {
            val coveredBeatIds = plan.storyboard.flatMap(StoryboardScene::narrationBeatIds).toSet()
            val uncoveredBeatCount = plan.script.narration.count { it.id !in coveredBeatIds }
            if (uncoveredBeatCount > 0) {
                error("STORYBOARD_UNCOVERED_BEATS", "Storyboard leaves $uncoveredBeatCount narration beats without scene coverage")
            }
            val storyboardDuration = plan.storyboard.flatMap(StoryboardScene::shots)
                .sumOf { it.durationSeconds.toDouble() }
            val scriptDuration = plan.script.estimatedDurationSeconds.toDouble()
            val allowedDifference = maxOf(10.0, scriptDuration * 0.20)
            if (storyboardDuration.isFinite() && kotlin.math.abs(storyboardDuration - scriptDuration) > allowedDifference) {
                error("STORYBOARD_DURATION_DRIFT", "Storyboard shot duration differs substantially from estimated script duration")
            }
        }
        if (plan.actions.size > 100) {
            error("ACTION_LIMIT_EXCEEDED", "Plan contains too many actions")
        }
        val duplicateIds = plan.actions.groupBy(DirectorAction::id).filterValues { it.size > 1 }.keys
        if (duplicateIds.isNotEmpty()) {
            error("ACTION_DUPLICATE_ID", "Plan contains duplicate action IDs")
        }
        plan.actions.forEachIndexed { index, action ->
            if (action.id.isBlank() || action.id.length > 128 || (action.targetId?.length ?: 0) > 256) {
                error("ACTION_ID_INVALID", "Action ${index + 1} has an oversized identifier", action.id)
            }
            if (action.parametersJson.isBlank()) {
                error("ACTION_PARAMS_MISSING", "Action ${index + 1} has no parameter payload", action.id)
            } else if (action.parametersJson.length > 16_384 ||
                runCatching { Json.parseToJsonElement(action.parametersJson).jsonObject }.isFailure
            ) {
                error("ACTION_PARAMS_INVALID", "Action ${index + 1} has an invalid or oversized JSON object payload", action.id)
            }
            if (action.rationale.isBlank() || action.rationale.length > 500) {
                error("ACTION_RATIONALE_INVALID", "Action ${index + 1} has an invalid rationale", action.id)
            }
        }

        return PlanValidationReport(issues)
    }

    private fun updateAction(
        plan: DirectorPlan,
        actionId: String,
        update: (DirectorAction) -> DirectorAction,
    ): DirectorPlan {
        require(plan.actions.any { it.id == actionId }) { "Action not found" }
        return plan.copy(actions = plan.actions.map { if (it.id == actionId) update(it) else it })
    }
}
