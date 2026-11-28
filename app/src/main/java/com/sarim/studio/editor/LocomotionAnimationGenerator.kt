package com.sarim.studio.editor

import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigBoneRole
import com.sarim.studio.model.RigKeyframe
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

enum class RigMotionPreset { WALK, RUN, FLIGHT }

/** Generates deterministic, editable keyframes for rigs with semantic bone roles. */
object LocomotionAnimationGenerator {
    fun applyCycle(
        rig: CharacterRig,
        startFrame: Int,
        cycleFrames: Int = 24,
        repetitions: Int = 2,
        preset: RigMotionPreset,
    ): CharacterRig {
        require(startFrame >= 0)
        require(cycleFrames >= 8 && cycleFrames % 8 == 0)
        require(repetitions in 1..20)
        require(startFrame.toLong() + cycleFrames.toLong() * repetitions <= Int.MAX_VALUE.toLong())
        val endFrame = startFrame + cycleFrames * repetitions
        val animated = rig.bones.map { bone ->
            if (bone.role == RigBoneRole.OTHER) bone
            else {
                val generated = (0..(repetitions * 8)).map { sample ->
                    val phase = (sample % 8) * (2.0 * PI / 8.0)
                    val frame = startFrame + sample * (cycleFrames / 8)
                    RigKeyframe(frame, bone.restRotationDegrees + offset(bone.role, phase, preset))
                }
                val merged = (bone.keyframes.filterNot { it.frame in startFrame..endFrame } + generated)
                    .distinctBy { it.frame }
                    .sortedBy { it.frame }
                bone.copy(keyframes = merged)
            }
        }
        return rig.copy(bones = animated)
    }

    private fun offset(role: RigBoneRole, phase: Double, preset: RigMotionPreset): Float {
        val amplitude = when (preset) {
            RigMotionPreset.WALK -> when (role) {
                RigBoneRole.BODY -> 2.5
                RigBoneRole.HEAD, RigBoneRole.NECK -> 1.5
                RigBoneRole.LEFT_ARM_UPPER, RigBoneRole.RIGHT_ARM_UPPER -> 24.0
                RigBoneRole.LEFT_ARM_LOWER, RigBoneRole.RIGHT_ARM_LOWER -> 11.0
                RigBoneRole.LEFT_LEG_UPPER, RigBoneRole.RIGHT_LEG_UPPER -> 28.0
                RigBoneRole.LEFT_LEG_LOWER, RigBoneRole.RIGHT_LEG_LOWER -> 17.0
                RigBoneRole.LEFT_FRONT_UPPER, RigBoneRole.RIGHT_FRONT_UPPER,
                RigBoneRole.LEFT_HIND_UPPER, RigBoneRole.RIGHT_HIND_UPPER -> 26.0
                RigBoneRole.LEFT_FRONT_LOWER, RigBoneRole.RIGHT_FRONT_LOWER,
                RigBoneRole.LEFT_HIND_LOWER, RigBoneRole.RIGHT_HIND_LOWER -> 16.0
                RigBoneRole.TAIL -> 8.0
                else -> 0.0
            }
            RigMotionPreset.RUN -> when (role) {
                RigBoneRole.BODY -> 5.0
                RigBoneRole.HEAD, RigBoneRole.NECK -> 2.5
                RigBoneRole.LEFT_ARM_UPPER, RigBoneRole.RIGHT_ARM_UPPER -> 38.0
                RigBoneRole.LEFT_ARM_LOWER, RigBoneRole.RIGHT_ARM_LOWER -> 22.0
                RigBoneRole.LEFT_LEG_UPPER, RigBoneRole.RIGHT_LEG_UPPER -> 43.0
                RigBoneRole.LEFT_LEG_LOWER, RigBoneRole.RIGHT_LEG_LOWER -> 28.0
                RigBoneRole.LEFT_FRONT_UPPER, RigBoneRole.RIGHT_FRONT_UPPER,
                RigBoneRole.LEFT_HIND_UPPER, RigBoneRole.RIGHT_HIND_UPPER -> 40.0
                RigBoneRole.LEFT_FRONT_LOWER, RigBoneRole.RIGHT_FRONT_LOWER,
                RigBoneRole.LEFT_HIND_LOWER, RigBoneRole.RIGHT_HIND_LOWER -> 26.0
                RigBoneRole.TAIL -> 13.0
                else -> 0.0
            }
            RigMotionPreset.FLIGHT -> when (role) {
                RigBoneRole.LEFT_WING, RigBoneRole.RIGHT_WING -> 38.0
                RigBoneRole.BODY -> 1.5
                RigBoneRole.HEAD -> 1.0
                RigBoneRole.TAIL -> 5.0
                else -> 0.0
            }
        }
        if (amplitude == 0.0) return 0f
        val side = when (role) {
            RigBoneRole.LEFT_LEG_UPPER, RigBoneRole.LEFT_LEG_LOWER,
            RigBoneRole.LEFT_FRONT_UPPER, RigBoneRole.LEFT_FRONT_LOWER,
            RigBoneRole.RIGHT_HIND_UPPER, RigBoneRole.RIGHT_HIND_LOWER,
            RigBoneRole.RIGHT_ARM_UPPER, RigBoneRole.RIGHT_ARM_LOWER -> 0.0
            RigBoneRole.RIGHT_LEG_UPPER, RigBoneRole.RIGHT_LEG_LOWER,
            RigBoneRole.RIGHT_FRONT_UPPER, RigBoneRole.RIGHT_FRONT_LOWER,
            RigBoneRole.LEFT_HIND_UPPER, RigBoneRole.LEFT_HIND_LOWER,
            RigBoneRole.LEFT_ARM_UPPER, RigBoneRole.LEFT_ARM_LOWER -> PI
            else -> 0.0
        }
        val angle = phase + side
        val wave = when (role) {
            RigBoneRole.LEFT_LEG_LOWER, RigBoneRole.RIGHT_LEG_LOWER,
            RigBoneRole.LEFT_FRONT_LOWER, RigBoneRole.RIGHT_FRONT_LOWER,
            RigBoneRole.LEFT_HIND_LOWER, RigBoneRole.RIGHT_HIND_LOWER,
            RigBoneRole.LEFT_ARM_LOWER, RigBoneRole.RIGHT_ARM_LOWER ->
                max(0.0, sin(angle + PI / 2.0))
            RigBoneRole.TAIL -> sin(phase + PI / 2.0)
            RigBoneRole.BODY -> sin(phase * 2.0)
            RigBoneRole.HEAD, RigBoneRole.NECK -> sin(phase * 2.0 + PI)
            RigBoneRole.RIGHT_WING -> -sin(phase)
            else -> sin(angle)
        }
        return (wave * amplitude).toFloat()
    }
}
