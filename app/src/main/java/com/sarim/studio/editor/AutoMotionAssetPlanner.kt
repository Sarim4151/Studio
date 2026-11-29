package com.sarim.studio.editor

import com.sarim.studio.data.AssetProviderCatalog
import com.sarim.studio.data.AssetStore
import com.sarim.studio.model.AssetRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException

/** Searches curated providers and imports only images with recognized reuse/adaptation licences. */
object AutoMotionAssetPlanner {
    private val allowedProviders = setOf(
        "Pexels",
        "Pixabay",
        "Openverse",
        "Wikimedia Commons",
        "Art Institute of Chicago",
        "The Metropolitan Museum of Art",
        "Cleveland Museum of Art",
    )

    fun selectRelevantLocalAssets(
        brief: AutoMotionBrief,
        assets: List<AssetRecord>,
        maxAssets: Int = 6,
        targetAspectRatio: Float = 16f / 9f,
    ): List<AssetRecord> {
        require(maxAssets in 1..6)
        return assets.asSequence()
            .filter { it.type == com.sarim.studio.model.AssetType.IMAGE && isAutoUsableOpenLicense(it.licenseId, it.provider) }
            .map { asset -> asset to (relevance(asset.title, brief) + visualSuitabilityScore(
                asset.imageWidth, asset.imageHeight, targetAspectRatio
            )) }
            .filter { (_, score) -> score > 0 }
            .sortedByDescending { (_, score) -> score }
            .take(maxAssets)
            .map { it.first }
            .toList()
    }

    suspend fun discoverAndImport(
        brief: AutoMotionBrief,
        assetStore: AssetStore,
        maxAssets: Int = 6,
        onAudit: (String) -> Unit = {},
    ): List<AssetRecord> = coroutineScope {
        val auditLock = Any()
        fun audit(message: String) = synchronized(auditLock) { onAudit(message) }
        require(maxAssets in 1..6)
        val providers = AssetProviderCatalog.providers.filter { it.providerName in allowedProviders && it.isConfigured }
        if (providers.isEmpty()) audit("No supported online image provider is configured; the production will retain procedural visuals.")
        val queries = (listOf(brief.topic) + brief.keyPoints.take(4))
            .map(String::trim).filter(String::isNotEmpty).distinct()
        val rawCandidates = providers.flatMap { provider ->
            queries.map { query ->
                async {
                    try {
                        provider.search(query, limit = 3)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        audit("Provider ${provider.providerName} image search failed: ${error.message ?: "provider error"}.")
                        emptyList()
                    }
                }
            }
        }.awaitAll().flatten()
            .distinctBy { it.downloadUrl }
        rawCandidates.filterNot { asset ->
            asset.mimeType.startsWith("image/", ignoreCase = true) &&
                asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                isAutoUsableOpenLicense(asset.licenseId, asset.provider)
        }.forEach { asset ->
            val reason = when {
                !asset.mimeType.startsWith("image/", ignoreCase = true) -> "provider result is not an image"
                !asset.downloadUrl.startsWith("https://", ignoreCase = true) -> "download URL is not HTTPS"
                else -> "licence is unknown or does not permit reuse/adaptation"
            }
            audit("Skipped online image '${asset.title}': $reason.")
        }
        val scoredCandidates = rawCandidates.filter { asset ->
            asset.mimeType.startsWith("image/", ignoreCase = true) &&
                asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                isAutoUsableOpenLicense(asset.licenseId, asset.provider)
        }.distinctBy { it.downloadUrl }.map { asset -> asset to relevance(asset.title, brief) }
        scoredCandidates.filter { (_, score) -> score <= 0 }.forEach { (asset, _) ->
            audit("Skipped online image '${asset.title}': no topic or key-point title match.")
        }
        val rankedCandidates = scoredCandidates.filter { (_, score) -> score > 0 }
            .sortedByDescending { (_, score) -> score }
        rankedCandidates.drop(maxAssets).forEach { (asset, _) ->
            audit("Skipped online image '${asset.title}': the automatic import limit is ${maxAssets} assets.")
        }
        val candidates = rankedCandidates.take(maxAssets)

        val imported = candidates.mapNotNull { (asset, _) ->
            try {
                assetStore.importRemoteAsset(asset)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                audit("Skipped online image '${asset.title}': download/import failed (${error.message ?: "unknown error"}).")
                null
            }
        }
        if (imported.isEmpty() && providers.isNotEmpty()) {
            audit("No usable online image assets were imported; procedural visuals remain the fallback.")
        }
        imported
    }


