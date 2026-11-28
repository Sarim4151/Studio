package com.sarim.studio.render

import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigKeyframe
import com.sarim.studio.model.RigBoneRole
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CharacterRigTest {
    @Test fun keyframesInterpolateBetweenAngles() {
        val bone = RigBone(name = "Arm", length = 0.2f, keyframes = listOf(
            RigKeyframe(0, 0f), RigKeyframe(10, 90f),
        ))
        assertEquals(45f, CharacterRigSampler.rotationAt(bone, 5f), 0.001f)
    }

    @Test fun interpolationUsesShortestAngularPath() {
        val bone = RigBone(name = "Arm", length = 0.2f, keyframes = listOf(
            RigKeyframe(0, 350f), RigKeyframe(10, 10f),
        ))
        val middle = CharacterRigSampler.rotationAt(bone, 5f)
        assertEquals(360f, middle, 0.001f)
    }

    @Test fun frameBeforeFirstKeyUsesFirstPose() {
        val bone = RigBone(name = "Arm", length = 0.2f,
            keyframes = listOf(RigKeyframe(5, 25f), RigKeyframe(10, 50f)))
        assertEquals(25f, CharacterRigSampler.rotationAt(bone, 0f), 0.001f)
    }

    @Test fun humanoidPresetHasValidParentHierarchy() {
        val rig = CharacterRig.humanoidPreset()
        assertEquals(10, rig.bones.size)
    }

    @Test fun multiSpeciesPresetsHaveSemanticRoles() {
        val quadruped = CharacterRig.quadrupedPreset()
        assertEquals(11, quadruped.bones.size)
        assertEquals(RigBoneRole.LEFT_FRONT_UPPER, quadruped.bones.first { it.id == "quad_front_l" }.role)
        assertEquals(RigBoneRole.RIGHT_HIND_UPPER, quadruped.bones.first { it.id == "quad_hind_r" }.role)
        val bird = CharacterRig.birdPreset()
        assertEquals(RigBoneRole.LEFT_WING, bird.bones.first { it.id == "bird_wing_l" }.role)
        assertEquals(RigBoneRole.RIGHT_WING, bird.bones.first { it.id == "bird_wing_r" }.role)
    }

    @Test fun legacyBoneJsonDefaultsToUnassignedRole() {
        val bone = Json.decodeFromString<RigBone>("""{"id":"legacy","name":"Old bone","length":0.2}""")
        assertEquals(RigBoneRole.OTHER, bone.role)
    }

    @Test fun cyclesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRig(bones = listOf(
                RigBone(id = "a", name = "A", parentId = "b", length = 0.2f),
                RigBone(id = "b", name = "B", parentId = "a", length = 0.2f),
            ))
        }
    }

    @Test fun missingParentsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRig(bones = listOf(RigBone(name = "Arm", parentId = "missing", length = 0.2f)))
        }
    }
}
