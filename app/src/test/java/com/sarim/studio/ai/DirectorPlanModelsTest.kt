package com.sarim.studio.ai

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class DirectorPlanModelsTest {
    @Test fun planRoundTrips() {
        val plan = DirectorPlan(
            brief = ProductionBrief(topic = "Many-Worlds Interpretation"),
            script = ProductionScript(
                title = "Many Worlds",
                logline = "A guide to quantum interpretations",
                narration = listOf(ScriptBeat(narrationText = "Imagine a quantum coin.", estimatedStartSeconds = 0f, estimatedDurationSeconds = 5f)),
                estimatedDurationSeconds = 600,
            ),
            actions = listOf(DirectorAction(
                type = DirectorActionType.CREATE_SCENE,
                parametersJson = """{"title":"Opening"}""",
                rationale = "Establish the central question",
            )),
        )
        val restored = Json.decodeFromString<DirectorPlan>(Json.encodeToString(plan))
        assertEquals(plan, restored)
    }

    @Test fun productionBriefRejectsEmptyTopicAndUnreasonableDuration() {
        assertThrows(IllegalArgumentException::class.java) { ProductionBrief(topic = " ") }
        assertThrows(IllegalArgumentException::class.java) { ProductionBrief(topic = "Topic", targetDurationSeconds = 0) }
    }

    @Test fun productionBriefPersistsBoundedUserSuppliedKeyPoints() {
        val brief = ProductionBrief(
            topic = "Ocean circulation",
            keyPoints = listOf("Warm currents transport heat", "Cold dense water sinks"),
        )
        val restored = Json.decodeFromString<ProductionBrief>(Json.encodeToString(brief))
        assertEquals(brief, restored)
        assertThrows(IllegalArgumentException::class.java) {
            ProductionBrief(topic = "Topic", keyPoints = List(25) { "Point $it" })
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductionBrief(topic = "Topic", keyPoints = listOf("   "))
        }
    }

    @Test fun productionBriefBoundsAllProviderInputFields() {
        assertThrows(IllegalArgumentException::class.java) {
            ProductionBrief(topic = "T".repeat(241))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductionBrief(topic = "Topic", audience = "A".repeat(121))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductionBrief(topic = "Topic", language = "L".repeat(65))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductionBrief(topic = "Topic", tone = "T".repeat(161))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductionBrief(topic = "Topic", visualDirection = "V".repeat(241))
        }
    }

    @Test fun generatedActionsStartAsProposals() {
        val action = DirectorAction(
            type = DirectorActionType.SEARCH_ASSETS,
            parametersJson = """{"query":"galaxy"}""",
            rationale = "Find suitable imagery",
        )
        assertEquals(DirectorActionStatus.PROPOSED, action.status)
        assertFalse(action.requiresApproval)
    }
}
