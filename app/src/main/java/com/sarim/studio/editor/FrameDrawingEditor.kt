package com.sarim.studio.editor

import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.DrawingStroke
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
}
