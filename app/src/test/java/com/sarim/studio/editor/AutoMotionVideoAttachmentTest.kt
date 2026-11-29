package com.sarim.studio.editor

import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMotionVideoAttachmentTest {
    private fun video(title: String, id: String = title) = AutoMotionVideoSource(
        asset = AssetRecord(
            id = id, title = title, type = AssetType.VIDEO, mimeType = "video/mp4",
            relativePath = "originals/$id.mp4", byteSize = 1000, sha256 = id,
            provider = "Pexels", licenseId = "PEXELS-CONTENT-LICENSE",
            sourceUrl = "https://www.pexels.com/video/$id",
        ),
        sourceUri = "file:///data/user/0/com.sarim.studio/files/assets/originals/$id.mp4",
        durationMs = 4_000, width = 1920, height = 1080, rotationDegrees = 0,
    )

    @Test fun relevantFootageBecomesAnEditableVideoClipInMatchingScene() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(topic = "Orbital motion", keyPoints = listOf("Quantum branches"), durationSeconds = 30),
        )
        val updated = AutoMotionVideoAttachment.attach(
            project, listOf(video("Orbital motion telescope footage")),
        )
        val videoClips = updated.scenes.flatMap { scene ->
            scene.tracks.filter { it.kind == TimelineTrackKind.VIDEO }.flatMap { it.clips }
        }
        assertEquals(1, videoClips.size)
        assertEquals("Orbital motion telescope footage", videoClips.single().assetId)
        assertEquals("video/mp4", videoClips.single().sourceMimeType)
        assertTrue(videoClips.single().sourceUri!!.startsWith("file:"))
    }

    @Test fun unrelatedFootageIsNotInserted() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(topic = "Orbital motion", durationSeconds = 30),
        )
        val updated = AutoMotionVideoAttachment.attach(project, listOf(video("Ancient pottery vase")))
        assertTrue(updated.scenes.flatMap { it.tracks }.none { it.kind == TimelineTrackKind.VIDEO })
    }

    @Test fun pluralHeadlineMatchesSingularFootageTitle() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(topic = "Nebulae", durationSeconds = 30),
        )
        val updated = AutoMotionVideoAttachment.attach(project, listOf(video("Nebula telescope footage")))
        val clips = updated.scenes.flatMap { scene ->
            scene.tracks.filter { it.kind == TimelineTrackKind.VIDEO }.flatMap { it.clips }
        }
        assertEquals(1, clips.size)
    }

    @Test fun aDownloadedClipIsNeverDuplicatedAcrossScenes() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief(topic = "Orbital motion", keyPoints = listOf("Orbital motion telescope"), durationSeconds = 45),
        )
        val updated = AutoMotionVideoAttachment.attach(project, listOf(video("Orbital motion telescope")))
        val ids = updated.scenes.flatMap { it.tracks }.filter { it.kind == TimelineTrackKind.VIDEO }
            .flatMap { it.clips }.map { it.sourceUri }
        assertEquals(1, ids.distinct().size)
        assertEquals(1, ids.size)
    }
}
