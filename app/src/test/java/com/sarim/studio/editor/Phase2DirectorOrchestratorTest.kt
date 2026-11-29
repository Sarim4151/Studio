package com.sarim.studio.editor

import com.sarim.studio.ai.BoundedRetryPolicy
import com.sarim.studio.ai.ClaimReviewStatus
import com.sarim.studio.ai.DirectorAction
import com.sarim.studio.ai.DirectorActionStatus
import com.sarim.studio.ai.DirectorActionType
import com.sarim.studio.ai.DirectorHttpTransport
import com.sarim.studio.ai.DirectorModelProvider
import com.sarim.studio.ai.DirectorPlan
import com.sarim.studio.ai.DirectorPlanReview
import com.sarim.studio.ai.DirectorProductionTools
import com.sarim.studio.ai.DirectorTool
import com.sarim.studio.ai.DirectorToolRegistry
import com.sarim.studio.ai.FactCheckStatus
import com.sarim.studio.ai.OpenAiCompatibleDirectorProvider
import com.sarim.studio.ai.Phase2Stage
import com.sarim.studio.ai.Phase2StageStatus
import com.sarim.studio.ai.ProductionBrief
import com.sarim.studio.ai.ProductionScript
import com.sarim.studio.ai.ResearchContext
import com.sarim.studio.ai.ResearchRepository
import com.sarim.studio.ai.ResearchSource
import com.sarim.studio.ai.ScriptBeat
import com.sarim.studio.ai.StoryboardScene
import com.sarim.studio.ai.StoryboardShot
import com.sarim.studio.ai.ToolValidation
import com.sarim.studio.ai.executeTracked
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class Phase2DirectorOrchestratorTest {
    private val sampleSource = ResearchSource(
        title = "Thermohaline circulation",
        sourceUrl = "https://en.wikipedia.org/?curid=999",
        provider = "Wikipedia",
        snippet = "Ocean currents transport thermal energy and regulate global climate.",
        excerpt = "Thermohaline circulation moves warm surface ocean currents and dense cold deep water across basins.",
    )

    private fun validModelPlan(brief: ProductionBrief): DirectorPlan = DirectorPlan(
        brief = brief,
        script = ProductionScript(
            title = "Ocean Heat Transport",
            logline = "How global currents redistribute energy",
            narration = listOf(
                ScriptBeat(
                    id = "beat-1",
                    narrationText = "Ocean currents transport thermal energy across global basins.",
                    estimatedStartSeconds = 0f,
                    estimatedDurationSeconds = 15f,
                ),
                ScriptBeat(
                    id = "beat-2",
                    narrationText = "Dense cold water sinks in polar regions.",
                    estimatedStartSeconds = 15f,
                    estimatedDurationSeconds = 15f,
                ),
            ),
            estimatedDurationSeconds = 30,
        ),
        storyboard = listOf(
            StoryboardScene(
                id = "model-scene-1",
                title = "Surface Currents",
                purpose = "Show warm surface flow",
                narrationBeatIds = listOf("beat-1"),
                shots = listOf(
                    StoryboardShot(
                        id = "model-shot-1",
                        description = "Animated globe showing warm currents",
                        visualElements = listOf("Globe", "Warm current arrows"),
                        cameraDirection = "Slow push-in",
                        durationSeconds = 15f,
                        transitionToNext = "Fade",
                    ),
                ),
            ),
            StoryboardScene(
                id = "model-scene-2",
                title = "Deep Sinking",
                purpose = "Show cold dense water sinking",
                narrationBeatIds = listOf("beat-2"),
                shots = listOf(
                    StoryboardShot(
                        id = "model-shot-2",
                        description = "Cross-section of polar downwelling",
                        visualElements = listOf("Polar cross-section", "Temperature gradient"),
                        cameraDirection = "Tilt down",
                        durationSeconds = 15f,
                        transitionToNext = "End",
                    ),
                ),
            ),
        ),
        actions = listOf(
            DirectorAction(
                id = "act-layer",
                type = DirectorActionType.ADD_LAYER,
                targetId = "model-scene-1",
                parametersJson = """{"name":"Thermal overlay","kind":"VECTOR"}""",
                rationale = "Add vector overlay for surface currents",
                status = DirectorActionStatus.APPROVED, // must be sanitized to PROPOSED
            ),
            DirectorAction(
                id = "act-camera",
                type = DirectorActionType.SET_CAMERA,
                parametersJson = """{"sceneId":"model-scene-2","frame":24,"zoom":1.3}""",
                rationale = "Zoom into polar downwelling",
            ),
        ),
    )

    @Test
    fun endToEndResearchFlowsIntoDirectorAlignsActionsAndExecutesTrackedTools() = runBlocking {
        val brief = ProductionBrief(
            topic = "Thermohaline circulation",
            targetDurationSeconds = 30,
            keyPoints = listOf("Ocean currents transport thermal energy"),
        )
        var capturedContext: ResearchContext? = null
        val provider = object : DirectorModelProvider {
            override val providerName = "TestResearchAwareDirector"
            override suspend fun createPlan(brief: ProductionBrief): DirectorPlan = error("Should receive ResearchContext")
            override suspend fun createPlan(brief: ProductionBrief, researchContext: ResearchContext): DirectorPlan {
                capturedContext = researchContext
                return validModelPlan(brief)
            }
        }

        val outcome = Phase2DirectorOrchestrator.orchestrate(
            project = StudioProject(title = "Empty"),
            brief = brief,
            provider = provider,
            research = { _, _ ->
                ResearchRepository.DiscoveryResult(
                    sources = listOf(sampleSource),
                    warnings = emptyList(),
                    status = ResearchRepository.DiscoveryStatus.SUCCESS,
                    providerAttempts = 1,
                )
            },
            delayFn = {},
        )

        // 1. Research flowed into the director BEFORE planning
        assertNotNull(capturedContext)
        assertTrue(capturedContext!!.hasSources)
        assertEquals(sampleSource.sourceUrl, capturedContext!!.sources.single().sourceUrl)

        // 2. Plan, evidence matches, and storyboard validation succeeded
        assertFalse(outcome.usedDeterministicFallback)
        assertTrue(outcome.validation.isValid)
        assertEquals(ResearchRepository.DiscoveryStatus.SUCCESS, outcome.researchStatus)
        val script = requireNotNull(outcome.plan.script)
        assertEquals(FactCheckStatus.NOT_REVIEWED, script.factCheckStatus)
        assertTrue(script.claims.all { it.reviewStatus == ClaimReviewStatus.NOT_REVIEWED })
        assertTrue(script.claims.any { it.evidenceMatches.isNotEmpty() })
        assertEquals(Phase2StageStatus.COMPLETED, outcome.plan.workflowState.statusOf(Phase2Stage.RESEARCH))
        assertEquals(Phase2StageStatus.COMPLETED, outcome.plan.workflowState.statusOf(Phase2Stage.DIRECTOR_PLANNING))
        assertEquals(Phase2StageStatus.COMPLETED, outcome.plan.workflowState.statusOf(Phase2Stage.STORYBOARD_VALIDATION))

        // 3. Actions were sanitized to PROPOSED and remapped to generated StudioScene UUIDs
        val layerAction = outcome.plan.actions.first { it.id == "act-layer" }
        val cameraAction = outcome.plan.actions.first { it.id == "act-camera" }
        assertEquals(DirectorActionStatus.PROPOSED, layerAction.status)
        assertEquals(outcome.project.scenes[0].id, layerAction.targetId)
        assertTrue(cameraAction.parametersJson.contains(outcome.project.scenes[1].id))

        // 4. Approve and execute both actions through DirectorToolRegistry.executeTracked
        val registry = DirectorProductionTools.createRegistry()
        val approvedPlan = DirectorPlanReview.approveAction(
            DirectorPlanReview.approveAction(outcome.plan, "act-layer"),
            "act-camera",
        )
        val layerExec = registry.executeTracked(approvedPlan, "act-layer", outcome.project)
        assertTrue(layerExec.validation.accepted)
        assertEquals(DirectorActionStatus.SUCCEEDED, layerExec.plan.actions.first { it.id == "act-layer" }.status)
        assertTrue(layerExec.project.scenes[0].layers.any { it.name == "Thermal overlay" && it.kind == LayerKind.VECTOR })
        assertTrue(layerExec.project.productionAuditNotes.any { it.contains("act-layer") && it.contains("succeeded") })

        val cameraExec = registry.executeTracked(layerExec.plan, "act-camera", layerExec.project)
        assertTrue(cameraExec.validation.accepted)
        assertEquals(1.3f, cameraExec.project.scenes[1].camera.keyframes.first { it.frame == 24 }.zoom, 0.001f)

        // 5. Duplicate execution prevention on already-succeeded action
        val duplicateExec = registry.executeTracked(cameraExec.plan, "act-layer", cameraExec.project)
        assertFalse(duplicateExec.validation.accepted)
        assertEquals(cameraExec.project.scenes[0].layers.size, duplicateExec.project.scenes[0].layers.size)
    }

    @Test
    fun openAiProviderIncludesTrustedResearchContextInHttpPayload() = runBlocking {
        val brief = ProductionBrief(topic = "Thermohaline circulation", targetDurationSeconds = 30)
        val plan = validModelPlan(brief)
        var capturedBody = ""
        val transport = DirectorHttpTransport { _, _, body ->
            capturedBody = body
            val planJson = Json.encodeToString(DirectorPlan.serializer(), plan)
            buildJsonObject {
                put("choices", buildJsonArray {
                    add(buildJsonObject {
                        put("message", buildJsonObject { put("content", planJson) })
                    })
                })
            }.toString()
        }
        val provider = OpenAiCompatibleDirectorProvider(
            endpoint = "https://director.example/v1/chat/completions",
            model = "free-model",
            transport = transport,
        )
        provider.createPlan(
            brief,
            ResearchContext(
                sources = listOf(sampleSource),
                status = ResearchRepository.DiscoveryStatus.SUCCESS,
            ),
        )
        assertTrue(capturedBody.contains("researchContext"))
        assertTrue(capturedBody.contains("Thermohaline circulation"))
        assertTrue(capturedBody.contains(sampleSource.sourceUrl))
    }

    @Test
    fun retriesTransientDirectorFailureAndRecoversWithoutFallback() = runBlocking {
        val brief = ProductionBrief(topic = "Thermohaline circulation", targetDurationSeconds = 30)
        var providerCalls = 0
        val flakyProvider = object : DirectorModelProvider {
            override val providerName = "FlakyDirector"
            override suspend fun createPlan(brief: ProductionBrief) = validModelPlan(brief)
            override suspend fun createPlan(brief: ProductionBrief, researchContext: ResearchContext): DirectorPlan {
                providerCalls++
                if (providerCalls == 1) throw SocketTimeoutException("Transient model timeout")
                return validModelPlan(brief)
            }
        }
        val outcome = Phase2DirectorOrchestrator.orchestrate(
            project = StudioProject(title = "Retry test"),
            brief = brief,
            provider = flakyProvider,
            research = { _, _ -> ResearchRepository.DiscoveryResult(listOf(sampleSource), emptyList()) },
            retryPolicy = BoundedRetryPolicy(maxAttempts = 2, initialDelayMs = 0L),
            delayFn = {},
        )
        assertEquals(2, providerCalls)
        assertFalse(outcome.usedDeterministicFallback)
        assertEquals(Phase2StageStatus.COMPLETED, outcome.plan.workflowState.statusOf(Phase2Stage.DIRECTOR_PLANNING))
    }

    @Test
    fun permanentDirectorFailureFallsBackDeterministicallyWithoutDuplicatingResearch() = runBlocking {
        val brief = ProductionBrief(topic = "Thermohaline circulation", targetDurationSeconds = 30)
        var researchCalls = 0
        var providerCalls = 0
        val failingProvider = object : DirectorModelProvider {
            override val providerName = "AuthErrorDirector"
            override suspend fun createPlan(brief: ProductionBrief) = error("unused")
            override suspend fun createPlan(brief: ProductionBrief, researchContext: ResearchContext): DirectorPlan {
                providerCalls++
                throw IllegalStateException("Director provider returned HTTP 401")
            }
        }
        val outcome = Phase2DirectorOrchestrator.orchestrate(
            project = StudioProject(title = "Fallback test"),
            brief = brief,
            provider = failingProvider,
            research = { _, _ ->
                researchCalls++
                ResearchRepository.DiscoveryResult(listOf(sampleSource), emptyList())
            },
            retryPolicy = BoundedRetryPolicy(maxAttempts = 3, initialDelayMs = 0L),
            delayFn = {},
        )
        assertEquals(1, researchCalls) // research was NOT re-executed during fallback
        assertEquals(1, providerCalls) // permanent 401 was NOT retried
        assertTrue(outcome.usedDeterministicFallback)
        assertTrue(outcome.validation.isValid)
        assertEquals(1, outcome.discoveredSources)
        assertEquals(Phase2StageStatus.FALLBACK_COMPLETED, outcome.plan.workflowState.statusOf(Phase2Stage.DIRECTOR_PLANNING))
        assertTrue(outcome.project.productionAuditNotes.any { it.contains("deterministic", ignoreCase = true) })
    }

    @Test
    fun resumesFromCheckpointedResearchWithoutDuplicateResearchCalls() = runBlocking {
        val brief = ProductionBrief(topic = "Thermohaline circulation", targetDurationSeconds = 30)
        var researchCalls = 0
        val firstRun = Phase2DirectorOrchestrator.orchestrate(
            project = StudioProject(title = "Resume test"),
            brief = brief,
            provider = null, // first run completes research and falls back
            research = { _, _ ->
                researchCalls++
                ResearchRepository.DiscoveryResult(listOf(sampleSource), emptyList())
            },
            delayFn = {},
        )
        assertEquals(1, researchCalls)

        // Second run with a working provider reuses the completed RESEARCH checkpoint
        val secondRun = Phase2DirectorOrchestrator.orchestrate(
            project = firstRun.project,
            brief = brief,
            provider = object : DirectorModelProvider {
                override val providerName = "RecoveredDirector"
                override suspend fun createPlan(brief: ProductionBrief) = validModelPlan(brief)
            },
            research = { _, _ ->
                researchCalls++
                error("Should not re-run research when valid checkpoint exists")
            },
            delayFn = {},
        )
        assertEquals(1, researchCalls)
        assertFalse(secondRun.usedDeterministicFallback)
        assertEquals(1, secondRun.discoveredSources)
    }

    @Test
    fun handlesResearchFailureAndEmptyResearchWithoutFabricatedEvidence() = runBlocking {
        val brief = ProductionBrief(topic = "Thermohaline circulation", targetDurationSeconds = 30)
        val outcome = Phase2DirectorOrchestrator.orchestrate(
            project = StudioProject(title = "Offline test"),
            brief = brief,
            provider = object : DirectorModelProvider {
                override val providerName = "Director"
                override suspend fun createPlan(brief: ProductionBrief) = validModelPlan(brief)
            },
            research = { _, _ -> throw SocketTimeoutException("Network offline") },
            retryPolicy = BoundedRetryPolicy(maxAttempts = 2, initialDelayMs = 0L),
            delayFn = {},
        )
        assertEquals(ResearchRepository.DiscoveryStatus.FAILED, outcome.researchStatus)
        assertEquals(0, outcome.discoveredSources)
        assertEquals(FactCheckStatus.NOT_REVIEWED, outcome.plan.script?.factCheckStatus)
        assertTrue(outcome.plan.script?.researchSources.orEmpty().isEmpty())
        assertTrue(outcome.warnings.any { it.contains("Research discovery failed", ignoreCase = true) })
    }

    @Test
    fun failedRetryableActionCanBeReApprovedUpToMaxAttemptsAndPermanentFailureCannot(): Unit = runBlocking {
        var calls = 0
        val flakyTool = object : DirectorTool {
            override val type = DirectorActionType.CREATE_SCENE
            override suspend fun validate(action: DirectorAction, project: StudioProject) = ToolValidation(true)
            override suspend fun execute(action: DirectorAction, project: StudioProject): StudioProject {
                calls++
                if (calls == 1) throw SocketTimeoutException("Temporary IO glitch")
                return project.copy(title = "Recovered")
            }
        }
        val registry = DirectorToolRegistry(listOf(flakyTool))
        val plan = DirectorPlan(
            brief = ProductionBrief("Test"),
            actions = listOf(
                DirectorAction(
                    id = "a1",
                    type = DirectorActionType.CREATE_SCENE,
                    parametersJson = "{}",
                    rationale = "Test retry",
                    status = DirectorActionStatus.APPROVED,
                ),
            ),
        )
        val first = registry.executeTracked(plan, "a1", StudioProject(title = "Initial"))
        assertEquals(DirectorActionStatus.FAILED, first.plan.actions.single().status)
        assertTrue(first.plan.actions.single().lastErrorRetryable)
        assertEquals(1, first.plan.actions.single().attemptCount)

        val reapproved = DirectorPlanReview.retryFailedAction(first.plan, "a1", maxAttempts = 2)
        val second = registry.executeTracked(reapproved, "a1", first.project)
        assertEquals(DirectorActionStatus.SUCCEEDED, second.plan.actions.single().status)
        assertEquals("Recovered", second.project.title)
        assertEquals(2, second.plan.actions.single().attemptCount)

        // Permanent validation failure cannot be retried
        val permanentFailed = plan.copy(
            actions = listOf(
                plan.actions.single().copy(
                    status = DirectorActionStatus.FAILED,
                    lastErrorRetryable = false,
                    attemptCount = 1,
                ),
            ),
        )
        assertThrows(IllegalArgumentException::class.java) {
            DirectorPlanReview.retryFailedAction(permanentFailed, "a1")
        }
    }
}
