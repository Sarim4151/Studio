package com.sarim.studio.editor

import com.sarim.studio.data.AssetMediaFilter
import com.sarim.studio.data.AssetProviderCatalog
import com.sarim.studio.data.AssetStore
import com.sarim.studio.data.RasterImageFilter
import com.sarim.studio.data.RemoteAssetResult
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.StudioScene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Searches curated providers using scene context and imports only validated images/videos
 * with recognized reuse/adaptation licences.
 */
object AutoMotionAssetPlanner {
    private val allowedProviders = setOf(
        "Pixabay",
        "Pexels",
        "Openverse",
        "Wikimedia Commons",
        "Art Institute of Chicago",
        "The Metropolitan Museum of Art",
        "Cleveland Museum of Art",
            "iNaturalist Open Photos",
    )

    data class RankedRemoteCandidate(
        val asset: RemoteAssetResult,
        val score: Int,
        val rationale: String,
    )

    fun selectRelevantLocalAssets(
        brief: AutoMotionBrief,
        assets: List<AssetRecord>,
        maxAssets: Int = 6,
        targetAspectRatio: Float = 16f / 9f,
    ): List<AssetRecord> {
        require(maxAssets in 1..6)
        return assets.asSequence()
            .filter { it.type == AssetType.IMAGE && isAutoUsableOpenLicense(it.licenseId, it.provider) }
            .map { asset ->
                asset to (relevance("${asset.title} ${asset.description}", brief) + visualSuitabilityScore(
                    asset.imageWidth, asset.imageHeight, targetAspectRatio,
                ))
            }
            .filter { (_, score) -> score > 0 }
            .sortedByDescending { (_, score) -> score }
            .take(maxAssets)
            .map { it.first }
            .toList()
    }

    /** Builds scene-context search queries from storyboard visual hints, scene titles, and brief key points. */
    private val queryStopWords = setOf(
        "the", "and", "for", "with", "from", "that", "this", "how", "are", "was", "were",
        "what", "why", "when", "where", "who", "born", "into", "over", "under", "your", "our",
        "all", "can", "will", "not", "use", "only", "about", "inside", "around", "form",
    )