    /** Searches only the official Pexels/Pixabay footage endpoints and imports free-licence MP4s. */
    suspend fun discoverAndImportVideos(
        brief: AutoMotionBrief,
        assetStore: AssetStore,
        maxAssets: Int = 6,
        onAudit: (String) -> Unit = {},
    ): List<AssetRecord> = coroutineScope {
        val auditLock = Any()
        fun audit(message: String) = synchronized(auditLock) { onAudit(message) }
        require(maxAssets in 1..6)
        val providers = AssetProviderCatalog.providers.filter {
            it.providerName in setOf("Pexels", "Pixabay") && it.isConfigured
        }
        if (providers.isEmpty()) audit("No Pexels or Pixabay video provider is configured; procedural motion backgrounds remain the fallback.")
        val queries = (listOf(brief.topic) + brief.keyPoints.take(4))
            .map(String::trim).filter(String::isNotEmpty).distinct()
        val rawCandidates = providers.flatMap { provider ->
            queries.map { query ->
                async {
                    try {
                        provider.search(query, limit = 4)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        audit("Provider ${provider.providerName} footage search failed: ${error.message ?: "provider error"}.")
                        emptyList()
                    }
                }
            }
        }.awaitAll().flatten()
            .distinctBy { it.downloadUrl }
        rawCandidates.filterNot { asset ->
            asset.assetType.equals("Video", ignoreCase = true) &&
                asset.mimeType.equals("video/mp4", ignoreCase = true) &&
                asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                asset.provider in setOf("Pexels", "Pixabay") &&
                isAutoUsableOpenLicense(asset.licenseId, asset.provider)
        }.forEach { asset ->
            audit("Skipped online footage '${asset.title}': unsupported media format, provider or licence.")
        }
        val scoredCandidates = rawCandidates.filter { asset ->
            asset.assetType.equals("Video", ignoreCase = true) &&
                asset.mimeType.equals("video/mp4", ignoreCase = true) &&
                asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                asset.provider in setOf("Pexels", "Pixabay") &&
                isAutoUsableOpenLicense(asset.licenseId, asset.provider)
        }.distinctBy { it.downloadUrl }.map { asset -> asset to relevance(asset.title, brief) }
        scoredCandidates.filter { (_, score) -> score <= 0 }.forEach { (asset, _) ->
            audit("Skipped online footage '${asset.title}': no topic or key-point title match.")
        }
        val rankedCandidates = scoredCandidates.filter { (_, score) -> score > 0 }
            .sortedByDescending { (_, score) -> score }
        rankedCandidates.drop(maxAssets).forEach { (asset, _) ->
            audit("Skipped online footage '${asset.title}': the automatic import limit is ${maxAssets} assets.")
        }
        val candidates = rankedCandidates.take(maxAssets)
        val imported = candidates.mapNotNull { (asset, _) ->
            try {
                assetStore.importRemoteVideoAsset(asset)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                audit("Skipped online footage '${asset.title}': download/import failed (${error.message ?: "unknown error"}).")
                null
            }
        }
        if (imported.isEmpty() && providers.isNotEmpty()) {
            audit("No usable online footage was imported; procedural motion backgrounds remain the fallback.")
        }
        imported
    }

