package com.sarim.studio.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioProjectTest {
    @Test
    fun projectRoundTripsThroughJson() {
        val project = StudioProject(
            title = "MWI Documentary",
            scenes = listOf(
                StudioScene(
                    title = "Quantum Superposition",
                    graphics = listOf(
                        GraphicElement(
                            kind = GraphicElementKind.ELLIPSE,
                            x = 0.2f,
                            y = 0.3f,
                            width = 0.4f,
                            height = 0.4f,
                        ),
                    ),
                ),
            ),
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

    @Test
    fun olderSceneDocumentsCanOmitGraphics() {
        val scene = Json.decodeFromString<StudioScene>("""{"title":"Legacy scene"}""")
        assertTrue(scene.graphics.isEmpty())
    }

    @Test
    fun assetProvenanceRoundTrips() {
        val asset = AssetRecord(
            title = "Nebula",
            type = AssetType.IMAGE,
            mimeType = "image/jpeg",
            relativePath = "originals/nebula.jpg",
            byteSize = 1234,
            sha256 = "a".repeat(64),
            provider = "NASA",
            sourceUrl = "https://example.org/nebula",
            licenseId = "NASA-MEDIA",
        )
        val encoded = Json.encodeToString(AssetRecord.serializer(), asset)
        val restored = Json.decodeFromString(AssetRecord.serializer(), encoded)
        assertEquals(asset, restored)
    }
}
