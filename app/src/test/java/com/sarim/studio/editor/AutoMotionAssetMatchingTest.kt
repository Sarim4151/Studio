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

    @Test fun assetRankingPrefersExactTopicAndKeyPointCoverage() {
        val brief = AutoMotionBrief(
            topic = "Quantum mechanics",
            keyPoints = listOf("Wave function", "Many worlds interpretation"),
            durationSeconds = 60,
        )
        val strong = AutoMotionAssetPlanner.relevance(
            "Quantum mechanics wave function many worlds interpretation",
            brief,
        )
        val weak = AutoMotionAssetPlanner.relevance("Quantum experiment", brief)
        assertTrue("A result covering the topic and key points should rank higher", strong > weak)
    }

    @Test fun assetRankingCanMatchLaterKeyPoints() {
        val brief = AutoMotionBrief(
            topic = "Science",
            keyPoints = listOf("Gravity", "Electromagnetism", "Quantum entanglement", "Wave function"),
            durationSeconds = 60,
        )
        assertTrue(AutoMotionAssetPlanner.relevance("Wave function diagram", brief) > 0)
    }

    @Test fun unrelatedImageIsNotInsertedAsDecorativeFiller() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(topic = "Orbital motion", durationSeconds = 30),
        )
        val updated = AutoMotionGraphicsGenerator.attachAssets(project, listOf(asset("Ancient pottery vase")))
        assertEquals(0, updated.scenes.sumOf { it.images.size })
    }
    @Test fun visualSuitabilityPrefersAdequateResolutionAndProjectAspectRatio() {
        val brief = AutoMotionBrief(topic = "Orbital motion", durationSeconds = 30)
        val lowResolution = asset("Orbital motion telescope").copy(imageWidth = 640, imageHeight = 480)
        val frameMatched = asset("Orbital motion telescope").copy(imageWidth = 1920, imageHeight = 1080)
        val portrait = asset("Orbital motion telescope").copy(imageWidth = 1080, imageHeight = 1920)

        val ranked = AutoMotionAssetPlanner.selectRelevantLocalAssets(
            brief,
            listOf(lowResolution, portrait, frameMatched),
            targetAspectRatio = 16f / 9f,
        )

        assertEquals(frameMatched.imageWidth, ranked.first().imageWidth)
        assertTrue(
            AutoMotionAssetPlanner.visualSuitabilityScore(0, 0, 16f / 9f) == 0,
        )
    }

    @Test fun portraitProjectsPreferPortraitReferenceImages() {
        val brief = AutoMotionBrief(topic = "Orbital motion", durationSeconds = 30)
        val landscape = asset("Orbital motion telescope").copy(imageWidth = 1920, imageHeight = 1080)
        val portrait = asset("Orbital motion telescope").copy(imageWidth = 1080, imageHeight = 1920)
        val ranked = AutoMotionAssetPlanner.selectRelevantLocalAssets(
            brief,
            listOf(landscape, portrait),
            targetAspectRatio = 9f / 16f,
        )
        assertEquals(portrait.imageHeight, ranked.first().imageHeight)
    }


    @Test fun directorShotDescriptionsAndVisualElementsArePersistedAsSceneHints() {
        val brief = AutoMotionBrief(
            topic = "Astronomy",
            durationSeconds = 30,
            directorStoryboard = listOf(
                com.sarim.studio.ai.StoryboardScene(
                    title = "Deep field",
                    purpose = "A visual overview",
                    shots = listOf(
                        com.sarim.studio.ai.StoryboardShot(
                            description = "A telescope reveals a distant emission nebula",
                            visualElements = listOf("Nebula clouds", "Deep field stars"),
                            durationSeconds = 15f,
                        ),
                    ),
                ),
                com.sarim.studio.ai.StoryboardScene(
                    title = "Closing",
                    purpose = "A final thought",
                    shots = emptyList(),
                ),
            ),
        )

        val generated = AutoMotionGraphicsGenerator.generateInto(StudioProject(title = "Draft"), brief)

        assertTrue(generated.scenes.first().visualSearchHints.contains("A telescope reveals a distant emission nebula"))
        assertTrue(generated.scenes.first().visualSearchHints.contains("Nebula clouds"))
        assertTrue(generated.scenes.last().visualSearchHints.contains("Closing"))
        assertTrue(generated.scenes.last().visualSearchHints.none { it.contains("nebula", ignoreCase = true) })
    }

    @Test fun shotSpecificCompositionCueCanDriveAssetPlacement() {
        val brief = AutoMotionBrief(
            topic = "Astronomy",
            durationSeconds = 30,
            directorStoryboard = listOf(
                com.sarim.studio.ai.StoryboardScene(
                    title = "Deep field",
                    purpose = "A visual overview",
                    shots = listOf(
                        com.sarim.studio.ai.StoryboardShot(
                            description = "A telescope reveals a distant emission nebula",
                            visualElements = listOf("Nebula clouds", "Deep field stars"),
                            durationSeconds = 15f,
                        ),
                    ),
                ),
                com.sarim.studio.ai.StoryboardScene(
                    title = "Closing",
                    purpose = "A final thought",
                    shots = emptyList(),
                ),
            ),
        )
        val generated = AutoMotionGraphicsGenerator.generateInto(StudioProject(title = "Draft"), brief)
        val updated = AutoMotionGraphicsGenerator.attachAssets(
            generated,
            listOf(asset("Nebula deep field"), asset("Unrelated pottery")),
        )

        assertEquals(
            "Nebula deep field",
            updated.scenes.first().images.single().textureRelativePath.substringAfterLast('/').removeSuffix(".png"),
        )
        assertTrue(updated.scenes.first().visualSearchHints.any { it.contains("nebula", ignoreCase = true) })
    }

}