    /**
     * Automatic placement accepts only licences that permit reuse and adaptation.
     * NC and ND variants are deliberately excluded; BY/BY-SA attribution is retained
     * in AssetRecord and remains visible for the creator to review before publication.
     */
    internal fun isAutoUsableOpenLicense(license: String, provider: String = ""): Boolean {
        if (provider == "Pexels" && license == "PEXELS-CONTENT-LICENSE") return true
        if (provider == "Pixabay" && license == "PIXABAY-CONTENT-LICENSE") return true
        val normalized = license.lowercase().trim()
            .replace("_", "-")
            .replace(Regex("\\s+"), "-")
        if (normalized.isBlank() || normalized == "unknown" ||
            normalized.contains("noncommercial") || normalized.contains("-nc") ||
            normalized.contains("no-derivatives") || normalized.contains("-nd")
        ) return false

        return normalized in setOf(
            "cc0", "cc0-1.0", "pdm", "public-domain", "public-domain-mark",
            "by", "cc-by", "by-4.0", "cc-by-4.0",
            "by-sa", "cc-by-sa", "by-sa-4.0", "cc-by-sa-4.0",
        ) ||
            normalized.contains("creativecommons.org/publicdomain/zero") ||
            normalized.contains("creativecommons.org/publicdomain/mark") ||
            normalized.contains("creativecommons.org/licenses/by/") ||
            normalized.contains("creativecommons.org/licenses/by-sa/")
    }

    /**
     * Adds a small deterministic bonus for useful source resolution and a frame-compatible
     * aspect ratio. Unknown dimensions remain neutral so older catalogue entries still rank.
     */
    internal fun visualSuitabilityScore(width: Int, height: Int, targetAspectRatio: Float): Int {
        if (width !in 1..30_000 || height !in 1..30_000 ||
            !targetAspectRatio.isFinite() || targetAspectRatio <= 0f
        ) return 0
        val pixels = width.toLong() * height.toLong()
        val resolutionBonus = when {
            pixels >= 2_000_000L -> 2
            pixels >= 500_000L -> 1
            else -> 0
        }
        val actualRatio = width.toFloat() / height.toFloat()
        val relativeRatioDifference = kotlin.math.abs(actualRatio - targetAspectRatio) / targetAspectRatio
        val aspectBonus = when {
            relativeRatioDifference <= 0.15f -> 2
            relativeRatioDifference <= 0.35f -> 1
            else -> 0
        }
        return resolutionBonus + aspectBonus
    }

    internal fun relevance(title: String, brief: AutoMotionBrief): Int {
        val titleTokens = tokens(title).toSet()
        val topicTokens = tokens(brief.topic).toSet()
        val keyPointTokens = brief.keyPoints.flatMap(::tokens).toSet()
        if (titleTokens.isEmpty() || (topicTokens.isEmpty() && keyPointTokens.isEmpty())) return 0

        // Weight topic matches above supporting key-point matches, then reward exact phrases.
        var score = topicTokens.count { it in titleTokens } * 4
        score += keyPointTokens.count { it in titleTokens } * 2
        val normalizedTitle = normalizePhrase(title)
        val normalizedTopic = normalizePhrase(brief.topic)
        if (normalizedTopic.length >= 4 && normalizedTitle.contains(normalizedTopic)) score += 10
        brief.keyPoints.forEach { point ->
            val phrase = normalizePhrase(point)
            if (phrase.length >= 5 && normalizedTitle.contains(phrase)) score += 6
        }
        return score
    }

    private fun normalizePhrase(value: String): String =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }.joinToString(" ")

    private fun tokens(value: String): List<String> =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .map { token ->
                when {
                    token.length > 5 && token.endsWith("ies") -> token.dropLast(3) + "y"
                    token.length > 5 && token.endsWith("ae") -> token.dropLast(1)
                    token.length > 4 && token.endsWith("s") -> token.dropLast(1)
                    else -> token
                }
            }

}
