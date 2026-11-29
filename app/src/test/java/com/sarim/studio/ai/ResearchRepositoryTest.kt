package com.sarim.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchRepositoryTest {
    @Test
    fun extractsReadableArticleBodyAndExcludesReferencesAndTables() {
        val xml = """
            <article>
              <body>
                <sec><title>Introduction</title><p>Open quantum systems exchange energy with an environment.</p></sec>
                <table-wrap><p>Discard this table content.</p></table-wrap>
                <ref-list><ref>Discard this reference.</ref></ref-list>
                <sec><title>Results</title><p>The measured value was 3.14 units &amp; remained stable.</p></sec>
              </body>
            </article>
        """.trimIndent()
        val text = ResearchRepository.extractArticleText(xml)
        assertTrue(text.contains("Open quantum systems exchange energy"))
        assertTrue(text.contains("3.14 units & remained stable"))
        assertFalse(text.contains("Discard this table"))
        assertFalse(text.contains("Discard this reference"))
    }

    @Test
    fun rejectsEmptyOrOversizedXmlWithoutThrowing() {
        assertTrue(ResearchRepository.extractArticleText("").isEmpty())
        assertTrue(ResearchRepository.extractArticleText("x".repeat(2_000_001)).isEmpty())
    }

    @Test
    fun comparesClaimVocabularyWithoutProducingAClaimVerdict() {
        val source = ResearchSource(
            title = "Planetary motion",
            sourceUrl = "https://europepmc.org/articles/PMC123456",
            provider = "Europe PMC",
            excerpt = "Gravity shapes the orbital motion of planets around stars.",
        )
        val comparison = ResearchRepository.compareClaimToSource(
            "Gravity shapes planetary orbital motion",
            source,
        )
        assertTrue(comparison.matchedTerms.containsAll(listOf("gravity", "orbital", "motion")))
        assertTrue(comparison.coveragePercent > 0)
        assertTrue(comparison.missingTerms.isEmpty())
    }

    @Test
    fun attachesRankedLexicalEvidenceCandidatesWithoutChangingReviewVerdicts() {
        val claim = ResearchClaim(text = "Gravity shapes planetary orbital motion")
        val source = ResearchSource(title = "Planetary motion", sourceUrl = "https://europepmc.org/articles/PMC123456", provider = "Europe PMC", excerpt = "Gravity shapes the orbital motion of planets around stars.")
        val result = ResearchRepository.attachEvidenceMatches(listOf(claim), listOf(source))
        assertTrue(result.single().evidenceMatches.isNotEmpty())
        assertTrue(result.single().evidenceMatches.first().matchedTerms.contains("gravity"))
        assertEquals(ClaimReviewStatus.NOT_REVIEWED, result.single().reviewStatus)
        assertTrue(result.single().citations.isEmpty())
    }

    @Test
    fun filtersUntrustedEvidenceSources() {
        val claim = ResearchClaim(text = "Gravity shapes planetary orbital motion")
        val source = ResearchSource(title = "Untrusted", sourceUrl = "https://attacker.example/article", provider = "Unknown", excerpt = "Gravity planetary orbital motion")
        assertTrue(ResearchRepository.attachEvidenceMatches(listOf(claim), listOf(source)).single().evidenceMatches.isEmpty())
    }

    @Test
    fun acceptsEuropePmcHttpsArticleLinksAndRejectsUntrustedHosts() {
        val source = ResearchSource(
            title = "Open-access article",
            sourceUrl = "https://europepmc.org/articles/PMC123456",
            provider = "Europe PMC",
        )
        assertTrue(ResearchRepository.isTrustedSource(source))
        assertFalse(ResearchRepository.isTrustedSource(source.copy(
            sourceUrl = "http://europepmc.org/articles/PMC123456",
        )))
        assertFalse(ResearchRepository.isTrustedSource(source.copy(
            sourceUrl = "https://europepmc.org.attacker.example/articles/PMC123456",
        )))
    }
}
