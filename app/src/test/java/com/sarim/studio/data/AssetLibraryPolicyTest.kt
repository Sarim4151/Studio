package com.sarim.studio.data

import com.sarim.studio.model.*
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetLibraryPolicyTest {
    @Test fun projectReferencedAssetsCannotBeDeleted() {
        assertFalse(AssetLibraryPolicy.canDeleteAsset("asset-1", setOf("asset-1", "asset-2")))
        assertTrue(AssetLibraryPolicy.canDeleteAsset("asset-3", setOf("asset-1", "asset-2")))
        assertFalse(AssetLibraryPolicy.canDeleteAsset("", emptySet()))
    }

    @Test fun cleanupRejectsPathsOutsideOriginalsDirectory() {
        assertTrue(AssetLibraryPolicy.isSafeOriginalPath("/data/app/assets/originals", "/data/app/assets/originals/hash.jpg"))
        assertFalse(AssetLibraryPolicy.isSafeOriginalPath("/data/app/assets/originals", "/data/app/assets/other/hash.jpg"))
        assertFalse(AssetLibraryPolicy.isSafeOriginalPath("/data/app/assets/originals", "/data/app/assets/originals-evil/hash.jpg"))
    }

    @Test fun characterArtworkSourceAssetsAreProtected() {
        val bone = RigBone(id = "root", name = "Root", length = 0.1f)
        val vertex = CharacterMeshVertex(
            x = 0f, y = 0f, influences = listOf(BoneInfluence("root", 1f))
        )
        val mesh = CharacterMesh(
            id = "mesh",
            name = "Character artwork",
            vertices = listOf(vertex, vertex.copy(x = 1f), vertex.copy(y = 1f)),
            triangleIndices = listOf(0, 1, 2),
            textureRelativePath = "originals/character.png",
        )
        val artwork = ArtworkPartDefinition(
            meshId = "mesh",
            name = "Character body",
            sourceAssetId = "character-source",
            textureRelativePath = "originals/character.png",
            assignedBoneId = "root",
            zOrder = 0,
            polygon = listOf(
                ArtworkMaskPoint(0f, 0f),
                ArtworkMaskPoint(1f, 0f),
                ArtworkMaskPoint(0f, 1f),
            ),
        )
        val rig = CharacterRig(
            bones = listOf(bone),
            meshes = listOf(mesh),
            artworkParts = listOf(artwork),
        )
        val project = StudioProject(
            title = "Character source reference",
            scenes = listOf(StudioScene(title = "Scene", characterRigs = listOf(rig))),
        )

        assertTrue("character-source" in AssetLibraryPolicy.collectReferencedAssetIds(listOf(project)))
    }

    @Test fun sharedOriginalIsKeptUntilLastCatalogueRecordIsRemoved() {
        assertFalse(AssetLibraryPolicy.shouldDeleteOriginal("originals/hash.jpg", setOf("originals/hash.jpg")))
        assertTrue(AssetLibraryPolicy.shouldDeleteOriginal("originals/hash.jpg", emptySet()))
        assertFalse(AssetLibraryPolicy.shouldDeleteOriginal("", emptySet()))
    }
}
