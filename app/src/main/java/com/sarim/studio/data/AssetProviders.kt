package com.sarim.studio.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class RemoteAssetResult(
    val id: String,
    val title: String,
    val provider: String,
    val previewUrl: String,
    val downloadUrl: String,
    val sourcePageUrl: String,
    val mimeType: String,
    val creator: String = "",
    val licenseId: String = "UNKNOWN",
    val licenseUrl: String = "",
    val attribution: String = "",
    val restrictions: String = "",
)

interface AssetProvider {
    val providerName: String
    suspend fun search(query: String, limit: Int = 20): List<RemoteAssetResult>
}

/** Wikimedia Commons API adapter. Licence metadata is retained verbatim for user review. */
class WikimediaCommonsProvider : AssetProvider {
    override val providerName: String = "Wikimedia Commons"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank()) { "Search query cannot be blank" }
        val count = limit.coerceIn(1, 50)
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
            "&gsrsearch=${encode(query)}&gsrnamespace=6&gsrlimit=$count" +
            "&prop=imageinfo&iiprop=url%7Cextmetadata&iiurlwidth=480&format=json&formatversion=2"
        val root = getJsonObject(url)
        val pages = root["query"]?.jsonObject?.get("pages")?.jsonArray ?: JsonArray(emptyList())
        return pages.mapNotNull { item ->
            runCatching {
                val page = item.jsonObject
                val title = page["title"]?.jsonPrimitive?.content ?: return@runCatching null
                val info = page["imageinfo"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@runCatching null
                val metadata = info["extmetadata"]?.jsonObject ?: JsonObject(emptyMap())
                fun meta(key: String): String =
                    metadata[key]?.jsonObject?.get("value")?.jsonPrimitive?.content.orEmpty()
                val fileUrl = info["url"]?.jsonPrimitive?.content ?: return@runCatching null
                RemoteAssetResult(
                    id = title,
                    title = title.removePrefix("File:"),
                    provider = providerName,
                    previewUrl = info["thumburl"]?.jsonPrimitive?.content ?: fileUrl,
                    downloadUrl = fileUrl,
                    sourcePageUrl = "https://commons.wikimedia.org/wiki/${encode(title.replace(' ', '_'))}",
                    mimeType = info["mime"]?.jsonPrimitive?.content ?: "application/octet-stream",
                    creator = meta("Artist"),
                    licenseId = meta("LicenseShortName").ifBlank { "UNKNOWN" },
                    licenseUrl = meta("LicenseUrl"),
                    attribution = meta("Credit").ifBlank { meta("Artist") },
                    restrictions = meta("UsageTerms"),
                )
            }.getOrNull()
        }
    }
}

/** NASA Images and Video Library adapter. NASA media terms still need per-item review. */
class NasaImagesProvider : AssetProvider {
    override val providerName: String = "NASA Image and Video Library"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank()) { "Search query cannot be blank" }
        val count = limit.coerceIn(1, 50)
        val url = "https://images-api.nasa.gov/search?q=${encode(query)}&media_type=image&page_size=$count"
        val root = getJsonObject(url)
        val items = root["collection"]?.jsonObject?.get("items")?.jsonArray ?: JsonArray(emptyList())
        return items.mapNotNull { item ->
            runCatching {
                val entry = item.jsonObject
                val data = entry["data"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@runCatching null
                val id = data["nasa_id"]?.jsonPrimitive?.content ?: return@runCatching null
                val title = data["title"]?.jsonPrimitive?.content ?: id
                val preview = entry["links"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("href")?.jsonPrimitive?.content ?: return@runCatching null
                val manifestUrl = entry["href"]?.jsonPrimitive?.content
                val originalUrl = manifestUrl?.let { manifest ->
                    runCatching {
                        getJsonArray(manifest).mapNotNull { it.jsonPrimitive.contentOrNull }
                            .firstOrNull { it.contains("~orig") && !it.endsWith(".json") }
                    }.getOrNull()
                } ?: preview
                RemoteAssetResult(
                    id = id,
                    title = title,
                    provider = providerName,
                    previewUrl = preview,
                    downloadUrl = originalUrl,
                    sourcePageUrl = "https://images.nasa.gov/details/$id",
                    mimeType = "image/*",
                    creator = data["center"]?.jsonPrimitive?.content.orEmpty(),
                    licenseId = "NASA-MEDIA-TERMS-REVIEW",
                    licenseUrl = "https://www.nasa.gov/nasa-brand-center/images-and-media/",
                    attribution = "NASA / ${data["center"]?.jsonPrimitive?.content.orEmpty()}",
                    restrictions = "Review NASA media usage guidelines and any item-specific credit or endorsement restrictions before publication.",
                )
            }.getOrNull()
        }
    }
}

private suspend fun getJsonObject(url: String): JsonObject = withContext(Dispatchers.IO) {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 12_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("User-Agent", "StudioAndroid/0.1 (asset discovery)")
        connection.setRequestProperty("Accept", "application/json")
        check(connection.responseCode in 200..299) { "Asset provider returned HTTP ${connection.responseCode}" }
        Json.parseToJsonElement(connection.inputStream.bufferedReader().use { it.readText() }).jsonObject
    } finally {
        connection.disconnect()
    }
}

private suspend fun getJsonArray(url: String): JsonArray = withContext(Dispatchers.IO) {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 12_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("User-Agent", "StudioAndroid/0.1 (asset discovery)")
        check(connection.responseCode in 200..299) { "Asset provider returned HTTP ${connection.responseCode}" }
        Json.parseToJsonElement(connection.inputStream.bufferedReader().use { it.readText() }).jsonArray
    } finally {
        connection.disconnect()
    }
}

private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
