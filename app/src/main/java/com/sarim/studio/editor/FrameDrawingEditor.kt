package com.sarim.studio.editor

import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.DrawingStroke
import com.sarim.studio.model.StampPack
import com.sarim.studio.model.StampPackItem
import com.sarim.studio.model.DrawingPoint
import com.sarim.studio.model.FrameDrawingTrack
import kotlinx.serialization.json.Json

data class FrameDrawingSample(
    val current: DrawingFrame?,
    val previous: DrawingFrame?,
    val next: DrawingFrame?,
)

object FrameDrawingEditor {
    fun sample(track: FrameDrawingTrack, frame: Int): FrameDrawingSample {
        require(frame >= 0)
        val current = track.frames.lastOrNull {
            it.frame <= frame && frame.toLong() < it.frame.toLong() + it.exposureFrames
        }
        val referenceFrame = current?.frame ?: frame
        return FrameDrawingSample(
            current = current,
            previous = if (track.onionSkinEnabled) track.frames.lastOrNull { it.frame < referenceFrame } else null,
            next = if (track.onionSkinEnabled) track.frames.firstOrNull { it.frame > referenceFrame } else null,
        )
    }

    fun upsertFrame(track: FrameDrawingTrack, frame: DrawingFrame): FrameDrawingTrack {
        return track.copy(frames = (track.frames.filterNot { it.frame == frame.frame } + frame).sortedBy { it.frame })
    }

    fun addStroke(track: FrameDrawingTrack, frame: Int, stroke: DrawingStroke): FrameDrawingTrack {
        require(frame >= 0)
        val existing = track.frames.firstOrNull { it.frame == frame }
            ?: DrawingFrame(frame = frame)
        return upsertFrame(track, existing.copy(strokes = existing.strokes + stroke))
    }

    fun duplicateFrame(track: FrameDrawingTrack, sourceFrame: Int, targetFrame: Int): FrameDrawingTrack {
        require(targetFrame >= 0 && targetFrame != sourceFrame)
        val source = track.frames.firstOrNull { it.frame == sourceFrame } ?: error("Source drawing frame not found")
        val copy = source.copy(
            id = java.util.UUID.randomUUID().toString(),
            frame = targetFrame,
            strokes = source.strokes.map { it.copy(id = java.util.UUID.randomUUID().toString()) },
        )
        return upsertFrame(track, copy)
    }

    fun setExposure(track: FrameDrawingTrack, frame: Int, exposureFrames: Int): FrameDrawingTrack {
        require(exposureFrames in 1..600)
        val existing = track.frames.firstOrNull { it.frame == frame } ?: error("Drawing frame not found")
        return upsertFrame(track, existing.copy(exposureFrames = exposureFrames))
    }

    fun removeFrame(track: FrameDrawingTrack, frame: Int): FrameDrawingTrack =
        track.copy(frames = track.frames.filterNot { it.frame == frame })

    private val seqJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    /** Generates a genuine interpolated in-between drawing frame between two keyframes. */
    fun insertInBetweenFrame(
        track: FrameDrawingTrack,
        frameA: Int,
        frameB: Int,
        targetFrame: Int,
    ): FrameDrawingTrack {
        require(frameA < targetFrame && targetFrame < frameB) { "Target frame must lie strictly between frameA and frameB" }
        val a = track.frames.firstOrNull { it.frame == frameA } ?: error("Start keyframe not found")
        val b = track.frames.firstOrNull { it.frame == frameB } ?: error("End keyframe not found")
        val t = ((targetFrame - frameA).toFloat() / (frameB - frameA).coerceAtLeast(1)).coerceIn(0f, 1f)
        val count = minOf(a.strokes.size, b.strokes.size)
        val interpolated = (0 until count).map { idx ->
            val sa = a.strokes[idx]
            val sb = b.strokes[idx]
            val pCount = minOf(sa.points.size, sb.points.size)
            val pts = (0 until pCount).map { pi ->
                val pa = sa.points[pi]
                val pb = sb.points[pi]
                DrawingPoint(
                    x = (pa.x + (pb.x - pa.x) * t).coerceIn(0f, 1f),
                    y = (pa.y + (pb.y - pa.y) * t).coerceIn(0f, 1f),
                )
            }
            sa.copy(id = java.util.UUID.randomUUID().toString(), points = pts)
        }
        return upsertFrame(track, DrawingFrame(frame = targetFrame, strokes = interpolated))
    }