    private fun cleanSearchQuery(raw: String): String =
        raw.trim()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 && it.lowercase() !in queryStopWords }
            .take(4)
            .joinToString(" ")

    internal fun buildSceneQueries(
        brief: AutoMotionBrief,
        scenes: List<StudioScene> = emptyList(),
        maxQueries: Int = 5,
    ): List<String> {
        val sceneCues = scenes.flatMap { scene ->
            scene.visualSearchHints.take(2) + listOf(scene.title)
        } + brief.directorStoryboard.flatMap { scene ->
            scene.shots.flatMap { it.visualElements }.take(2) + listOf(scene.title)
        }
        return (sceneCues + brief.keyPoints.take(4) + listOf(brief.topic))
            .map(::cleanSearchQuery)
            .filter { it.length >= 3 && !it.equals("Opening", true) && !it.equals("Takeaway", true) && !it.startsWith("Chapter", true) }
            .distinctBy { it.lowercase() }
            .take(maxQueries.coerceIn(1, 8))
    }

    /** Multi-factor ranking considering semantic/keyword relevance, resolution, aspect ratio, duration, license, and size. */
    internal fun rankRemoteCandidates(
        candidates: List<RemoteAssetResult>,
        brief: AutoMotionBrief,
        targetAspectRatio: Float = 16f / 9f,
        isVideo: Boolean = false,
    ): List<RankedRemoteCandidate> {
        val deduped = candidates
            .distinctBy { it.downloadUrl.trim().lowercase() }
            .distinctBy { "${it.provider}|${normalizePhrase(it.title)}" }

        return deduped.mapNotNull { asset ->
            val textBlob = listOf(asset.title, asset.description, asset.tags.joinToString(" "))
                .filter(String::isNotBlank)
                .joinToString(" ")
            val relScore = relevance(textBlob, brief)
            if (relScore <= 0) return@mapNotNull null

            val visualScore = visualSuitabilityScore(asset.width, asset.height, targetAspectRatio)
            val licenseScore = when {
                asset.licenseId.equals("CC0-1.0", true) || asset.licenseId.equals("PDM", true) -> 2
                asset.licenseId == "PIXABAY-CONTENT-LICENSE" || asset.licenseId == "PEXELS-CONTENT-LICENSE" -> 2
                else -> 1
            }
            val durationScore = if (isVideo && asset.durationMs > 0L) {
                val sec = asset.durationMs / 1000L
                when (sec) {
                    in 4L..45L -> 2
                    in 2L..90L -> 1
                    else -> 0
                }
            } else 0
            val sizePenalty = when {
                isVideo && asset.fileSizeBytes > 45_000_000L -> -2
                !isVideo && asset.fileSizeBytes > 8_000_000L -> -2
                else -> 0
            }
            val total = (relScore + visualScore + licenseScore + durationScore + sizePenalty).coerceAtLeast(1)
            val rationale = buildString {
                append("relevance=$relScore")
                if (visualScore > 0) append(", visual=+$visualScore")
                if (durationScore > 0) append(", duration=+$durationScore")
                if (sizePenalty < 0) append(", largeFile=$sizePenalty")
                append(", license=${asset.licenseId}")
            }
            RankedRemoteCandidate(asset, total, rationale)
        }.sortedWith(compareByDescending<RankedRemoteCandidate> { it.score }.thenBy { it.asset.title.lowercase() })
    }

    suspend fun discoverAndImport(
        brief: AutoMotionBrief,
        assetStore: AssetStore,
        maxAssets: Int = 6,
        targetAspectRatio: Float = 16f / 9f,
        scenes: List<StudioScene> = emptyList(),
        onAudit: (String) -> Unit = {},
    ): List<AssetRecord> = coroutineScope {
        val auditLock = Any()
        fun audit(message: String) = synchronized(auditLock) { onAudit(message) }
        require(maxAssets in 1..6)
        val providers = AssetProviderCatalog.providers.filter { it.providerName in allowedProviders && it.isConfigured }
        if (providers.isEmpty()) audit("No supported online image provider is configured; the production will retain procedural visuals.")
        val queries = buildSceneQueries(brief, scenes, maxQueries = 4)
        val rawCandidates = providers.flatMap { provider ->
            queries.map { query ->
                async {
                    try {
                        provider.search(query, limit = 4, filter = AssetMediaFilter.IMAGE)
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
            RasterImageFilter.isSupportedRasterImage(asset.mimeType, asset.downloadUrl, asset.title) &&
                asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                isAutoUsableOpenLicense(asset.licenseId, asset.provider)
        }.forEach { asset ->
            val reason = when {
                !RasterImageFilter.isSupportedRasterImage(asset.mimeType, asset.downloadUrl, asset.title) ->
                    "unsupported or non-raster format (${asset.mimeType})"
                !asset.downloadUrl.startsWith("https://", ignoreCase = true) -> "download URL is not HTTPS"
                else -> "licence is unknown or does not permit reuse/adaptation"
            }
            audit("Skipped online image '${asset.title}': $reason.")
        }

        val eligible = rawCandidates.filter { asset ->
            RasterImageFilter.isSupportedRasterImage(asset.mimeType, asset.downloadUrl, asset.title) &&
                asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                isAutoUsableOpenLicense(asset.licenseId, asset.provider)
        }
        val ranked = rankRemoteCandidates(eligible, brief, targetAspectRatio, isVideo = false)
        if (eligible.isNotEmpty() && ranked.isEmpty()) {
            audit("Skipped ${eligible.size} online image(s): no relevant topic, key-point, or scene-context match.")
        }
        ranked.drop(maxAssets).forEach { candidate ->
            audit("Skipped online image '${candidate.asset.title}': automatic import limit is $maxAssets assets.")
        }

        val imported = mutableListOf<AssetRecord>()
        var fallbackUsed = false
        for (candidate in ranked) {
            if (imported.size >= maxAssets) break
            try {
                val record = assetStore.importRemoteAsset(candidate.asset)
                if (fallbackUsed) {
                    audit("Selected fallback image '${candidate.asset.title}' (${candidate.rationale}) after higher-ranked download failure.")
                }
                imported += record
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fallbackUsed = true
                audit("Skipped online image '${candidate.asset.title}': download/import failed (${error.message ?: "unknown error"}).")
            }
        }
        if (imported.isEmpty() && providers.isNotEmpty()) {
            audit("No usable online image assets were imported; procedural visuals remain the fallback.")
        }
        imported
    }

    /** Searches official Pixabay/Pexels footage endpoints and imports validated free-licence MP4s. */
    suspend fun discoverAndImportVideos(
        brief: AutoMotionBrief,
        assetStore: AssetStore,
        maxAssets: Int = 6,
        targetAspectRatio: Float = 16f / 9f,
        scenes: List<StudioScene> = emptyList(),
        onAudit: (String) -> Unit = {},
    ): List<AssetRecord> = coroutineScope {
        val auditLock = Any()
        fun audit(message: String) = synchronized(auditLock) { onAudit(message) }
        require(maxAssets in 1..6)
        val videoProviderNames = setOf(
            "Pixabay",
            "Pexels",
            "Internet Archive Video",
            "NASA Image and Video Library",
            "Wikimedia Commons",
        )
        val providers = AssetProviderCatalog.providers.filter {
            it.providerName in videoProviderNames && it.isConfigured
        }
        if (providers.isEmpty()) audit("No online video provider is available; procedural motion backgrounds remain the fallback.")
        val queries = buildSceneQueries(brief, scenes, maxQueries = 4)
        val rawCandidates = providers.flatMap { provider ->
            queries.map { query ->
                async {
                    try {
                        provider.search(query, limit = 4, filter = AssetMediaFilter.VIDEO)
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

        val eligible = rawCandidates.filter { asset ->
            asset.assetType.equals("Video", ignoreCase = true) &&
                asset.mimeType.equals("video/mp4", ignoreCase = true) &&
                asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                asset.provider in videoProviderNames &&
                (
                    isAutoUsableOpenLicense(asset.licenseId, asset.provider) ||
                        (asset.provider == "NASA Image and Video Library" && asset.licenseId == "NASA-MEDIA-TERMS-REVIEW")
                )
        }
        val ranked = rankRemoteCandidates(eligible, brief, targetAspectRatio, isVideo = true)

        val imported = mutableListOf<AssetRecord>()
        var fallbackUsed = false
        for (candidate in ranked) {
            if (imported.size >= maxAssets) break
            try {
                val record = assetStore.importRemoteVideoAsset(candidate.asset)
                if (fallbackUsed) {
                    audit("Selected fallback footage '${candidate.asset.title}' (${candidate.rationale}) after higher-ranked download failure.")
                }
                imported += record
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fallbackUsed = true
                audit("Skipped online footage '${candidate.asset.title}': download/import failed (${error.message ?: "unknown error"}).")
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

    /** Searches keyless open-licence audio sources (Openverse Audio, Internet Archive Audio, optional Freesound) for background music & SFX. */
    suspend fun discoverAndImportAudio(
        brief: AutoMotionBrief,
        assetStore: AssetStore,
        maxAssets: Int = 2,
        onAudit: (String) -> Unit = {},
    ): List<AssetRecord> = coroutineScope {
        val auditLock = Any()
        fun audit(message: String) = synchronized(auditLock) { onAudit(message) }
        val audioProviders = AssetProviderCatalog.providers.filter {
            it.providerName in setOf("Openverse Audio", "Internet Archive Audio", "Freesound") && it.isConfigured
        }
        val queries = listOf(
            brief.topic.trim().split(Regex("\\s+")).take(2).joinToString(" "),
            "ambient music",
            "cinematic instrumental",
        ).filter { it.isNotBlank() }.distinct()
        val raw = mutableListOf<RemoteAssetResult>()
        for (query in queries) {
            if (raw.size >= 4) break
            val batch = audioProviders.map { provider ->
                async {
                    try {
                        provider.search(query, limit = 5, filter = AssetMediaFilter.AUDIO)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        audit("Audio provider ${provider.providerName} search failed: ${error.message ?: "unavailable"}.")
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
            raw += batch.filter { asset ->
                asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                    isAutoUsableOpenLicense(asset.licenseId, asset.provider)
            }
        }
        val distinctRaw = raw.distinctBy { it.downloadUrl }

        val eligible = distinctRaw.filter { asset ->
            asset.downloadUrl.startsWith("https://", ignoreCase = true) &&
                isAutoUsableOpenLicense(asset.licenseId, asset.provider)
        }
        val imported = mutableListOf<AssetRecord>()
        for (candidate in eligible) {
            if (imported.size >= maxAssets.coerceIn(1, 4)) break
            try {
                imported += assetStore.importRemoteAudioAsset(candidate)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                audit("Skipped audio '${candidate.title}': ${error.message ?: "download failed"}.")
            }
        }
        imported
    }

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
            "by", "cc-by", "by-4.0", "cc-by-4.0", "by-3.0", "cc-by-3.0", "by-2.0", "cc-by-2.0",
            "by-sa", "cc-by-sa", "by-sa-4.0", "cc-by-sa-4.0", "by-sa-3.0", "cc-by-sa-3.0", "by-sa-2.0", "cc-by-sa-2.0",
        ) ||
            normalized.contains("creativecommons.org/publicdomain/zero") ||
            normalized.contains("creativecommons.org/publicdomain/mark") ||
            normalized.contains("creativecommons.org/licenses/by/") ||
            normalized.contains("creativecommons.org/licenses/by-sa/")
    }

    /**
     * Adds a deterministic bonus for useful source resolution and a frame-compatible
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
        val storyboardTokens = brief.directorStoryboard.flatMap { scene ->
            tokens(scene.title) + tokens(scene.purpose) + scene.shots.flatMap { shot ->
                tokens(shot.description) + shot.visualElements.flatMap(::tokens)
            }
        }.toSet()
        if (titleTokens.isEmpty() || (topicTokens.isEmpty() && keyPointTokens.isEmpty() && storyboardTokens.isEmpty())) return 0

        var score = topicTokens.count { it in titleTokens } * 4
        score += keyPointTokens.count { it in titleTokens } * 2
        score += storyboardTokens.count { it in titleTokens } * 2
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
