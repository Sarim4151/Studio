package com.sarim.studio.media

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineKeyframe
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

    @Test fun skipsNonFiniteAndNonPositivePlaybackRates() {
        val validSource = "content://video/rate"
        listOf(Float.NaN, Float.POSITIVE_INFINITY, 0f, -1f).forEach { rate ->
            val clip = TimelineClip(layerId = "layer", durationFrames = 60, sourceUri = validSource, playbackRate = rate)
            assertTrue(TimelineMediaResolver.activeVideoClips(sceneWith(clip), 1, 24).isEmpty())
        }
    }

    @Test fun sanitizesNonFiniteAndExtremeVideoTransformKeyframes() {
        val clip = TimelineClip(
            layerId = "layer", durationFrames = 20, opacity = 0.65f, sourceUri = "content://video/safe",
            keyframes = listOf(
                TimelineKeyframe(frame = 0, property = AnimatedProperty.POSITION_X, value = Float.NaN),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.POSITION_Y, value = 1000f),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.SCALE_X, value = Float.POSITIVE_INFINITY),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.SCALE_Y, value = 1000f),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.ROTATION_DEGREES, value = Float.NaN),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.OPACITY, value = Float.NaN),
            ),
        )
        val active = TimelineMediaResolver.activeVideoClips(sceneWith(clip), 0, 24).single()
        assertEquals(0f, active.positionX, 0.0001f)
        assertEquals(100f, active.positionY, 0.0001f)
        assertEquals(1f, active.scaleX, 0.0001f)
        assertEquals(10f, active.scaleY, 0.0001f)
        assertEquals(0f, active.rotationDegrees, 0.0001f)
        assertEquals(0.65f, active.opacity, 0.0001f)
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


    @Test fun samplesClipTransformAndOpacityKeyframesAtLocalFrame() {
        val clip = TimelineClip(
            layerId = "layer",
            durationFrames = 40,
            opacity = 0.8f,
            sourceUri = "content://video/animated",
            keyframes = listOf(
                TimelineKeyframe(frame = 0, property = AnimatedProperty.POSITION_X, value = -0.5f),
                TimelineKeyframe(frame = 20, property = AnimatedProperty.POSITION_X, value = 0.5f),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.POSITION_Y, value = 0.2f),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.SCALE_X, value = 1f),
                TimelineKeyframe(frame = 20, property = AnimatedProperty.SCALE_X, value = 2f),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.SCALE_Y, value = 0.5f),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.ROTATION_DEGREES, value = 10f),
                TimelineKeyframe(frame = 0, property = AnimatedProperty.OPACITY, value = 0.2f),
                TimelineKeyframe(frame = 20, property = AnimatedProperty.OPACITY, value = 1f),
            ),
        )
        val active = TimelineMediaResolver.activeVideoClips(sceneWith(clip), 10, 24).single()
        assertEquals(0f, active.positionX, 0.0001f)
        assertEquals(0.2f, active.positionY, 0.0001f)
        assertEquals(1.5f, active.scaleX, 0.0001f)
        assertEquals(0.5f, active.scaleY, 0.0001f)
        assertEquals(10f, active.rotationDegrees, 0.0001f)
        assertEquals(0.6f, active.opacity, 0.0001f)
    }

    @Test fun animatedOpacityCanRevealClipWithZeroBaseOpacity() {
        val clip = TimelineClip(
            layerId = "layer",
            durationFrames = 20,
            opacity = 0f,
            sourceUri = "content://video/fade",
            keyframes = listOf(
                TimelineKeyframe(frame = 0, property = AnimatedProperty.OPACITY, value = 0f),
                TimelineKeyframe(frame = 10, property = AnimatedProperty.OPACITY, value = 1f),
            ),
        )
        assertTrue(TimelineMediaResolver.activeVideoClips(sceneWith(clip), 0, 24).isEmpty())
        assertEquals(1, TimelineMediaResolver.activeVideoClips(sceneWith(clip), 10, 24).size)
    }


    @Test fun honorsCumulativeKeyframeFrameOffsetForVideoTransformAndOpacityAfterSplit() {
        val clip = TimelineClip(
            layerId = "layer",
            startFrame = 30,
            durationFrames = 10,
            sourceUri = "content://video/split",
            keyframeFrameOffset = 10,
            keyframes = listOf(
                TimelineKeyframe(frame = 10, property = AnimatedProperty.POSITION_X, value = 0f),
                TimelineKeyframe(frame = 20, property = AnimatedProperty.POSITION_X, value = 1f),
                TimelineKeyframe(frame = 10, property = AnimatedProperty.OPACITY, value = 0.2f),
                TimelineKeyframe(frame = 20, property = AnimatedProperty.OPACITY, value = 0.8f),
            ),
        )
        val active = TimelineMediaResolver.activeVideoClips(sceneWith(clip), 35, 24).single()
        assertEquals(0.5f, active.positionX, 0.0001f)
        assertEquals(0.5f, active.opacity, 0.0001f)
    }

    private fun sceneWith(clip: TimelineClip) = StudioScene(
        title = "Video scene",
        layers = listOf(StudioLayer(id = "layer", name = "Video", kind = LayerKind.VIDEO)),
        tracks = listOf(TimelineTrack(id = "track", name = "Video", kind = TimelineTrackKind.VIDEO, clips = listOf(clip))),
    )
}
