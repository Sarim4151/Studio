package com.sarim.studio.editor

import com.sarim.studio.ai.ClaimReviewStatus
import com.sarim.studio.ai.FactCheckStatus
import com.sarim.studio.ai.ResearchClaimOrigin
import com.sarim.studio.ai.ResearchRepository
import com.sarim.studio.ai.ResearchSource
import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchAssistedProductionPipelineTest {
    @Test
    fun pipelineExtractsNarrationClaimReviewCandidatesAndKeepsThemUnverified() = runBlocking {
        val result = ResearchAssistedProductionPipeline.prepare(
            StudioProject(title = "Draft"),
            AutoMotionBrief(topic = "Ocean currents", keyPoints = listOf("Heat transport"), durationSeconds = 30),
            research = { _, _ ->
                ResearchRepository.DiscoveryResult(
                    sources = listOf(ResearchSource(
                        title = "Ocean circulation",
                        sourceUrl = "https://en.wikipedia.org/?curid=123",
                        provider = "Wikipedia",
                        snippet = "Ocean currents transport heat across the planet.",
                    )),
                    warnings = emptyList(),
                )
            },
        )
        val script = requireNotNull(result.project.directorPlan?.script)
        assertTrue(script.claims.any { it.origin == ResearchClaimOrigin.NARRATION_BEAT })
        assertTrue(script.claims.any { it.origin == ResearchClaimOrigin.USER_KEY_POINT })
        assertTrue(script.claims.all { it.reviewStatus == ClaimReviewStatus.NOT_REVIEWED })
        assertTrue(script.claims.all { it.citations.isEmpty() })
        assertTrue(script.claims.all { claim -> claim.evidenceMatches.all { match -> script.researchSources.any { it.sourceUrl == match.sourceUrl } } })
        assertEquals(FactCheckStatus.NOT_REVIEWED, script.factCheckStatus)
        assertTrue(script.researchNotes.any { it.contains("keyword-relevance hints", ignoreCase = true) })
    }

    @Test
    fun pipelineExtractsClaimsEvenWhenResearchProvidersFail() = runBlocking {
        val result = ResearchAssistedProductionPipeline.prepare(
            StudioProject(title = "Draft"),
            AutoMotionBrief(topic = "Ocean currents", durationSeconds = 30),
            research = { _, _ -> throw IllegalStateException("offline") },
        )
        val script = requireNotNull(result.project.directorPlan?.script)
        assertTrue(script.claims.isNotEmpty())
        assertTrue(script.claims.all { it.reviewStatus == ClaimReviewStatus.NOT_REVIEWED })
        assertTrue(result.warnings.any { it.contains("unavailable", ignoreCase = true) })
    }
}
