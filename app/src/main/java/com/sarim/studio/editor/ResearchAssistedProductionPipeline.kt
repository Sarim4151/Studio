package com.sarim.studio.editor

import com.sarim.studio.ai.FactCheckStatus
import com.sarim.studio.ai.ProductionClaimComposer
import com.sarim.studio.ai.ResearchRepository
import com.sarim.studio.ai.ResearchSource
import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Connects the deterministic project generator to source discovery.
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
    )

    suspend fun prepare(
        project: StudioProject,
        brief: AutoMotionBrief,
        research: suspend (String, List<String>) -> ResearchRepository.DiscoveryResult =
            ResearchRepository::searchWithDiagnostics,
    ): Result {
        val generated = withContext(Dispatchers.Default) {
            AutoMotionGraphicsGenerator.generateInto(project, brief)
        }
        val basePlan = requireNotNull(generated.directorPlan)
        val baseScript = requireNotNull(basePlan.script)
        val warnings = mutableListOf<String>()
        val discovery = try {
            research(brief.topic, brief.keyPoints)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ResearchRepository.DiscoveryResult(
                sources = emptyList(),
                warnings = listOf(
                    "Research discovery was unavailable (${error.javaClass.simpleName}). The script remains an unverified draft.",
                ),
            )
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
        val researchedClaims = ResearchRepository.attachEvidenceMatches(composedClaims, sources)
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
        val updatedPlan = basePlan.copy(script = researchedScript)
        val updatedProject = generated.copy(
            directorPlan = updatedPlan,
            productionAuditNotes = (generated.productionAuditNotes + warnings +
                researchedScript.researchNotes.filter { it !in generated.productionAuditNotes })
                .distinct().takeLast(200),
        )
        val linked = researchedScript.narration.count { it.sourceUrls.isNotEmpty() }
        if (sources.isEmpty()) warnings += "Fact-check status remains NOT_REVIEWED."
        else warnings += "Research is attached, but all claims remain NOT_REVIEWED until human verification."
        return Result(updatedProject, sources.size, linked, warnings.distinct())
    }

}
