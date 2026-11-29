package com.sarim.studio.editor

import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.StudioProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetTimelineAttachmentTest {
    private fun asset(type: AssetType) = AssetRecord(
        title = "Downloaded source", type = type, mimeType = when(type) {
            AssetType.VIDEO -> "video/mp4"
            AssetType.AUDIO -> "audio/mpeg"
            else -> "image/jpeg"
        }, relativePath = "originals/source.bin", byteSize = 10L, sha256 = "abc123",
        provider = "Test provider", licenseId = "TEST-LICENSE",
    )

    @Test fun imageAddsVisibleProvenanceLinkedSceneImage() {
        val project = StudioProject(title = "Test")
        val image = asset(AssetType.IMAGE)
        val updated = AssetTimelineAttachment.attach(project, image, "file:///private/image.jpg")
        val scene = updated.scenes.single()
        assertEquals(1, scene.images.size)
        assertEquals(image.id, scene.images.single().assetId)
        assertEquals("originals/source.bin", scene.images.single().textureRelativePath)
        assertEquals(1, scene.tracks.size)
        assertEquals(1, scene.layers.size)
        assertEquals(null, scene.tracks.single().clips.single().sourceUri)
        assertEquals(image.id, scene.tracks.single().clips.single().assetId)
        assertTrue(com.sarim.studio.media.VideoExportValidator.inspect(updated).canExport)
    }

    @Test fun videoAndAudioBecomeEditableMediaClips() {
        for ((type, expectedKind) in listOf(
            AssetType.VIDEO to com.sarim.studio.model.TimelineTrackKind.VIDEO,
            AssetType.AUDIO to com.sarim.studio.model.TimelineTrackKind.AUDIO,
        )) {
            val sourceAsset = asset(type)
            val updated = AssetTimelineAttachment.attach(
                StudioProject(title = "Test"), sourceAsset, "file:///private/source",
                durationMs = 2_500L, sourceWidth = 1280, sourceHeight = 720,
            )
            val track = updated.scenes.single().tracks.single()
            assertEquals(expectedKind, track.kind)
            assertNotNull(track.clips.single().sourceUri)
            assertEquals(sourceAsset.id, track.clips.single().assetId)
            assertEquals(60, track.clips.single().durationFrames)
        }
    }


    @Test fun extendingFirstSceneUpdatesWholeMasterDurationAcrossMultipleScenes() {
        val project = StudioProject(title = "Multi-scene").let { base ->
            val second = base.scenes.single().copy(id = "scene-2", title = "Scene 2")
            base.copy(
                durationFrames = 240,
                scenes = listOf(base.scenes.single().copy(durationFrames = 120), second.copy(durationFrames = 120)),
            )
        }
        val updated = AssetTimelineAttachment.attach(
            project, asset(AssetType.VIDEO), "file:///private/source", durationMs = 10_000L,
        )
        assertEquals(240, updated.scenes.first().durationFrames)
        assertEquals(120, updated.scenes.last().durationFrames)
        assertEquals(360, updated.durationFrames)
        assertEquals(updated.scenes.sumOf { it.durationFrames }, updated.durationFrames)
    }

    @Test fun unsupportedAssetTypesAreRejected() {
        val result = runCatching {
            AssetTimelineAttachment.attach(StudioProject(title = "Test"), asset(AssetType.ARCHIVE), "file:///x")
        }
        assertTrue(result.isFailure)
    }

    @Test fun unknownOrZeroMediaMetadataIsStoredAsUnknown() {
        val updated = AssetTimelineAttachment.attach(
            StudioProject(title = "Unknown metadata"), asset(AssetType.VIDEO),
            "content://video/unknown", durationMs = 0L, sourceWidth = 0, sourceHeight = -1,
        )
        val clip = updated.scenes.single().tracks.single().clips.single()
        assertEquals(null, clip.sourceDurationMs)
        assertEquals(null, clip.sourceWidth)
        assertEquals(null, clip.sourceHeight)
    }

}
