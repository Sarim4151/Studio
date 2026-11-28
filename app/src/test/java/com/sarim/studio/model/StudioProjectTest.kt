package com.sarim.studio.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class StudioProjectTest {
    @Test
    fun projectRoundTripsThroughJson() {
        val project = StudioProject(
            title = "MWI Documentary",
            scenes = listOf(StudioScene(title = "Quantum Superposition")),
        )
        val encoded = Json.encodeToString(StudioProject.serializer(), project)
        val restored = Json.decodeFromString(StudioProject.serializer(), encoded)
        assertEquals(project, restored)
    }

    @Test
    fun projectDefaultsToLandscapeAndTwentyFourFps() {
        val project = StudioProject(title = "Test")
        assertEquals(1920, project.width)
        assertEquals(1080, project.height)
        assertEquals(24, project.framesPerSecond)
    }
}
