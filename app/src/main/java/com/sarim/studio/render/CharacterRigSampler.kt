package com.sarim.studio.render

import com.sarim.studio.model.RigBone
import kotlin.math.abs

/** Stateless pose sampling so arbitrary timeline frames can be previewed or rendered out of order. */
object CharacterRigSampler {
    fun rotationAt(bone: RigBone, frame: Float): Float {
        if (bone.keyframes.isEmpty()) return bone.restRotationDegrees
        val keys = bone.keyframes
        val before = keys.lastOrNull { it.frame <= frame }
        val after = keys.firstOrNull { it.frame >= frame }
        if (before == null) return after!!.rotationDegrees
        if (after == null) return before.rotationDegrees
        if (before.frame == after.frame) return before.rotationDegrees
        val fraction = ((frame - before.frame) / (after.frame - before.frame)).coerceIn(0f, 1f)
        val delta = shortestDelta(before.rotationDegrees, after.rotationDegrees)
        return before.rotationDegrees + delta * fraction
    }

    private fun shortestDelta(from: Float, to: Float): Float {
        var delta = (to - from) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }
}
