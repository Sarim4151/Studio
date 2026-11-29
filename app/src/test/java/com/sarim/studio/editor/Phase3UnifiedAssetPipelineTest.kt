package com.sarim.studio.editor

import com.sarim.studio.ai.StoryboardScene
import com.sarim.studio.ai.StoryboardShot
import com.sarim.studio.data.RemoteAssetResult
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3UnifiedAssetPipelineTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun buildsSceneContextQueriesFromStoryboardAndSceneHints() {
        val brief = AutoMotionBrief(
            topic = "Deep ocean",
            keyPoints = listOf("Hydrothermal vents"),
            durationSeconds = 30,
            directorStoryboard = listOf(
                StoryboardScene(
                    title = "Abyssal vents",
                    purpose = "Show black smokers",
                    shots = listOf(
                        StoryboardShot(
                            description = "Mineral chimneys emitting superheated plumes",
                            visualElements = listOf("Black smoker chimney", "Bioluminescent shrimp"),
                            durationSeconds = 15f,
                        ),
                    ),
                ),
            ),
        )
        val queries = AutoMotionAssetPlanner.buildSceneQueries(brief, maxQueries = 6)
        assertTrue(queries.contains("Deep ocean"))
        assertTrue(queries.contains("Hydrothermal vents"))
        assertTrue(queries.any { it.contains("Abyssal vents") || it.contains("Black smoker chimney") })
    }

    @Test
    fun ranksCandidatesByRelevanceResolutionAspectRatioDurationSizeAndDeduplicates() {
        val brief = AutoMotionBrief(topic = "Ocean currents", durationSeconds = 30)
        val idealVideo = RemoteAssetResult(
            id = "v1",
            title = "Ocean currents aerial waves",
            provider = "Pixabay",
            previewUrl = "https://cdn.pixabay.com/thumb1.jpg",
            downloadUrl = "https://cdn.pixabay.com/v1.mp4",
            sourcePageUrl = "https://pixabay.com/videos/1",
            mimeType = "video/mp4",
            licenseId = "PIXABAY-CONTENT-LICENSE",
            assetType = "Video",
            width = 1920,
            height = 1080,
            durationMs = 15_000L,
            fileSizeBytes = 12_000_000L,
        )
        val duplicateVideo = idealVideo.copy(id = "v1-dup")
        val oversizedPortraitVideo = idealVideo.copy(
            id = "v2",
            title = "Ocean currents clip",
            downloadUrl = "https://cdn.pixabay.com/v2.mp4",
            width = 720,
            height = 1280,
            durationMs = 180_000L,
            fileSizeBytes = 60_000_000L,
        )

        val ranked = AutoMotionAssetPlanner.rankRemoteCandidates(
            candidates = listOf(oversizedPortraitVideo, idealVideo, duplicateVideo),
            brief = brief,
            targetAspectRatio = 16f / 9f,
            isVideo = true,
        )
        assertEquals(2, ranked.size) // duplicate removed
        assertEquals("v1", ranked.first().asset.id)
        assertTrue(ranked.first().score > ranked.last().score)
    }

    @Test
    fun unifiedAssetRecordRoundTripsAndMigratesLegacyJsonCleanly() {
        val videoRecord = AssetRecord(
            id = "vid-1",
            title = "Ocean waves",
            type = AssetType.VIDEO,
            mimeType = "video/mp4",
            relativePath = "originals/abc.mp4",
            byteSize = 8_000_000L,
            sha256 = "abc123",
            sourceUrl = "https://pixabay.com/videos/1",
            provider = "Pixabay",
            creator = "OceanFilmer",
            licenseId = "PIXABAY-CONTENT-LICENSE",
            imageWidth = 1280,
            imageHeight = 720,
            description = "Aerial ocean currents",
            durationMs = 18_000L,
            thumbnailUrl = "https://cdn.pixabay.com/thumb.jpg",
            downloadStatus = "COMPLETED",
            validationStatus = "VALIDATED",
        )
        val restored = json.decodeFromString<AssetRecord>(json.encodeToString(AssetRecord.serializer(), videoRecord))
        assertEquals(videoRecord, restored)

        val legacyJson = """{"id":"old-1","title":"Legacy","type":"IMAGE","mimeType":"image/png","relativePath":"originals/old.png","byteSize":1000,"sha256":"deadbeef"}"""
        val migrated = json.decodeFromString<AssetRecord>(legacyJson)
        assertEquals(0L, migrated.durationMs)
        assertEquals("COMPLETED", migrated.downloadStatus)
        assertEquals("VALIDATED", migrated.validationStatus)
    }

    @Test
    fun imageAndVideoSceneAttachmentsPersistAcrossProjectRestartSerialization() {
        val brief = AutoMotionBrief(
            topic = "Ocean currents",
            keyPoints = listOf("Warm surface currents"),
            durationSeconds = 30,
        )
        val baseProject = AutoMotionGraphicsGenerator.generateInto(StudioProject(title = "Ocean"), brief)
        val imgAsset = AssetRecord(
            id = "img-1",
            title = "Ocean currents diagram",
            type = AssetType.IMAGE,
            mimeType = "image/jpeg",
            relativePath = "originals/img1.jpg",
            byteSize = 250_000L,
            sha256 = "sha-img-1",
            provider = "Wikimedia Commons",
            licenseId = "CC0-1.0",
            imageWidth = 1600,
            imageHeight = 900,
        )
        val vidAsset = AssetRecord(
            id = "vid-1",
            title = "Warm surface currents ocean",
            type = AssetType.VIDEO,
            mimeType = "video/mp4",
            relativePath = "originals/vid1.mp4",
            byteSize = 10_000_000L,
            sha256 = "sha-vid-1",
            provider = "Pixabay",
            licenseId = "PIXABAY-CONTENT-LICENSE",
            imageWidth = 1280,
            imageHeight = 720,
            durationMs = 12_000L,
        )
        val withImage = AutoMotionGraphicsGenerator.attachAssets(baseProject, listOf(imgAsset))
        val withVideo = AutoMotionVideoAttachment.attach(
            withImage,
            listOf(
                AutoMotionVideoSource(
                    asset = vidAsset,
                    sourceUri = "file:///data/user/0/com.sarim.studio/files/assets/originals/vid1.mp4",
                    durationMs = 12_000L,
                    width = 1280,
                    height = 720,
                    rotationDegrees = 0,
                ),
            ),
        )

        // Simulate app restart via full StudioProject JSON serialization round-trip
        val savedJson = json.encodeToString(StudioProject.serializer(), withVideo)
        val reopened = json.decodeFromString(StudioProject.serializer(), savedJson)

        assertTrue(reopened.scenes.any { scene -> scene.images.any { it.assetId == "img-1" } })
        val videoClip = reopened.scenes.flatMap { it.tracks }
            .filter { it.kind == TimelineTrackKind.VIDEO }
            .flatMap { it.clips }
            .firstOrNull { it.assetId == "vid-1" }
        assertTrue("Expected validated video clip attached and persisted", videoClip != null)
        assertEquals(12_000L, videoClip?.sourceDurationMs)
        assertEquals(1280, videoClip?.sourceWidth)
    }
}
