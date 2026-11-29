package com.sarim.studio.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Bounded search-result cache supporting Pixabay's required 24-hour caching window
 * and reducing redundant mobile network requests across all asset providers.
 */
class AssetSearchCache(
    private val cacheFile: File? = null,
    private val maxEntries: Int = 120,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    @Serializable
    private data class CacheEntry(
        val key: String,
        val storedAtEpochMs: Long,
        val ttlMs: Long,
        val results: List<RemoteAssetResult>,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val entries = linkedMapOf<String, CacheEntry>()
    private var loadedFromDisk = false

    @Synchronized
    fun get(provider: String, query: String, filter: AssetMediaFilter = AssetMediaFilter.ALL): List<RemoteAssetResult>? {
        ensureLoadedLocked()
        val key = cacheKey(provider, query, filter)
        val entry = entries[key] ?: return null
        val now = clockMs()
        if (now - entry.storedAtEpochMs > entry.ttlMs) {
            entries.remove(key)
            persistLocked()
            return null
        }
        return entry.results
    }

    @Synchronized
    fun put(
        provider: String,
        query: String,
        results: List<RemoteAssetResult>,
        ttlMs: Long = defaultTtlFor(provider),
        filter: AssetMediaFilter = AssetMediaFilter.ALL,
    ) {
        ensureLoadedLocked()
        val key = cacheKey(provider, query, filter)
        entries.remove(key)
        entries[key] = CacheEntry(
            key = key,
            storedAtEpochMs = clockMs(),
            ttlMs = ttlMs.coerceAtLeast(1_000L),
            results = results,
        )
        while (entries.size > maxEntries) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
        persistLocked()
    }

    @Synchronized
    fun clear() {
        entries.clear()
        loadedFromDisk = true
        cacheFile?.delete()
    }

    private fun cacheKey(provider: String, query: String, filter: AssetMediaFilter): String =
        "${provider.trim().lowercase()}|${filter.name}|${query.trim().lowercase().replace(Regex("\\s+"), " ")}"

    private fun ensureLoadedLocked() {
        if (loadedFromDisk) return
        loadedFromDisk = true
        val file = cacheFile ?: return
        if (!file.isFile) return
        val now = clockMs()
        runCatching {
            val decoded = json.decodeFromString(ListSerializer(CacheEntry.serializer()), file.readText())
            decoded.filter { now - it.storedAtEpochMs <= it.ttlMs }
                .takeLast(maxEntries)
                .forEach { entries[it.key] = it }
        }
    }

    private fun persistLocked() {
        val file = cacheFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(ListSerializer(CacheEntry.serializer()), entries.values.toList()))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }

    companion object {
        /** Pixabay API terms require caching search results for 24 hours. */
        const val PIXABAY_TTL_MS: Long = 24L * 60L * 60L * 1000L
        const val DEFAULT_TTL_MS: Long = 15L * 60L * 1000L

        fun defaultTtlFor(provider: String): Long =
            if (provider.equals("Pixabay", ignoreCase = true)) PIXABAY_TTL_MS else DEFAULT_TTL_MS
    }
}
