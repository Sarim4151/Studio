package com.sarim.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductionClaimComposerTest {
    @Test fun combinesUserKeyPointsWithSentenceLevelNarrationCandidates() {
        val beat = ScriptBeat(
            id = "beat-1",
            narrationText = "Ocean currents transport heat. Dense water sinks.",
            estimatedStartSeconds = 0f,
            estimatedDurationSeconds = 8f,
        )
        val userClaim = ResearchClaim(
            id = "user-claim",
            text = "Ocean currents transport heat",
            origin = ResearchClaimOrigin.USER_KEY_POINT,
        )
        val ignoredModelClaim = ResearchClaim(
            id = "model-claim",
            text = "An unsupported model-supplied claim",
            origin = ResearchClaimOrigin.NARRATION_BEAT,
        )
        val claims = ProductionClaimComposer.compose(
            generatedClaims = listOf(userClaim, ignoredModelClaim),
            narration = listOf(beat),
        )
        assertEquals(3, claims.size)
        assertEquals("beat-1", claims.first().narrationBeatId)
        assertEquals(ResearchClaimOrigin.USER_KEY_POINT, claims.first().origin)
        assertEquals(
            listOf("Ocean currents transport heat.", "Dense water sinks."),
            claims.drop(1).map(ResearchClaim::text),
        )
        assertTrue(claims.all { it.reviewStatus == ClaimReviewStatus.NOT_REVIEWED })
        assertTrue(claims.all { it.citations.isEmpty() })
    }

    @Test fun preservesModelExtractedCompoundAssertionsAsUnverifiedCandidates() {
        val beat = ScriptBeat(
            id = "beat-1",
            narrationText = "The Moon raises ocean tides and tidal friction slows Earth's rotation.",
            estimatedStartSeconds = 0f,
            estimatedDurationSeconds = 8f,
        )
        val modelClaims = listOf(
            ResearchClaim(
                text = "The Moon raises ocean tides.",
                narrationBeatId = "beat-1",
                reviewStatus = ClaimReviewStatus.SUPPORTED,
                citations = listOf(ClaimCitation("https://example.org")),
            ),
            ResearchClaim(
                text = "Tidal friction slows Earth's rotation.",
                narrationBeatId = "beat-1",
            ),
            ResearchClaim(
                text = "Unrelated quantum particles exceed cosmic expansion.",
                narrationBeatId = "beat-1",
            ),
        )
        val claims = ProductionClaimComposer.compose(
            generatedClaims = emptyList(),
            narration = listOf(beat),
            modelExtractedClaims = modelClaims,
        )
        assertEquals(3, claims.size)
        assertTrue(claims.take(2).all { it.origin == ResearchClaimOrigin.NARRATION_BEAT })
        assertTrue(claims.all { it.reviewStatus == ClaimReviewStatus.NOT_REVIEWED })
        assertTrue(claims.all { it.citations.isEmpty() })
    }

    @Test fun enforcesOverallClaimLimitWithoutDroppingUserKeyPointsFirst() {
        val userClaims = List(24) { index ->
            ResearchClaim(text = "User point $index", origin = ResearchClaimOrigin.USER_KEY_POINT)
        }
        val narration = List(200) { index ->
            ScriptBeat(
                id = "beat-$index",
                narrationText = "A sentence contains several reviewable words number $index. Another factual sentence contains several words.",
                estimatedStartSeconds = index.toFloat(),
                estimatedDurationSeconds = 1f,
            )
        }
        val claims = ProductionClaimComposer.compose(userClaims, narration)
        assertEquals(224, claims.size)
        assertTrue(claims.take(24).all { it.origin == ResearchClaimOrigin.USER_KEY_POINT })
    }
}
