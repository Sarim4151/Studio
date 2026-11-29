package com.sarim.studio.editor

import com.sarim.studio.media.NarrationAudioFile
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlin.math.ceil

/** Adds synthesized narration as editable, scene-local audio clips and linked caption clips. */
object AutoMotionNarrationAudio {
    private const val CAPTION_LAYER_NAME = "Generated captions"
    private const val CAPTION_TRACK_NAME = "Generated captions"
    private const val NARRATION_LAYER_NAME = "Generated narration"
    private const val NARRATION_TRACK_NAME = "Generated narration"
    private const val MAX_NARRATION_MS = 2 * 60 * 60 * 1000L
    private const val MAX_CAPTION_LINE_CHARS = 42

    fun attach(project: StudioProject, audioFiles: List<NarrationAudioFile>): StudioProject {
        if (audioFiles.isEmpty()) return project
        val byScene = audioFiles.associateBy { it.sceneId }
        val fps = project.framesPerSecond.coerceIn(1, 60)
        var addedFrames = 0L
        val scenes = project.scenes.map { scene ->
            val audio = byScene[scene.id] ?: return@map scene
            require(audio.durationMs in 1L..MAX_NARRATION_MS) {
                "Generated narration must be between 1 ms and two hours"
            }
            val audioDurationFrames = ceil(audio.durationMs * fps / 1000.0)
                .toLong().coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
            val captionGroups = wrapCaptionText(audio.text).chunked(2)
            val captionDurationFrames = maxOf(audioDurationFrames, captionGroups.size)
            val expandedDuration = maxOf(scene.durationFrames, audioDurationFrames, captionDurationFrames)
            addedFrames += expandedDuration.toLong() - scene.durationFrames

            val oldCaptionClipIds = scene.tracks
                .filter { it.name == CAPTION_TRACK_NAME && it.kind == TimelineTrackKind.TEXT }
                .flatMap { it.clips }.map { it.id }.toSet()
            val retainedTracks = scene.tracks.filterNot {
                (it.kind == TimelineTrackKind.AUDIO && it.name == NARRATION_TRACK_NAME) ||
                    (it.kind == TimelineTrackKind.TEXT && it.name == CAPTION_TRACK_NAME)
            }
            val retainedLayers = scene.layers.filterNot {
                it.name == NARRATION_LAYER_NAME || it.name == CAPTION_LAYER_NAME
            }
            val retainedGraphics = scene.graphics.filterNot { it.timelineClipId in oldCaptionClipIds }

            val narrationLayer = StudioLayer(name = NARRATION_LAYER_NAME, kind = LayerKind.AUDIO)
            val audioClip = TimelineClip(
                layerId = narrationLayer.id,
                startFrame = 0,
                durationFrames = audioDurationFrames,
                sourceUri = audio.fileUri,
                sourceMimeType = "audio/wav",
                sourceDurationMs = audio.durationMs,
            )

            val captionLayer = StudioLayer(name = CAPTION_LAYER_NAME, kind = LayerKind.TEXT)
            val totalWords = captionGroups.sumOf { group ->
                group.sumOf { line -> line.trim().split(Regex("\\s+")).count(String::isNotBlank) }
            }.coerceAtLeast(1)
            var consumedWords = 0
            var consumedFrames = 0
            val captionClips = mutableListOf<TimelineClip>()
            val captionGraphics = mutableListOf<GraphicElement>()
            captionGroups.forEachIndexed { index, group ->
                val words = group.sumOf { line ->
                    line.trim().split(Regex("\\s+")).count(String::isNotBlank)
                }.coerceAtLeast(1)
                val endFrame = if (index == captionGroups.lastIndex) captionDurationFrames else
                    ((consumedWords + words).toLong() * captionDurationFrames / totalWords).toInt()
                        .coerceAtLeast(consumedFrames + 1).coerceAtMost(captionDurationFrames)
                val durationFrames = (endFrame - consumedFrames).coerceAtLeast(1)
                val clip = TimelineClip(
                    layerId = captionLayer.id,
                    startFrame = consumedFrames,
                    durationFrames = durationFrames,
                )
                captionClips += clip
                captionGraphics += GraphicElement(
                    id = "caption-panel-${clip.id}",
                    kind = GraphicElementKind.ROUNDED_RECTANGLE,
                    x = 0.05f, y = 0.76f, width = 0.90f, height = 0.14f,
                    startX = 0.05f, startY = 0.76f, endX = 0.05f, endY = 0.76f,
                    startAlpha = 1f, endAlpha = 1f, colorArgb = 0xCC10131C.toInt(),
                    cornerRadius = 0.018f, filled = true,
                    timelineClipId = clip.id, timelineStartFrame = clip.startFrame,
                    timelineDurationFrames = clip.durationFrames,
                )
                group.forEachIndexed { lineIndex, line ->
                    val lineY = 0.78f + lineIndex * 0.038f
                    captionGraphics += GraphicElement(
                        id = "caption-text-${clip.id}-$lineIndex",
                        kind = GraphicElementKind.TEXT,
                        x = 0.08f, y = lineY,
                        width = 0.84f, height = 0.04f,
                        startX = 0.08f, startY = lineY,
                        endX = 0.08f, endY = lineY,
                        colorArgb = 0xFFFFFFFF.toInt(), text = line,
                        textSize = 0.030f, filled = true,
                        timelineClipId = clip.id, timelineStartFrame = clip.startFrame,
                        timelineDurationFrames = clip.durationFrames,
                    )
                }
                consumedWords += words
                consumedFrames = endFrame
            }
            scene.copy(
                durationFrames = expandedDuration,
                layers = retainedLayers + narrationLayer + captionLayer,
                tracks = retainedTracks + TimelineTrack(
                    name = NARRATION_TRACK_NAME,
                    kind = TimelineTrackKind.AUDIO,
                    clips = listOf(audioClip),
                ) + TimelineTrack(
                    name = CAPTION_TRACK_NAME,
                    kind = TimelineTrackKind.TEXT,
                    clips = captionClips,
                ),
                graphics = retainedGraphics + captionGraphics,
            )
        }
        val newDuration = project.durationFrames.toLong() + addedFrames
        require(newDuration in 1L..Int.MAX_VALUE.toLong()) { "Narration exceeds the project duration limit" }
        return project.copy(scenes = scenes, durationFrames = newDuration.toInt())
    }

    /** Keeps every word, splitting long narration into at most two readable lines per caption. */
    internal fun wrapCaptionText(text: String): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter(String::isNotBlank)
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var line = ""
        words.forEach { word ->
            if (line.isNotEmpty() && line.length + 1 + word.length > MAX_CAPTION_LINE_CHARS) {
                lines += line
                line = word
            } else {
                line = if (line.isEmpty()) word else "$line $word"
            }
            while (line.length > MAX_CAPTION_LINE_CHARS) {
                lines += line.take(MAX_CAPTION_LINE_CHARS)
                line = line.drop(MAX_CAPTION_LINE_CHARS)
            }
        }
        if (line.isNotEmpty()) lines += line
        return lines
    }
}
