package com.sarim.studio.render

import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineKeyframe

/** Deterministic timeline sampling. Absolute project frames are converted to clip-local frames. */
object TimelineSampler {
    fun isActive(clip: TimelineClip, projectFrame: Int): Boolean =
        clip.visible && projectFrame >= clip.startFrame &&
            projectFrame < clip.startFrame + clip.durationFrames.coerceAtLeast(0)

    fun sourceFrame(clip: TimelineClip, projectFrame: Int): Int {
        val localFrame = (projectFrame - clip.startFrame).coerceAtLeast(0)
        return clip.sourceInFrame + (localFrame * clip.playbackRate.coerceAtLeast(0f)).toInt()
    }

    fun valueAt(
        keyframes: List<TimelineKeyframe>,
        property: AnimatedProperty,
        localFrame: Int,
        defaultValue: Float,
    ): Float {
        val points = keyframes.asSequence()
            .filter { it.property == property }
            .sortedBy(TimelineKeyframe::frame)
            .toList()
        if (points.isEmpty()) return defaultValue
        if (localFrame <= points.first().frame) return points.first().value
        if (localFrame >= points.last().frame) return points.last().value

        val leftIndex = points.indexOfLast { it.frame <= localFrame }.coerceAtLeast(0)
        val left = points[leftIndex]
        val right = points[leftIndex + 1]
        val span = (right.frame - left.frame).coerceAtLeast(1)
        val raw = (localFrame - left.frame).toFloat() / span
        val eased = when (left.easingToNext) {
            KeyframeEasing.LINEAR -> raw
            KeyframeEasing.EASE_IN -> raw * raw
            KeyframeEasing.EASE_OUT -> AnimationMath.easeOut(raw)
            KeyframeEasing.EASE_IN_OUT -> AnimationMath.easeInOut(raw)
        }
        return AnimationMath.lerp(left.value, right.value, eased)
    }
}
