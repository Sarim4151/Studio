package com.sarim.studio.editor

import com.sarim.studio.model.ArtworkMaskPoint
import com.sarim.studio.model.ArtworkPartDefinition
import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.RigBone
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ArtworkDecomposerTest {
    @Test fun triangulatesConvexPolygon() {
        val polygon = listOf(p(0f, 0f), p(1f, 0f), p(1f, 1f), p(0f, 1f))
        val triangles = ArtworkDecomposer.triangulate(polygon)
        assertEquals(6, triangles.size)
        assertEquals(2, triangles.size / 3)
    }

    @Test fun triangulatesConcavePolygonWithoutAddingVertices() {
        val polygon = listOf(p(0f, 0f), p(1f, 0f), p(1f, 1f), p(0.5f, 0.45f), p(0f, 1f))
        val triangles = ArtworkDecomposer.triangulate(polygon)
        assertEquals((polygon.size - 2) * 3, triangles.size)
        assertEquals(polygon.size, triangles.toSet().size)
    }

    @Test fun rejectsSelfIntersectingAndDegeneratePolygons() {
        assertThrows(IllegalArgumentException::class.java) {
            ArtworkDecomposer.triangulate(listOf(p(0f, 0f), p(1f, 1f), p(0f, 1f), p(1f, 0f)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ArtworkDecomposer.triangulate(listOf(p(0f, 0f), p(0.5f, 0.5f), p(1f, 1f)))
        }
    }

    @Test fun createsEditableTexturedMeshBoundToChosenBone() {
        val part = ArtworkPartDefinition(
            name = "Head", sourceAssetId = "asset-1", textureRelativePath = "originals/head.png",
            assignedBoneId = "head", zOrder = 4,
            polygon = listOf(p(0.2f, 0.1f), p(0.8f, 0.1f), p(0.7f, 0.9f), p(0.3f, 0.9f)),
        )
        val mesh = ArtworkDecomposer.createMesh(part)
        assertEquals("originals/head.png", mesh.textureRelativePath)
        assertEquals(4, mesh.zOrder)
        assertEquals("head", mesh.vertices.first().influences.single().boneId)
        assertEquals(2, mesh.triangleIndices.size / 3)
    }

    @Test fun artworkPartsAndTexturedMeshesRoundTripInProjects() {
        val part = ArtworkPartDefinition(
            name = "Head", sourceAssetId = "asset-1", textureRelativePath = "originals/head.png",
            assignedBoneId = "head", zOrder = 4,
            polygon = listOf(p(0.2f, 0.1f), p(0.8f, 0.1f), p(0.7f, 0.9f), p(0.3f, 0.9f)),
        )
        val mesh = ArtworkDecomposer.createMesh(part)
        val rig = CharacterRig(
            bones = listOf(RigBone(id = "head", name = "Head", length = 0.2f)),
            meshes = listOf(mesh),
            artworkParts = listOf(part),
        )
        val project = StudioProject(title = "Artwork", scenes = listOf(
            StudioScene(title = "Scene", characterRigs = listOf(rig)),
        ))
        val json = Json { encodeDefaults = true }
        val decoded = json.decodeFromString<StudioProject>(json.encodeToString(project))
        val restored = decoded.scenes.single().characterRigs.single()
        assertEquals(part, restored.artworkParts.single())
        assertEquals(mesh, restored.meshes.single())
    }

    @Test fun rigRejectsArtworkPartWithMissingMeshOrUnknownBone() {
        val part = ArtworkPartDefinition(
            name = "Part", sourceAssetId = "asset", textureRelativePath = "originals/a.png",
            assignedBoneId = "unknown", zOrder = 0,
            polygon = listOf(p(0f, 0f), p(1f, 0f), p(0.5f, 1f)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRig(
                bones = listOf(RigBone(id = "head", name = "Head", length = 0.2f)),
                artworkParts = listOf(part),
            )
        }
    }

    private fun p(x: Float, y: Float) = ArtworkMaskPoint(x, y)
}
