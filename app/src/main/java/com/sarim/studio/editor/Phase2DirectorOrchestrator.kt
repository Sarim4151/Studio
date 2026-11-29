package com.sarim.studio.editor

import com.sarim.studio.ai.BoundedRetryPolicy
import com.sarim.studio.ai.DirectorModelProvider
import com.sarim.studio.ai.DirectorPlan
import com.sarim.studio.ai.DirectorPlanOrchestrator
import com.sarim.studio.ai.DirectorPlanReview
import com.sarim.studio.ai.DirectorProductionTools
import com.sarim.studio.ai.FactCheckStatus
import com.sarim.studio.ai.Phase2FailureClassifier
import com.sarim.studio.ai.Phase2RetryExecutor
import com.sarim.studio.ai.Phase2Stage
import com.sarim.studio.ai.Phase2StageStatus
import com.sarim.studio.ai.Phase2WorkflowState
import com.sarim.studio.ai.PlanValidationReport
import com.sarim.studio.ai.ProductionBrief
import com.sarim.studio.ai.ProductionClaimComposer
import com.sarim.studio.ai.ResearchContext
import com.sarim.studio.ai.ResearchRepository
import com.sarim.studio.ai.ResearchSource
import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * End-to-end Phase 2 orchestrator connecting:
 * 1. Research discovery (with checkpoint reuse & bounded retry)
 * 2. AI Director planning grounded in discovered research context (with bounded retry & deterministic fallback)
 * 3. Editable scene/beat/storyboard/action ID alignment
 * 4. Source-to-claim evidence linking and lexical evidence matching
 * 5. Storyboard contract validation
 * 6. Audit-note and workflow-checkpoint persistence
 */
object Phase2DirectorOrchestrator {
    data class Result(
        val project: StudioProject,
        val plan: DirectorPlan,
        val validation: PlanValidationReport,
        val researchStatus: ResearchRepository.DiscoveryStatus,
        val discoveredSources: Int,
        val linkedBeats: Int,
        val usedDeterministicFallback: Boolean,
        val warnings: List<String>,
        val statusMessage: String,
    )

