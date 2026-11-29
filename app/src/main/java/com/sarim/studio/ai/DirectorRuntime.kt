package com.sarim.studio.ai

import kotlinx.coroutines.CancellationException

/**
 * Bounded, trusted research context passed from ResearchRepository into DirectorModelProvider
 * so the director can ground script, scene, and storyboard decisions in discovered leads.
 */
data class ResearchContext(
    val sources: List<ResearchSource> = emptyList(),
    val warnings: List<String> = emptyList(),
    val status: ResearchRepository.DiscoveryStatus = ResearchRepository.DiscoveryStatus.EMPTY,
) {
    val hasSources: Boolean get() = sources.isNotEmpty()
}

/**
 * Provider boundary for genuine language-model planning.
 *
 * Implementations may use an on-device model or an explicitly configured remote provider.
 * The core app never assumes a paid API, silently uploads a brief, or executes model output.
 */
interface DirectorModelProvider {
    val providerName: String
    suspend fun createPlan(brief: ProductionBrief): DirectorPlan
    suspend fun createPlan(
        brief: ProductionBrief,
        researchContext: ResearchContext,
    ): DirectorPlan = createPlan(brief)
}

/**
 * Converts untrusted model output into a review-only draft. Model-supplied approval,
 * execution, citation, or verification states are discarded; every proposed action
 * requires a separate user approval.
 */
object DirectorPlanOrchestrator {
    suspend fun createDraft(
        provider: DirectorModelProvider,
        brief: ProductionBrief,
        researchContext: ResearchContext = ResearchContext(),
    ): DirectorPlan {
        val raw = provider.createPlan(brief, researchContext)
        require(raw.actions.size <= 100) { "Director proposed too many actions" }
        require(raw.actions.all { it.parametersJson.length <= 16_384 && it.rationale.length <= 500 }) {
            "Director action payload or rationale exceeds the allowed size"
        }
        require(raw.storyboard.sumOf { it.shots.size } <= 600) { "Director storyboard contains too many shots" }
        require(raw.script?.narration.orEmpty().size <= 200) { "Director script contains too many narration beats" }
        require(raw.storyboard.size <= 120) { "Director storyboard contains too many scenes" }
        require(raw.script?.narration.orEmpty().sumOf { it.narrationText.length } <= 200_000) {
            "Director script exceeds the text limit"
        }
        val sanitizedScript = raw.script?.let { script ->
            val trustedUrls = researchContext.sources
                .filter(ResearchRepository::isTrustedSource)
                .map(ResearchSource::sourceUrl)
                .toSet()
            script.copy(
                factCheckStatus = FactCheckStatus.NOT_REVIEWED,
                researchSources = researchContext.sources.filter(ResearchRepository::isTrustedSource).take(12),
                narration = script.narration.map { beat ->
                    beat.copy(sourceUrls = beat.sourceUrls.filter { it in trustedUrls }.distinct().take(12))
                },
                claims = script.claims.map { claim ->
                    claim.copy(
                        citations = emptyList(),
                        reviewStatus = ClaimReviewStatus.NOT_REVIEWED,
                        reviewerNote = "",
                        evidenceMatches = emptyList(),
                        category = NarrationClaimExtractor.classifyClaimCategory(claim.text),
                    )
                },
            )
        }
        val safe = raw.copy(
            brief = brief,
            script = sanitizedScript,
            actions = raw.actions.map { action ->
                action.copy(
                    parametersJson = action.parametersJson,
                    rationale = action.rationale,
                    status = DirectorActionStatus.PROPOSED,
                    requiresApproval = true,
                    errorMessage = null,
                    attemptCount = 0,
                    executedAtEpochMs = null,
                    resultSummary = null,
                    createdEntityId = null,
                    lastErrorRetryable = false,
                )
            },
        )
        val errors = DirectorPlanReview.validate(safe)
        require(errors.isEmpty()) { "Director draft failed validation: ${errors.take(5).joinToString("; ")}" }
        return safe
    }
}

sealed interface DirectorProviderState {
    data object NotConfigured : DirectorProviderState
    data class Ready(val providerName: String, val onDevice: Boolean) : DirectorProviderState
    data class Unavailable(val reason: String) : DirectorProviderState
}

/**
 * Safe allow-listed tool boundary. A model may propose typed actions, but only registered
 * tools can execute them after validation and any required user approval.
 */
