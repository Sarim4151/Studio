package com.sarim.studio.editor

import com.sarim.studio.media.NarrationAudioFile
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import com.sarim.studio.media.VideoExportValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMotionNarrationAudioTest {
    @Test fun attachesGeneratedSpeechAsEditableSceneLocalAudioClipsAndCaptions() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft", framesPerSecond = 24),
            AutoMotionBrief("Orbital motion", durationSeconds = 30),
        )
        val first = project.scenes.first()
        val updated = AutoMotionNarrationAudio.attach(
            project,
            listOf(NarrationAudioFile(first.id, "file:///private/narration.wav", 2_500,
                "Opening narration explains orbital motion across several worlds and changing viewpoints.")),
        )
        val scene = updated.scenes.first()
        val track = scene.tracks.single { it.kind == TimelineTrackKind.AUDIO && it.name == "Generated narration" }
        val clip = track.clips.single()
        assertEquals("file:///private/narration.wav", clip.sourceUri)
        assertEquals("audio/wav", clip.sourceMimeType)
        assertEquals(60, clip.durationFrames)
        assertTrue(scene.layers.any { it.id == clip.layerId })
        val captions = scene.tracks.single { it.kind == TimelineTrackKind.TEXT && it.name == "Generated captions" }
        assertEquals(1, captions.clips.size)
        assertEquals(0, captions.clips.single().startFrame)
        assertTrue(captions.clips.single().durationFrames >= clip.durationFrames)
        val captionElements = scene.graphics.filter { it.timelineClipId == captions.clips.single().id }
        assertEquals(3, captionElements.size)
        assertEquals(GraphicElementKind.ROUNDED_RECTANGLE, captionElements.first().kind)
        assertTrue(captionElements.drop(1).all { it.kind == GraphicElementKind.TEXT })
        assertTrue(scene.layers.any { it.name == "Generated captions" && it.kind.name == "TEXT" })
        assertTrue(VideoExportValidator.inspect(updated, allowAudioTracks = true).errors.none { it.contains("text timeline clips") })
        assertEquals(project.scenes.drop(1), updated.scenes.drop(1))
    }

    @Test fun longSpeechExpandsItsSceneAndCaptionsPreserveAllWords() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft", framesPerSecond = 24),
            AutoMotionBrief("Orbital motion", durationSeconds = 30),
        )
        val scene = project.scenes.first()
        val text = (1..100).joinToString(" ") { "word$it" }
        val updated = AutoMotionNarrationAudio.attach(
            project, listOf(NarrationAudioFile(scene.id, "file:///long.wav", 30_000, text)),
        )
        val expanded = updated.scenes.first()
        val audio = expanded.tracks.single { it.kind == TimelineTrackKind.AUDIO && it.name == "Generated narration" }.clips.single()
        val captions = expanded.tracks.single { it.kind == TimelineTrackKind.TEXT && it.name == "Generated captions" }.clips
        assertEquals(720, audio.durationFrames)
        assertEquals(720, expanded.durationFrames)
        assertTrue(captions.size > 1)
        assertEquals(0, captions.first().startFrame)
        assertEquals(expanded.durationFrames, captions.last().startFrame + captions.last().durationFrames)
        captions.forEach { caption ->
            assertTrue(caption.durationFrames > 0)
            val linked = expanded.graphics.filter { it.timelineClipId == caption.id }
            assertTrue(linked.size >= 2)
            assertEquals(GraphicElementKind.ROUNDED_RECTANGLE, linked.first().kind)
            assertTrue(linked.drop(1).all { it.kind == GraphicElementKind.TEXT && it.text.length <= 42 })
        }
        val captionText = expanded.graphics.filter { it.kind == GraphicElementKind.TEXT }.joinToString(" ") { it.text }
        (1..100).forEach { assertTrue(captionText.contains("word$it")) }
    }

    @Test fun repeatedGenerationReplacesAudioAndCaptionTracksWithoutDuplicateGraphics() {
        val project = AutoMotionGraphicsGenerator.generateInto(
            StudioProject(title = "Draft"),
            AutoMotionBrief("Orbital motion", durationSeconds = 30),
        )
        val first = project.scenes.first()
        val once = AutoMotionNarrationAudio.attach(
            project, listOf(NarrationAudioFile(first.id, "file:///one.wav", 1_000, "One caption.")),
        )
        val twice = AutoMotionNarrationAudio.attach(
            once, listOf(NarrationAudioFile(first.id, "file:///two.wav", 1_000, "Two caption.")),
        )
        val scene = twice.scenes.first()
        val audioTracks = scene.tracks.filter { it.kind == TimelineTrackKind.AUDIO && it.name == "Generated narration" }
        val captionTracks = scene.tracks.filter { it.kind == TimelineTrackKind.TEXT && it.name == "Generated captions" }
        assertEquals(1, audioTracks.size)
        assertEquals("file:///two.wav", audioTracks.single().clips.single().sourceUri)
        assertEquals(1, captionTracks.size)
        assertEquals(1, captionTracks.single().clips.size)
        assertEquals(2, scene.graphics.count { it.timelineClipId == captionTracks.single().clips.single().id })
        assertTrue(scene.graphics.none { it.text == "One caption." })
        assertTrue(scene.graphics.any { it.text == "Two caption." })
    }
}
