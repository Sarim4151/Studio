package com.sarim.studio.ai

/**
 * Provider boundary for genuine language-model planning.
 *
 * Implementations may use an on-device model or an explicitly configured remote provider.
 * The core app never assumes a paid API, silently uploads a brief, or executes model output.
 */
interface DirectorModelProvider {
    val providerName: String
    suspend fun createPlan(brief: ProductionBrief): DirectorPlan
}

/**
 * Converts untrusted model output into a review-only draft. Model-supplied approval or
 * execution states are discarded; every proposed action requires a separate user approval.
 */
object DirectorPlanOrchestrator {
    suspend fun createDraft(
        provider: DirectorModelProvider,
        brief: ProductionBrief,
    ): DirectorPlan {
        val raw = provider.createPlan(brief)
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
        val safe = raw.copy(
            brief = brief,
            actions = raw.actions.map { action ->
                action.copy(
                    parametersJson = action.parametersJson,
                    rationale = action.rationale,
                    status = DirectorActionStatus.PROPOSED,
                    requiresApproval = true,
                    errorMessage = null,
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