interface DirectorTool {
    val type: DirectorActionType
    suspend fun validate(action: DirectorAction, project: com.sarim.studio.model.StudioProject): ToolValidation
    suspend fun execute(action: DirectorAction, project: com.sarim.studio.model.StudioProject): com.sarim.studio.model.StudioProject
}

data class ToolValidation(val accepted: Boolean, val message: String? = null)

class DirectorToolRegistry(tools: List<DirectorTool>) {
    private val toolsByType = tools.associateBy(DirectorTool::type)

    init {
        require(toolsByType.size == tools.size) { "Only one tool may be registered for each action type" }
    }

    fun toolFor(type: DirectorActionType): DirectorTool? = toolsByType[type]

    suspend fun validate(
        action: DirectorAction,
        project: com.sarim.studio.model.StudioProject,
    ): ToolValidation {
        val tool = toolFor(action.type)
            ?: return ToolValidation(false, "No app tool is registered for ${action.type}")
        if (action.status != DirectorActionStatus.APPROVED) {
            return ToolValidation(false, "Action must be approved before validation")
        }
        return tool.validate(action, project)
    }

    suspend fun execute(
        action: DirectorAction,
        project: com.sarim.studio.model.StudioProject,
    ): com.sarim.studio.model.StudioProject {
        val tool = toolFor(action.type) ?: error("No app tool is registered for ${action.type}")
        require(action.status == DirectorActionStatus.APPROVED) { "Action must be approved before execution" }
        val validation = tool.validate(action, project)
        require(validation.accepted) { validation.message ?: "Action validation failed" }
        return tool.execute(action, project)
    }
}

/** Immutable outcome so a failed tool keeps its action failure state and original project. */
data class DirectorActionExecutionResult(
    val plan: DirectorPlan,
    val project: com.sarim.studio.model.StudioProject,
    val validation: ToolValidation,
)

/**
 * Executes one explicitly approved action, guards against duplicate execution, records
 * execution attempts/outcome metadata, syncs `project.directorPlan`, and appends an audit note.
 */
