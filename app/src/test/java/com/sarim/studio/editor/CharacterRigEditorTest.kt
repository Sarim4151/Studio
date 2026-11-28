package com.sarim.studio.editor

import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigKeyframe
import com.sarim.studio.model.CharacterIKConstraint
import com.sarim.studio.model.CharacterRig
import com.sarim.studio.render.CharacterMeshFactory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CharacterRigEditorTest {
    @Test fun insertsKeyframesInFrameOrder() {
        val bone = RigBone(name = "Arm", length = 0.2f, keyframes = listOf(RigKeyframe(10, 30f)))
        val updated = CharacterRigEditor.setRotationKeyframe(bone, 2, 15f)
        assertEquals(listOf(2, 10), updated.keyframes.map { it.frame })
    }

    @Test fun settingSameFrameReplacesExistingKeyframe() {
        val bone = RigBone(name = "Arm", length = 0.2f, keyframes = listOf(
            RigKeyframe(2, 10f), RigKeyframe(8, 80f),
        ))
        val updated = CharacterRigEditor.setRotationKeyframe(bone, 2, 45f)
        assertEquals(2, updated.keyframes.size)
        assertEquals(45f, updated.keyframes.first().rotationDegrees)
    }

    @Test fun removingKeyframeKeepsOtherFrames() {
        val bone = RigBone(name = "Arm", length = 0.2f, keyframes = listOf(
            RigKeyframe(2, 10f), RigKeyframe(8, 80f),
        ))
        val updated = CharacterRigEditor.removeRotationKeyframe(bone, 2)
        assertEquals(listOf(8), updated.keyframes.map { it.frame })
    }

    @Test fun addsChildBoneToExistingRig() {
        val rig = CharacterRig.humanoidPreset()
        val child = RigBone(id = "finger", name = "Finger", parentId = "forearm_r", length = 0.05f)
        val updated = CharacterRigEditor.addBone(rig, child)
        assertTrue(updated.bones.any { it.id == "finger" && it.parentId == "forearm_r" })
    }

    @Test fun removesLeafAndRebindsMeshWeightsAndIk() {
        val base = CharacterRig.humanoidPreset()
        val mesh = CharacterMeshFactory.rightArmMesh(base, 1920, 1080)!!
        val rig = base.copy(
            meshes = listOf(mesh),
            ikConstraints = listOf(CharacterIKConstraint(
                rootBoneId = "upper_arm_r", midBoneId = "forearm_r",
                targetX = 0.7f, targetY = 0.4f,
            )),
        )
        val updated = CharacterRigEditor.removeBone(rig, "forearm_r")
        assertFalse(updated.bones.any { it.id == "forearm_r" })
        assertTrue(updated.ikConstraints.isEmpty())
        updated.meshes.single().vertices.forEach { vertex ->
            assertTrue(vertex.influences.none { it.boneId == "forearm_r" })
            assertEquals(1f, vertex.influences.sumOf { it.weight.toDouble() }.toFloat(), 0.0001f)
        }
    }

    @Test fun parentCannotBeRemovedBeforeItsChildren() {
        val rig = CharacterRig.humanoidPreset()
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRigEditor.removeBone(rig, "torso")
        }
    }

    @Test fun restPoseEditValidatesAndUpdatesLengthAndAngle() {
        val bone = RigBone(id = "bone", name = "Bone", length = 0.2f)
        val updated = CharacterRigEditor.setRestPose(bone, 0.35f, 42f)
        assertEquals(0.35f, updated.length, 0.0001f)
        assertEquals(42f, updated.restRotationDegrees, 0.0001f)
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRigEditor.setRestPose(bone, 0f, 0f)
        }
    }

    @Test fun invalidKeyframeValuesAreRejected() {
        val bone = RigBone(name = "Arm", length = 0.2f)
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRigEditor.setRotationKeyframe(bone, -1, 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRigEditor.setRotationKeyframe(bone, 1, Float.NaN)
        }
    }
}
