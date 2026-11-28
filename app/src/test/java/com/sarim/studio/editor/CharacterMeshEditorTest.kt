package com.sarim.studio.editor

import com.sarim.studio.model.BoneInfluence
import com.sarim.studio.model.CharacterMesh
import com.sarim.studio.model.CharacterMeshVertex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterMeshEditorTest {
    private fun mesh() = CharacterMesh(
        name = "Editable",
        vertices = listOf(
            CharacterMeshVertex(0.1f, 0.1f, listOf(BoneInfluence("a", 1f))),
            CharacterMeshVertex(0.8f, 0.1f, listOf(BoneInfluence("a", 1f))),
            CharacterMeshVertex(0.8f, 0.8f, listOf(BoneInfluence("b", 1f))),
            CharacterMeshVertex(0.1f, 0.8f, listOf(BoneInfluence("b", 1f))),
        ),
        triangleIndices = listOf(0, 1, 2, 0, 2, 3),
    )

    @Test fun movesOnlySelectedVertex() {
        val updated = CharacterMeshEditor.moveVertex(mesh(), 2, 0.7f, 0.6f)
        assertEquals(0.7f, updated.vertices[2].x, 0f)
        assertEquals(0.1f, updated.vertices[0].x, 0f)
    }

    @Test fun removesVertexAndDropsAffectedTrianglesWithIndexRemap() {
        val updated = CharacterMeshEditor.removeVertex(mesh(), 1)
        assertEquals(3, updated.vertices.size)
        assertEquals(listOf(0, 1, 2), updated.triangleIndices)
    }

    @Test fun normalizesWeightsAndSupportsUpToFourInfluences() {
        val updated = CharacterMeshEditor.setInfluences(mesh(), 0, listOf(
            BoneInfluence("a", 0.8f), BoneInfluence("b", 0.4f),
        ))
        assertEquals(2f / 3f, updated.vertices[0].influences[0].weight, 0.0001f)
        assertEquals(1f, updated.vertices[0].influences.sumOf { it.weight.toDouble() }.toFloat(), 0.0001f)
    }

    @Test fun weightBrushAppliesRadialFalloffAndPreservesDistantVertices() {
        val updated = CharacterMeshEditor.paintWeights(mesh(), 0, "b", 0.8f, 0.8f)
        assertEquals(0.4444f, updated.vertices[0].influences.first { it.boneId == "b" }.weight, 0.001f)
        assertTrue(updated.vertices[1].influences.any { it.boneId == "b" })
        assertTrue(updated.vertices[1].influences.first { it.boneId == "b" }.weight < updated.vertices[0].influences.first { it.boneId == "b" }.weight)
        assertEquals(mesh().vertices[2].influences, updated.vertices[2].influences)
    }

    @Test fun addsAndRemovesTrianglesWithTopologyValidation() {
        val triangle = CharacterMeshEditor.addTriangle(mesh(), 0, 1, 3)
        assertEquals(3, triangle.triangleIndices.size / 3)
        assertThrows(IllegalArgumentException::class.java) {
            CharacterMeshEditor.addTriangle(triangle, 1, 0, 3)
        }
        val removed = CharacterMeshEditor.removeTriangle(triangle, 2)
        assertEquals(2, removed.triangleIndices.size / 3)
        assertThrows(IllegalArgumentException::class.java) {
            CharacterMeshEditor.removeTriangle(
                CharacterMeshEditor.removeTriangle(removed, 0), 0
            )
        }
    }

    @Test fun rejectsRemovingLastInfluenceAndOutOfRangeVertex() {
        assertThrows(IllegalArgumentException::class.java) {
            CharacterMeshEditor.setInfluences(mesh(), 0, emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CharacterMeshEditor.moveVertex(mesh(), 9, 0.2f, 0.2f)
        }
    }
}
