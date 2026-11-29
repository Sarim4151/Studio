package com.sarim.studio.editor

import com.sarim.studio.ai.DirectorPlanReview
import com.sarim.studio.ai.FactCheckStatus
import com.sarim.studio.ai.Phase2FailureClassifier
import com.sarim.studio.ai.Phase2Stage
import com.sarim.studio.ai.Phase2StageStatus
import com.sarim.studio.ai.Phase2WorkflowState
import com.sarim.studio.ai.PlanValidationReport
import com.sarim.studio.ai.ProductionClaimComposer
import com.sarim.studio.ai.ResearchRepository
import com.sarim.studio.ai.ResearchSource
import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Connects the deterministic project generator to source discovery, claim-evidence matching,
 * storyboard validation, and workflow state tracking.
 *
 * Research results are attached to the script and relevant narration beats, but are never
 * treated as proof or used to silently rewrite the user's claims. Human fact-check review
 * remains mandatory before a factual production is considered publishable.
 */
object ResearchAssistedProductionPipeline {
    data class Result(
        val project: StudioProject,
        val discoveredSources: Int,
        val linkedBeats: Int,
        val warnings: List<String>,
        val validation: PlanValidationReport = PlanValidationReport(emptyList()),
        val researchStatus: ResearchRepository.DiscoveryStatus =
            if (discoveredSources > 0) ResearchRepository.DiscoveryStatus.SUCCESS
            else ResearchRepository.DiscoveryStatus.EMPTY,
    )

    suspend fun prepare(
        project: StudioProject,
        brief: AutoMotionBrief,
        research: suspend (String, List<String>) -> ResearchRepository.DiscoveryResult =
            ResearchRepository::searchWithDiagnostics,
        preFetchedDiscovery: ResearchRepository.DiscoveryResult? = null,
    ): Result {
        val generated = withContext(Dispatchers.Default) {
            AutoMotionGraphicsGenerator.generateInto(project, brief)
        }
        val basePlan = requireNotNull(generated.directorPlan)
        val baseScript = requireNotNull(basePlan.script)
        val warnings = mutableListOf<String>()
        var researchStageStatus = Phase2StageStatus.COMPLETED
        var researchError: String? = null
        val discovery = preFetchedDiscovery ?: try {
            research(brief.topic, brief.keyPoints)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val classified = Phase2FailureClassifier.classify(error)
            researchStageStatus = if (classified.isRetryable) {
                Phase2StageStatus.FAILED_RETRYABLE
            } else {
                Phase2StageStatus.FAILED_PERMANENT
            }
            researchError = error.message ?: error.javaClass.simpleName
            ResearchRepository.DiscoveryResult(
                sources = emptyList(),
                warnings = listOf(
                    "Research discovery was unavailable (${error.javaClass.simpleName}). The script remains an unverified draft.",
                ),
                status = ResearchRepository.DiscoveryStatus.FAILED,
                providerAttempts = 1,
            )
        }
        if (discovery.status == ResearchRepository.DiscoveryStatus.FAILED && researchError == null) {
            researchStageStatus = Phase2StageStatus.FAILED_RETRYABLE
            researchError = discovery.warnings.firstOrNull() ?: "All research providers failed"
        }
        warnings += discovery.warnings
        val sources = discovery.sources
            .filter(ResearchRepository::isTrustedSource)
            .distinctBy(ResearchSource::sourceUrl)
            .take(12)
        if (sources.size < discovery.sources.size) {
            warnings += "Rejected ${discovery.sources.size - sources.size} untrusted or duplicate research source entries."
        }

        val linkedScript = ResearchRepository.linkSourcesToBeats(baseScript, sources)
        val composedClaims = ProductionClaimComposer.compose(
            generatedClaims = linkedScript.claims,
            narration = linkedScript.narration,
        )
        val researchedClaims = com.sarim.studio.ai.NarrationClaimExtractor.refineWithEvidence(
            ResearchRepository.attachEvidenceMatches(composedClaims, sources),
        )
        val researchedScript = linkedScript.copy(
            claims = researchedClaims,
            researchSources = sources,
            factCheckStatus = FactCheckStatus.NOT_REVIEWED,
            researchNotes = baseScript.researchNotes + when {
                sources.isEmpty() -> listOf("No usable research sources were discovered. Do not publish factual claims until independently researched and checked.")
                else -> listOf(
                    "Discovered ${sources.size} source leads. Beat links are keyword-relevance hints, not claim verification.",
                    "Review the original source pages, verify each factual claim, and add claim-level citations before publication.",
                )
            } + discovery.warnings,
        )
        val candidatePlan = basePlan.copy(script = researchedScript)
        val validation = DirectorPlanReview.validateStoryboard(candidatePlan)
        require(validation.isValid) {
            "Deterministic storyboard failed validation: ${validation.errors.take(5).joinToString("; ") { it.message }}"
        }
        val workflowState = Phase2WorkflowState(
            researchStatus = discovery.status.name,
            usedDeterministicFallback = true,
            lastValidationErrorCount = validation.errors.size,
            lastValidationWarningCount = validation.warnings.size,
        )
            .withStage(Phase2Stage.RESEARCH, researchStageStatus, attempts = discovery.providerAttempts.coerceAtLeast(1), lastError = researchError)
            .withStage(Phase2Stage.DIRECTOR_PLANNING, Phase2StageStatus.FALLBACK_COMPLETED, attempts = 1)
            .withStage(Phase2Stage.SCENE_ALIGNMENT, Phase2StageStatus.COMPLETED, attempts = 1)
            .withStage(Phase2Stage.EVIDENCE_LINKING, Phase2StageStatus.COMPLETED, attempts = 1)
            .withStage(Phase2Stage.STORYBOARD_VALIDATION, Phase2StageStatus.COMPLETED, attempts = 1)

        val updatedPlan = candidatePlan.copy(workflowState = workflowState)
        val updatedProject = generated.copy(
            directorPlan = updatedPlan,
            productionAuditNotes = (generated.productionAuditNotes + warnings +
                researchedScript.researchNotes.filter { it !in generated.productionAuditNotes })
                .distinct().takeLast(200),
        )
        val linked = researchedScript.narration.count { it.sourceUrls.isNotEmpty() }
        if (sources.isEmpty()) warnings += "Fact-check status remains NOT_REVIEWED."
        else warnings += "Research is attached, but all claims remain NOT_REVIEWED until human verification."
        return Result(
            project = updatedProject,
            discoveredSources = sources.size,
            linkedBeats = linked,
            warnings = warnings.distinct(),
            validation = validation,
            researchStatus = discovery.status,
        )
    }
}
