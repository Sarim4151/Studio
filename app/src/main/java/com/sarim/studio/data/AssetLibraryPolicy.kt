package com.sarim.studio.data

/** Pure safety rules for reclaiming offline asset storage. */
internal object AssetLibraryPolicy {
    fun canDeleteAsset(assetId: String, referencedAssetIds: Set<String>): Boolean =
        assetId.isNotBlank() && assetId !in referencedAssetIds

    fun shouldDeleteOriginal(relativePath: String, remainingIndexedPaths: Set<String>): Boolean =
        relativePath.isNotBlank() && relativePath !in remainingIndexedPaths

    fun isSafeOriginalPath(canonicalOriginalsPath: String, canonicalCandidatePath: String): Boolean =
        canonicalCandidatePath.startsWith(canonicalOriginalsPath.trimEnd('/') + "/")
}
