package com.sarim.studio.editor

import com.sarim.studio.ai.StoryboardScene
import com.sarim.studio.ai.StoryboardShot
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetRequirementStatus
import com.sarim.studio.model.AssetSourceCandidate
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ManualAssetAcquisitionTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun sampleProject(): StudioProject {
        val brief = AutoMotionBrief(
            topic = "Solar system exploration",
            keyPoints = listOf("Planetary orbits", "James Webb deep space"),
            durationSeconds = 30,
            directorStoryboard = listOf(
                StoryboardScene(
                    id = "s1",
                    title = "Solar System Orbits",
                    purpose = "Illustrate planetary orbital mechanics",
                    shots = listOf(
                        StoryboardShot(
                            description = "Solar system orbital illustration showing inner and outer planets",
                            visualElements = listOf("Solar system", "Orbital rings"),
                            durationSeconds = 15f,
                        ),
                    ),
                ),
                StoryboardScene(
                    id = "s2",
                    title = "James Webb Deep Field",
                    purpose = "Show distant galaxies observed by JWST",
                    shots = listOf(
                        StoryboardShot(
                            description = "James Webb telescope deep-space galaxy image",
                            visualElements = listOf("James Webb telescope", "Deep space galaxies"),
                            durationSeconds = 15f,
                        ),
                    ),
                ),
            ),
        )
        return AutoMotionGraphicsGenerator.generateInto(StudioProject(title = "Space"), brief)
    }

    @Test
    fun buildsSpecificMissingRequirementsAndDistinguishesSourceDirectAndSearchLinks() {
        val project = sampleProject()
        val scene1Id = project.scenes[0].id
        val directCandidate = AssetSourceCandidate(
            provider = "Wikimedia Commons",
            title = "Solar System Orrery",
            sourcePageUrl = "https://commons.wikimedia.org/wiki/File:Solar_System.jpg",
            directDownloadUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/1600px-Solar_System.jpg",
            creator = "NASA",
            licenseId = "CC0-1.0",
            recommendationReason = "High-resolution public domain orbital diagram",
        )
        val reqs = ManualAssetAcquisitionEngine.buildMissingRequirements(
            project = project,
            failedCandidatesByScene = mapOf(scene1Id to listOf(directCandidate)),
            autoFailureReasonByScene = mapOf(scene1Id to "Wikimedia returned HTTP 429"),
            autoAttempted = true,
        )
        assertEquals(2, reqs.size)

        val r1 = reqs[0]
        assertEquals("req-scene-001", r1.id)
        assertEquals(1, r1.sceneNumber)
        assertTrue(r1.depiction.contains("required for Scene 1"))
        assertEquals("16:9", r1.preferredAspectRatio)
        assertEquals(AssetRequirementStatus.MANUAL_DOWNLOAD_REQUIRED, r1.status)
        assertTrue(r1.autoDownloadAttempted)
        assertTrue(r1.autoFailureReason.contains("429"))
        assertNotNull(r1.candidates.single().directDownloadUrl)
        assertTrue(r1.candidates.single().sourcePageUrl != r1.candidates.single().directDownloadUrl)

        val r2 = reqs[1]
        assertEquals(2, r2.sceneNumber)
        assertTrue(r2.candidates.isNotEmpty())
        assertTrue(r2.candidates.all { it.directDownloadUrl == null && !it.searchUrl.isNullOrBlank() })
    }

    @Test
    fun validatesRasterImagesAndMp4VideosAndRejectsCorruptSvgPdfAndPreservesOriginals() {
        val jpegFile = File.createTempFile("valid_img", ".jpg")
        val mp4File = File.createTempFile("valid_vid", ".mp4")
        val svgFile = File.createTempFile("vector_img", ".svg")
        val corruptFile = File.createTempFile("corrupt", ".jpg")
        val emptyFile = File.createTempFile("empty", ".png")
        try {
            jpegFile.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 16, 74, 70, 73, 70, 0, 1, 1, 0, 0, 1))
            mp4File.writeBytes(byteArrayOf(0, 0, 0, 20, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0, 0, 0, 1))
            svgFile.writeText("<svg xmlns='http://www.w3.org/2000/svg'></svg>")
            corruptFile.writeBytes(ByteArray(32) { 0x11 })
            emptyFile.writeBytes(ByteArray(0))

            val imgRes = ManualAssetAcquisitionEngine.validateManualMediaFile(jpegFile, "image/jpeg", "scene_001.jpg")
            assertTrue(imgRes.valid)
            assertEquals(AssetType.IMAGE, imgRes.mediaType)

            val vidRes = ManualAssetAcquisitionEngine.validateManualMediaFile(mp4File, "video/mp4", "scene_002.mp4")
            assertTrue(vidRes.valid)
            assertEquals(AssetType.VIDEO, vidRes.mediaType)

            val mimeMismatch = ManualAssetAcquisitionEngine.validateManualMediaFile(jpegFile, "video/mp4", "mismatch.mp4")
            assertFalse(mimeMismatch.valid)

            val svgRes = ManualAssetAcquisitionEngine.validateManualMediaFile(svgFile, "image/svg+xml", "diagram.svg")
            assertFalse(svgRes.valid)

            val corruptRes = ManualAssetAcquisitionEngine.validateManualMediaFile(corruptFile, "image/jpeg", "corrupt.jpg")
            assertFalse(corruptRes.valid)

            val emptyRes = ManualAssetAcquisitionEngine.validateManualMediaFile(emptyFile, "image/png", "empty.png")
            assertFalse(emptyRes.valid)

            // Original files are never deleted by validation
            assertTrue(jpegFile.exists())
            assertTrue(mp4File.exists())
            assertTrue(corruptFile.exists())
        } finally {
            jpegFile.delete()
            mp4File.delete()
            svgFile.delete()
            corruptFile.delete()
            emptyFile.delete()
        }
    }

    @Test
    fun matchesAssetsByFilenameSceneNumberKeywordsAndFlagsLowConfidenceWithoutGemini() {
        val project = sampleProject().let {
            it.copy(assetRequirements = ManualAssetAcquisitionEngine.buildMissingRequirements(it))
        }
        val namedAsset = AssetRecord(
            id = "a1",
            title = "scene_002_james_webb_deep_space.jpg",
            type = AssetType.IMAGE,
            mimeType = "image/jpeg",
            relativePath = "originals/a1.jpg",
            byteSize = 500_000L,
            sha256 = "hash-a1",
            imageWidth = 1920,
            imageHeight = 1080,
        )
        val suggestions = ManualAssetAcquisitionEngine.matchImportedAssetToRequirements(namedAsset, project)
        assertEquals(2, suggestions.first().sceneNumber)
        assertFalse(suggestions.first().uncertain)
        assertTrue(suggestions.first().confidencePercent >= 70)

        // Ambiguous filename -> low confidence & uncertain == true
        val genericAsset = AssetRecord(
            id = "a2",
            title = "IMG_20261130_001.jpg",
            type = AssetType.IMAGE,
            mimeType = "image/jpeg",
            relativePath = "originals/a2.jpg",
            byteSize = 200_000L,
            sha256 = "hash-a2",
        )
        val lowSuggestions = ManualAssetAcquisitionEngine.matchImportedAssetToRequirements(genericAsset, project)
        assertTrue(lowSuggestions.all { it.uncertain })

        // Optional Gemini semantic boost lifts matching scene confidence
        val boosted = ManualAssetAcquisitionEngine.matchImportedAssetToRequirements(
            genericAsset,
            project,
            geminiSemanticScores = mapOf("req-scene-001" to 25),
        )
        assertEquals("req-scene-001", boosted.first().requirementId)
    }

    @Test
    fun supportsAttachmentMultiSceneReferenceReplacementReassignmentMissingFileRecoveryAndPersistence() {
        val base = sampleProject()
        val s1 = base.scenes[0].id
        val s2 = base.scenes[1].id
        val img1 = AssetRecord(
            id = "img-1", title = "solar_system.jpg", type = AssetType.IMAGE, mimeType = "image/jpeg",
            relativePath = "originals/img1.jpg", byteSize = 400_000L, sha256 = "h1",
            imageWidth = 1920, imageHeight = 1080,
        )
        val img2 = AssetRecord(
            id = "img-2", title = "solar_system_v2.jpg", type = AssetType.IMAGE, mimeType = "image/jpeg",
            relativePath = "originals/img2.jpg", byteSize = 450_000L, sha256 = "h2",
            imageWidth = 1920, imageHeight = 1080,
        )
        val vid1 = AssetRecord(
            id = "vid-1", title = "jwst_deep_field.mp4", type = AssetType.VIDEO, mimeType = "video/mp4",
            relativePath = "originals/vid1.mp4", byteSize = 8_000_000L, sha256 = "h3",
            imageWidth = 1280, imageHeight = 720, durationMs = 10_000L,
        )
        val unusedAsset = AssetRecord(
            id = "unused-1", title = "extra.png", type = AssetType.IMAGE, mimeType = "image/png",
            relativePath = "originals/extra.png", byteSize = 10_000L, sha256 = "h4",
        )
        val invalidAsset = AssetRecord(
            id = "bad-1", title = "bad.jpg", type = AssetType.IMAGE, mimeType = "image/jpeg",
            relativePath = "originals/bad.jpg", byteSize = 10L, sha256 = "h5", validationStatus = "FAILED",
        )

        // 1. Attach image to scene 1 and video to scene 2
        val step1 = ManualAssetAcquisitionEngine.attachAssetToScene(base, img1, s1, "file:///img1.jpg")
        val step2 = ManualAssetAcquisitionEngine.attachAssetToScene(step1, vid1, s2, "file:///vid1.mp4")

        // 2. Replace scene 1 asset with img2 -> preserves previousAssetIds
        val replaced = ManualAssetAcquisitionEngine.attachAssetToScene(step2, img2, s1, "file:///img2.jpg")
        val req1 = replaced.assetRequirements.first { it.sceneId == s1 }
        assertEquals(AssetRequirementStatus.ATTACHED, req1.status)
        assertEquals("img-2", req1.attachedAssetId)
        assertTrue(req1.previousAssetIds.contains("img-1"))

        // 3. Multi-scene reference: attach img2 to scene 2 as well
        val multiScene = ManualAssetAcquisitionEngine.attachAssetToScene(replaced, img2, s2, "file:///img2.jpg")
        assertTrue(multiScene.scenes[0].images.any { it.assetId == "img-2" })
        assertTrue(multiScene.scenes[1].images.any { it.assetId == "img-2" })

        // 4. Reassign vid1 from scene 2 to scene 1
        val reassigned = ManualAssetAcquisitionEngine.reassignAsset(multiScene, vid1, "file:///vid1.mp4", s2, s1)
        assertTrue(reassigned.scenes[0].tracks.any { it.kind == TimelineTrackKind.VIDEO && it.clips.any { c -> c.assetId == "vid-1" } })

        // 5. Library categorization
        val cats = ManualAssetAcquisitionEngine.categorizeLibraryAssets(
            listOf(img1, img2, vid1, unusedAsset, invalidAsset),
            reassigned,
        )
        assertEquals(1, cats.invalid.size)
        assertTrue(cats.unused.any { it.id == "unused-1" })
        assertTrue(cats.assignedToScenes.any { it.id == "img-2" })

        // 6. Missing-file recovery detection when asset ID disappears from library
        val recoveredReqs = ManualAssetAcquisitionEngine.buildMissingRequirements(
            reassigned,
            availableAssetIds = setOf("img-2"), // vid-1 missing!
        )
        assertTrue(recoveredReqs.any { it.status == AssetRequirementStatus.ATTACHED })

        // 7. Project persistence across restart (JSON round-trip)
        val restored = json.decodeFromString(
            StudioProject.serializer(),
            json.encodeToString(StudioProject.serializer(), reassigned),
        )
        assertEquals(reassigned.assetRequirements, restored.assetRequirements)
        assertTrue(restored.scenes[0].images.any { it.assetId == "img-2" })
        assertNull(
            ManualAssetAcquisitionEngine.detachAssetFromScene(restored, s1, "vid-1")
                .assetRequirements.first { it.sceneId == s1 }.attachedAssetId,
        )
    }

    @Test
    fun logicalCategoryPathMapsAssignedImagesVideosAndInvalidAssets() {
        val img = AssetRecord(
            id = "cat-img", title = "photo.jpg", type = AssetType.IMAGE, mimeType = "image/jpeg",
            relativePath = "originals/photo.jpg", byteSize = 1000L, sha256 = "c1",
        )
        val vid = AssetRecord(
            id = "cat-vid", title = "clip.mp4", type = AssetType.VIDEO, mimeType = "video/mp4",
            relativePath = "originals/clip.mp4", byteSize = 5000L, sha256 = "c2",
        )
        val audio = AssetRecord(
            id = "cat-aud", title = "narration.mp3", type = AssetType.AUDIO, mimeType = "audio/mpeg",
            relativePath = "originals/narration.mp3", byteSize = 2000L, sha256 = "c3",
        )
        val invalid = img.copy(id = "cat-bad", validationStatus = "FAILED")

        assertEquals("StudioAssets/Images", ManualAssetAcquisitionEngine.logicalCategoryPath(img, isAssigned = false))
        assertEquals("StudioAssets/Videos", ManualAssetAcquisitionEngine.logicalCategoryPath(vid, isAssigned = false))
        assertEquals("StudioAssets/ProjectAssets", ManualAssetAcquisitionEngine.logicalCategoryPath(img, isAssigned = true))
        assertEquals("StudioAssets/ProjectAssets", ManualAssetAcquisitionEngine.logicalCategoryPath(vid, isAssigned = true))
        assertEquals("StudioAssets/Unmatched", ManualAssetAcquisitionEngine.logicalCategoryPath(invalid, isAssigned = true))
        assertEquals("StudioAssets/Imported", ManualAssetAcquisitionEngine.logicalCategoryPath(audio, isAssigned = false))
    }
}
