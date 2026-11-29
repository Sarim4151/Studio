package com.sarim.studio.ai

import kotlinx.serialization.json.Json
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchSourceSerializationTest {
    @Test fun researchSourcePolicyRejectsUntrustedHostsAndUnsafeUrls() {
        assertTrue(ResearchRepository.isTrustedSource(
            ResearchSource("Wikipedia", "https://en.wikipedia.org/?curid=123", "Wikipedia"),
        ))
        assertTrue(ResearchRepository.isTrustedSource(
            ResearchSource("OpenAlex", "https://api.openalex.org/works/W123", "OpenAlex"),
        ))
        assertTrue(!ResearchRepository.isTrustedSource(
            ResearchSource("Lookalike", "https://en.wikipedia.org.attacker.example/page", "Unknown"),
        ))
        assertTrue(!ResearchRepository.isTrustedSource(
            ResearchSource("Cleartext", "http://en.wikipedia.org/page", "Unknown"),
        ))
        assertTrue(!ResearchRepository.isTrustedSource(
            ResearchSource("Credential URL", "https://user:pass@doi.org/10.1/test", "Unknown"),
        ))
        assertTrue(!ResearchRepository.isTrustedSource(
            ResearchSource("Custom port", "https://openalex.org:8443/works", "Unknown"),
        ))
        assertTrue(!ResearchRepository.isTrustedSource(
            ResearchSource("Credential query", "https://en.wikipedia.org/?curid=123&token=secret", "Unknown"),
        ))
        assertTrue(!ResearchRepository.isTrustedSource(
            ResearchSource("Fragment URL", "https://en.wikipedia.org/?curid=123#credentials", "Wikipedia"),
        ))
        assertTrue(!ResearchRepository.isTrustedSource(
            ResearchSource("Oversized URL", "https://en.wikipedia.org/" + "a".repeat(2049), "Wikipedia"),
        ))
    }

    @Test fun researchDiscoveryRejectsOversizedInputsBeforeNetworkAccess() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { ResearchRepository.searchWithDiagnostics(" ") }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { ResearchRepository.searchWithDiagnostics("T".repeat(241)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                ResearchRepository.searchWithDiagnostics(
                    "Topic",
                    keyPoints = List(25) { "Point $it" },
                )
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                ResearchRepository.searchWithDiagnostics("Topic", listOf("P".repeat(161)))
            }
        }
    }

    @Test fun linksResearchLeadsToBeatsByTextOverlapWithoutMarkingClaimsVerified() {
        val script = ProductionScript(
            title = "Orbital motion",
            logline = "Draft",
            narration = listOf(
                ScriptBeat(
                    narrationText = "How does orbital motion change a satellite's path?",
                    estimatedStartSeconds = 0f,
                    estimatedDurationSeconds = 5f,
                ),
                ScriptBeat(
                    narrationText = "What should we remember about the central question?",
                    estimatedStartSeconds = 5f,
                    estimatedDurationSeconds = 5f,
                ),
            ),
            estimatedDurationSeconds = 10,
        )
        val sources = listOf(
            ResearchSource("Orbital motion and satellite paths", "https://api.openalex.org/works/W123", "OpenAlex", "A study of orbital motion"),
            ResearchSource("Ancient pottery", "https://en.wikipedia.org/?curid=456", "Wikipedia"),
        )
        val linked = ResearchRepository.linkSourcesToBeats(script, sources)
        assertEquals(listOf("https://api.openalex.org/works/W123"), linked.narration.first().sourceUrls)
        assertTrue(linked.narration.last().sourceUrls.isEmpty())
        assertEquals(FactCheckStatus.NOT_REVIEWED, linked.factCheckStatus)
    }

    @Test fun untrustedResearchLeadsAreNeverAttachedToNarrationBeats() {
        val script = ProductionScript(
            title = "Orbital motion",
            logline = "Draft",
            narration = listOf(ScriptBeat(
                narrationText = "Orbital motion shapes satellite paths",
                estimatedStartSeconds = 0f,
                estimatedDurationSeconds = 5f,
            )),
            estimatedDurationSeconds = 5,
        )
        val linked = ResearchRepository.linkSourcesToBeats(
            script,
            listOf(ResearchSource(
                "Lookalike orbit source",
                "https://openalex.org.attacker.example/works/W123",
                "OpenAlex",
                "Orbital motion shapes satellite paths",
            )),
        )
        assertTrue(linked.narration.single().sourceUrls.isEmpty())
    }

    @Test fun genericStopWordOverlapDoesNotAttachIrrelevantSources() {
        val script = ProductionScript(
            title = "Test",
            logline = "Draft",
            narration = listOf(ScriptBeat(
                narrationText = "What is the idea and how does it work?",
                estimatedStartSeconds = 0f,
                estimatedDurationSeconds = 5f,
            )),
            estimatedDurationSeconds = 5,
        )
        val linked = ResearchRepository.linkSourcesToBeats(
            script,
            listOf(ResearchSource("The and from", "https://doi.org/10.1234/generic", "OpenAlex")),
        )
        assertTrue(linked.narration.single().sourceUrls.isEmpty())
    }

    @Test fun claimEvidenceRoundTripsAndLegacyScriptsDefaultToNoClaims() {
        val script = ProductionScript(
            title = "Orbital motion",
            logline = "Draft",
            narration = emptyList(),
            estimatedDurationSeconds = 30,
            claims = listOf(
                ResearchClaim(
                    id = "claim-1",
                    text = "An orbit is a gravitational trajectory",
                    citations = listOf(ClaimCitation("https://example.org/orbit", "Section 1")),
                    reviewStatus = ClaimReviewStatus.SUPPORTED,
                    reviewerNote = "Checked against the original text",
                ),
            ),
            factCheckStatus = FactCheckStatus.REVIEWED,
        )
        val json = Json { encodeDefaults = true }
        val restored = json.decodeFromString<ProductionScript>(
            json.encodeToString(ProductionScript.serializer(), script),
        )
        assertEquals(script, restored)
        val legacy = json.decodeFromString<ProductionScript>(
            """{"title":"Legacy","logline":"Old","narration":[],"estimatedDurationSeconds":10}""",
        )
        assertTrue(legacy.claims.isEmpty())
    }

    @Test fun researchSourcesRoundTripWithOlderOptionalDefaults() {
        val script = ProductionScript(
            title = "Test",
            logline = "Test logline",
            narration = emptyList(),
            estimatedDurationSeconds = 30,
            researchSources = listOf(
                ResearchSource("Paper", "https://doi.org/10.1234/example", "OpenAlex", "Published 2024", 2024, "https://doi.org/10.1234/example", "Abstract excerpt", 1_700_000_000_000L),
            ),
            factCheckStatus = FactCheckStatus.IN_PROGRESS,
        )
        val json = Json { encodeDefaults = true }
        val restored = json.decodeFromString<ProductionScript>(
            json.encodeToString(ProductionScript.serializer(), script),
        )
        assertEquals(script, restored)
        val legacy = json.decodeFromString<ProductionScript>(
            """{"title":"Legacy","logline":"Old","narration":[],"estimatedDurationSeconds":10}""",
        )
        assertTrue(legacy.researchSources.isEmpty())
        assertTrue(legacy.claims.isEmpty())
        assertTrue(legacy.factCheckStatus == FactCheckStatus.NOT_REVIEWED)
    }
}
