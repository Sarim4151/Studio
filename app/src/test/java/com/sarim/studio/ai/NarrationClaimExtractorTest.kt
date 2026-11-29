package com.sarim.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrationClaimExtractorTest {
    @Test fun splitsCompoundNarrationIntoSeparateUnverifiedSentenceCandidates() {
        val beat = ScriptBeat(
            id = "beat-1",
            narrationText = "The Earth orbits the Sun. Gravity shapes planetary motion. Why does this happen?",
            estimatedStartSeconds = 0f,
            estimatedDurationSeconds = 12f,
        )
        val claims = NarrationClaimExtractor.extract(beat)
        assertEquals(
            listOf(
                "The Earth orbits the Sun.",
                "Gravity shapes planetary motion.",
            ),
            claims.map(ResearchClaim::text),
        )
        assertTrue(claims.all { it.narrationBeatId == "beat-1" })
        assertTrue(claims.all { it.origin == ResearchClaimOrigin.NARRATION_BEAT })
        assertTrue(claims.all { it.reviewStatus == ClaimReviewStatus.NOT_REVIEWED })
        assertTrue(claims.all { it.citations.isEmpty() })
    }

    @Test fun ignoresQuestionsAndShortFragmentsAndDeduplicatesSentences() {
        val beat = ScriptBeat(
            narrationText = "What is an orbit? An orbit follows gravity. An orbit follows gravity. A path.",
            estimatedStartSeconds = 0f,
            estimatedDurationSeconds = 8f,
        )
        assertEquals(
            listOf("An orbit follows gravity."),
            NarrationClaimExtractor.extract(beat).map(ResearchClaim::text),
        )
    }

    @Test fun splitsSemicolonSeparatedFactualClauses() {
        val beat = ScriptBeat(
            narrationText = "The Moon affects tides; ocean currents redistribute heat across the planet.",
            estimatedStartSeconds = 0f,
            estimatedDurationSeconds = 8f,
        )
        assertEquals(
            listOf(
                "The Moon affects tides;",
                "ocean currents redistribute heat across the planet.",
            ),
            NarrationClaimExtractor.extract(beat).map(ResearchClaim::text),
        )
    }

    @Test fun retainsSingleSentenceWithoutTerminalPunctuation() {
        val beat = ScriptBeat(
            narrationText = "Electrons occupy quantized energy levels",
            estimatedStartSeconds = 0f,
            estimatedDurationSeconds = 4f,
        )
        assertEquals(1, NarrationClaimExtractor.extract(beat).size)
    }

    @Test fun keepsCommonAbbreviationsAndDecimalNumbersInsideTheirSentence() {
        val beat = ScriptBeat(
            narrationText = "Dr. Jane measured 3.14 units of orbital distance. The result changed the model.",
            estimatedStartSeconds = 0f,
            estimatedDurationSeconds = 9f,
        )
        assertEquals(
            listOf(
                "Dr. Jane measured 3.14 units of orbital distance.",
                "The result changed the model.",
            ),
            NarrationClaimExtractor.extract(beat).map(ResearchClaim::text),
        )
    }
}
