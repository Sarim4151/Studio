package com.sarim.studio.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** Pure review operations. A plan can be edited/reviewed without ever executing model output. */
object DirectorPlanReview {
    /** Attach an explicit source citation; candidate beat links are never promoted automatically. */
    fun attachClaimCitation(
        script: ProductionScript,
        claimId: String,
        sourceUrl: String,
        locator: String = "",
    ): ProductionScript {
        require(sourceUrl.startsWith("https://", ignoreCase = true)) { "Citation URLs must use HTTPS" }
        val source = script.researchSources.firstOrNull { it.sourceUrl == sourceUrl }
            ?: throw IllegalArgumentException("Citation source is not in this project's research library")
        require(ResearchRepository.isTrustedSource(source)) {
            "Citation source must use a recognized HTTPS research provider"
        }
        require(script.claims.any { it.id == claimId }) { "Claim not found" }
        val claims = script.claims.map { claim ->
            if (claim.id != claimId) claim else claim.copy(
                citations = (claim.citations.filterNot { it.sourceUrl == sourceUrl } +
                    ClaimCitation(sourceUrl, locator.trim().take(240))),
                reviewStatus = ClaimReviewStatus.NOT_REVIEWED,
            )
        }
        return withClaimReviewStatus(script.copy(claims = claims))
    }

