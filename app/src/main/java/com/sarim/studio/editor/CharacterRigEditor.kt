package com.sarim.studio.editor

import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigKeyframe

/** Immutable, deterministic edits for per-bone rotation animation. */
object CharacterRigEditor {
    fun setRotationKeyframe(bone: RigBone, frame: Int, rotationDegrees: Float): RigBone {
        require(frame >= 0) { "Keyframe frame cannot be negative" }
        require(rotationDegrees.isFinite()) { "Rotation must be finite" }
        val key = RigKeyframe(frame, rotationDegrees)
        return bone.copy(keyframes = (bone.keyframes.filterNot { it.frame == frame } + key).sortedBy { it.frame })
    }

    fun removeRotationKeyframe(bone: RigBone, frame: Int): RigBone {
        require(frame >= 0) { "Keyframe frame cannot be negative" }
        return bone.copy(keyframes = bone.keyframes.filterNot { it.frame == frame })
    }
}
