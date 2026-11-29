package com.sarim.studio.ai

import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectorRuntimeTest {
    private class TestTool : DirectorTool {
        override val type = DirectorActionType.CREATE_SCENE
        var executions = 0

        override suspend fun validate(
            action: DirectorAction,
            project: StudioProject,
        ) = ToolValidation(action.parametersJson == "{}", "Invalid test payload")

        override suspend fun execute(
            action: DirectorAction,
            project: StudioProject,
        ): StudioProject {
            executions++
            return project.copy(title = "Executed")
        }
    }

    @Test
    fun orchestratorResetsModelSuppliedApprovalAndBindsOriginalBrief() = runBlocking {
        val provider = object : DirectorModelProvider {
            override val providerName = "test"
            override suspend fun createPlan(brief: ProductionBrief) = DirectorPlan(
                brief = brief.copy(topic = "Model changed topic"),
                actions = listOf(DirectorAction(
                    id = "unsafe-approval",
                    type = DirectorActionType.CREATE_SCENE,
                    parametersJson = "{}",
                    rationale = "Model requested a scene",
                    status = DirectorActionStatus.APPROVED,
                    requiresApproval = false,
                )),
            )
        }
        val requested = ProductionBrief(topic = "Original user topic")
        val draft = DirectorPlanOrchestrator.createDraft(provider, requested)
        assertEquals(requested, draft.brief)
        assertEquals(DirectorActionStatus.PROPOSED, draft.actions.single().status)
        assertTrue(draft.actions.single().requiresApproval)
    }

    @Test
    fun orchestratorRejectsOversizedModelActionPayload(): Unit = runBlocking {
        val provider = object : DirectorModelProvider {
            override val providerName = "test"
            override suspend fun createPlan(brief: ProductionBrief) = DirectorPlan(
                brief = brief,
                actions = listOf(DirectorAction(
                    type = DirectorActionType.CREATE_SCENE,
                    parametersJson = "x".repeat(16_385),
                    rationale = "Oversized",
                )),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { DirectorPlanOrchestrator.createDraft(provider, ProductionBrief("Test")) }
        }
    }

    @Test
    fun registryRejectsUnapprovedActionsBeforeCallingTool() = runBlocking {
        val tool = TestTool()
        val registry = DirectorToolRegistry(listOf(tool))
        val action = DirectorAction(
            type = DirectorActionType.CREATE_SCENE,
            parametersJson = "{}",
            rationale = "Test",
        )
        val result = registry.validate(action, StudioProject(title = "Test"))
        assertFalse(result.accepted)
        assertEquals(0, tool.executions)
    }

    @Test
    fun registryValidatesAndExecutesApprovedAction() = runBlocking {
        val tool = TestTool()
        val registry = DirectorToolRegistry(listOf(tool))
        val project = StudioProject(title = "Test")
        val action = DirectorAction(
            type = DirectorActionType.CREATE_SCENE,
            parametersJson = "{}",
            rationale = "Test",
            status = DirectorActionStatus.APPROVED,
        )
        assertTrue(registry.validate(action, project).accepted)
        assertEquals("Executed", registry.execute(action, project).title)
        assertEquals(1, tool.executions)
    }

    @Test
    fun registryRejectsUnregisteredAction() = runBlocking {
        val registry = DirectorToolRegistry(emptyList())
        val action = DirectorAction(
            type = DirectorActionType.SEARCH_ASSETS,
            parametersJson = "{}",
            rationale = "Test",
            status = DirectorActionStatus.APPROVED,
        )
        assertFalse(registry.validate(action, StudioProject(title = "Test")).accepted)
    }
}
