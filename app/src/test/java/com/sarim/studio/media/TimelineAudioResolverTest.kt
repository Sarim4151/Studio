package com.sarim.studio.media

import com.sarim.studio.model.AudioClipMixSettings
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineAudioResolverTest {
    private fun scene(
        clip: TimelineClip,
        muted: Boolean = false,
        layerVisible: Boolean = true,
    ): StudioScene {
        val layer = StudioLayer(id = "audio-layer", name = "Audio", kind = LayerKind.AUDIO, visible = layerVisible)
        return StudioScene(
            title = "Audio scene",
            layers = listOf(layer),
            tracks = listOf(TimelineTrack(
                id = "audio-track", name = "Audio", kind = TimelineTrackKind.AUDIO,
                muted = muted, clips = listOf(clip),
            )),
        )
    }

    @Test fun resolvesTimelinePositionAndMixSettings() {
        val clip = TimelineClip(
            layerId = "audio-layer", startFrame = 12, durationFrames = 120,
            sourceInFrame = 24, playbackRate = 2f, sourceUri = "content://audio",
            sourceDurationMs = 20_000L,
            audioMix = AudioClipMixSettings(volume = 0.8f, pan = -0.3f),
        )
        val resolved = TimelineAudioResolver.activeAudioClips(scene(clip), 24, 24).single()
        assertEquals(1_000L, resolved.sourcePositionMs)
        assertEquals(0.8f, resolved.effectiveVolume, 0.0001f)
        assertEquals(-0.3f, resolved.pan, 0.0001f)
    }

    @Test fun resolvesFadeEnvelopeAtClipBoundaries() {
        val clip = TimelineClip(
            layerId = "audio-layer", durationFrames = 48, sourceUri = "content://audio",
            audioMix = AudioClipMixSettings(fadeInFrames = 12, fadeOutFrames = 12),
        )
        val start = TimelineAudioResolver.activeAudioClips(scene(clip), 0, 24).single()
        val middle = TimelineAudioResolver.activeAudioClips(scene(clip), 24, 24).single()
        val end = TimelineAudioResolver.activeAudioClips(scene(clip), 47, 24).single()
        assertEquals(0f, start.effectiveVolume, 0f)
        assertEquals(1f, middle.effectiveVolume, 0f)
        assertEquals(0f, end.effectiveVolume, 0f)
    }

    @Test fun ignoresMutedHiddenMissingAndOutOfRangeClips() {
        val clip = TimelineClip(layerId = "audio-layer", durationFrames = 24, sourceUri = "content://audio")
        assertTrue(TimelineAudioResolver.activeAudioClips(scene(clip, muted = true), 0, 24).isEmpty())
        assertTrue(TimelineAudioResolver.activeAudioClips(scene(clip, layerVisible = false), 0, 24).isEmpty())
        assertTrue(TimelineAudioResolver.activeAudioClips(scene(clip.copy(audioMix = AudioClipMixSettings(muted = true))), 0, 24).isEmpty())
        assertTrue(TimelineAudioResolver.activeAudioClips(scene(clip.copy(sourceUri = null)), 0, 24).isEmpty())
        assertTrue(TimelineAudioResolver.activeAudioClips(scene(clip), 24, 24).isEmpty())
    }
}
