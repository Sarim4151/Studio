package com.sarim.studio.editor

import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.StudioProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMotionAssetMatchingTest {
    private fun asset(title: String) = AssetRecord(
        title = title,
        type = AssetType.IMAGE,
        mimeType = "image/png",
        relativePath = "originals/$title.png",
        byteSize = 100,
        sha256 = title.hashCode().toString(),
        licenseId = "CC0-1.0",
    )

    @Test fun imagesArePlacedOnlyWhenTheirTitlesMatchSceneContent() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(
                topic = "Orbital motion",
                keyPoints = listOf("Quantum branches"),
                durationSeconds = 30,
            ),
        )
        val updated = AutoMotionGraphicsGenerator.attachAssets(
            project,
            listOf(asset("Orbital motion telescope"), asset("Quantum branches diagram")),
        )
        assertTrue(updated.scenes.first().images.isNotEmpty())
        assertTrue(updated.scenes[1].images.isNotEmpty())
        assertTrue(updated.scenes.first().images.single().textureRelativePath.contains("Orbital"))
        assertTrue(updated.scenes[1].images.single().textureRelativePath.contains("Quantum"))
    }

    @Test fun unrelatedImageIsNotInsertedAsDecorativeFiller() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(topic = "Orbital motion", durationSeconds = 30),
        )
        val updated = AutoMotionGraphicsGenerator.attachAssets(project, listOf(asset("Ancient pottery vase")))
        assertEquals(0, updated.scenes.sumOf { it.images.size })
    }
}
