package com.sarim.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2EvidenceAndValidationTest {
    @Test
    fun distinguishesFactualClaimsFromSpeculationAndInterpretation() {
        val beat = ScriptBeat(
            id = "beat-1",
            narrationText = "Today, we are exploring exoplanets. Jupiter orbits the Sun every 11.86 years. Europa might harbor a subsurface ocean.",
            estimatedStartSeconds = 0f,
            estimatedDurationSeconds = 12f,
        )
        val claims = NarrationClaimExtractor.extract(beat)
        assertEquals(3, claims.size)
        assertEquals(ClaimCategory.INTERPRETATION, claims[0].category)
        assertEquals(ClaimCategory.FACTUAL, claims[1].category)
        assertEquals(ClaimCategory.SPECULATION, claims[2].category)
    }

    @Test
    fun handlesConflictingCitationsAndBlocksFalseSupportVerdict() {
        val sourceA = ResearchSource("Paper A", "https://doi.org/10.1000/paper-a", "OpenAlex")
        val sourceB = ResearchSource("Paper B", "https://doi.org/10.1000/paper-b", "OpenAlex")
        val script = ProductionScript(
            title = "Climate model",
            logline = "Draft",
            narration = listOf(ScriptBeat(id = "b1", narrationText = "Surface currents slowed.", estimatedStartSeconds = 0f, estimatedDurationSeconds = 5f)),
            estimatedDurationSeconds = 30,
            researchSources = listOf(sourceA, sourceB),
            claims = listOf(ResearchClaim(id = "c1", text = "Surface currents slowed.")),
        )
        val withSupport = DirectorPlanReview.attachClaimCitation(
            script, "c1", sourceA.sourceUrl, "Section 3", CitationStance.SUPPORTS,
        )
        val withConflict = DirectorPlanReview.attachClaimCitation(
            withSupport, "c1", sourceB.sourceUrl, "Section 4", CitationStance.CONTRADICTS,
        )
        assertEquals(ClaimReviewStatus.CONFLICTING_EVIDENCE, withConflict.claims.single().reviewStatus)
        assertEquals(FactCheckStatus.NEEDS_REVISION, withConflict.factCheckStatus)

        assertThrows(IllegalArgumentException::class.java) {
            DirectorPlanReview.setClaimReviewStatus(withConflict, "c1", ClaimReviewStatus.SUPPORTED)
        }

        val resolved = DirectorPlanReview.removeClaimCitation(withConflict, "c1", sourceB.sourceUrl)
        val supported = DirectorPlanReview.setClaimReviewStatus(resolved, "c1", ClaimReviewStatus.SUPPORTED)
        assertEquals(FactCheckStatus.REVIEWED, supported.factCheckStatus)
    }

    @Test
    fun summarizesClaimEvidenceReadinessAccurately() {
        val claims = listOf(
            ResearchClaim(
                id = "c1",
                text = "Gravity shapes orbits",
                category = ClaimCategory.FACTUAL,
                evidenceMatches = listOf(ClaimEvidenceMatch("https://doi.org/10.1/a", "Orbits", listOf("gravity", "orbit"), emptyList(), 100)),
                citations = listOf(ClaimCitation("https://doi.org/10.1/a")),
                reviewStatus = ClaimReviewStatus.SUPPORTED,
            ),
            ResearchClaim(
                id = "c2",
                text = "Unsupported factual assertion",
                category = ClaimCategory.FACTUAL,
            ),
            ResearchClaim(
                id = "c3",
                text = "Dark matter might decay slowly",
                category = ClaimCategory.SPECULATION,
                reviewStatus = ClaimReviewStatus.CONFLICTING_EVIDENCE,
            ),
        )
        val summary = ResearchRepository.summarizeClaimEvidence(claims)
        assertEquals(3, summary.totalClaims)
        assertEquals(2, summary.factualClaims)
        assertEquals(1, summary.speculativeOrInterpretiveClaims)
        assertEquals(1, summary.claimsWithEvidenceLeads)
        assertEquals(1, summary.unsupportedOrUnlinkedFactualClaims)
        assertEquals(1, summary.supportedClaims)
        assertEquals(1, summary.conflictingClaims)
    }

    @Test
    fun storyboardValidationRejectsEmptyStoryboardBlankVisualsAndBeatSceneMismatch() {
        val script = ProductionScript(
            title = "Stars",
            logline = "Draft",
            narration = listOf(
                ScriptBeat(
                    id = "beat-1",
                    narrationText = "Stars fuse hydrogen in their cores.",
                    estimatedStartSeconds = 0f,
                    estimatedDurationSeconds = 10f,
                    sceneId = "wrong-scene-id",
                ),
            ),
            estimatedDurationSeconds = 15,
        )
        val emptyStoryboardPlan = DirectorPlan(brief = ProductionBrief("Stars", targetDurationSeconds = 15), script = script)
        val emptyReport = DirectorPlanReview.validateStoryboard(emptyStoryboardPlan)
        assertFalse(emptyReport.isValid)
        assertTrue(emptyReport.errors.any { it.code == "STORYBOARD_MISSING" })

        val badStoryboardPlan = emptyStoryboardPlan.copy(
            storyboard = listOf(
                StoryboardScene(
                    id = "scene-1",
                    title = "Core fusion",
                    purpose = "Show hydrogen fusion",
                    narrationBeatIds = listOf("beat-1", "beat-1"),
                    shots = listOf(
                        StoryboardShot(
                            id = "shot-1",
                            description = "Animated star core",
                            visualElements = listOf("Star core", "   "),
                            cameraDirection = "",
                            durationSeconds = 15f,
                            transitionToNext = "",
                        ),
                    ),
                ),
            ),
        )
        val report = DirectorPlanReview.validateStoryboard(badStoryboardPlan)
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.code == "BEAT_SCENE_MISMATCH" })
        assertTrue(report.errors.any { it.code == "SCENE_DUPLICATE_BEAT_IDS" })
        assertTrue(report.errors.any { it.code == "SHOT_BLANK_VISUAL_ELEMENT" })
        assertTrue(report.warnings.any { it.code == "SHOT_BLANK_CAMERA" })
        assertTrue(report.warnings.any { it.code == "SHOT_BLANK_TRANSITION" })
    }

    @Test
    fun validStoryboardPassesWithZeroErrors() {
        val script = ProductionScript(
            title = "Stars",
            logline = "Draft",
            narration = listOf(
                ScriptBeat(
                    id = "beat-1",
                    narrationText = "Stars fuse hydrogen in their cores.",
                    estimatedStartSeconds = 0f,
                    estimatedDurationSeconds = 10f,
                    sceneId = "scene-1",
                ),
            ),
            estimatedDurationSeconds = 15,
        )
        val plan = DirectorPlan(
            brief = ProductionBrief("Stars", targetDurationSeconds = 15),
            script = script,
            storyboard = listOf(
                StoryboardScene(
                    id = "scene-1",
                    title = "Core fusion",
                    purpose = "Show hydrogen fusion",
                    narrationBeatIds = listOf("beat-1"),
                    shots = listOf(
                        StoryboardShot(
                            id = "shot-1",
                            description = "Animated star core",
                            visualElements = listOf("Star core diagram"),
                            cameraDirection = "Slow push-in",
                            durationSeconds = 15f,
                            transitionToNext = "Fade",
                        ),
                    ),
                ),
            ),
        )
        val report = DirectorPlanReview.validateStoryboard(plan)
        assertTrue(report.isValid)
        assertTrue(report.errors.isEmpty())
    }

    @Test
    fun scoresMixedCueClaimsAsUncertainAndRefinesWithEvidenceWithoutAutoVerifying() {
        val mixed = NarrationClaimExtractor.classifyClaim(
            "According to 2024 measurements, Europa may contain 100 km of liquid water.",
        )
        assertEquals(ClaimCategory.SPECULATION, mixed.category)
        assertTrue(mixed.uncertain)
        assertTrue(mixed.confidence in 40..65)
        assertTrue(mixed.rationale.contains("Mixed cues"))

        val strongFactual = NarrationClaimExtractor.classifyClaim(
            "In 1929, Edwin Hubble measured galaxy redshifts across 24 nebulae.",
        )
        assertEquals(ClaimCategory.FACTUAL, strongFactual.category)
        assertFalse(strongFactual.uncertain)
        assertTrue(strongFactual.confidence >= 70)

        val ambiguousWithHint = NarrationClaimExtractor.classifyClaim(
            "A new era began after the mission.",
            modelHintCategory = ClaimCategory.INTERPRETATION,
        )
        assertEquals(ClaimCategory.INTERPRETATION, ambiguousWithHint.category)
        assertTrue(ambiguousWithHint.uncertain)

        val source = ResearchSource(
            title = "Hubble redshift measurements",
            sourceUrl = "https://doi.org/10.1000/hubble",
            provider = "OpenAlex",
            excerpt = "In 1929 Edwin Hubble measured galaxy redshifts across distant nebulae.",
        )
        val rawClaim = ResearchClaim(
            text = "In 1929, Edwin Hubble measured galaxy redshifts across 24 nebulae.",
            category = ClaimCategory.FACTUAL,
            classificationConfidence = strongFactual.confidence,
            classificationRationale = strongFactual.rationale,
        )
        val matched = ResearchRepository.attachEvidenceMatches(listOf(rawClaim), listOf(source))
        val refined = NarrationClaimExtractor.refineWithEvidence(matched).single()
        assertEquals(ClaimReviewStatus.NOT_REVIEWED, refined.reviewStatus)
        assertTrue(refined.citations.isEmpty())
        assertTrue(refined.classificationRationale.contains("overlap is not proof", ignoreCase = true))
    }
}
