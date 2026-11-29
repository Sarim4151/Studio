package com.sarim.studio.media

import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class TimelineMediaResolverTest {
    @Test fun resolvesClipOffsetAndPlaybackRateAtPlayhead() {
        val clip = TimelineClip(
            layerId = "layer",
            startFrame = 12,
            durationFrames = 48,
            sourceInFrame = 24,
            playbackRate = 2f,
            sourceUri = "content://video/1",
        )
        val scene = sceneWith(clip)
        val active = TimelineMediaResolver.activeVideoClips(scene, 30, 24).single()
        assertEquals(2_500L, active.sourcePositionMs)
        assertEquals(30, active.timelineFrame)
    }

    @Test fun excludesClipsOutsideTheirTimelineRange() {
        val scene = sceneWith(TimelineClip(layerId = "layer", startFrame = 12, durationFrames = 10, sourceUri = "content://video/1"))
        assertTrue(TimelineMediaResolver.activeVideoClips(scene, 11, 24).isEmpty())
        assertTrue(TimelineMediaResolver.activeVideoClips(scene, 22, 24).isEmpty())
    }

    @Test fun respectsClipVisibilityTrackMuteAndLayerVisibility() {
        val clip = TimelineClip(layerId = "layer", durationFrames = 60, sourceUri = "content://video/1")
        val visible = sceneWith(clip)
        assertEquals(1, TimelineMediaResolver.activeVideoClips(visible, 1, 24).size)
        assertTrue(TimelineMediaResolver.activeVideoClips(
            visible.copy(tracks = visible.tracks.map { it.copy(muted = true) }), 1, 24,
        ).isEmpty())
        assertTrue(TimelineMediaResolver.activeVideoClips(
            visible.copy(tracks = visible.tracks.map { it.copy(clips = listOf(clip.copy(visible = false))) }), 1, 24,
        ).isEmpty())
        assertTrue(TimelineMediaResolver.activeVideoClips(
            visible.copy(layers = listOf(StudioLayer(id = "layer", name = "Video", kind = LayerKind.VIDEO, visible = false))),
            1, 24,
        ).isEmpty())
    }

    @Test fun skipsFullyTransparentVideoClips() {
        val clip = TimelineClip(layerId = "layer", durationFrames = 60,
            sourceUri = "content://video/1", opacity = 0f)
        assertTrue(TimelineMediaResolver.activeVideoClips(sceneWith(clip), 1, 24).isEmpty())
    }

    @Test fun rejectsMissingOrNonVideoLayers() {
        val clip = TimelineClip(layerId = "layer", durationFrames = 60, sourceUri = "content://video/1")
        val scene = sceneWith(clip)
        assertTrue(TimelineMediaResolver.activeVideoClips(scene.copy(layers = emptyList()), 1, 24).isEmpty())
        assertTrue(TimelineMediaResolver.activeVideoClips(
            scene.copy(layers = listOf(StudioLayer(id = "layer", name = "Image", kind = LayerKind.IMAGE))),
            1, 24,
        ).isEmpty())
    }

    @Test fun excludesFramesPastKnownSourceDuration() {
        val clip = TimelineClip(layerId = "layer", durationFrames = 60, sourceUri = "content://video/1", sourceDurationMs = 1_000L)
        assertTrue(TimelineMediaResolver.activeVideoClips(sceneWith(clip), 24, 24).isEmpty())
    }

    @Test fun ignoresProceduralVideoTrackClipsWithoutSourceUris() {
        val clip = TimelineClip(layerId = "layer", durationFrames = 60, sourceUri = null)
        assertTrue(TimelineMediaResolver.activeVideoClips(sceneWith(clip), 1, 24).isEmpty())
    }

    @Test fun rejectsInvalidFrameRate() {
        assertThrows(IllegalArgumentException::class.java) {
            TimelineMediaResolver.activeVideoClips(sceneWith(TimelineClip(layerId = "layer")), 0, 0)
        }
    }

    @Test fun keepsDecoderIdentityUniqueWhenTracksReuseClipIdsAndPreservesTrackOrder() {
        val sharedIdClipA = TimelineClip(
            id = "shared-clip",
            layerId = "video-a",
            durationFrames = 60,
            sourceUri = "content://video/a",
        )
        val sharedIdClipB = TimelineClip(
            id = "shared-clip",
            layerId = "video-b",
            durationFrames = 60,
            sourceUri = "content://video/b",
        )
        val scene = StudioScene(
            title = "Overlapping footage",
            layers = listOf(
                StudioLayer(id = "video-a", name = "Video A", kind = LayerKind.VIDEO),
                StudioLayer(id = "video-b", name = "Video B", kind = LayerKind.VIDEO),
            ),
            tracks = listOf(
                TimelineTrack(id = "track-a", name = "A", kind = TimelineTrackKind.VIDEO, clips = listOf(sharedIdClipA)),
                TimelineTrack(id = "track-b", name = "B", kind = TimelineTrackKind.VIDEO, clips = listOf(sharedIdClipB)),
            ),
        )

        val active = TimelineMediaResolver.activeVideoClips(scene, 1, 24)

        assertEquals(listOf("track-a:shared-clip", "track-b:shared-clip"), active.map { it.decoderKey })
        assertEquals(listOf("content://video/a", "content://video/b"), active.map { it.clip.sourceUri })
    }

    private fun sceneWith(clip: TimelineClip) = StudioScene(
        title = "Video scene",
        layers = listOf(StudioLayer(id = "layer", name = "Video", kind = LayerKind.VIDEO)),
        tracks = listOf(TimelineTrack(id = "track", name = "Video", kind = TimelineTrackKind.VIDEO, clips = listOf(clip))),
    )
}
