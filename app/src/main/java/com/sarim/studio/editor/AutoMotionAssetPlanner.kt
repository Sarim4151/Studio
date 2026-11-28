package com.sarim.studio.editor

import com.sarim.studio.data.AssetProviderCatalog
import com.sarim.studio.data.AssetStore
import com.sarim.studio.model.AssetRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException

/** Searches only providers that return CC0-filtered records or explicit per-item CC0 licences. */
object AutoMotionAssetPlanner {
    private val allowedProviders = setOf(
        "Openverse",
        "Art Institute of Chicago",
        "The Metropolitan Museum of Art",
        "Cleveland Museum of Art",
    )

    fun selectRelevantLocalAssets(
        brief: AutoMotionBrief,
        assets: List<AssetRecord>,
        maxAssets: Int = 3,
    ): List<AssetRecord> {
        require(maxAssets in 1..6)
        return assets.asSequence()
            .filter { it.type == com.sarim.studio.model.AssetType.IMAGE && isExplicitCc0(it.licenseId) }
            .map { asset -> asset to relevance(asset.title, brief) }
            .filter { (_, score) -> score > 0 }
            .sortedByDescending { (_, score) -> score }
            .take(maxAssets)
            .map { it.first }
            .toList()
    }

    suspend fun discoverAndImport(
        brief: AutoMotionBrief,
        assetStore: AssetStore,
        maxAssets: Int = 3,
    ): List<AssetRecord> = coroutineScope {
        require(maxAssets in 1..6)
        val providers = AssetProviderCatalog.providers.filter { it.providerName in allowedProviders }
        val queries = (listOf(brief.topic) + brief.keyPoints.take(2))
            .map(String::trim).filter(String::isNotEmpty).distinct()
        val candidates = providers.flatMap { provider ->
            queries.map { query ->
                async {
                    try {
                        provider.search(query, limit = 3)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }
        }.awaitAll().flatten()
            .filter { asset ->
                asset.mimeType.startsWith("image/", ignoreCase = true) &&
                    asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                    isExplicitCc0(asset.licenseId)
            }
            .distinctBy { it.downloadUrl }
            .map { asset -> asset to relevance(asset.title, brief) }
            .filter { (_, score) -> score > 0 }
            .sortedByDescending { (_, score) -> score }
            .take(maxAssets)

        candidates.mapNotNull { (asset, _) ->
            try {
                assetStore.importRemoteAsset(asset)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun isExplicitCc0(license: String): Boolean {
        val normalized = license.lowercase().trim().replace(Regex("\\s+"), "-").replace("_", "-")
        return normalized == "cc0" || normalized == "cc0-1.0" ||
            normalized.contains("creativecommons.org/publicdomain/zero")
    }

    private fun relevance(title: String, brief: AutoMotionBrief): Int {
        val wanted = (listOf(brief.topic) + brief.keyPoints)
            .flatMap(::tokens).toSet()
        if (wanted.isEmpty()) return 0
        return tokens(title).count { it in wanted }
    }

    private fun tokens(value: String): List<String> =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }

}