    fun exportSequenceJson(track: FrameDrawingTrack): String =
        seqJson.encodeToString(FrameDrawingTrack.serializer(), track)

    fun importSequenceJson(rawJson: String): FrameDrawingTrack =
        seqJson.decodeFromString(FrameDrawingTrack.serializer(), rawJson)

    /** Flood-fill style closed region stroke centered at (centerX, centerY). */
    fun applyFloodFill(
        track: FrameDrawingTrack,
        frame: Int,
        centerX: Float,
        centerY: Float,
        colorArgb: Int,
        radius: Float = 0.075f,
    ): FrameDrawingTrack {
        val segments = 16
        val pts = (0..segments).map { i ->
            val a = (i.toDouble() / segments) * 2.0 * kotlin.math.PI
            DrawingPoint(
                x = (centerX + kotlin.math.cos(a).toFloat() * radius).coerceIn(0f, 1f),
                y = (centerY + kotlin.math.sin(a).toFloat() * radius).coerceIn(0f, 1f),
            )
        }
        return addStroke(track, frame, DrawingStroke(points = pts, colorArgb = colorArgb, width = 0.004f, opacity = 0.92f, filled = true))
    }

    /** Cuts any strokes whose points fall inside the normalized lasso rectangle. */
    fun applyLassoCut(
        track: FrameDrawingTrack,
        frame: Int,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float,
    ): FrameDrawingTrack {
        val existing = track.frames.firstOrNull { it.frame == frame } ?: return track
        val x0 = minOf(minX, maxX); val x1 = maxOf(minX, maxX)
        val y0 = minOf(minY, maxY); val y1 = maxOf(minY, maxY)
        val kept = existing.strokes.filterNot { stroke ->
            stroke.points.any { p -> p.x in x0..x1 && p.y in y0..y1 }
        }
        return upsertFrame(track, existing.copy(strokes = kept))
    }

    /** Smudges nearby stroke vertices along the drag vector from (fromX, fromY) to (toX, toY). */
    fun applySmudge(
        track: FrameDrawingTrack,
        frame: Int,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        radius: Float = 0.09f,
    ): FrameDrawingTrack {
        val existing = track.frames.firstOrNull { it.frame == frame } ?: return track
        val dx = toX - fromX
        val dy = toY - fromY
        val updated = existing.strokes.map { stroke ->
            val pts = stroke.points.map { p ->
                val dist = kotlin.math.hypot((p.x - fromX).toDouble(), (p.y - fromY).toDouble()).toFloat()
                if (dist <= radius) {
                    val influence = (1f - dist / radius).coerceIn(0f, 1f) * 0.65f
                    DrawingPoint(
                        x = (p.x + dx * influence).coerceIn(0f, 1f),
                        y = (p.y + dy * influence).coerceIn(0f, 1f),
                    )
                } else p
            }
            stroke.copy(points = pts)
        }
        return upsertFrame(track, existing.copy(strokes = updated))
    }

    /** Applies soft blur + reduced opacity to strokes within [radius] of (centerX, centerY). */
    fun applyBlur(
        track: FrameDrawingTrack,
        frame: Int,
        centerX: Float,
        centerY: Float,
        radius: Float = 0.1f,
    ): FrameDrawingTrack {
        val existing = track.frames.firstOrNull { it.frame == frame } ?: return track
        val updated = existing.strokes.map { stroke ->
            val near = stroke.points.any { p ->
                kotlin.math.hypot((p.x - centerX).toDouble(), (p.y - centerY).toDouble()) <= radius
            }
            if (near) {
                stroke.copy(
                    blurRadius = (stroke.blurRadius + 0.008f).coerceAtMost(0.03f),
                    opacity = (stroke.opacity * 0.85f).coerceAtLeast(0.25f),
                )
            } else stroke
        }
        return upsertFrame(track, existing.copy(strokes = updated))
    }

