package com.sarim.studio.editor

import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigBoneRole
import com.sarim.studio.model.RigKeyframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocomotionAnimationGeneratorTest {
    @Test fun walkCycleCreatesEditableKeysForHumanoidLimbs() {
        val rig = CharacterRig.humanoidPreset()
        val animated = LocomotionAnimationGenerator.applyCycle(
            rig, startFrame = 12, cycleFrames = 24, repetitions = 2, preset = RigMotionPreset.WALK,
        )
        val leftLeg = animated.bones.first { it.id == "thigh_l" }
        val rightLeg = animated.bones.first { it.id == "thigh_r" }
        assertEquals(17, leftLeg.keyframes.size)
        assertEquals(17, rightLeg.keyframes.size)
        val original = rig.bones.associateBy { it.id }
        val leftDelta = leftLeg.keyframes.first { it.frame == 15 }.rotationDegrees -
            original.getValue("thigh_l").restRotationDegrees
        val rightDelta = rightLeg.keyframes.first { it.frame == 15 }.rotationDegrees -
            original.getValue("thigh_r").restRotationDegrees
        assertTrue(leftDelta > 0f && rightDelta < 0f)
    }

    @Test fun cyclePreservesKeysOutsideItsTimeRange() {
        val rig = CharacterRig(
            bones = listOf(RigBone(
                id = "body", name = "Body", length = 0.2f, role = RigBoneRole.BODY,
                keyframes = listOf(RigKeyframe(2, 4f), RigKeyframe(100, 8f)),
            )),
        )
        val animated = LocomotionAnimationGenerator.applyCycle(
            rig, startFrame = 10, cycleFrames = 16, repetitions = 1, preset = RigMotionPreset.WALK,
        )
        assertTrue(animated.bones.single().keyframes.any { it.frame == 2 && it.rotationDegrees == 4f })
        assertTrue(animated.bones.single().keyframes.any { it.frame == 100 && it.rotationDegrees == 8f })
    }

    @Test fun speciesPresetsExposeQuadrupedAndFlightRoles() {
        val quadruped = CharacterRig.quadrupedPreset()
        assertTrue(quadruped.bones.any { it.role == RigBoneRole.LEFT_FRONT_UPPER })
        assertTrue(quadruped.bones.any { it.role == RigBoneRole.RIGHT_HIND_UPPER })
        val bird = CharacterRig.birdPreset()
        val flying = LocomotionAnimationGenerator.applyCycle(
            bird, startFrame = 0, cycleFrames = 24, repetitions = 1, preset = RigMotionPreset.FLIGHT,
        )
        assertEquals(9, flying.bones.first { it.role == RigBoneRole.LEFT_WING }.keyframes.size)
        assertEquals(9, flying.bones.first { it.role == RigBoneRole.RIGHT_WING }.keyframes.size)
    }

    @Test fun rejectsInvalidCycleRanges() {
        val rig = CharacterRig.humanoidPreset()
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            LocomotionAnimationGenerator.applyCycle(rig, 0, cycleFrames = 10, repetitions = 1, preset = RigMotionPreset.WALK)
        }
    }
}