suspend fun DirectorToolRegistry.executeTracked(
    plan: DirectorPlan,
    actionId: String,
    project: com.sarim.studio.model.StudioProject,
): DirectorActionExecutionResult {
    val action = plan.actions.firstOrNull { it.id == actionId }
        ?: throw IllegalArgumentException("Action not found")
    if (action.status == DirectorActionStatus.SUCCEEDED || actionId in plan.workflowState.completedActionIds) {
        val validation = ToolValidation(false, "Action has already succeeded and will not be executed twice")
        return DirectorActionExecutionResult(plan, project, validation)
    }
    require(action.status == DirectorActionStatus.APPROVED) { "Action must be approved before execution" }

    val attemptNumber = action.attemptCount + 1
    val nowMs = System.currentTimeMillis()

    fun record(
        status: DirectorActionStatus,
        error: String? = null,
        summary: String? = null,
        createdEntityId: String? = null,
        retryable: Boolean = false,
    ): DirectorPlan {
        val stageStatus = when (status) {
            DirectorActionStatus.SUCCEEDED -> Phase2StageStatus.COMPLETED
            DirectorActionStatus.RUNNING -> Phase2StageStatus.RUNNING
            DirectorActionStatus.FAILED -> if (retryable) Phase2StageStatus.FAILED_RETRYABLE else Phase2StageStatus.FAILED_PERMANENT
            else -> plan.workflowState.statusOf(Phase2Stage.ACTION_EXECUTION)
        }
        val completedIds = if (status == DirectorActionStatus.SUCCEEDED) {
            (plan.workflowState.completedActionIds + actionId).distinct()
        } else {
            plan.workflowState.completedActionIds
        }
        return plan.copy(
            actions = plan.actions.map { current ->
                if (current.id == actionId) {
                    current.copy(
                        status = status,
                        errorMessage = error?.take(1000),
                        attemptCount = attemptNumber,
                        executedAtEpochMs = nowMs,
                        resultSummary = summary?.take(300),
                        createdEntityId = createdEntityId ?: current.createdEntityId,
                        lastErrorRetryable = retryable,
                    )
                } else {
                    current
                }
            },
            workflowState = plan.workflowState
                .copy(completedActionIds = completedIds)
                .withStage(Phase2Stage.ACTION_EXECUTION, stageStatus, attempts = attemptNumber, lastError = error, nowMs = nowMs),
        )
    }

    fun appendAudit(
        targetProject: com.sarim.studio.model.StudioProject,
        updatedPlan: DirectorPlan,
        note: String,
    ): com.sarim.studio.model.StudioProject = targetProject.copy(
        directorPlan = updatedPlan,
        productionAuditNotes = (targetProject.productionAuditNotes + note).distinct().takeLast(200),
    )

    val validation = try {
        validate(action, project)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        val message = (error.message ?: error.javaClass.simpleName).take(1000)
        val classification = Phase2FailureClassifier.classify(error)
        val failedPlan = record(
            status = DirectorActionStatus.FAILED,
            error = message,
            retryable = classification.isRetryable,
        )
        val auditedProject = appendAudit(
            project,
            failedPlan,
            "Director action ${action.type.name} (${action.id}) failed validation: $message",
        )
        return DirectorActionExecutionResult(failedPlan, auditedProject, ToolValidation(false, message))
    }
    if (!validation.accepted) {
        val message = (validation.message ?: "Action validation failed").take(1000)
        val failedPlan = record(
            status = DirectorActionStatus.FAILED,
            error = message,
            retryable = false,
        )
        val auditedProject = appendAudit(
            project,
            failedPlan,
            "Director action ${action.type.name} (${action.id}) rejected by validator: $message",
        )
        return DirectorActionExecutionResult(failedPlan, auditedProject, validation)
    }

    val runningPlan = record(DirectorActionStatus.RUNNING)
    return try {
        val existingSceneIds = project.scenes.map { it.id }.toSet()
        val existingLayerIds = project.scenes.flatMap { it.layers }.map { it.id }.toSet()
        val updatedProject = execute(action, project)
        val createdEntityId = when (action.type) {
            DirectorActionType.CREATE_SCENE ->
                updatedProject.scenes.firstOrNull { it.id !in existingSceneIds }?.id
            DirectorActionType.ADD_LAYER ->
                updatedProject.scenes.flatMap { it.layers }.firstOrNull { it.id !in existingLayerIds }?.id
            DirectorActionType.SET_CAMERA ->
                action.targetId
            else -> null
        }
        val summary = validation.message?.takeIf { it.isNotBlank() }
            ?: "Executed ${action.type.name.lowercase().replace('_', ' ')}"
        val succeededPlan = runningPlan.copy(
            actions = runningPlan.actions.map { current ->
                if (current.id == actionId) {
                    current.copy(
                        status = DirectorActionStatus.SUCCEEDED,
                        errorMessage = null,
                        attemptCount = attemptNumber,
                        executedAtEpochMs = nowMs,
                        resultSummary = summary.take(300),
                        createdEntityId = createdEntityId,
                        lastErrorRetryable = false,
                    )
                } else {
                    current
                }
            },
            workflowState = runningPlan.workflowState
                .copy(completedActionIds = (runningPlan.workflowState.completedActionIds + actionId).distinct())
                .withStage(Phase2Stage.ACTION_EXECUTION, Phase2StageStatus.COMPLETED, attempts = attemptNumber, nowMs = nowMs),
        )
        val syncedProject = appendAudit(
            updatedProject,
            succeededPlan,
            "Director action ${action.type.name} (${action.id}) succeeded: $summary",
        )
        DirectorActionExecutionResult(succeededPlan, syncedProject, validation)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        val message = (error.message ?: error.javaClass.simpleName).take(1000)
        val classification = Phase2FailureClassifier.classify(error)
        val failedPlan = runningPlan.copy(
            actions = runningPlan.actions.map { current ->
                if (current.id == actionId) {
                    current.copy(
                        status = DirectorActionStatus.FAILED,
                        errorMessage = message,
                        attemptCount = attemptNumber,
                        executedAtEpochMs = nowMs,
                        resultSummary = null,
                        lastErrorRetryable = classification.isRetryable,
                    )
                } else {
                    current
                }
            },
            workflowState = runningPlan.workflowState.withStage(
                Phase2Stage.ACTION_EXECUTION,
                if (classification.isRetryable) Phase2StageStatus.FAILED_RETRYABLE else Phase2StageStatus.FAILED_PERMANENT,
                attempts = attemptNumber,
                lastError = message,
                nowMs = nowMs,
            ),
        )
        val auditedProject = appendAudit(
            project,
            failedPlan,
            "Director action ${action.type.name} (${action.id}) failed: $message",
        )
        DirectorActionExecutionResult(failedPlan, auditedProject, ToolValidation(false, message))
    }
}
