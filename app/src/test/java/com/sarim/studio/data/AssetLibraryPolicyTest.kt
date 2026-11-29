package com.sarim.studio.data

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

    @Test fun sharedOriginalIsKeptUntilLastCatalogueRecordIsRemoved() {
        assertFalse(AssetLibraryPolicy.shouldDeleteOriginal("originals/hash.jpg", setOf("originals/hash.jpg")))
        assertTrue(AssetLibraryPolicy.shouldDeleteOriginal("originals/hash.jpg", emptySet()))
        assertFalse(AssetLibraryPolicy.shouldDeleteOriginal("", emptySet()))
    }
}
