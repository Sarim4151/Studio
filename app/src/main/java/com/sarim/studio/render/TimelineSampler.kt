package com.sarim.studio.render

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.BezierMotionPoint
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineKeyframe

/** Deterministic timeline sampling. Absolute project frames are converted to clip-local frames. */
object TimelineSampler {
    fun isActive(clip: TimelineClip, projectFrame: Int): Boolean {
        val localFrame = projectFrame.toLong() - clip.startFrame.toLong()
        return clip.visible && localFrame >= 0L && localFrame < clip.durationFrames.toLong().coerceAtLeast(0L)
    }

    fun sourceFrame(clip: TimelineClip, projectFrame: Int): Int {
        val localFrame = (projectFrame.toLong() - clip.startFrame.toLong()).coerceAtLeast(0L)
        val rate = clip.playbackRate.takeIf { it.isFinite() && it >= 0f } ?: 0f
        val source = clip.sourceInFrame.toDouble() + localFrame.toDouble() * rate.toDouble()
        return source.coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toInt()
    }

    fun valueAt(
        keyframes: List<TimelineKeyframe>,
        property: AnimatedProperty,
        localFrame: Int,
        defaultValue: Float,
        frameOffset: Int = 0,
    ): Float {
        val points = keyframes.asSequence()
            .filter { it.property == property }
            .sortedBy(TimelineKeyframe::frame)
            .toList()
        val sampleFrame = (localFrame.toLong() + frameOffset.toLong()).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        if (points.isEmpty()) return defaultValue
        if (sampleFrame <= points.first().frame) return points.first().value
        if (sampleFrame >= points.last().frame) return points.last().value

        val leftIndex = points.indexOfLast { it.frame <= sampleFrame }.coerceAtLeast(0)
        val left = points[leftIndex]
        val right = points[leftIndex + 1]
        val span = (right.frame - left.frame).coerceAtLeast(1)
        val raw = (sampleFrame - left.frame).toFloat() / span
        val eased = when (left.easingToNext) {
            KeyframeEasing.LINEAR -> raw
            KeyframeEasing.EASE_IN -> raw * raw
            KeyframeEasing.EASE_OUT -> AnimationMath.easeOut(raw)
            KeyframeEasing.EASE_IN_OUT -> AnimationMath.easeInOut(raw)
        }
        return AnimationMath.lerp(left.value, right.value, eased)
    }

    /** Evaluates a quadratic Bezier motion path at clip-local frame. */
    fun evaluateMotionPath(
        points: List<BezierMotionPoint>,
        localFrame: Int,
        frameOffset: Int = 0,
    ): Pair<Float, Float>? {
        if (points.isEmpty()) return null
        val sorted = points.sortedBy { it.frame }
        val sampleFrame = (localFrame.toLong() + frameOffset.toLong()).toInt()
        if (sampleFrame <= sorted.first().frame) return sorted.first().x to sorted.first().y
        if (sampleFrame >= sorted.last().frame) return sorted.last().x to sorted.last().y
        val leftIdx = sorted.indexOfLast { it.frame <= sampleFrame }.coerceAtLeast(0)
        val a = sorted[leftIdx]
        val b = sorted[leftIdx + 1]
        val span = (b.frame - a.frame).coerceAtLeast(1)
        val t = ((sampleFrame - a.frame).toFloat() / span).coerceIn(0f, 1f)
        val omt = 1f - t
        val bx = omt * omt * a.x + 2f * omt * t * a.controlX + t * t * b.x
        val by = omt * omt * a.y + 2f * omt * t * a.controlY + t * t * b.y
        return bx to by
    }

    /** Resolves clip world (x, y) including cycle-safe parent-child hierarchy and Bezier motion paths. */
    fun resolveWorldPosition(
        scene: StudioScene,
        clip: TimelineClip,
        localFrame: Int,
    ): Pair<Float, Float> {
        val allClips = scene.tracks.flatMap { it.clips }.associateBy { it.id }
        val visited = mutableSetOf<String>()
        var totalX = 0f
        var totalY = 0f
        var cursor: TimelineClip? = clip
        while (cursor != null && visited.add(cursor.id)) {
            val lf = if (cursor.id == clip.id) localFrame else (clip.startFrame + localFrame - cursor.startFrame).coerceAtLeast(0)
            val pathPos = evaluateMotionPath(cursor.motionPath, lf, cursor.keyframeFrameOffset)
            val dx = pathPos?.first ?: valueAt(cursor.keyframes, AnimatedProperty.POSITION_X, lf, 0f, cursor.keyframeFrameOffset)
            val dy = pathPos?.second ?: valueAt(cursor.keyframes, AnimatedProperty.POSITION_Y, lf, 0f, cursor.keyframeFrameOffset)
            totalX += dx
            totalY += dy
            cursor = cursor.parentClipId?.let { allClips[it] }
        }
        return totalX to totalY
    }
}
