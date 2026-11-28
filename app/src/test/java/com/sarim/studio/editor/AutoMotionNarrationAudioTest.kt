package com.sarim.studio.editor

import com.sarim.studio.media.NarrationAudioFile
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMotionNarrationAudioTest {
    @Test fun attachesGeneratedSpeechAsEditableSceneLocalAudioClips() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft", framesPerSecond = 24),
            AutoMotionBrief("Orbital motion", durationSeconds = 30),
        )
        val first = project.scenes.first()
        val updated = AutoMotionNarrationAudio.attach(
            project,
            listOf(NarrationAudioFile(first.id, "file:///private/narration.wav", 2_500, "Opening narration")),
        )
        val scene = updated.scenes.first()
        val track = scene.tracks.single { it.kind == TimelineTrackKind.AUDIO }
        val clip = track.clips.single()
        assertEquals("Generated narration", track.name)
        assertEquals("file:///private/narration.wav", clip.sourceUri)
        assertEquals("audio/wav", clip.sourceMimeType)
        assertEquals(60, clip.durationFrames)
        assertTrue(scene.layers.any { it.id == clip.layerId })
        assertEquals(project.scenes.drop(1), updated.scenes.drop(1))
    }

    @Test fun longSpeechExpandsItsSceneInsteadOfTruncatingTheAudioClip() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft", framesPerSecond = 24),
            AutoMotionBrief("Orbital motion", durationSeconds = 30),
        )
        val scene = project.scenes.first()
        val updated = AutoMotionNarrationAudio.attach(
            project,
            listOf(NarrationAudioFile(scene.id, "file:///long.wav", 30_000, "Long narration")),
        )
        val expanded = updated.scenes.first()
        val clip = expanded.tracks.single { it.kind == TimelineTrackKind.AUDIO }.clips.single()
        assertEquals(720, clip.durationFrames)
        assertEquals(720, expanded.durationFrames)
        assertEquals(project.durationFrames + (720 - scene.durationFrames), updated.durationFrames)
    }

    @Test fun repeatedGenerationReplacesRatherThanDuplicatesGeneratedNarration() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Orbital motion", durationSeconds = 30),
        )
        val first = project.scenes.first()
        val once = AutoMotionNarrationAudio.attach(
            project, listOf(NarrationAudioFile(first.id, "file:///one.wav", 1_000, "One")),
        )
        val twice = AutoMotionNarrationAudio.attach(
            once, listOf(NarrationAudioFile(first.id, "file:///two.wav", 1_000, "Two")),
        )
        val audioTracks = twice.scenes.first().tracks.filter { it.kind == TimelineTrackKind.AUDIO }
        assertEquals(1, audioTracks.size)
        assertEquals("file:///two.wav", audioTracks.single().clips.single().sourceUri)
    }
}