    fun setClaimReviewStatus(
        script: ProductionScript,
        claimId: String,
        status: ClaimReviewStatus,
        reviewerNote: String = "",
    ): ProductionScript {
        require(script.claims.any { it.id == claimId }) { "Claim not found" }
        if (status == ClaimReviewStatus.SUPPORTED) {
            require(script.claims.first { it.id == claimId }.citations.isNotEmpty()) {
                "A claim needs at least one explicit citation before it can be marked supported"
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
        val status = when {
            script.claims.isEmpty() -> FactCheckStatus.NOT_REVIEWED
            script.claims.any { it.reviewStatus == ClaimReviewStatus.CONTRADICTED } -> FactCheckStatus.NEEDS_REVISION
            script.claims.all {
                it.reviewStatus == ClaimReviewStatus.SUPPORTED && it.citations.isNotEmpty()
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

    fun validate(plan: DirectorPlan): List<String> = buildList {
        if (plan.brief.topic.isBlank()) add("Production topic is missing")
        if (plan.brief.targetDurationSeconds !in 15..7200) add("Target duration is outside supported limits")
        val script = plan.script
        if (script != null) {
            if (script.title.isBlank() || script.title.length > 160) add("Script title is empty or too long")
            if (script.logline.length > 1000) add("Script logline is too long")
            if (script.researchNotes.size > 50 || script.researchNotes.any { it.length > 1000 }) add("Script research notes exceed the supported limits")
            if (script.researchSources.size > 50 || script.researchSources.any {
                it.title.isBlank() || it.title.length > 300 || it.sourceUrl.length > 2048 ||
                    it.snippet.length > 1000 || it.excerpt.length > 10_000 ||
                    !ResearchRepository.isTrustedSource(it)
            }) add("Script research sources contain an untrusted URL or exceed the supported limits")
            if (script.researchSources.map(ResearchSource::sourceUrl).distinct().size != script.researchSources.size) {
                add("Script contains duplicate research source URLs")
            }
            if (script.claims.size > 224) add("Script contains too many tracked claims")
            if (script.narration.isEmpty()) add("Script has no narration beats")
            if (script.estimatedDurationSeconds !in 1..7200) add("Script duration is outside supported limits")
            val sourceUrls = script.researchSources.map(ResearchSource::sourceUrl).toSet()
            script.narration.forEachIndexed { index, beat ->
                if (beat.narrationText.isBlank() || beat.narrationText.length > 5000 || beat.id.isBlank() || beat.id.length > 128) {
                    add("Narration beat ${index + 1} is empty or exceeds the supported limits")
                }
                if (beat.sourceUrls.size > 12 || beat.sourceUrls.any { it.length > 2048 }) {
                    add("Narration beat ${index + 1} has too many or oversized source links")
                }
                if (beat.sourceUrls.any { it !in sourceUrls }) {
                    add("Narration beat ${index + 1} references a source outside the trusted research library")
                }
                if (beat.sourceUrls.distinct().size != beat.sourceUrls.size) {
                    add("Narration beat ${index + 1} contains duplicate source links")
                }
                if (!beat.estimatedStartSeconds.isFinite() || beat.estimatedStartSeconds < 0f) {
                    add("Narration beat ${index + 1} has an invalid start time")
                }
                if (!beat.estimatedDurationSeconds.isFinite() || beat.estimatedDurationSeconds <= 0f) {
                    add("Narration beat ${index + 1} has an invalid duration")
                }
            }
            val duplicateClaimIds = script.claims.groupBy(ResearchClaim::id).filterValues { it.size > 1 }.keys
            if (duplicateClaimIds.isNotEmpty()) add("Script contains duplicate claim IDs")
            val duplicateBeatIds = script.narration.groupBy(ScriptBeat::id).filterValues { it.size > 1 }.keys
            if (duplicateBeatIds.isNotEmpty()) add("Script contains duplicate narration beat IDs")
            val beatIds = script.narration.map(ScriptBeat::id).toSet()
            script.narration.forEachIndexed { index, beat ->
                if (beat.estimatedStartSeconds + beat.estimatedDurationSeconds > script.estimatedDurationSeconds + 1f) {
                    add("Narration beat ${index + 1} extends beyond the estimated script duration")
                }
            }
            script.claims.forEachIndexed { index, claim ->
                if (claim.text.isBlank() || claim.text.length > 1000 || claim.id.isBlank() || claim.id.length > 128) add("Research claim ${index + 1} is empty or too long")
                if (claim.citations.size > 20) add("Research claim ${index + 1} has too many citations")
                if (claim.evidenceMatches.size > 5) add("Research claim ${index + 1} has too many evidence matches")
                claim.evidenceMatches.forEach { match ->
                    if (match.sourceUrl.length > 2048 || match.sourceUrl !in sourceUrls || match.sourceTitle.isBlank() || match.sourceTitle.length > 300 || match.matchedTerms.size > 100 || match.missingTerms.size > 100 || match.matchedTerms.any { it.length > 100 } || match.missingTerms.any { it.length > 100 } || match.coveragePercent !in 0..100) add("Research claim ${index + 1} has invalid evidence match metadata")
                }
                if (claim.reviewerNote.length > 1000) add("Research claim ${index + 1} has an oversized reviewer note")
                if (claim.narrationBeatId != null && claim.narrationBeatId !in beatIds) {
                    add("Research claim ${index + 1} references a missing narration beat")
                }
                if (claim.reviewStatus == ClaimReviewStatus.SUPPORTED && claim.citations.isEmpty()) {
                    add("Supported claim ${index + 1} has no explicit citation")
                }
                claim.citations.forEach { citation ->
                    if (!citation.sourceUrl.startsWith("https://", true) || citation.sourceUrl !in sourceUrls) {
                        add("Research claim ${index + 1} has a citation outside the project research library")
                    }
                    if (citation.locator.length > 240) add("Research claim ${index + 1} has an oversized citation locator")
                }
            }
            if (script.factCheckStatus == FactCheckStatus.REVIEWED &&
                (script.claims.isEmpty() || script.claims.any {
                    it.reviewStatus != ClaimReviewStatus.SUPPORTED || it.citations.isEmpty()
                })
            ) add("Script cannot be marked reviewed until every tracked claim is supported and cited")
        }
        if (plan.storyboard.size > 120) add("Storyboard contains too many scenes")
        val shotCount = plan.storyboard.sumOf { it.shots.size }
        if (shotCount > 600) add("Storyboard contains too many shots")
        val duplicateSceneIds = plan.storyboard.groupBy(StoryboardScene::id).filterValues { it.size > 1 }.keys
        if (duplicateSceneIds.isNotEmpty()) add("Storyboard contains duplicate scene IDs")
        val duplicateShotIds = plan.storyboard.flatMap { it.shots }.groupBy(StoryboardShot::id)
            .filterValues { it.size > 1 }.keys
        if (duplicateShotIds.isNotEmpty()) add("Storyboard contains duplicate shot IDs")
        val validBeatIds = plan.script?.narration.orEmpty().map(ScriptBeat::id).toSet()
        plan.storyboard.forEachIndexed { sceneIndex, scene ->
            if (scene.title.isBlank() || scene.title.length > 120 || scene.id.isBlank() || scene.id.length > 128) add("Storyboard scene ${sceneIndex + 1} has an invalid title or ID")
            if (scene.purpose.isBlank() || scene.purpose.length > 1000) add("Storyboard scene ${sceneIndex + 1} has an invalid purpose")
            if (scene.narrationBeatIds.size > 200) add("Storyboard scene ${sceneIndex + 1} references too many narration beats")
            if (plan.script != null && scene.narrationBeatIds.any { it !in validBeatIds }) {
                add("Storyboard scene ${sceneIndex + 1} references a missing narration beat")
            }
            if (scene.shots.isEmpty()) add("Storyboard scene ${sceneIndex + 1} contains no shots")
            scene.shots.forEachIndexed { shotIndex, shot ->
                if (shot.description.isBlank() || shot.description.length > 1000 || shot.id.isBlank() || shot.id.length > 128) {
                    add("Scene ${sceneIndex + 1}, shot ${shotIndex + 1} has an invalid description or ID")
                }
                if (shot.visualElements.size > 20 || shot.visualElements.any { it.length > 160 } ||
                    shot.cameraDirection.length > 120 || shot.transitionToNext.length > 80
                ) add("Scene ${sceneIndex + 1}, shot ${shotIndex + 1} exceeds the visual metadata limits")
                if (!shot.durationSeconds.isFinite() || shot.durationSeconds <= 0f) {
                    add("Scene ${sceneIndex + 1}, shot ${shotIndex + 1} has invalid duration")
                }
            }
        }
        if (plan.script != null && plan.storyboard.isNotEmpty()) {
            val coveredBeatIds = plan.storyboard.flatMap(StoryboardScene::narrationBeatIds).toSet()
            val uncoveredBeatCount = plan.script.narration.count { it.id !in coveredBeatIds }
            if (uncoveredBeatCount > 0) add("Storyboard leaves ${uncoveredBeatCount} narration beats without scene coverage")
            val storyboardDuration = plan.storyboard.flatMap(StoryboardScene::shots)
                .sumOf { it.durationSeconds.toDouble() }
            val scriptDuration = plan.script.estimatedDurationSeconds.toDouble()
            val allowedDifference = maxOf(10.0, scriptDuration * 0.20)
            if (storyboardDuration.isFinite() && kotlin.math.abs(storyboardDuration - scriptDuration) > allowedDifference) {
                add("Storyboard shot duration differs substantially from estimated script duration")
            }
        }
        if (plan.actions.size > 100) add("Plan contains too many actions")
        val duplicateIds = plan.actions.groupBy(DirectorAction::id).filterValues { it.size > 1 }.keys
        if (duplicateIds.isNotEmpty()) add("Plan contains duplicate action IDs")
        plan.actions.forEachIndexed { index, action ->
            if (action.id.isBlank() || action.id.length > 128 || (action.targetId?.length ?: 0) > 256) {
                add("Action ${index + 1} has an oversized identifier")
            }
            if (action.parametersJson.isBlank()) add("Action ${index + 1} has no parameter payload")
            else if (action.parametersJson.length > 16_384 ||
                runCatching { Json.parseToJsonElement(action.parametersJson).jsonObject }.isFailure
            ) add("Action ${index + 1} has an invalid or oversized JSON object payload")
            if (action.rationale.isBlank() || action.rationale.length > 500) add("Action ${index + 1} has an invalid rationale")
        }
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
