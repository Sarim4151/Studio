package com.sarim.studio.render

import com.sarim.studio.model.BoneInfluence
import com.sarim.studio.model.CharacterMesh
import com.sarim.studio.model.CharacterMeshVertex
import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigKeyframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CharacterMeshSkinnerTest {
    @Test fun weightedVertexFollowsAnimatedBoneTransform() {
        val rig = CharacterRig(
            rootX = 0.5f, rootY = 0.5f,
            bones = listOf(RigBone(id = "arm", name = "Arm", length = 0.2f,
                restRotationDegrees = 0f, keyframes = listOf(RigKeyframe(0, 90f)))),
        )
        val mesh = CharacterMesh(
            name = "Test mesh",
            vertices = listOf(CharacterMeshVertex(0.5f, 0.4f, listOf(BoneInfluence("arm", 1f))),
                CharacterMeshVertex(0.6f, 0.4f, listOf(BoneInfluence("arm", 1f))),
                CharacterMeshVertex(0.5f, 0.3f, listOf(BoneInfluence("arm", 1f)))),
            triangleIndices = listOf(0, 1, 2),
        )
        val point = CharacterMeshSkinner.skin(mesh, rig, 0f, 100, 100).first()
        assertEquals(0.6f, point.x, 0.001f)
        assertEquals(0.5f, point.y, 0.001f)
    }

    @Test fun influenceWeightsAreNormalizedDuringBlending() {
        val rig = CharacterRig(rootY = 0.5f, bones = listOf(
            RigBone(id = "a", name = "A", length = 0.2f, restRotationDegrees = 0f,
                keyframes = listOf(RigKeyframe(0, 90f))),
            RigBone(id = "b", name = "B", length = 0.2f, restRotationDegrees = 0f),
        ))
        val mesh = CharacterMesh(name = "Blend", vertices = listOf(
            CharacterMeshVertex(0.5f, 0.4f, listOf(BoneInfluence("a", 2f/3f), BoneInfluence("b", 1f/3f))),
            CharacterMeshVertex(0.6f, 0.4f, listOf(BoneInfluence("a", 1f))),
            CharacterMeshVertex(0.5f, 0.3f, listOf(BoneInfluence("b", 1f))),
        ), triangleIndices = listOf(0, 1, 2))
        val point = CharacterMeshSkinner.skin(mesh, rig, 0f, 100, 100).first()
        assertEquals(0.5666667f, point.x, 0.002f)
        assertEquals(0.4666667f, point.y, 0.002f)
    }

    @Test fun starterHumanoidCanCreateRightArmSkin() {
        val rig = CharacterRig.humanoidPreset()
        val mesh = CharacterMeshFactory.rightArmMesh(rig, 1920, 1080)
        assertNotNull(mesh)
        assertEquals(8, mesh!!.vertices.size)
        assertEquals(12, mesh.triangleIndices.size)
        assertEquals(2, mesh.vertices[2].influences.size)
    }

    @Test fun rigRejectsMeshWeightsForUnknownBones() {
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRig(bones = listOf(RigBone(id = "known", name = "Known", length = 0.2f)),
                meshes = listOf(CharacterMesh(name = "Bad", vertices = listOf(
                    CharacterMeshVertex(0f, 0f, listOf(BoneInfluence("missing", 1f))),
                    CharacterMeshVertex(1f, 0f, listOf(BoneInfluence("missing", 1f))),
                    CharacterMeshVertex(0f, 1f, listOf(BoneInfluence("missing", 1f))),
                ), triangleIndices = listOf(0, 1, 2))))
        }
    }
}
