package com.sarim.studio.editor

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TextAlignment
import com.sarim.studio.model.TextAnimationPreset
import com.sarim.studio.model.TextStyleSettings
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Editable 2D Motion Graphics builders: animated counters/timers, bar charts, labeled diagrams,
 * connectors/arrows, and animated backgrounds — all backed by editable TimelineClips & GraphicElements.
 */
object MotionGraphicsEngine {
    fun addAnimatedCounter(
        scene: StudioScene,
        startFrame: Int,
        durationFrames: Int,
        startValue: Int,
        endValue: Int,
        prefix: String = "",
        suffix: String = "",
        steps: Int = 8,
        x: Float = 0.5f,
        y: Float = 0.36f,
    ): StudioScene {
        var next = scene
        val layer = next.layers.firstOrNull { it.kind == LayerKind.TEXT }
            ?: StudioLayer(name = "Motion Graphics", kind = LayerKind.TEXT).also { next = TimelineEditor.addLayer(next, it) }
        val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
            ?: TimelineTrack(name = "Motion Graphics", kind = TimelineTrackKind.TEXT).also { next = TimelineEditor.addTrack(next, it) }
        val safeSteps = steps.coerceIn(2, 24)
        val safeDur = durationFrames.coerceAtLeast(safeSteps)
        val slot = (safeDur / safeSteps).coerceAtLeast(1)
        for (i in 0 until safeSteps) {
            val t = i.toFloat() / (safeSteps - 1).coerceAtLeast(1)
            val value = (startValue + (endValue - startValue) * t).roundToInt()
            val fStart = startFrame + i * slot
            val fDur = if (i == safeSteps - 1) (safeDur - i * slot).coerceAtLeast(1) else slot
            next = TimelineEditor.addStyledTextClip(
                scene = next,
                trackId = track.id,
                layerId = layer.id,
                text = "$prefix$value$suffix",
                startFrame = fStart,
                durationFrames = fDur,
                x = x,
                y = y,
                textSize = 0.09f,
                colorArgb = 0xFF83D9C4.toInt(),
                style = TextStyleSettings(bold = true, alignment = TextAlignment.CENTER, shadowEnabled = true),
            )
        }
        return next
    }

    fun addAnimatedBarChart(
        scene: StudioScene,
        startFrame: Int,
        durationFrames: Int,
        data: List<Pair<String, Float>>,
        title: String = "Data Visualization",
    ): StudioScene {
        if (data.isEmpty()) return scene
        var next = scene
        val vLayer = next.layers.firstOrNull { it.kind == LayerKind.VECTOR }
            ?: StudioLayer(name = "Charts", kind = LayerKind.VECTOR).also { next = TimelineEditor.addLayer(next, it) }
        val vTrack = next.tracks.firstOrNull { it.kind == TimelineTrackKind.VECTOR }
            ?: TimelineTrack(name = "Charts", kind = TimelineTrackKind.VECTOR).also { next = TimelineEditor.addTrack(next, it) }
        val tLayer = next.layers.firstOrNull { it.kind == LayerKind.TEXT }
            ?: StudioLayer(name = "Labels", kind = LayerKind.TEXT).also { next = TimelineEditor.addLayer(next, it) }
        val tTrack = next.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
            ?: TimelineTrack(name = "Labels", kind = TimelineTrackKind.TEXT).also { next = TimelineEditor.addTrack(next, it) }

        val clipId = UUID.randomUUID().toString()
        val safeDur = durationFrames.coerceAtLeast(12)
        next = TimelineEditor.insertClip(
            next,
            vTrack.id,
            TimelineClip(id = clipId, layerId = vLayer.id, startFrame = startFrame, durationFrames = safeDur),
        )
        val maxVal = data.maxOf { it.second }.coerceAtLeast(1f)
        val bars = data.take(6)
        val slotW = 0.72f / bars.size
        val palette = listOf(0xFF4F91D8.toInt(), 0xFF83D9C4.toInt(), 0xFFFFC66D.toInt(), 0xFFE05A52.toInt(), 0xFF9A7BD0.toInt(), 0xFF5DA6B4.toInt())
        val addedElements = mutableListOf<GraphicElement>()
        bars.forEachIndexed { idx, (label, v) ->
            val normH = ((v / maxVal) * 0.42f).coerceIn(0.04f, 0.42f)
            val bx = 0.14f + idx * slotW + slotW * 0.15f
            val bw = slotW * 0.70f
            val by = 0.74f - normH
            addedElements += GraphicElement(
                kind = GraphicElementKind.ROUNDED_RECTANGLE,
                x = bx,
                y = by,
                width = bw,
                height = normH,
                startY = 0.74f,
                endY = by,
                colorArgb = palette[idx % palette.size],
                cornerRadius = 0.015f,
                timelineClipId = clipId,
                timelineStartFrame = startFrame,
                timelineDurationFrames = safeDur,
            )
            next = TimelineEditor.addStyledTextClip(
                scene = next,
                trackId = tTrack.id,
                layerId = tLayer.id,
                text = label.take(10),
                startFrame = startFrame,
                durationFrames = safeDur,
                x = bx + bw * 0.5f,
                y = 0.78f,
                textSize = 0.032f,
                colorArgb = 0xFFFFFFFF.toInt(),
                style = TextStyleSettings(alignment = TextAlignment.CENTER, animation = TextAnimationPreset.FADE_IN),
            )
        }
        next = TimelineEditor.addStyledTextClip(
            scene = next,
            trackId = tTrack.id,
            layerId = tLayer.id,
            text = title,
            startFrame = startFrame,
            durationFrames = safeDur,
            x = 0.5f,
            y = 0.16f,
            textSize = 0.052f,
            colorArgb = 0xFFFFFFFF.toInt(),
            style = TextStyleSettings(bold = true, alignment = TextAlignment.CENTER, shadowEnabled = true, animation = TextAnimationPreset.SLIDE_UP),
        )
        return next.copy(graphics = next.graphics + addedElements)
    }