    fun toggleGridAndRulers(track: FrameDrawingTrack, grid: Boolean? = null, rulers: Boolean? = null): FrameDrawingTrack =
        track.copy(gridEnabled = grid ?: track.gridEnabled, rulersEnabled = rulers ?: track.rulersEnabled)

    val builtInStampPacks: List<StampPack> = listOf(
        StampPack(
            id = "kpack_studio_fx",
            name = "Studio FX & Callouts",
            items = listOf(
                StampPackItem(
                    id = "stamp_starburst",
                    name = "Starburst",
                    strokes = listOf(
                        DrawingStroke(points = listOf(DrawingPoint(0.5f, 0.25f), DrawingPoint(0.5f, 0.75f)), colorArgb = 0xFFFFD166.toInt(), width = 0.008f),
                        DrawingStroke(points = listOf(DrawingPoint(0.25f, 0.5f), DrawingPoint(0.75f, 0.5f)), colorArgb = 0xFFFFD166.toInt(), width = 0.008f),
                        DrawingStroke(points = listOf(DrawingPoint(0.32f, 0.32f), DrawingPoint(0.68f, 0.68f)), colorArgb = 0xFF83D9C4.toInt(), width = 0.006f),
                        DrawingStroke(points = listOf(DrawingPoint(0.68f, 0.32f), DrawingPoint(0.32f, 0.68f)), colorArgb = 0xFF83D9C4.toInt(), width = 0.006f),
                    ),
                ),
                StampPackItem(
                    id = "stamp_motion_swoop",
                    name = "Motion Swoop",
                    strokes = listOf(
                        DrawingStroke(points = listOf(DrawingPoint(0.2f, 0.65f), DrawingPoint(0.45f, 0.35f), DrawingPoint(0.8f, 0.3f)), colorArgb = 0xFF7B61FF.toInt(), width = 0.01f),
                        DrawingStroke(points = listOf(DrawingPoint(0.72f, 0.24f), DrawingPoint(0.8f, 0.3f), DrawingPoint(0.73f, 0.37f)), colorArgb = 0xFF7B61FF.toInt(), width = 0.008f),
                    ),
                ),
                StampPackItem(
                    id = "stamp_sparkle",
                    name = "Sparkle",
                    strokes = listOf(
                        DrawingStroke(points = listOf(DrawingPoint(0.5f, 0.2f), DrawingPoint(0.58f, 0.42f), DrawingPoint(0.8f, 0.5f), DrawingPoint(0.58f, 0.58f), DrawingPoint(0.5f, 0.8f), DrawingPoint(0.42f, 0.58f), DrawingPoint(0.2f, 0.5f), DrawingPoint(0.42f, 0.42f), DrawingPoint(0.5f, 0.2f)), colorArgb = 0xFFFF8A80.toInt(), width = 0.006f, filled = true),
                    ),
                ),
            ),
        ),
    )

    fun placeStamp(
        track: FrameDrawingTrack,
        frame: Int,
        stamp: StampPackItem,
        centerX: Float = 0.5f,
        centerY: Float = 0.5f,
        scale: Float = 0.35f,
    ): FrameDrawingTrack {
        var next = track
        stamp.strokes.forEach { st ->
            val pts = st.points.map { p ->
                DrawingPoint(
                    x = (centerX + (p.x - 0.5f) * scale).coerceIn(0f, 1f),
                    y = (centerY + (p.y - 0.5f) * scale).coerceIn(0f, 1f),
                )
            }
            next = addStroke(next, frame, st.copy(id = java.util.UUID.randomUUID().toString(), points = pts))
        }
        return next
    }
}
