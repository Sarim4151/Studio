package com.sarim.studio.ai

/** Pure review operations. A plan can be edited/reviewed without ever executing model output. */
object DirectorPlanReview {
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
            if (script.title.isBlank()) add("Script title is empty")
            if (script.narration.isEmpty()) add("Script has no narration beats")
            if (script.estimatedDurationSeconds !in 1..7200) add("Script duration is outside supported limits")
            script.narration.forEachIndexed { index, beat ->
                if (beat.narrationText.isBlank()) add("Narration beat ${index + 1} is empty")
                if (!beat.estimatedStartSeconds.isFinite() || beat.estimatedStartSeconds < 0f) {
                    add("Narration beat ${index + 1} has an invalid start time")
                }
                if (!beat.estimatedDurationSeconds.isFinite() || beat.estimatedDurationSeconds <= 0f) {
                    add("Narration beat ${index + 1} has an invalid duration")
                }
            }
        }
        plan.storyboard.forEachIndexed { sceneIndex, scene ->
            if (scene.title.isBlank()) add("Storyboard scene ${sceneIndex + 1} has no title")
            scene.shots.forEachIndexed { shotIndex, shot ->
                if (shot.description.isBlank()) add("Scene ${sceneIndex + 1}, shot ${shotIndex + 1} has no description")
                if (!shot.durationSeconds.isFinite() || shot.durationSeconds <= 0f) {
                    add("Scene ${sceneIndex + 1}, shot ${shotIndex + 1} has invalid duration")
                }
            }
        }
        val duplicateIds = plan.actions.groupBy(DirectorAction::id).filterValues { it.size > 1 }.keys
        if (duplicateIds.isNotEmpty()) add("Plan contains duplicate action IDs")
        plan.actions.forEachIndexed { index, action ->
            if (action.parametersJson.isBlank()) add("Action ${index + 1} has no parameter payload")
            if (action.rationale.isBlank()) add("Action ${index + 1} has no rationale")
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
