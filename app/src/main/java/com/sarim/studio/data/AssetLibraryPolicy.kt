package com.sarim.studio.data

import com.sarim.studio.model.StudioProject

/** Pure safety rules for reclaiming offline asset storage. */
internal object AssetLibraryPolicy {
    fun canDeleteAsset(assetId: String, referencedAssetIds: Set<String>): Boolean =
        assetId.isNotBlank() && assetId !in referencedAssetIds

    fun shouldDeleteOriginal(relativePath: String, remainingIndexedPaths: Set<String>): Boolean =
        relativePath.isNotBlank() && relativePath !in remainingIndexedPaths

    fun isSafeOriginalPath(canonicalOriginalsPath: String, canonicalCandidatePath: String): Boolean =
        canonicalCandidatePath.startsWith(canonicalOriginalsPath.trimEnd('/') + "/")

    /** Collect every durable asset reference stored in a project scene. */
    fun collectReferencedAssetIds(projects: Iterable<StudioProject>): Set<String> = buildSet {
        projects.forEach { project ->
            project.scenes.forEach { scene ->
                scene.tracks.forEach { track -> track.clips.mapNotNullTo(this) { it.assetId } }
                scene.images.mapTo(this) { it.assetId }
                scene.drawingTracks.forEach { addAll(it.identityReferenceAssetIds) }
                scene.characterRigs.forEach { rig ->
                    rig.artworkParts.mapTo(this) { it.sourceAssetId }
                }
            }
        }
    }
}
