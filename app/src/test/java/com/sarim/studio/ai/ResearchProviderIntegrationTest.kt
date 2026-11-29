package com.sarim.studio.ai

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchProviderIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun buildsValidHttpsRequestUrlsForWikipediaOpenAlexAndEuropePmc() {
        val wikiUrl = ResearchRepository.buildWikipediaSearchUrl("Many-Worlds Interpretation")
        assertTrue(wikiUrl.startsWith("https://en.wikipedia.org/w/api.php?"))
        assertTrue(wikiUrl.contains("srsearch=Many-Worlds+Interpretation"))

        val openAlexUrl = ResearchRepository.buildOpenAlexSearchUrl("Quantum decoherence")
        assertTrue(openAlexUrl.startsWith("https://api.openalex.org/works?"))
        assertTrue(openAlexUrl.contains("abstract_inverted_index"))

        val epmcUrl = ResearchRepository.buildEuropePmcSearchUrl("""Quantum ("many worlds")""")
        assertTrue(epmcUrl.startsWith("https://www.ebi.ac.uk/europepmc/webservices/rest/search?"))
        assertTrue(epmcUrl.contains("OPEN_ACCESS%3AY"))
    }

    @Test
    fun parsesWikipediaSearchAndExtractsCleanly() {
        val searchJson = json.parseToJsonElement(
            """
            {
              "query": {
                "search": [
                  {
                    "title": "Quantum decoherence",
                    "pageid": 12345,
                    "snippet": "<span class=\"searchmatch\">Decoherence</span> &amp; &quot;entanglement&quot;"
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val extractsJson = json.parseToJsonElement(
            """
            {
              "query": {
                "pages": {
                  "12345": {
                    "pageid": 12345,
                    "extract": "Quantum decoherence is the loss of quantum coherence."
                  }
                }
              }
            }
            """.trimIndent(),
        )
        val sources = ResearchRepository.parseWikipediaSearch(searchJson, extractsJson, retrievedAt = 1000L)
        assertEquals(1, sources.size)
        val source = sources.single()
        assertEquals("https://en.wikipedia.org/?curid=12345", source.sourceUrl)
        assertEquals("Decoherence & \"entanglement\"", source.snippet)
        assertEquals("Quantum decoherence is the loss of quantum coherence.", source.excerpt)
        assertTrue(ResearchRepository.isTrustedSource(source))
    }

    @Test
    fun parsesOpenAlexWorksHandlingNullDoiAndInvertedIndexAbstract() {
        val openAlexJson = json.parseToJsonElement(
            """
            {
              "results": [
                {
                  "id": "https://openalex.org/W123456789",
                  "doi": null,
                  "title": "Wavefunction Branching in Open Systems",
                  "publication_year": 2024,
                  "authorships": [
                    {"author": {"display_name": "A. Researcher"}}
                  ],
                  "abstract_inverted_index": {
                    "Decoherence": [0],
                    "suppresses": [1],
                    "interference": [2]
                  }
                },
                {
                  "id": "https://openalex.org/W987654321",
                  "doi": "https://doi.org/10.1234/example",
                  "title": "Doi Backed Paper",
                  "publication_year": 2023,
                  "authorships": []
                }
              ]
            }
            """.trimIndent(),
        )
        val sources = ResearchRepository.parseOpenAlexResponse(openAlexJson, retrievedAt = 2000L)
        assertEquals(2, sources.size)

        val noDoi = sources[0]
        assertNull(noDoi.doi)
        assertEquals("https://openalex.org/W123456789", noDoi.sourceUrl)
        assertTrue(ResearchRepository.isTrustedSource(noDoi))
        assertEquals("Decoherence suppresses interference", noDoi.excerpt)
        assertTrue(noDoi.snippet.contains("Published 2024"))
        assertTrue(noDoi.snippet.contains("A. Researcher"))

        val withDoi = sources[1]
        assertEquals("https://doi.org/10.1234/example", withDoi.sourceUrl)
        assertTrue(ResearchRepository.isTrustedSource(withDoi))
    }

    @Test
    fun parsesEuropePmcOpenAccessOnlyUnescapesQuotesAndFallsBackToAbstract() {
        val epmcJson = json.parseToJsonElement(
            """
            {
              "resultList": {
                "result": [
                  {
                    "title": "Closed Access Paper",
                    "pmcid": "PMC111111",
                    "isOpenAccess": "N",
                    "abstractText": "Should be skipped."
                  },
                  {
                    "title": "Open Access Full Text Paper",
                    "pmcid": "PMC222222",
                    "isOpenAccess": "Y",
                    "firstPublicationDate": "2025-02-01",
                    "authorString": "Doe J, Roe A",
                    "abstractText": "Fallback abstract."
                  },
                  {
                    "title": "Open Access Abstract Fallback Paper",
                    "pmcid": "PMC333333",
                    "isOpenAccess": "Y",
                    "abstractText": "Used when XML fetch fails."
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val sources = ResearchRepository.parseEuropePmcResponse(
            root = epmcJson,
            fullTextXmlFetcher = { pmcid ->
                if (pmcid == "PMC222222") {
                    "<article><body><p>Measured &quot;stable&quot; coherence.</p><ref-list><ref>Ignore</ref></ref-list></body></article>"
                } else {
                    throw IllegalStateException("XML endpoint unavailable")
                }
            },
            retrievedAt = 3000L,
        )
        assertEquals(2, sources.size)

        val fullText = sources[0]
        assertEquals("https://europepmc.org/articles/PMC222222", fullText.sourceUrl)
        assertTrue(fullText.provider.contains("full text"))
        assertEquals("Measured \"stable\" coherence.", fullText.excerpt)
        assertFalse(fullText.excerpt.contains("\\\""))
        assertTrue(ResearchRepository.isTrustedSource(fullText))

        val abstractFallback = sources[1]
        assertEquals("https://europepmc.org/articles/PMC333333", abstractFallback.sourceUrl)
        assertTrue(abstractFallback.provider.contains("abstract only"))
        assertEquals("Used when XML fetch fails.", abstractFallback.excerpt)
    }
}
