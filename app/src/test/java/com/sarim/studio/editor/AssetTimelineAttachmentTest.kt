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
        val updated = AssetTimelineAttachment.attach(project, asset(AssetType.IMAGE), "file:///private/image.jpg")
        val scene = updated.scenes.single()
        assertEquals(1, scene.images.size)
        assertEquals("abc123", asset(AssetType.IMAGE).sha256)
        assertEquals(asset(AssetType.IMAGE).id, scene.images.single().assetId)
        assertEquals("originals/source.bin", scene.images.single().textureRelativePath)
        assertEquals(1, scene.tracks.size)
        assertEquals(1, scene.layers.size)
    }

    @Test fun videoAndAudioBecomeEditableMediaClips() {
        for ((type, expectedKind) in listOf(
            AssetType.VIDEO to com.sarim.studio.model.TimelineTrackKind.VIDEO,
            AssetType.AUDIO to com.sarim.studio.model.TimelineTrackKind.AUDIO,
        )) {
            val updated = AssetTimelineAttachment.attach(
                StudioProject(title = "Test"), asset(type), "file:///private/source",
                durationMs = 2_500L, sourceWidth = 1280, sourceHeight = 720,
            )
            val track = updated.scenes.single().tracks.single()
            assertEquals(expectedKind, track.kind)
            assertNotNull(track.clips.single().sourceUri)
            assertEquals(60, track.clips.single().durationFrames)
        }
    }

    @Test fun unsupportedAssetTypesAreRejected() {
        val result = runCatching {
            AssetTimelineAttachment.attach(StudioProject(title = "Test"), asset(AssetType.ARCHIVE), "file:///x")
        }
        assertTrue(result.isFailure)
    }
}
