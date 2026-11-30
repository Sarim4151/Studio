package com.sarim.studio.phase6

import com.sarim.studio.data.AssetMediaFilter
import com.sarim.studio.data.AssetStore
import com.sarim.studio.data.WikimediaCommonsProvider
import com.sarim.studio.model.AssetRecord
import kotlinx.coroutines.CancellationException

data class AutoStockFetchSummary(
    val importedAssets: List<AssetRecord>,
    val updatedPlan: DirectorEditPlan,
    val warnings: List<String>,
)

/**
 * Upgrade 2 — Automatic Stock Media Acquisition.
 * Queries free, no-key-required Wikimedia Commons for shots missing local footage,
 * imports validated raster images into AssetStore with full license & attribution metadata,
 * and binds them into the DirectorEditPlan before timeline assembly.
 */
object Phase6StockAutoFetcher {

    suspend fun fetchMissingAssetsForPlan(
        plan: DirectorEditPlan,
        assetStore: AssetStore,
        maxDownloads: Int = 4,
    ): AutoStockFetchSummary {
        val provider = WikimediaCommonsProvider()
        val imported = mutableListOf<AssetRecord>()
        val warnings = mutableListOf<String>()
        var remaining = maxDownloads.coerceIn(1, 10)

        val updatedScenes = plan.scenes.map { scene ->
            val updatedShots = scene.shots.map { shot ->
                if (remaining <= 0 || shot.selectedAssetIds.isNotEmpty() || shot.missingAssetQueries.isEmpty()) {
                    return@map shot
                }
                val query = shot.missingAssetQueries.first().trim()
                if (query.isBlank()) return@map shot
                try {
                    val results = provider.search(query, limit = 4, filter = AssetMediaFilter.IMAGE)
                    val candidate = results.firstOrNull()
                    if (candidate != null) {
                        val record = assetStore.importRemoteAsset(candidate)
                        imported += record
                        remaining--
                        shot.copy(
                            selectedAssetIds = listOf(record.id),
                            missingAssetQueries = emptyList(),
                            unresolvedDecisions = emptyList(),
                            confidenceScore = 84,
                        )
                    } else {
                        warnings += "No free Wikimedia Commons visual found for '$query'."
                        shot
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (err: Exception) {
                    warnings += "Auto-fetch skipped for '$query': ${err.message ?: "network unavailable"}"
                    shot
                }
            }
            scene.copy(shots = updatedShots)
        }

        return AutoStockFetchSummary(
            importedAssets = imported,
            updatedPlan = plan.copy(scenes = updatedScenes),
            warnings = warnings,
        )
    }
}
