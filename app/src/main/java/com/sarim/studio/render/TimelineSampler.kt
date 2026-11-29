package com.sarim.studio.render

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.model.TimelineClip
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
}
