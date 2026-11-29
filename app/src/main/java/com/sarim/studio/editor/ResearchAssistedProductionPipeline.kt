package com.sarim.studio.editor

import com.sarim.studio.ai.FactCheckStatus
import com.sarim.studio.ai.ProductionBrief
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
        research: suspend (String, List<String>) -> List<ResearchSource> = ResearchRepository::search,
    ): Result {
        val generated = withContext(Dispatchers.Default) {
            AutoMotionGraphicsGenerator.generateInto(project, brief)
        }
        val basePlan = requireNotNull(generated.directorPlan)
        val baseScript = requireNotNull(basePlan.script)
        val warnings = mutableListOf<String>()
        val sources = try {
            research(brief.topic, brief.keyPoints)
                .filter(::isTrustedResearchLead)
                .distinctBy(ResearchSource::sourceUrl)
                .take(12)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            warnings += "Research discovery was unavailable: ${error.message ?: "provider error"}. The script remains an unverified draft."
            emptyList()
        }

        val researchedScript = ResearchRepository.linkSourcesToBeats(baseScript, sources).copy(
            researchSources = sources,
            factCheckStatus = FactCheckStatus.NOT_REVIEWED,
            researchNotes = baseScript.researchNotes + when {
                sources.isEmpty() -> listOf("No usable research sources were discovered. Do not publish factual claims until independently researched and checked.")
                else -> listOf(
                    "Discovered ${sources.size} source leads. Beat links are keyword-relevance hints, not claim verification.",
                    "Review the original source pages, verify each factual claim, and add claim-level citations before publication.",
                )
            },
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

    private fun isTrustedResearchLead(source: ResearchSource): Boolean {
        val url = runCatching { java.net.URI(source.sourceUrl) }.getOrNull() ?: return false
        if (!url.scheme.equals("https", ignoreCase = true) || url.userInfo != null ||
            (url.port != -1 && url.port != 443)
        ) return false
        val host = url.host?.lowercase() ?: return false
        return host == "en.wikipedia.org" ||
            host == "doi.org" ||
            host == "api.openalex.org" ||
            host == "openalex.org"
    }
}
