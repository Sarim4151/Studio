package com.sarim.studio.editor

import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import com.sarim.studio.media.VideoExportValidator
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMotionGraphicsGeneratorTest {
    @Test fun createsEditableScenesAndPreservesExactRequestedDuration() {
        val base = StudioProject(title = "Draft", width = 1280, height = 720, framesPerSecond = 30)
        val result = AutoMotionGraphicsGenerator.generateInto(
            base,
            AutoMotionBrief(
                topic = "Ocean currents",
                keyPoints = listOf("Warm water moves energy", "Cold water sinks"),
                durationSeconds = 61,
                style = AutoMotionStyle.SCIENCE,
            ),
        )
        assertEquals("Ocean currents", result.title)
        assertEquals("Ocean currents", result.directorPlan?.brief?.topic)
        assertEquals(61, result.directorPlan?.brief?.targetDurationSeconds)
        assertEquals(listOf("Warm water moves energy", "Cold water sinks"), result.directorPlan?.brief?.keyPoints)
        assertTrue(result.directorPlan?.brief?.factualResearchRequired ?: false)
        assertEquals(result.scenes.size, result.directorPlan?.storyboard?.size)
        assertEquals(result.scenes.map { it.id }, result.directorPlan?.storyboard?.map { it.id })
        assertTrue(result.directorPlan?.storyboard?.dropLast(1)
            ?.all { it.shots.single().transitionToNext == "Fade through black" } == true)
        assertEquals("End", result.directorPlan?.storyboard?.last()?.shots?.single()?.transitionToNext)
        assertTrue(result.directorPlan?.script != null)
        assertEquals(61 * 30, result.durationFrames)
        assertEquals(1280, result.width)
        assertEquals(720, result.height)
        assertTrue(result.scenes.size >= 2)
        assertEquals(result.durationFrames, result.scenes.sumOf { it.durationFrames })
        assertTrue(VideoExportValidator.inspect(result).canExport)
        val openingFades = result.scenes.first().graphics.takeLast(2)
        assertEquals(1f, openingFades.first().startAlpha, 0f)
        assertEquals(0f, openingFades.first().endAlpha, 0f)
        assertEquals(0f, openingFades.last().startAlpha, 0f)
        assertEquals(1f, openingFades.last().endAlpha, 0f)
        assertTrue(result.scenes.all { scene ->
            scene.graphics.isNotEmpty() &&
                scene.layers.isNotEmpty() &&
                scene.tracks.any { track -> track.kind == TimelineTrackKind.VECTOR &&
                    track.clips.single().durationFrames == scene.durationFrames } &&
                scene.particleEmitters.isNotEmpty() && scene.camera.keyframes.size == 2 &&
                scene.graphics.takeLast(2).all { it.kind == GraphicElementKind.RECTANGLE }
        })
        assertTrue(result.scenes.any { scene ->
            scene.graphics.any { it.kind == GraphicElementKind.TEXT && it.text.contains("Warm") }
        })
    }

    @Test fun modelStoryboardDirectsEditableSceneTitlesAndVisualElements() {
        val storyboard = listOf(
            com.sarim.studio.ai.StoryboardScene(
                id = "model-scene-1",
                title = "Branching possibilities",
                purpose = "A branching wave function illustrates alternative outcomes",
                shots = listOf(com.sarim.studio.ai.StoryboardShot(
                    id = "model-shot-1",
                    description = "The wave branches into distinct paths",
                    visualElements = listOf("Branching wave paths", "Probability amplitudes"),
                    durationSeconds = 8f,
                )),
            ),
            com.sarim.studio.ai.StoryboardScene(
                id = "model-scene-2",
                title = "Decoherence",
                purpose = "Interactions make branches stop interfering",
                shots = listOf(com.sarim.studio.ai.StoryboardShot(
                    id = "model-shot-2",
                    description = "Show environmental interaction",
                    visualElements = listOf("Environment particles", "Separated branches"),
                    durationSeconds = 8f,
                )),
            ),
        )
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(
                topic = "Many-Worlds Interpretation",
                keyPoints = listOf("The wave function does not collapse"),
                durationSeconds = 30,
                directorStoryboard = storyboard,
            ),
        )
        assertEquals("Branching possibilities", generated.scenes.first().title)
        assertEquals("Decoherence", generated.scenes.last().title)
        val firstSceneText = generated.scenes.first().graphics
            .filter { it.kind == GraphicElementKind.TEXT }.joinToString(" ") { it.text }
        assertTrue(firstSceneText.contains("branching wave function"))
        val firstSceneGraphics = generated.scenes.first().graphics
        assertTrue(firstSceneGraphics.count { it.kind == GraphicElementKind.LINE } >= 5)
        assertTrue(firstSceneGraphics.count { it.kind == GraphicElementKind.ELLIPSE } >= 6)
        assertTrue(generated.directorPlan?.storyboard?.first()?.title == "Branching possibilities")
        assertEquals(generated.scenes.map { it.id }, generated.directorPlan?.storyboard?.map { it.id })
        assertTrue(com.sarim.studio.ai.DirectorPlanReview.validate(requireNotNull(generated.directorPlan)).isEmpty())
        assertTrue(VideoExportValidator.inspect(generated).canExport)
    }

    @Test fun directorVisualCuesSelectEditableOrbitTimelineComparisonAndChartDiagrams() {
        val cues = listOf(
            "Orbiting planet and satellite",
            "Historical timeline sequence",
            "Compare two alternative models",
            "Probability data chart",
        )
        val storyboard = cues.mapIndexed { index, cue ->
            com.sarim.studio.ai.StoryboardScene(
                id = "cue-scene-$index",
                title = "Visual $index",
                purpose = "Explain $cue",
                shots = listOf(com.sarim.studio.ai.StoryboardShot(
                    id = "cue-shot-$index",
                    description = "Show $cue",
                    visualElements = listOf(cue),
                    durationSeconds = 15f,
                )),
            )
        }
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Visual systems", durationSeconds = 60, directorStoryboard = storyboard),
        )
        assertEquals(4, generated.scenes.size)
        generated.scenes.forEach { scene ->
            assertTrue(scene.graphics.any { it.kind == GraphicElementKind.ELLIPSE ||
                it.kind == GraphicElementKind.ROUNDED_RECTANGLE })
            assertTrue(scene.graphics.all { it.width >= 0f && it.height >= 0f })
        }
        assertTrue(generated.scenes[0].graphics.count { it.kind == GraphicElementKind.ELLIPSE } >= 4)
        assertTrue(generated.scenes[1].graphics.count { it.kind == GraphicElementKind.ELLIPSE } >= 5)
        assertTrue(generated.scenes[2].graphics.count { it.kind == GraphicElementKind.ROUNDED_RECTANGLE } >= 2)
        assertTrue(generated.scenes[3].graphics.count { it.kind == GraphicElementKind.ROUNDED_RECTANGLE } >= 4)
    }

    @Test fun usesNeutralPlaceholdersRatherThanInventingFactsWhenNoPointsAreProvided() {
        val result = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Many-Worlds Interpretation", durationSeconds = 30),
        )
        val generatedText = result.scenes.flatMap { it.graphics }.filter { it.kind == GraphicElementKind.TEXT }
            .joinToString(" ") { it.text }
        assertTrue(generatedText.contains("Many-Worlds Interpretation"))
        assertTrue(generatedText.contains("The central question") || generatedText.contains("The main idea"))
        assertFalse(generatedText.contains("confirmed separate universes"))
    }

    @Test fun localAutomaticAssetSelectionRequiresExplicitCc0AndTopicRelevance() {
        val matchingCc0 = AssetRecord(
            id = "cc0-ocean", title = "Ocean currents", type = AssetType.IMAGE,
            mimeType = "image/jpeg", relativePath = "originals/ocean.jpg",
            byteSize = 100, sha256 = "b".repeat(64), licenseId = "CC0-1.0",
        )
        val matchingUnknown = matchingCc0.copy(id = "unknown", licenseId = "UNKNOWN")
        val unrelatedCc0 = matchingCc0.copy(id = "unrelated", title = "Portrait painting")
        val selected = AutoMotionAssetPlanner.selectRelevantLocalAssets(
            AutoMotionBrief("Ocean currents", durationSeconds = 30),
            listOf(matchingUnknown, unrelatedCc0, matchingCc0),
        )
        assertEquals(listOf("cc0-ocean"), selected.map { it.id })
    }

    @Test fun attachesImportedImagesAsEditableProvenanceLinkedLayers() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Nebulae", durationSeconds = 30),
        )
        val asset = AssetRecord(
            id = "asset-nebula", title = "Nebula image", type = AssetType.IMAGE,
            mimeType = "image/jpeg", relativePath = "originals/nebula.jpg",
            byteSize = 1024, sha256 = "a".repeat(64), provider = "Cleveland Museum of Art",
            licenseId = "CC0-1.0",
        )
        val attached = AutoMotionGraphicsGenerator.attachAssets(generated, listOf(asset))
        val placements = attached.scenes.flatMap { it.images }
        assertEquals(1, placements.size)
        assertTrue(placements.all { it.assetId == asset.id && it.textureRelativePath == asset.relativePath })
        assertTrue(attached.scenes.any { scene -> scene.tracks.any { it.kind == com.sarim.studio.model.TimelineTrackKind.IMAGE } })
        assertEquals(generated.durationFrames, attached.durationFrames)
        assertTrue(VideoExportValidator.inspect(attached).canExport)
    }

    @Test fun sceneAwarePlacementUsesHeadlineMatchOnceAndLeavesUnrelatedAssetsOut() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(
                topic = "Ocean currents",
                keyPoints = listOf("Warm water carries energy", "Cold water sinks"),
                durationSeconds = 60,
            ),
        )
        val matching = AssetRecord(
            id = "ocean-current", title = "Ocean current photograph", type = AssetType.IMAGE,
            mimeType = "image/jpeg", relativePath = "originals/ocean-current.jpg",
            byteSize = 1024, sha256 = "e".repeat(64), licenseId = "CC0-1.0",
        )
        val unrelated = matching.copy(
            id = "pottery", title = "Ancient Roman pottery",
            relativePath = "originals/pottery.jpg",
        )
        val attached = AutoMotionGraphicsGenerator.attachAssets(generated, listOf(matching, unrelated))
        val placements = attached.scenes.flatMap { scene -> scene.images.map { scene.title to it } }
        assertEquals(1, placements.size)
        assertEquals("Opening", placements.single().first)
        assertEquals("ocean-current", placements.single().second.assetId)
        assertTrue(placements.single().second.x in 0f..1f)
        assertTrue(placements.single().second.y in 0f..1f)
        assertTrue(attached.productionAuditNotes.any { it.contains("pottery") && it.contains("not placed") })
    }

    @Test fun localAssetRelevanceNormalizesCommonPluralForms() {
        val asset = AssetRecord(
            id = "nebula", title = "Nebula photograph", type = AssetType.IMAGE,
            mimeType = "image/jpeg", relativePath = "originals/nebula.jpg",
            byteSize = 128, sha256 = "f".repeat(64), licenseId = "CC0-1.0",
        )
        val selected = AutoMotionAssetPlanner.selectRelevantLocalAssets(
            AutoMotionBrief("Nebulae", durationSeconds = 30), listOf(asset),
        )
        assertEquals(listOf("nebula"), selected.map { it.id })
    }

    @Test fun attachAssetsRejectsUnknownOrRestrictedLicences() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Nebulae", durationSeconds = 30),
        )
        val unknown = AssetRecord(
            id = "unknown-license", title = "Nebulae", type = AssetType.IMAGE,
            mimeType = "image/jpeg", relativePath = "originals/nebula.jpg",
            byteSize = 10, sha256 = "c".repeat(64), licenseId = "UNKNOWN",
        )
        val nonCommercial = unknown.copy(id = "nc", licenseId = "CC-BY-NC-4.0")
        val noDerivatives = unknown.copy(id = "nd", licenseId = "CC-BY-ND-4.0")
        val attached = AutoMotionGraphicsGenerator.attachAssets(generated, listOf(unknown, nonCommercial, noDerivatives))
        assertTrue(attached.scenes.none { it.images.isNotEmpty() })
    }

    @Test fun attachAssetsRejectsPathsThatCouldEscapeManagedAssetStorage() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Nebulae", durationSeconds = 30),
        )
        val unsafe = listOf("../private.jpg", "originals/../../private.jpg", "/sdcard/private.jpg", "C:/private.jpg")
            .mapIndexed { index, path ->
                AssetRecord(
                    id = "unsafe-$index", title = "Nebulae", type = AssetType.IMAGE,
                    mimeType = "image/jpeg", relativePath = path,
                    byteSize = 10, sha256 = "d".repeat(64), licenseId = "CC0-1.0",
                )
            }
        val attached = AutoMotionGraphicsGenerator.attachAssets(generated, unsafe)
        assertTrue(attached.scenes.none { it.images.isNotEmpty() })
    }

    @Test fun researchAssistedPipelinePersistsSourceLeadsWithoutClaimingVerification() = kotlinx.coroutines.runBlocking {
        val result = ResearchAssistedProductionPipeline.prepare(
            StudioProject(title = "Draft"),
            AutoMotionBrief(
                topic = "Many-Worlds Interpretation",
                keyPoints = listOf("The wave function does not collapse in the Everett interpretation"),
                durationSeconds = 60,
            ),
            research = { _, _ ->
            com.sarim.studio.ai.ResearchRepository.DiscoveryResult(
                sources = listOf(
                com.sarim.studio.ai.ResearchSource(
                    title = "Many-worlds interpretation",
                    sourceUrl = "https://en.wikipedia.org/?curid=123",
                    provider = "Wikipedia",
                    snippet = "The many-worlds interpretation is an interpretation of quantum mechanics.",
                ),
                com.sarim.studio.ai.ResearchSource(
                    title = "Unsafe source",
                    sourceUrl = "http://example.com/paper",
                    provider = "Unknown",
                ),
                com.sarim.studio.ai.ResearchSource(
                    title = "Credential-bearing source",
                    sourceUrl = "https://en.wikipedia.org/?curid=123&token=secret",
                    provider = "Wikipedia",
                ),
                ),
                warnings = emptyList(),
            )
        })
        val script = requireNotNull(result.project.directorPlan?.script)
        assertEquals(1, result.discoveredSources)
        assertTrue(result.warnings.any { it.contains("Rejected 2") })
        assertTrue(result.project.productionAuditNotes.any { it.contains("Rejected 2") })
        assertEquals(com.sarim.studio.ai.FactCheckStatus.NOT_REVIEWED, script.factCheckStatus)
        assertTrue(script.researchSources.all { it.sourceUrl.startsWith("https://") })
        assertTrue(script.narration.any { it.sourceUrls.isNotEmpty() })
        assertTrue(script.researchNotes.any { it.contains("not claim verification") })
    }

    @Test fun researchAssistedPipelineKeepsDraftUsableWhenResearchIsUnavailable() = kotlinx.coroutines.runBlocking {
        val result = ResearchAssistedProductionPipeline.prepare(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Orbital mechanics", durationSeconds = 30),
            research = { _, _ ->
            com.sarim.studio.ai.ResearchRepository.DiscoveryResult(
                sources = emptyList(),
                warnings = listOf("Wikipedia unavailable · offline"),
            )
        })
        val script = requireNotNull(result.project.directorPlan?.script)
        assertEquals(0, result.discoveredSources)
        assertEquals(com.sarim.studio.ai.FactCheckStatus.NOT_REVIEWED, script.factCheckStatus)
        assertTrue(result.warnings.any { it.contains("unavailable") })
        assertTrue(script.researchNotes.any { it.contains("Wikipedia unavailable") })
        assertTrue(result.project.productionAuditNotes.any { it.contains("Wikipedia unavailable") })
        assertTrue(script.narration.isNotEmpty())
    }

    @Test fun infographicPresetBuildsAnimatedBarsFromSuppliedValues() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(
                topic = "Planet comparison",
                durationSeconds = 30,
                preset = AutoMotionPreset.INFOGRAPHIC,
                dataPoints = listOf(
                    AutoMotionDataPoint("Earth", 5f),
                    AutoMotionDataPoint("Mars", 2f),
                    AutoMotionDataPoint("Jupiter", 8f),
                ),
            ),
        )
        val firstScene = generated.scenes.first()
        assertTrue(firstScene.graphics.any { it.kind == GraphicElementKind.TEXT && it.text == "Earth" })
        assertTrue(firstScene.graphics.any { it.kind == GraphicElementKind.TEXT && it.text == "Jupiter" })
        assertTrue(firstScene.graphics.any { it.kind == GraphicElementKind.ROUNDED_RECTANGLE && it.width > 0.19f })
        assertTrue(VideoExportValidator.inspect(generated).canExport)
    }

    @Test fun clampsGeneratedFrameRateToSupportedExportLimit() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft", framesPerSecond = 120),
            AutoMotionBrief("Motion test", durationSeconds = 30),
        )
        assertEquals(60, generated.framesPerSecond)
        assertEquals(30 * 60, generated.durationFrames)
        assertTrue(VideoExportValidator.inspect(generated).canExport)
    }

    @Test fun supportsDistinctAutomaticVideoFormats() {
        val promo = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("New product", durationSeconds = 30, preset = AutoMotionPreset.SOCIAL_PROMO),
        )
        assertEquals("Hook", promo.scenes.first().title)
        assertEquals("Call to action", promo.scenes.last().title)
        assertTrue(promo.directorPlan?.brief?.visualDirection?.contains("social promo") == true)

        val kinetic = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("A short poem", durationSeconds = 30, preset = AutoMotionPreset.KINETIC_TYPE),
        )
        assertEquals("Title sequence", kinetic.scenes.first().title)
        assertEquals("Sign off", kinetic.scenes.last().title)
    }

    @Test fun fifteenMinuteGenerationAlignsWithResumableRenderSegments() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Many-Worlds Interpretation", durationSeconds = 900),
        )
        assertEquals(900 * 24, generated.durationFrames)
        val boundaries = generated.scenes.dropLast(1).runningFold(0) { total, scene ->
            total + scene.durationFrames
        }.drop(1)
        val segments = com.sarim.studio.render.RenderSegmentPlanner.plan(
            generated.durationFrames, 5 * 60 * 24, boundaries,
        )
        assertEquals(3, segments.size)
        assertEquals(0, segments.first().startFrame)
        assertEquals(generated.durationFrames, segments.last().endFrameExclusive)
        assertTrue(segments.zipWithNext().all { (a, b) -> a.endFrameExclusive == b.startFrame })
    }

    @Test fun longUnbrokenWordsAreWrappedWithoutExceedingTextLineLimit() {
        val longWord = "x".repeat(180)
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Long topic", listOf(longWord), durationSeconds = 30),
        )
        val textLines = generated.scenes.flatMap { it.graphics }
            .filter { it.kind == GraphicElementKind.TEXT }.map { it.text }
        assertTrue(textLines.all { it.length <= 26 })
    }

    @Test fun generatedProjectAndStoryboardSurviveProjectSerialization() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Orbital motion", listOf("Gravity changes trajectories"), 45, AutoMotionStyle.NEON),
        )
        val json = Json { encodeDefaults = true }
        val restored = json.decodeFromString<StudioProject>(
            json.encodeToString(StudioProject.serializer(), generated),
        )
        assertEquals(generated, restored)
    }

    @Test fun ambientChoreographySpreadsMotionAcrossTheWholeScene() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Orbital motion", durationSeconds = 90),
        )
        val scene = generated.scenes.first()
        val accents = scene.graphics.filter {
            it.kind == GraphicElementKind.ELLIPSE &&
                it.width == 0.016f &&
                it.height == 0.016f &&
                it.text.isEmpty() &&
                it.startSeconds >= 1.25f
        }
        assertTrue(accents.size >= 3)
        assertTrue(accents.last().startSeconds > scene.durationFrames / 24f * 0.5f)
        assertTrue(accents.all {
            it.durationSeconds > 0f &&
                it.startSeconds + it.durationSeconds <= scene.durationFrames / 24f + 0.001f &&
                it.startX != it.endX &&
                it.startAlpha == 0f &&
                it.endAlpha > 0f
        })
    }

    @Test fun createsResearchFlaggedNarrationDraftAndLinksItToStoryboard() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(
                topic = "Many-Worlds Interpretation",
                keyPoints = listOf("The wave function does not collapse in the Everett interpretation"),
                durationSeconds = 60,
            ),
        )
        val plan = requireNotNull(generated.directorPlan)
        val script = requireNotNull(plan.script)
        assertEquals(60, script.estimatedDurationSeconds)
        assertEquals(com.sarim.studio.ai.FactCheckStatus.NOT_REVIEWED, script.factCheckStatus)
        assertEquals(1, script.claims.size)
        assertEquals(
            "The wave function does not collapse in the Everett interpretation",
            script.claims.single().text,
        )
        assertTrue(script.claims.single().narrationBeatId in script.narration.map { it.id })
        assertTrue(script.claims.single().citations.isEmpty())
        assertTrue(plan.brief.factualResearchRequired)
        assertTrue(script.researchNotes.isNotEmpty())
        assertTrue(script.narration.any { it.narrationText.contains("wave function does not collapse") })
        assertEquals(generated.scenes.size, script.narration.size)
        val beatIds = script.narration.map { it.id }.toSet()
        assertTrue(plan.storyboard.all { scene -> scene.narrationBeatIds.size == 1 && scene.narrationBeatIds.single() in beatIds })
        assertTrue(com.sarim.studio.ai.DirectorPlanReview.validate(plan).isEmpty())
    }

    @Test fun rejectsInvalidBriefs() {
        assertTrue(runCatching { AutoMotionBrief(" ", durationSeconds = 20) }.isFailure)
        assertTrue(runCatching { AutoMotionBrief("Topic", durationSeconds = 10) }.isFailure)
        assertTrue(runCatching { AutoMotionBrief("Topic", keyPoints = listOf("x".repeat(181))) }.isFailure)
        assertTrue(runCatching { AutoMotionDataPoint("Invalid", -1f) }.isFailure)
        assertTrue(runCatching {
            AutoMotionBrief("Topic", dataPoints = (1..9).map { AutoMotionDataPoint("P$it", it.toFloat()) })
        }.isFailure)
        assertTrue(runCatching {
            AutoMotionBrief("Topic", directorStoryboard = List(121) { index ->
                com.sarim.studio.ai.StoryboardScene(title = "Scene $index", purpose = "Purpose")
            })
        }.isFailure)
    }

    @Test fun skippedAssetAndProceduralFallbackAreRecordedInProject() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"), AutoMotionBrief("Ocean currents", durationSeconds = 30),
        )
        val rejected = AssetRecord(
            title = "Unknown rights image", type = AssetType.IMAGE, mimeType = "image/jpeg",
            relativePath = "originals/unknown.jpg", byteSize = 100, sha256 = "hash",
            provider = "Unknown source", licenseId = "UNKNOWN",
        )
        val audited = AutoMotionGraphicsGenerator.attachAssets(generated, listOf(rejected))
        assertTrue(audited.productionAuditNotes.any { it.contains("Skipped asset") && it.contains("licence") })
        assertTrue(audited.productionAuditNotes.any { it.contains("procedural") })
    }

    @Test fun eligibleButIrrelevantAssetsAreRecordedAsNotPlaced() {
        val generated = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"), AutoMotionBrief("Ocean currents", durationSeconds = 30),
        )
        val unrelated = AssetRecord(
            title = "Ancient Roman pottery", type = AssetType.IMAGE, mimeType = "image/jpeg",
            relativePath = "originals/pottery.jpg", byteSize = 100, sha256 = "hash",
            provider = "Wikimedia Commons", licenseId = "CC0",
        )
        val audited = AutoMotionGraphicsGenerator.attachAssets(generated, listOf(unrelated))
        assertTrue(audited.productionAuditNotes.any { it.contains("was not placed") })
    }

}