    fun addLabeledDiagramConnector(
        scene: StudioScene,
        startFrame: Int,
        durationFrames: Int,
        fromLabel: String,
        toLabel: String,
        fromX: Float = 0.22f,
        toX: Float = 0.78f,
        y: Float = 0.42f,
    ): StudioScene {
        var next = scene
        val vLayer = next.layers.firstOrNull { it.kind == LayerKind.VECTOR }
            ?: StudioLayer(name = "Diagrams", kind = LayerKind.VECTOR).also { next = TimelineEditor.addLayer(next, it) }
        val vTrack = next.tracks.firstOrNull { it.kind == TimelineTrackKind.VECTOR }
            ?: TimelineTrack(name = "Diagrams", kind = TimelineTrackKind.VECTOR).also { next = TimelineEditor.addTrack(next, it) }
        val tLayer = next.layers.firstOrNull { it.kind == LayerKind.TEXT }
            ?: StudioLayer(name = "Diagram Labels", kind = LayerKind.TEXT).also { next = TimelineEditor.addLayer(next, it) }
        val tTrack = next.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
            ?: TimelineTrack(name = "Diagram Labels", kind = TimelineTrackKind.TEXT).also { next = TimelineEditor.addTrack(next, it) }

        val clipId = UUID.randomUUID().toString()
        val safeDur = durationFrames.coerceAtLeast(12)
        next = TimelineEditor.insertClip(
            next,
            vTrack.id,
            TimelineClip(id = clipId, layerId = vLayer.id, startFrame = startFrame, durationFrames = safeDur),
        )
        val connector = GraphicElement(
            kind = GraphicElementKind.LINE,
            x = fromX,
            y = y,
            width = (toX - fromX),
            height = 0f,
            colorArgb = 0xFFFFC66D.toInt(),
            strokeWidth = 0.008f,
            filled = false,
            timelineClipId = clipId,
            timelineStartFrame = startFrame,
            timelineDurationFrames = safeDur,
        )
        val nodeA = GraphicElement(
            kind = GraphicElementKind.ELLIPSE,
            x = fromX - 0.03f,
            y = y - 0.03f,
            width = 0.06f,
            height = 0.06f,
            colorArgb = 0xFF4F91D8.toInt(),
            timelineClipId = clipId,
            timelineStartFrame = startFrame,
            timelineDurationFrames = safeDur,
        )
        val nodeB = GraphicElement(
            kind = GraphicElementKind.ELLIPSE,
            x = toX - 0.03f,
            y = y - 0.03f,
            width = 0.06f,
            height = 0.06f,
            colorArgb = 0xFF83D9C4.toInt(),
            timelineClipId = clipId,
            timelineStartFrame = startFrame,
            timelineDurationFrames = safeDur,
        )
        next = next.copy(graphics = next.graphics + listOf(connector, nodeA, nodeB))
        next = TimelineEditor.addStyledTextClip(
            scene = next, trackId = tTrack.id, layerId = tLayer.id,
            text = fromLabel, startFrame = startFrame, durationFrames = safeDur,
            x = fromX, y = y + 0.07f, textSize = 0.036f,
            style = TextStyleSettings(bold = true, alignment = TextAlignment.CENTER, backgroundColorArgb = 0xBB161826.toInt()),
        )
        next = TimelineEditor.addStyledTextClip(
            scene = next, trackId = tTrack.id, layerId = tLayer.id,
            text = toLabel, startFrame = startFrame, durationFrames = safeDur,
            x = toX, y = y + 0.07f, textSize = 0.036f,
            style = TextStyleSettings(bold = true, alignment = TextAlignment.CENTER, backgroundColorArgb = 0xBB161826.toInt()),
        )
        return next
    }

    /** Remotion/motion-skills style word-by-word kinetic typography reveal. */
    fun addKineticTitleReveal(
        scene: StudioScene,
        startFrame: Int,
        durationFrames: Int,
        phrase: String,
        y: Float = 0.45f,
    ): StudioScene {
        val words = phrase.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.take(8)
        if (words.isEmpty()) return scene
        var next = scene
        val layer = next.layers.firstOrNull { it.kind == LayerKind.TEXT }
            ?: StudioLayer(name = "Kinetic Type", kind = LayerKind.TEXT).also { next = TimelineEditor.addLayer(next, it) }
        val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
            ?: TimelineTrack(name = "Kinetic Type", kind = TimelineTrackKind.TEXT).also { next = TimelineEditor.addTrack(next, it) }
        val stepFrames = (durationFrames / words.size).coerceAtLeast(6)
        words.forEachIndexed { idx, word ->
            val wStart = startFrame + idx * stepFrames
            val wDur = (durationFrames - idx * stepFrames).coerceAtLeast(6)
            val wx = (0.18f + (idx % 3) * 0.28f).coerceIn(0.15f, 0.85f)
            val wy = (y + (idx / 3) * 0.12f).coerceIn(0.15f, 0.85f)
            next = TimelineEditor.addStyledTextClip(
                scene = next,
                trackId = track.id,
                layerId = layer.id,
                text = word.uppercase(),
                startFrame = wStart,
                durationFrames = wDur,
                x = wx,
                y = wy,
                textSize = 0.068f,
                colorArgb = if (idx % 2 == 0) 0xFFFFFFFF.toInt() else 0xFFFFC66D.toInt(),
                style = TextStyleSettings(bold = true, alignment = TextAlignment.CENTER, shadowEnabled = true, animation = TextAnimationPreset.POP_IN),
            )
        }
        return next
    }
}
