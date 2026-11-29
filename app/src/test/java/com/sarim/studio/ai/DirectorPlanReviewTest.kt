package com.sarim.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class DirectorPlanReviewTest {
    private fun samplePlan(): DirectorPlan {
        val brief = ProductionBrief(topic = "How stars form")
        val action = DirectorAction(
            id = "action-1",
            type = DirectorActionType.CREATE_SCENE,
            parametersJson = "{}",
            rationale = "Create the opening scene",
        )
        return DirectorPlan(brief = brief, actions = listOf(action))
    }

    @Test
    fun approvesProposedActionWithoutMutatingOriginalPlan() {
        val original = samplePlan()
        val approved = DirectorPlanReview.approveAction(original, "action-1")
        assertEquals(DirectorActionStatus.PROPOSED, original.actions.single().status)
        assertEquals(DirectorActionStatus.APPROVED, approved.actions.single().status)
    }

    @Test
    fun cannotApproveActionTwiceOrApproveRejectedAction() {
        val approved = DirectorPlanReview.approveAction(samplePlan(), "action-1")
        assertThrows(IllegalArgumentException::class.java) {
            DirectorPlanReview.approveAction(approved, "action-1")
        }
    }

    @Test
    fun rejectsInvalidScriptAndShotTiming() {
        val plan = samplePlan().copy(
            script = ProductionScript(
                title = "",
                logline = "Test",
                narration = listOf(ScriptBeat(
                    narrationText = "",
                    estimatedStartSeconds = Float.NaN,
                    estimatedDurationSeconds = 0f,
                )),
                estimatedDurationSeconds = 0,
            ),
            storyboard = listOf(StoryboardScene(
                title = "",
                purpose = "Opening",
                shots = listOf(StoryboardShot(description = "", durationSeconds = -1f)),
            )),
        )
        val errors = DirectorPlanReview.validate(plan)
        assertTrue(errors.size >= 6)
    }

    @Test
    fun rejectsNarrationBeyondDurationAndDanglingStoryboardBeatReferences() {
        val plan = samplePlan().copy(
            script = ProductionScript(
                title = "Test",
                logline = "Draft",
                narration = listOf(ScriptBeat(
                    id = "beat-1",
                    narrationText = "A short narration",
                    estimatedStartSeconds = 8f,
                    estimatedDurationSeconds = 5f,
                )),
                estimatedDurationSeconds = 10,
            ),
            storyboard = listOf(StoryboardScene(
                id = "scene-1",
                title = "Opening",
                purpose = "Introduce the topic",
                narrationBeatIds = listOf("missing-beat"),
            )),
        )
        val errors = DirectorPlanReview.validate(plan)
        assertTrue(errors.any { it.contains("extends beyond") })
        assertTrue(errors.any { it.contains("missing narration beat") })
    }

    @Test
    fun rejectsDuplicateStoryboardSceneAndShotIds() {
        val duplicateShot = StoryboardShot(id = "same-shot", description = "Visual", durationSeconds = 2f)
        val plan = samplePlan().copy(
            storyboard = listOf(
                StoryboardScene(
                    id = "same-scene", title = "First", purpose = "First purpose",
                    shots = listOf(duplicateShot),
                ),
                StoryboardScene(
                    id = "same-scene", title = "Second", purpose = "Second purpose",
                    shots = listOf(duplicateShot),
                ),
            ),
        )
        val errors = DirectorPlanReview.validate(plan)
        assertTrue(errors.any { it.contains("duplicate scene IDs") })
        assertTrue(errors.any { it.contains("duplicate shot IDs") })
    }

    @Test
    fun rejectsUntrustedResearchUrlsAndBlankModelIdentifiers() {
        val plan = samplePlan().copy(
            script = ProductionScript(
                title = "Test",
                logline = "Draft",
                narration = listOf(ScriptBeat(
                    id = "",
                    narrationText = "A narration beat",
                    sourceUrls = listOf("https://attacker.example/source"),
                    estimatedStartSeconds = 0f,
                    estimatedDurationSeconds = 2f,
                )),
                estimatedDurationSeconds = 10,
                researchSources = listOf(ResearchSource(
                    title = "Lookalike source",
                    sourceUrl = "https://en.wikipedia.org.attacker.example/page",
                    provider = "Unknown",
                )),
                claims = listOf(ResearchClaim(id = "", text = "A tracked claim")),
            ),
            storyboard = listOf(StoryboardScene(
                id = "",
                title = "Opening",
                purpose = "Introduce the subject",
                shots = listOf(StoryboardShot(
                    id = "",
                    description = "A visual",
                    durationSeconds = 2f,
                )),
            )),
        )
        val errors = DirectorPlanReview.validate(plan)
        assertTrue(errors.any { it.contains("untrusted URL") })
        assertTrue(errors.any { it.contains("Narration beat 1") })
        assertTrue(errors.any { it.contains("trusted research library") })
        assertTrue(errors.any { it.contains("Research claim 1") })
        assertTrue(errors.any { it.contains("Storyboard scene 1") })
        assertTrue(errors.any { it.contains("shot 1") })
    }

    @Test
    fun claimCannotBeMarkedSupportedWithoutAnExplicitCitation() {
        val script = ProductionScript(
            title = "Stars",
            logline = "Draft",
            narration = emptyList(),
            estimatedDurationSeconds = 30,
            claims = listOf(ResearchClaim(id = "claim-1", text = "Stars form in nebulae")),
        )
        assertThrows(IllegalArgumentException::class.java) {
            DirectorPlanReview.setClaimReviewStatus(
                script, "claim-1", ClaimReviewStatus.SUPPORTED,
            )
        }
    }

    @Test
    fun claimCitationAndReviewStatusAreTrackedIndependentlyOfBeatSourceLeads() {
        val source = ResearchSource("Star formation paper", "https://doi.org/10.1234/stars", "OpenAlex")
        val script = ProductionScript(
            title = "Stars",
            logline = "Draft",
            narration = listOf(ScriptBeat(
                id = "beat-1", narrationText = "Stars form in nebulae",
                estimatedStartSeconds = 0f, estimatedDurationSeconds = 5f,
            )),
            estimatedDurationSeconds = 30,
            researchSources = listOf(source),
            claims = listOf(ResearchClaim(id = "claim-1", text = "Stars form in nebulae")),
        )
        val cited = DirectorPlanReview.attachClaimCitation(script, "claim-1", source.sourceUrl, "Results, section 2")
        assertEquals(FactCheckStatus.IN_PROGRESS, cited.factCheckStatus)
        assertEquals(ClaimReviewStatus.NOT_REVIEWED, cited.claims.single().reviewStatus)
        val reviewed = DirectorPlanReview.setClaimReviewStatus(cited, "claim-1", ClaimReviewStatus.SUPPORTED)
        assertEquals(FactCheckStatus.REVIEWED, reviewed.factCheckStatus)
        assertTrue(DirectorPlanReview.validate(
            DirectorPlan(brief = ProductionBrief("Stars"), script = reviewed),
        ).isEmpty())
    }

    @Test
    fun refusesCitationFromUntrustedResearchUrlEvenWhenPresentInProjectLibrary() {
        val source = ResearchSource("Lookalike", "https://en.wikipedia.org.attacker.example/page", "Unknown")
        val script = ProductionScript(
            title = "Test",
            logline = "Draft",
            narration = emptyList(),
            estimatedDurationSeconds = 30,
            researchSources = listOf(source),
            claims = listOf(ResearchClaim(id = "claim-1", text = "A factual claim")),
        )
        assertThrows(IllegalArgumentException::class.java) {
            DirectorPlanReview.attachClaimCitation(script, "claim-1", source.sourceUrl)
        }
    }

    @Test
    fun citationLocatorAndReviewerNotePersistWithClaimReview() {
        val source = ResearchSource("Star formation paper", "https://doi.org/10.1234/stars", "OpenAlex")
        val script = ProductionScript(
            title = "Stars",
            logline = "Draft",
            narration = emptyList(),
            estimatedDurationSeconds = 30,
            researchSources = listOf(source),
            claims = listOf(ResearchClaim(id = "claim-1", text = "Stars form in nebulae")),
        )
        val cited = DirectorPlanReview.attachClaimCitation(
            script, "claim-1", source.sourceUrl, "Section 2.1 · Figure 3",
        )
        val reviewed = DirectorPlanReview.setClaimReviewStatus(
            cited, "claim-1", ClaimReviewStatus.SUPPORTED, "Compared with the original paper.",
        )
        assertEquals("Section 2.1 · Figure 3", reviewed.claims.single().citations.single().locator)
        assertEquals("Compared with the original paper.", reviewed.claims.single().reviewerNote)
        assertEquals(FactCheckStatus.REVIEWED, reviewed.factCheckStatus)
    }

    @Test
    fun contradictedClaimRequiresScriptRevision() {
        val script = ProductionScript(
            title = "Test",
            logline = "Draft",
            narration = emptyList(),
            estimatedDurationSeconds = 10,
            claims = listOf(ResearchClaim(id = "claim", text = "A claim")),
        )
        val reviewed = DirectorPlanReview.setClaimReviewStatus(
            script, "claim", ClaimReviewStatus.CONTRADICTED,
        )
        assertEquals(FactCheckStatus.NEEDS_REVISION, reviewed.factCheckStatus)
    }

    @Test
    fun reviewedStatusCannotBeClaimedWhenAnyClaimIsUncitedOrUnreviewed() {
        val script = ProductionScript(
            title = "Stars",
            logline = "Draft",
            narration = emptyList(),
            estimatedDurationSeconds = 30,
            factCheckStatus = FactCheckStatus.REVIEWED,
            claims = listOf(ResearchClaim(id = "claim-1", text = "Stars form in nebulae")),
        )
        assertTrue(DirectorPlanReview.validate(
            DirectorPlan(brief = ProductionBrief("Stars"), script = script),
        ).any { it.contains("cannot be marked reviewed") })
    }

    @Test
    fun rejectsMalformedDirectorActionJsonPayload() {
        val plan = samplePlan().copy(actions = listOf(
            DirectorAction(
                id = "bad-json",
                type = DirectorActionType.CREATE_SCENE,
                parametersJson = "{not-json",
                rationale = "Test",
            ),
        ))
        assertTrue(DirectorPlanReview.validate(plan).any { it.contains("JSON object payload") })
    }
 
    @Test
    fun rejectsStoryboardWithoutShotsAndUncoveredNarrationBeats() {
        val script = ProductionScript(
            title = "Test", logline = "Draft",
            narration = listOf(
                ScriptBeat(id = "beat-a", narrationText = "A", estimatedStartSeconds = 0f, estimatedDurationSeconds = 10f),
                ScriptBeat(id = "beat-b", narrationText = "B", estimatedStartSeconds = 10f, estimatedDurationSeconds = 10f),
            ), estimatedDurationSeconds = 20,
        )
        val plan = samplePlan().copy(script = script, storyboard = listOf(
            StoryboardScene(id = "scene", title = "Only A", purpose = "A",
                narrationBeatIds = listOf("beat-a"), shots = emptyList()),
        ))
        val errors = DirectorPlanReview.validate(plan)
        assertTrue(errors.any { it.contains("contains no shots") })
        assertTrue(errors.any { it.contains("without scene coverage") })
    }

    @Test
    fun rejectsStoryboardDurationThatDriftsFromScript() {
        val script = ProductionScript(
            title = "Test", logline = "Draft",
            narration = listOf(ScriptBeat(id = "beat", narrationText = "A", estimatedStartSeconds = 0f, estimatedDurationSeconds = 60f)),
            estimatedDurationSeconds = 60,
        )
        val plan = samplePlan().copy(script = script, storyboard = listOf(
            StoryboardScene(id = "scene", title = "Scene", purpose = "Purpose",
                narrationBeatIds = listOf("beat"), shots = listOf(StoryboardShot(id = "shot", description = "Visual", durationSeconds = 5f))),
        ))
        assertTrue(DirectorPlanReview.validate(plan).any { it.contains("differs substantially") })
    }

    @Test
    fun acceptsStoryboardDurationWithinToleranceAndFullBeatCoverage() {
        val script = ProductionScript(
            title = "Test", logline = "Draft",
            narration = listOf(
                ScriptBeat(id = "beat1", narrationText = "A", estimatedStartSeconds = 0f, estimatedDurationSeconds = 30f),
                ScriptBeat(id = "beat2", narrationText = "B", estimatedStartSeconds = 30f, estimatedDurationSeconds = 30f),
            ), estimatedDurationSeconds = 60,
        )
        val plan = samplePlan().copy(script = script, storyboard = listOf(
            StoryboardScene(id = "scene", title = "Scene", purpose = "Purpose",
                narrationBeatIds = listOf("beat1", "beat2"), shots = listOf(
                    StoryboardShot(id = "shot1", description = "Visual 1", durationSeconds = 55f),
                    StoryboardShot(id = "shot2", description = "Visual 2", durationSeconds = 5f),
                )),
        ))
        assertTrue(DirectorPlanReview.validate(plan).isEmpty())
    }

    @Test
    fun acceptsBriefOnlyDraft() {
        assertTrue(DirectorPlanReview.validate(samplePlan()).isEmpty())
    }
}
