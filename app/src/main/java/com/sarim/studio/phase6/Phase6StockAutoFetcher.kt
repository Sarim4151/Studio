package com.sarim.studio.phase6

import com.sarim.studio.data.AssetApiKeyStore
import com.sarim.studio.data.AssetMediaFilter
import com.sarim.studio.data.AssetProvider
import com.sarim.studio.data.AssetStore
import com.sarim.studio.data.PexelsProvider
import com.sarim.studio.data.PixabayProvider
import com.sarim.studio.data.WikimediaCommonsProvider
import com.sarim.studio.model.AssetRecord
import kotlinx.coroutines.CancellationException

data class AutoStockFetchSummary(
    val importedAssets: List<AssetRecord>,
    val updatedPlan: DirectorEditPlan,
    val warnings: List<String>,
)

/**
 * Upgrade 2 — Automatic Multi-Provider Stock Media Acquisition.
 * Queries saved Pexels/Pixabay keys first (from Home API Keys Vault) and always falls back to
 * free, no-key Wikimedia Commons with smart 2-word/1-word keyword simplification so long AI prompts
 * never return zero results.
 */
object Phase6StockAutoFetcher {

    private val STOP_WORDS = setOf(
        "what", "if", "why", "how", "when", "where", "who", "the", "a", "an", "for", "just",
        "with", "from", "into", "that", "this", "these", "those", "your", "our", "their",
        "would", "could", "should", "will", "about", "after", "before", "seconds", "second",
        "minute", "minutes", "video", "short", "shorts", "scene", "shot", "clip", "footage",
        "cinematic", "dramatic", "energetic", "style", "anime", "animation", "visual", "visuals",
        "background", "image", "photo", "fast", "paced", "youtube", "explaining", "suddenly",
        "stopped", "stops", "happens", "happen", "five", "over", "under", "between", "through",
    )

    suspend fun fetchMissingAssetsForPlan(
        plan: DirectorEditPlan,
        assetStore: AssetStore,
        maxDownloads: Int = 8,
        apiKeyStore: AssetApiKeyStore? = null,
    ): AutoStockFetchSummary {
        val providers = buildProviderChain(apiKeyStore)
        val imported = mutableListOf<AssetRecord>()
        val warnings = mutableListOf<String>()
        val usedUrls = mutableSetOf<String>()
        var remaining = maxDownloads.coerceIn(1, 12)

        val updatedScenes = plan.scenes.map { scene ->
            val updatedShots = scene.shots.map { shot ->
                if (remaining <= 0 || shot.selectedAssetIds.isNotEmpty()) {
                    return@map shot
                }
                val rawSource = listOfNotNull(
                    shot.missingAssetQueries.firstOrNull(),
                    shot.requiredSubjects.joinToString(" ").takeIf { it.isNotBlank() },
                    shot.visualDescription.takeIf { it.isNotBlank() },
                    scene.title.takeIf { it.isNotBlank() },
                ).firstOrNull()?.trim().orEmpty()
                if (rawSource.isBlank()) return@map shot

                val candidateQueries = buildFallbackQueries(rawSource, shot.requiredSubjects, scene.title)
                var importedRecord: AssetRecord? = null
                var lastErr: String? = null

                outer@ for (q in candidateQueries) {
                    for (provider in providers) {
                        try {
                            val results = provider.search(q, limit = 6, filter = AssetMediaFilter.IMAGE)
                            val candidate = results.firstOrNull { it.downloadUrl !in usedUrls } ?: results.firstOrNull()
                            if (candidate != null) {
                                val record = assetStore.importRemoteAsset(candidate)
                                usedUrls += candidate.downloadUrl
                                imported += record
                                importedRecord = record
                                remaining--
                                break@outer
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (err: Exception) {
                            lastErr = "${provider.providerName}: ${err.message ?: "network error"}"
                        }
                    }
                }

                if (importedRecord != null) {
                    shot.copy(
                        selectedAssetIds = listOf(importedRecord.id),
                        missingAssetQueries = emptyList(),
                        unresolvedDecisions = emptyList(),
                        confidenceScore = 86,
                    )
                } else {
                    warnings += "No stock visual downloaded for '${candidateQueries.firstOrNull().orEmpty()}'" +
                        (lastErr?.let { " ($it)" } ?: "")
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

    private fun buildProviderChain(apiKeyStore: AssetApiKeyStore?): List<AssetProvider> {
        val list = mutableListOf<AssetProvider>()
        if (apiKeyStore != null) {
            val pexelsKey = runCatching { apiKeyStore.get("Pexels")?.trim() }.getOrNull().orEmpty()
            if (pexelsKey.isNotBlank()) {
                list += PexelsProvider(apiKey = { pexelsKey })
            }
            val pixabayKey = runCatching { apiKeyStore.get("Pixabay")?.trim() }.getOrNull().orEmpty()
            if (pixabayKey.isNotBlank()) {
                list += PixabayProvider(apiKey = { pixabayKey })
            }
        }
        list += WikimediaCommonsProvider()
        return list
    }

    internal fun buildFallbackQueries(
        rawQuery: String,
        requiredSubjects: List<String>,
        sceneTitle: String,
    ): List<String> {
        val tokens = (requiredSubjects.joinToString(" ") + " " + rawQuery + " " + sceneTitle)
            .lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .distinct()

        val queries = linkedSetOf<String>()
        if (tokens.size >= 2) {
            queries += "${tokens[0]} ${tokens[1]}"
        }
        if (tokens.isNotEmpty()) {
            queries += tokens[0]
        }
        if (tokens.size >= 3) {
            queries += tokens[2]
        }
        if (queries.isEmpty()) {
            queries += "planet earth"
            queries += "nature sky"
        }
        return queries.toList().take(4)
    }
}