    suspend fun orchestrate(
        project: StudioProject,
        brief: ProductionBrief,
        provider: DirectorModelProvider?,
        research: suspend (String, List<String>) -> ResearchRepository.DiscoveryResult =
            ResearchRepository::searchWithDiagnostics,
        retryPolicy: BoundedRetryPolicy = BoundedRetryPolicy(maxAttempts = 2, initialDelayMs = 150L, maxDelayMs = 600L),
        delayFn: suspend (Long) -> Unit = { delay(it) },
        onProgress: (String) -> Unit = {},
    ): Result {
        val warnings = mutableListOf<String>()
        var workflowState = project.directorPlan?.workflowState ?: Phase2WorkflowState()

        // Stage 1: Research discovery (reuse completed checkpoint for identical brief to avoid duplicate work)
        val reusableSources = findReusableResearchSources(project.directorPlan, brief)
        val discovery: ResearchRepository.DiscoveryResult
        val researchStageStatus: Phase2StageStatus
        val researchAttempts: Int
        var researchError: String? = null

        if (reusableSources != null) {
            discovery = ResearchRepository.DiscoveryResult(
                sources = reusableSources,
                warnings = emptyList(),
                status = ResearchRepository.DiscoveryStatus.SUCCESS,
                providerAttempts = 0,
            )
            researchStageStatus = Phase2StageStatus.COMPLETED
            researchAttempts = 0
        } else {
            onProgress("Researching free open-access sources…")
            val researchOutcome = Phase2RetryExecutor.execute(
                policy = retryPolicy,
                delayFn = delayFn,
            ) {
                research(brief.topic, brief.keyPoints)
            }
            researchAttempts = researchOutcome.attempts
            if (researchOutcome.succeeded && researchOutcome.value != null) {
                discovery = researchOutcome.value
                researchStageStatus = when (discovery.status) {
                    ResearchRepository.DiscoveryStatus.FAILED -> Phase2StageStatus.FAILED_RETRYABLE
                    else -> Phase2StageStatus.COMPLETED
                }
                if (discovery.status == ResearchRepository.DiscoveryStatus.FAILED) {
                    researchError = discovery.warnings.firstOrNull() ?: "All research providers failed"
                }
            } else {
                val err = researchOutcome.lastError
                val classified = researchOutcome.classification
                researchError = err?.message ?: err?.javaClass?.simpleName ?: "Research provider unavailable"
                researchStageStatus = if (classified?.isRetryable == true) {
                    Phase2StageStatus.FAILED_RETRYABLE
                } else {
                    Phase2StageStatus.FAILED_PERMANENT
                }
                discovery = ResearchRepository.DiscoveryResult(
                    sources = emptyList(),
                    warnings = listOf(
                        "Research discovery failed after $researchAttempts attempt(s) (${err?.javaClass?.simpleName ?: "provider unavailable"}).",
                    ),
                    status = ResearchRepository.DiscoveryStatus.FAILED,
                    providerAttempts = researchAttempts,
                )
            }
        }

        warnings += discovery.warnings
        val trustedSources = discovery.sources
            .filter(ResearchRepository::isTrustedSource)
            .distinctBy(ResearchSource::sourceUrl)
            .take(12)
        if (trustedSources.size < discovery.sources.size) {
            warnings += "Rejected ${discovery.sources.size - trustedSources.size} untrusted or duplicate research source entries."
        }
        val effectiveResearchStatus = when {
            trustedSources.isEmpty() && discovery.status == ResearchRepository.DiscoveryStatus.SUCCESS ->
                ResearchRepository.DiscoveryStatus.EMPTY
            else -> discovery.status
        }
        if (brief.factualResearchRequired && trustedSources.isEmpty()) {
            warnings += "Factual research was requested, but no trusted source leads were retrieved; all claims remain NOT_REVIEWED."
        }
        val normalizedDiscovery = discovery.copy(
            sources = trustedSources,
            status = effectiveResearchStatus,
        )
        workflowState = workflowState
            .copy(researchStatus = effectiveResearchStatus.name)
            .withStage(
                stage = Phase2Stage.RESEARCH,
                status = researchStageStatus,
                attempts = researchAttempts,
                lastError = researchError,
            )

        val researchContext = ResearchContext(
            sources = trustedSources,
            warnings = discovery.warnings,
            status = effectiveResearchStatus,
        )

        // Stage 2: Director planning (passes researchContext INTO the director provider)
        if (provider == null) {
            return runDeterministicFallback(
                project = project,
                brief = brief,
                discovery = normalizedDiscovery,
                workflowState = workflowState,
                warnings = warnings,
                fallbackReason = "No AI Director provider was configured; deterministic research-assisted fallback was used.",
                directorAttempts = 0,
            )
        }

        onProgress("Generating research-informed director plan with ${provider.providerName}…")
        val planOutcome = Phase2RetryExecutor.execute(
            policy = retryPolicy,
            delayFn = delayFn,
        ) {
            DirectorPlanOrchestrator.createDraft(provider, brief, researchContext)
        }

        if (!planOutcome.succeeded || planOutcome.value == null) {
            val err = planOutcome.lastError
            val failureDetail = err?.message ?: err?.javaClass?.simpleName ?: "Unknown error"
            val directorFailureStatus = if (planOutcome.classification?.isRetryable == true) {
                Phase2StageStatus.FAILED_RETRYABLE
            } else {
                Phase2StageStatus.FAILED_PERMANENT
            }
            workflowState = workflowState.withStage(
                stage = Phase2Stage.DIRECTOR_PLANNING,
                status = directorFailureStatus,
                attempts = planOutcome.attempts,
                lastError = failureDetail,
            )
            return runDeterministicFallback(
                project = project,
                brief = brief,
                discovery = normalizedDiscovery,
                workflowState = workflowState,
                warnings = warnings,
                fallbackReason = "AI Director provider failed after ${planOutcome.attempts} attempt(s) (${err?.javaClass?.simpleName ?: "Error"}: ${failureDetail.take(180)}); deterministic director fallback was used. All factual claims remain NOT_REVIEWED.",
                directorAttempts = planOutcome.attempts,
            )
        }

        val modelPlan = planOutcome.value
        workflowState = workflowState.withStage(
            stage = Phase2Stage.DIRECTOR_PLANNING,
            status = Phase2StageStatus.COMPLETED,
            attempts = planOutcome.attempts,
        )

        // Stage 3: Scene, beat, storyboard, and action ID alignment
        onProgress("Aligning editable scenes, storyboard, and actions…")
        return try {
            val generated = withContext(Dispatchers.Default) {
                AutoMotionGraphicsGenerator.generateInto(
                    project,
                    AutoMotionBrief(
                        topic = brief.topic,
                        keyPoints = brief.keyPoints,
                        durationSeconds = brief.targetDurationSeconds,
                        directorStoryboard = modelPlan.storyboard,
                    ),
                )
            }
            val generatedScript = requireNotNull(generated.directorPlan?.script)
            val rawModelScript = modelPlan.script ?: generatedScript
            val alignedBeats = rawModelScript.narration.mapIndexed { index, beat ->
                val sceneIndex = (index.toLong() * generated.scenes.size /
                    rawModelScript.narration.size.coerceAtLeast(1)).toInt()
                    .coerceIn(0, generated.scenes.lastIndex)
                beat.copy(sceneId = generated.scenes[sceneIndex].id)
            }
            val alignedScript = rawModelScript.copy(narration = alignedBeats)

            // Build storyboard aligned 1-to-1 with generated StudioScene IDs and covering every beat
            val fallbackStoryboard = requireNotNull(generated.directorPlan).storyboard
            val sceneIdMap = linkedMapOf<String, String>()
            val beatsBySceneId = alignedBeats.groupBy { it.sceneId }

            val alignedStoryboard = fallbackStoryboard.mapIndexed { index, fallback ->
                val sourceStoryboardScene = if (modelPlan.storyboard.isEmpty()) {
                    fallback
                } else {
                    val sourceIndex = (index.toLong() * modelPlan.storyboard.size /
                        fallbackStoryboard.size.coerceAtLeast(1)).toInt()
                        .coerceIn(0, modelPlan.storyboard.lastIndex)
                    modelPlan.storyboard[sourceIndex]
                }
                val scene = generated.scenes[index]
                if (modelPlan.storyboard.isNotEmpty()) {
                    sceneIdMap.putIfAbsent(sourceStoryboardScene.id, scene.id)
                }
                val seconds = scene.durationFrames.toFloat() / generated.framesPerSecond
                val assignedBeatIds = beatsBySceneId[scene.id].orEmpty().map { it.id }
                val shots = if (sourceStoryboardScene.shots.isEmpty()) {
                    fallback.shots
                } else {
                    sourceStoryboardScene.shots.mapIndexed { shotIndex, shot ->
                        shot.copy(
                            id = "${scene.id}-shot-${shotIndex + 1}",
                            durationSeconds = seconds / sourceStoryboardScene.shots.size,
                        )
                    }
                }
                sourceStoryboardScene.copy(
                    id = scene.id,
                    narrationBeatIds = assignedBeatIds,
                    shots = shots,
                )
            }

            // Remap director action targetId / parametersJson.sceneId from model storyboard IDs to real StudioScene IDs
            val remappedActions = DirectorProductionTools.remapActionSceneIds(
                actions = modelPlan.actions,
                sceneIdMap = sceneIdMap,
            )
            workflowState = workflowState.withStage(
                stage = Phase2Stage.SCENE_ALIGNMENT,
                status = Phase2StageStatus.COMPLETED,
                attempts = 1,
            )

            // Stage 4: Evidence linking & claim-evidence matching
            onProgress("Linking research evidence leads to claims and narration beats…")
            val beatLinkedScript = ResearchRepository.linkSourcesToBeats(alignedScript, trustedSources)
            val composedClaims = ProductionClaimComposer.compose(
                generatedClaims = generatedScript.claims,
                narration = beatLinkedScript.narration,
                modelExtractedClaims = rawModelScript.claims,
            )
            val evidenceClaims = com.sarim.studio.ai.NarrationClaimExtractor.refineWithEvidence(
                ResearchRepository.attachEvidenceMatches(composedClaims, trustedSources),
            )
            val linkedScript = beatLinkedScript.copy(
                researchSources = trustedSources,
                claims = evidenceClaims,
                factCheckStatus = FactCheckStatus.NOT_REVIEWED,
                researchNotes = (rawModelScript.researchNotes + listOfNotNull(
                    "Research results are source leads only. Each factual claim requires human review against the original source.",
                    "User key points and narration assertions are tracked as separate review candidates with factual/speculation/interpretation classification.",
                    if (trustedSources.isEmpty()) "No research leads were retrieved; the generated script remains NOT_REVIEWED." else null,
                ) + discovery.warnings).distinct().take(50),
            )
            workflowState = workflowState.withStage(
                stage = Phase2Stage.EVIDENCE_LINKING,
                status = Phase2StageStatus.COMPLETED,
                attempts = 1,
            )

            // Stage 5: Storyboard & plan validation
            val candidatePlan = modelPlan.copy(
                brief = brief,
                script = linkedScript,
                storyboard = alignedStoryboard,
                actions = remappedActions,
            )
            val validation = DirectorPlanReview.validateStoryboard(candidatePlan)
            if (!validation.isValid) {
                val validationErrorSummary = validation.errors.take(5).joinToString("; ") { it.message }
                workflowState = workflowState
                    .copy(
                        lastValidationErrorCount = validation.errors.size,
                        lastValidationWarningCount = validation.warnings.size,
                    )
                    .withStage(
                        stage = Phase2Stage.STORYBOARD_VALIDATION,
                        status = Phase2StageStatus.FAILED_PERMANENT,
                        attempts = 1,
                        lastError = validationErrorSummary,
                    )
                return runDeterministicFallback(
                    project = project,
                    brief = brief,
                    discovery = normalizedDiscovery,
                    workflowState = workflowState,
                    warnings = warnings,
                    fallbackReason = "Aligned AI storyboard failed validation ($validationErrorSummary); deterministic fallback was used.",
                    directorAttempts = planOutcome.attempts,
                )
            }

            workflowState = workflowState
                .copy(
                    usedDeterministicFallback = false,
                    lastValidationErrorCount = 0,
                    lastValidationWarningCount = validation.warnings.size,
                )
                .withStage(
                    stage = Phase2Stage.STORYBOARD_VALIDATION,
                    status = Phase2StageStatus.COMPLETED,
                    attempts = 1,
                )

            val finalPlan = candidatePlan.copy(workflowState = workflowState)
            val auditNotes = (generated.productionAuditNotes + warnings + linkedScript.researchNotes)
                .distinct()
                .takeLast(200)
            val baseFinalProject = generated.copy(
                directorPlan = finalPlan,
                productionAuditNotes = auditNotes,
            )
            val finalProject = baseFinalProject.copy(
                assetRequirements = ManualAssetAcquisitionEngine.buildMissingRequirements(baseFinalProject),
            )
            val linkedBeatCount = linkedScript.narration.count { it.sourceUrls.isNotEmpty() }
            val statusMessage = "AI director draft created · ${linkedScript.narration.size} beats · ${trustedSources.size} research leads · NOT REVIEWED"
            Result(
                project = finalProject,
                plan = finalPlan,
                validation = validation,
                researchStatus = effectiveResearchStatus,
                discoveredSources = trustedSources.size,
                linkedBeats = linkedBeatCount,
                usedDeterministicFallback = false,
                warnings = warnings.distinct(),
                statusMessage = statusMessage,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val classified = Phase2FailureClassifier.classify(error)
            workflowState = workflowState.withStage(
                stage = Phase2Stage.SCENE_ALIGNMENT,
                status = if (classified.isRetryable) Phase2StageStatus.FAILED_RETRYABLE else Phase2StageStatus.FAILED_PERMANENT,
                attempts = 1,
                lastError = error.message ?: error.javaClass.simpleName,
            )
            runDeterministicFallback(
                project = project,
                brief = brief,
                discovery = normalizedDiscovery,
                workflowState = workflowState,
                warnings = warnings,
                fallbackReason = "AI plan alignment failed (${error.javaClass.simpleName}: ${error.message?.take(180) ?: "unknown"}); deterministic fallback was used.",
                directorAttempts = planOutcome.attempts,
            )
        }
    }

    private suspend fun runDeterministicFallback(
        project: StudioProject,
        brief: ProductionBrief,
        discovery: ResearchRepository.DiscoveryResult,
        workflowState: Phase2WorkflowState,
        warnings: MutableList<String>,
        fallbackReason: String,
        directorAttempts: Int,
    ): Result {
        warnings += fallbackReason
        val fallback = ResearchAssistedProductionPipeline.prepare(
            project = project,
            brief = AutoMotionBrief(
                topic = brief.topic,
                keyPoints = brief.keyPoints,
                durationSeconds = brief.targetDurationSeconds,
            ),
            preFetchedDiscovery = discovery,
        )
        val mergedState = workflowState
            .copy(
                researchStatus = discovery.status.name,
                usedDeterministicFallback = true,
                lastValidationErrorCount = fallback.validation.errors.size,
                lastValidationWarningCount = fallback.validation.warnings.size,
            )
            .withStage(
                stage = Phase2Stage.DIRECTOR_PLANNING,
                status = Phase2StageStatus.FALLBACK_COMPLETED,
                attempts = directorAttempts.coerceAtLeast(1),
                lastError = fallbackReason,
            )
            .withStage(Phase2Stage.SCENE_ALIGNMENT, Phase2StageStatus.COMPLETED, attempts = 1)
            .withStage(Phase2Stage.EVIDENCE_LINKING, Phase2StageStatus.COMPLETED, attempts = 1)
            .withStage(Phase2Stage.STORYBOARD_VALIDATION, Phase2StageStatus.COMPLETED, attempts = 1)

        val updatedPlan = requireNotNull(fallback.project.directorPlan).copy(
            brief = brief,
            workflowState = mergedState,
        )
        val combinedWarnings = (warnings + fallback.warnings).distinct()
        val updatedProject = fallback.project.copy(
            directorPlan = updatedPlan,
            productionAuditNotes = (fallback.project.productionAuditNotes + fallbackReason)
                .distinct()
                .takeLast(200),
        )
        val statusMessage = "AI unavailable · deterministic draft created · ${fallback.discoveredSources} research leads · NOT REVIEWED"
        return Result(
            project = updatedProject,
            plan = updatedPlan,
            validation = fallback.validation,
            researchStatus = discovery.status,
            discoveredSources = fallback.discoveredSources,
            linkedBeats = fallback.linkedBeats,
            usedDeterministicFallback = true,
            warnings = combinedWarnings,
            statusMessage = statusMessage,
        )
    }

    private fun findReusableResearchSources(
        existingPlan: DirectorPlan?,
        brief: ProductionBrief,
    ): List<ResearchSource>? {
        if (existingPlan == null) return null
        if (existingPlan.workflowState.statusOf(Phase2Stage.RESEARCH) != Phase2StageStatus.COMPLETED) return null
        val sameTopic = existingPlan.brief.topic.trim().equals(brief.topic.trim(), ignoreCase = true)
        val samePoints = existingPlan.brief.keyPoints.map { it.trim().lowercase() } ==
            brief.keyPoints.map { it.trim().lowercase() }
        if (!sameTopic || !samePoints) return null
        val trusted = existingPlan.script?.researchSources.orEmpty()
            .filter(ResearchRepository::isTrustedSource)
            .distinctBy(ResearchSource::sourceUrl)
        return trusted.takeIf { it.isNotEmpty() }
    }
}
