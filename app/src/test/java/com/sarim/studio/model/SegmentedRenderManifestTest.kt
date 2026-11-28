package com.sarim.studio.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SegmentedRenderManifestTest {
    @Test fun manifestRoundTripsSegmentsAndCheckpoint() {
        val planId = "plan-123"
        val manifest = SegmentedRenderManifest(
            projectId = "project-123",
            projectFingerprint = "sha256-project",
            planId = planId,
            width = 1280,
            height = 720,
            framesPerSecond = 24,
            totalFrames = 14_400,
            targetSegmentFrames = 7_200,
            segments = listOf(
                RenderSegment(0, 0, 7_200, RenderSegmentStatus.COMPLETE,
                    "content://segments/one.mp4", "sha256-one"),
                RenderSegment(1, 7_200, 14_400),
            ),
            checkpoint = RenderCheckpoint("project-123", planId, listOf(0), 1234L),
        )
        val encoded = Json { encodeDefaults = true }.encodeToString(manifest)
        val restored = Json.decodeFromString<SegmentedRenderManifest>(encoded)
        assertEquals(manifest, restored)
        assertEquals(listOf(0), restored.checkpoint.completedSegmentIndices)
        assertEquals(14_400, restored.segments.sumOf { it.frameCount })
        assertTrue(restored.segments[1].status == RenderSegmentStatus.PENDING)
    }
}
