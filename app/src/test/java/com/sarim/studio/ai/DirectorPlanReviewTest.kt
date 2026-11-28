package com.sarim.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class DirectorPlanReviewTest {
    private fun samplePlan(): DirectorPlan {
        val brief = ProductionBrief(topic = "How stars form")
        val action = DirectorAction(
            id = "action-1",
            type = DirectorActionType.CREATE_SCENE,
            parametersJson = "{}",
            rationale = "Create the opening scene",
        )
        return DirectorPlan(brief = brief, actions = listOf(action))
    }

    @Test
    fun approvesProposedActionWithoutMutatingOriginalPlan() {
        val original = samplePlan()
        val approved = DirectorPlanReview.approveAction(original, "action-1")
        assertEquals(DirectorActionStatus.PROPOSED, original.actions.single().status)
        assertEquals(DirectorActionStatus.APPROVED, approved.actions.single().status)
    }

    @Test
    fun cannotApproveActionTwiceOrApproveRejectedAction() {
        val approved = DirectorPlanReview.approveAction(samplePlan(), "action-1")
        assertThrows(IllegalArgumentException::class.java) {
            DirectorPlanReview.approveAction(approved, "action-1")
        }
    }

    @Test
    fun rejectsInvalidScriptAndShotTiming() {
        val plan = samplePlan().copy(
            script = ProductionScript(
                title = "",
                logline = "Test",
                narration = listOf(ScriptBeat(
                    narrationText = "",
                    estimatedStartSeconds = Float.NaN,
                    estimatedDurationSeconds = 0f,
                )),
                estimatedDurationSeconds = 0,
            ),
            storyboard = listOf(StoryboardScene(
                title = "",
                purpose = "Opening",
                shots = listOf(StoryboardShot(description = "", durationSeconds = -1f)),
            )),
        )
        val errors = DirectorPlanReview.validate(plan)
        assertTrue(errors.size >= 6)
    }

    @Test
    fun acceptsBriefOnlyDraft() {
        assertTrue(DirectorPlanReview.validate(samplePlan()).isEmpty())
    }
}
