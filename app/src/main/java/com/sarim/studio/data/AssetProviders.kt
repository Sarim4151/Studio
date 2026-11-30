package com.sarim.studio.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.File
import java.net.URL
import java.net.URLEncoder

enum class AssetMediaFilter { ALL, IMAGE, VIDEO, AUDIO }

@Serializable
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
    val assetType: String = "Image",
    val description: String = "",
    val tags: List<String> = emptyList(),
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
)

interface AssetProvider {
    val providerName: String
    val requiresApiKey: Boolean get() = false
    val isConfigured: Boolean get() = true
    suspend fun search(query: String, limit: Int = 20): List<RemoteAssetResult>
    suspend fun search(
        query: String,
        limit: Int = 20,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit)

    suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> = search(query, limit, filter)
}

internal object RasterImageFilter {
    private val supportedMimes = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
    private val blockedExtensions = setOf("svg", "pdf", "djvu", "tif", "tiff", "ogg", "ogv", "webm", "gif", "mp4", "mp3", "wav")
    private val supportedExtensions = setOf("jpg", "jpeg", "png", "webp")

    fun isSupportedRasterImage(mimeType: String, url: String, title: String = ""): Boolean {
        val cleanMime = mimeType.substringBefore(';').trim().lowercase()
        val extFromUrl = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
        val extFromTitle = title.substringAfterLast('.', "").lowercase()
        if (cleanMime.contains("svg") || cleanMime.contains("pdf") || cleanMime.contains("tiff") || cleanMime.contains("djvu")) {
            return false
        }
        if (extFromUrl in blockedExtensions || extFromTitle in blockedExtensions) {
            return false
        }
        if (cleanMime in supportedMimes) return true
        if (cleanMime == "image/*" || cleanMime.isBlank()) {
            return extFromUrl in supportedExtensions || extFromTitle in supportedExtensions ||
                (!extFromUrl.matches(Regex("[a-z0-9]{2,5}")))
        }
        return false
    }

    fun isValidHttpsUrl(url: String): Boolean = runCatching {
        AssetRemoteUrlPolicy.validate(URL(url))
        true
    }.getOrDefault(false)
}

/**
 * Wikimedia Commons API adapter.
 * Requests `url|mime|size|extmetadata`, excludes SVG/PDF/non-raster files, prefers bounded raster
 * thumbnails (1600px) to avoid unnecessary multi-MB originals and reduce HTTP 429 rate limits.
 */
class WikimediaCommonsProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url ->
        AssetHttpClient.getJsonElement(url, userAgent = WIKIMEDIA_USER_AGENT)
    },
) : AssetProvider {
    override val providerName: String = "Wikimedia Commons"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.IMAGE)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit, filter, 1)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank()) { "Search query cannot be blank" }
        val safePage = page.coerceAtLeast(1)
        val cacheKey = if (safePage == 1) query else "$query#p$safePage"
        cache?.get(providerName, cacheKey, filter)?.let { return it.take(limit.coerceIn(1, 50)) }
        val images = if (filter == AssetMediaFilter.IMAGE || filter == AssetMediaFilter.ALL) {
            parseResponse(jsonFetcher(buildSearchUrl(query, limit, safePage)))
        } else emptyList()
        val videos = if (filter == AssetMediaFilter.VIDEO || filter == AssetMediaFilter.ALL) {
            try {
                parseVideoResponse(jsonFetcher(buildVideoSearchUrl(query, limit, safePage)))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (filter == AssetMediaFilter.VIDEO) throw error
                emptyList()
            }
        } else emptyList()
        val results = (images + videos).distinctBy { it.downloadUrl }
        cache?.put(providerName, cacheKey, results, filter = filter)
        return results
    }

    internal fun buildSearchUrl(query: String, limit: Int, page: Int = 1): String {
        val count = limit.coerceIn(1, 50)
        return "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
            "&gsrsearch=${encode(query)}&gsrnamespace=6&gsrlimit=$count&gsroffset=${((page.coerceAtLeast(1) - 1) * count)}" +
            "&prop=imageinfo&iiprop=url%7Cmime%7Csize%7Cextmetadata&iiurlwidth=1600&format=json&formatversion=2"
    }

    internal fun buildVideoSearchUrl(query: String, limit: Int, page: Int = 1): String {
        val count = limit.coerceIn(1, 50)
        return "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
            "&gsrsearch=${encode("$query filetype:video")}&gsrnamespace=6&gsrlimit=$count&gsroffset=${((page.coerceAtLeast(1) - 1) * count)}" +
            "&prop=imageinfo&iiprop=url%7Cmime%7Csize%7Cextmetadata&iiurlwidth=960&format=json&formatversion=2"
    }

    internal fun parseVideoResponse(root: JsonElement): List<RemoteAssetResult> {
        val pages = (root as? JsonObject)
            ?.get("query")?.let { it as? JsonObject }
            ?.get("pages")?.let { it as? JsonArray }
            ?: return emptyList()
        return pages.mapNotNull { page ->
            runCatching {
                val obj = page as? JsonObject ?: return@runCatching null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@runCatching null
                val info = (obj["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@runCatching null
                val mime = info["mime"]?.jsonPrimitive?.contentOrNull?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                val fullUrl = info["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (mime != "video/mp4" && !fullUrl.substringBefore('?').lowercase().endsWith(".mp4")) return@runCatching null
                if (!RasterImageFilter.isValidHttpsUrl(fullUrl)) return@runCatching null
                val fileSize = info["size"]?.jsonPrimitive?.longOrNull?.coerceAtLeast(0L) ?: 0L
                if (fileSize > 45_000_000L) return@runCatching null
                val thumbUrl = info["thumburl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    .takeIf { RasterImageFilter.isValidHttpsUrl(it) }.orEmpty()
                val width = info["width"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0
                val height = info["height"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0
                val durationSec = info["duration"]?.jsonPrimitive?.doubleOrNull?.coerceAtLeast(0.0) ?: 0.0
                val ext = info["extmetadata"] as? JsonObject
                val artist = stripHtml(ext?.get("Artist")?.let { it as? JsonObject }?.get("value")?.jsonPrimitive?.contentOrNull.orEmpty())
                val license = stripHtml(ext?.get("LicenseShortName")?.let { it as? JsonObject }?.get("value")?.jsonPrimitive?.contentOrNull.orEmpty())
                    .ifBlank { "UNKNOWN" }
                val licenseUrl = ext?.get("LicenseUrl")?.let { it as? JsonObject }?.get("value")?.jsonPrimitive?.contentOrNull.orEmpty()
                val description = stripHtml(ext?.get("ImageDescription")?.let { it as? JsonObject }?.get("value")?.jsonPrimitive?.contentOrNull.orEmpty())
                    .take(300)
                RemoteAssetResult(
                    id = title,
                    title = title.removePrefix("File:").substringBeforeLast('.').replace('_', ' ').trim(),
                    provider = providerName,
                    previewUrl = thumbUrl,
                    downloadUrl = fullUrl,
                    sourcePageUrl = "https://commons.wikimedia.org/wiki/${encode(title.replace(' ', '_'))}",
                    mimeType = "video/mp4",
                    creator = artist,
                    licenseId = license,
                    licenseUrl = licenseUrl,
                    attribution = listOf(artist, "Wikimedia Commons").filter(String::isNotBlank).joinToString(" · "),
                    restrictions = if (license == "UNKNOWN") "Verify licence on Wikimedia Commons before use." else "Verify attribution and share-alike obligations on Wikimedia Commons.",
                    assetType = "Video",
                    width = width,
                    height = height,
                    durationMs = (durationSec * 1000.0).toLong(),
                    fileSizeBytes = fileSize,
                    description = description,
                )
            }.getOrNull()
        }
    }

    internal fun parseResponse(root: JsonElement): List<RemoteAssetResult> {
        val pages = (root as? JsonObject)
            ?.get("query")?.let { it as? JsonObject }
            ?.get("pages")?.let { it as? JsonArray }
            ?: return emptyList()
        return pages.mapNotNull { item ->
            runCatching {
                val page = item as? JsonObject ?: return@runCatching null
                val title = page["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@runCatching null
                val info = (page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@runCatching null
                val metadata = (info["extmetadata"] as? JsonObject) ?: JsonObject(emptyMap())
                fun meta(key: String): String =
                    (metadata[key] as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull
                        ?.replace(Regex("<[^>]+>"), " ")
                        ?.replace(Regex("\\s+"), " ")
                        ?.trim()
                        .orEmpty()
                val rawMime = info["mime"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val fileUrl = info["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val thumbUrl = info["thumburl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (fileUrl.isBlank()) return@runCatching null

                // Exclude SVG, PDF, TIFF, DJVU, and non-raster originals
                if (!RasterImageFilter.isSupportedRasterImage(rawMime, fileUrl, title)) {
                    return@runCatching null
                }
                val downloadUrl = thumbUrl.takeIf { it.isNotBlank() && RasterImageFilter.isValidHttpsUrl(it) }
                    ?: fileUrl.takeIf { RasterImageFilter.isValidHttpsUrl(it) }
                    ?: return@runCatching null
                val previewUrl = thumbUrl.takeIf { it.isNotBlank() && RasterImageFilter.isValidHttpsUrl(it) }
                    ?: downloadUrl
                val width = info["thumbwidth"]?.jsonPrimitive?.intOrNull
                    ?: info["width"]?.jsonPrimitive?.intOrNull ?: 0
                val height = info["thumbheight"]?.jsonPrimitive?.intOrNull
                    ?: info["height"]?.jsonPrimitive?.intOrNull ?: 0
                val fileSize = info["size"]?.jsonPrimitive?.longOrNull ?: 0L
                val cleanTitle = title.removePrefix("File:").trim()
                val normalizedMime = rawMime.ifBlank {
                    when {
                        downloadUrl.endsWith(".png", true) -> "image/png"
                        downloadUrl.endsWith(".webp", true) -> "image/webp"
                        else -> "image/jpeg"
                    }
                }
                RemoteAssetResult(
                    id = title,
                    title = cleanTitle,
                    provider = providerName,
                    previewUrl = previewUrl,
                    downloadUrl = downloadUrl,
                    sourcePageUrl = "https://commons.wikimedia.org/wiki/${encode(title.replace(' ', '_'))}",
                    mimeType = normalizedMime,
                    creator = meta("Artist"),
                    licenseId = meta("LicenseShortName").ifBlank { "UNKNOWN" },
                    licenseUrl = meta("LicenseUrl"),
                    attribution = meta("Credit").ifBlank { meta("Artist") },
                    restrictions = meta("UsageTerms"),
                    description = meta("ImageDescription").take(400),
                    width = width.coerceAtLeast(0),
                    height = height.coerceAtLeast(0),
                    fileSizeBytes = fileSize.coerceAtLeast(0L),
                )
            }.getOrNull()
        }
    }

    companion object {
        const val WIKIMEDIA_USER_AGENT =
            "StudioAndroid/0.1 (+https://github.com/Sarim4151/Studio; open-access documentary studio)"
    }
}

/** NASA Images and Video Library adapter. NASA media terms still need per-item review. */
class NasaImagesProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName: String = "NASA Image and Video Library"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.IMAGE)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit, filter, 1)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank()) { "Search query cannot be blank" }
        val safePage = page.coerceAtLeast(1)
        val cacheKey = if (safePage == 1) query else "$query#p$safePage"
        cache?.get(providerName, cacheKey, filter)?.let { return it.take(limit.coerceIn(1, 50)) }
        val images = if (filter == AssetMediaFilter.IMAGE || filter == AssetMediaFilter.ALL) {
            parseResponse(jsonFetcher(buildSearchUrl(query, limit, "image", safePage)))
        } else emptyList()
        val videos = if (filter == AssetMediaFilter.VIDEO || filter == AssetMediaFilter.ALL) {
            try {
                val videoLimit = if (filter == AssetMediaFilter.ALL) limit.coerceIn(1, 4) else limit.coerceIn(1, 6)
                val videoRoot = jsonFetcher(buildSearchUrl(query, videoLimit, "video", safePage))
                resolveVideoItems(videoRoot, maxItems = videoLimit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (filter == AssetMediaFilter.VIDEO) throw error
                emptyList()
            }
        } else emptyList()
        val results = images + videos
        cache?.put(providerName, cacheKey, results, filter = filter)
        return results
    }

    internal fun buildSearchUrl(query: String, limit: Int, mediaType: String = "image", page: Int = 1): String =
        "https://images-api.nasa.gov/search?q=${encode(query)}&media_type=${encode(mediaType)}&page_size=${limit.coerceIn(1, 50)}&page=${page.coerceAtLeast(1)}"

    internal suspend fun resolveVideoItems(root: JsonElement, maxItems: Int = 6): List<RemoteAssetResult> {
        val items = (root as? JsonObject)
            ?.get("collection")?.let { it as? JsonObject }
            ?.get("items")?.let { it as? JsonArray }
            ?: return emptyList()
        val resolved = mutableListOf<RemoteAssetResult>()
        for (item in items.take(maxItems.coerceIn(1, 8))) {
            val entry = item as? JsonObject ?: continue
            val data = (entry["data"] as? JsonArray)?.firstOrNull() as? JsonObject ?: continue
            val id = data["nasa_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (id.isBlank()) continue
            val collectionHref = entry["href"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.replace("http://images-assets.nasa.gov/", "https://images-assets.nasa.gov/")
                .orEmpty()
            if (!RasterImageFilter.isValidHttpsUrl(collectionHref)) continue
            val manifest = try {
                jsonFetcher(collectionHref)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            val mp4Url = selectBestNasaMp4Url(manifest) ?: continue
            val title = data["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { id }
            val preview = (entry["links"] as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }
                .firstOrNull { it["render"]?.jsonPrimitive?.contentOrNull == "image" || it["rel"]?.jsonPrimitive?.contentOrNull == "preview" }
                ?.get("href")?.jsonPrimitive?.contentOrNull?.trim()
                ?.replace("http://images-assets.nasa.gov/", "https://images-assets.nasa.gov/")
                ?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }
                ?: (entry["links"] as? JsonArray)?.firstOrNull()
                    ?.let { it as? JsonObject }
                    ?.get("href")?.jsonPrimitive?.contentOrNull?.trim()
                    ?.replace("http://images-assets.nasa.gov/", "https://images-assets.nasa.gov/")
                    ?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }
                    .orEmpty()
            val center = data["center"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val description = data["description"]?.jsonPrimitive?.contentOrNull.orEmpty().take(400)
            val keywords = (data["keywords"] as? JsonArray).orEmpty()
                .mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
                .take(12)
            resolved += RemoteAssetResult(
                id = "video-$id",
                title = title,
                provider = providerName,
                previewUrl = preview,
                downloadUrl = mp4Url,
                sourcePageUrl = "https://images.nasa.gov/details/${encode(id)}",
                mimeType = "video/mp4",
                creator = center.ifBlank { "NASA" },
                licenseId = "NASA-MEDIA-TERMS-REVIEW",
                licenseUrl = "https://www.nasa.gov/nasa-brand-center/images-and-media/",
                attribution = if (center.isNotBlank()) "NASA / $center" else "NASA",
                restrictions = "Review NASA media usage guidelines and any item-specific credit or third-party copyright notices before publication.",
                assetType = "Video",
                description = description,
                tags = keywords,
            )
        }
        return resolved
    }

    internal fun selectBestNasaMp4Url(manifest: JsonElement): String? {
        val urls = (manifest as? JsonArray).orEmpty()
            .mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
            .map { it.replace("http://images-assets.nasa.gov/", "https://images-assets.nasa.gov/") }
            .filter { url ->
                RasterImageFilter.isValidHttpsUrl(url) &&
                    url.substringBefore('?').lowercase().endsWith(".mp4")
            }
        if (urls.isEmpty()) return null
        return urls.firstOrNull { it.contains("~medium.mp4", ignoreCase = true) }
            ?: urls.firstOrNull { it.contains("~small.mp4", ignoreCase = true) }
            ?: urls.firstOrNull { it.contains("~mobile.mp4", ignoreCase = true) }
            ?: urls.firstOrNull { it.contains("~orig.mp4", ignoreCase = true) }
            ?: urls.first()
    }

    internal fun parseResponse(root: JsonElement): List<RemoteAssetResult> {
        val items = (root as? JsonObject)
            ?.get("collection")?.let { it as? JsonObject }
            ?.get("items")?.let { it as? JsonArray }
            ?: return emptyList()
        return items.mapNotNull { item ->
            runCatching {
                val entry = item as? JsonObject ?: return@runCatching null
                val data = (entry["data"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@runCatching null
                val id = data["nasa_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (id.isBlank()) return@runCatching null
                val title = data["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { id }
                val preview = (entry["links"] as? JsonArray)?.firstOrNull()
                    ?.let { it as? JsonObject }
                    ?.get("href")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (preview.isBlank() || !RasterImageFilter.isValidHttpsUrl(preview)) return@runCatching null
                if (!RasterImageFilter.isSupportedRasterImage("image/jpeg", preview, title)) return@runCatching null
                val center = data["center"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val description = data["description"]?.jsonPrimitive?.contentOrNull.orEmpty().take(400)
                val keywords = (data["keywords"] as? JsonArray).orEmpty()
                    .mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
                    .take(12)
                RemoteAssetResult(
                    id = id,
                    title = title,
                    provider = providerName,
                    previewUrl = preview,
                    downloadUrl = preview,
                    sourcePageUrl = "https://images.nasa.gov/details/${encode(id)}",
                    mimeType = "image/jpeg",
                    creator = center.ifBlank { "NASA" },
                    licenseId = "NASA-MEDIA-TERMS-REVIEW",
                    licenseUrl = "https://www.nasa.gov/nasa-brand-center/images-and-media/",
                    attribution = if (center.isNotBlank()) "NASA / $center" else "NASA",
                    restrictions = "Review NASA media usage guidelines and any item-specific credit or third-party copyright notices before publication.",
                    description = description,
                    tags = keywords,
                )
            }.getOrNull()
        }
    }
}

/** Openverse aggregates openly licensed images from many catalogues. Licence remains item-specific. */
class OpenverseImagesProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName = "Openverse"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.IMAGE)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit, filter, 1)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank())
        if (filter == AssetMediaFilter.VIDEO || filter == AssetMediaFilter.AUDIO) return emptyList()
        val safePage = page.coerceAtLeast(1)
        val cacheKey = if (safePage == 1) query else "$query#p$safePage"
        cache?.get(providerName, cacheKey, AssetMediaFilter.IMAGE)?.let { return it.take(limit.coerceIn(1, 20)) }
        val root = jsonFetcher(buildSearchUrl(query, limit, safePage))
        val results = parseResponse(root)
        cache?.put(providerName, cacheKey, results, filter = AssetMediaFilter.IMAGE)
        return results
    }

    internal fun buildSearchUrl(query: String, limit: Int, page: Int = 1): String =
        "https://api.openverse.org/v1/images/?q=${encode(query)}&page_size=${limit.coerceIn(1, 20)}&page=${page.coerceAtLeast(1)}&filter_dead=true"

    internal fun parseResponse(root: JsonElement): List<RemoteAssetResult> {
        val items = (root as? JsonObject)?.get("results")?.let { it as? JsonArray } ?: return emptyList()
        return items.mapNotNull { raw ->
            runCatching {
                val item = raw as? JsonObject ?: return@runCatching null
                val original = item["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (original.isBlank() || !RasterImageFilter.isValidHttpsUrl(original)) return@runCatching null
                val filetype = item["filetype"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                val mime = if (filetype.isNotBlank()) "image/$filetype" else "image/*"
                val title = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Untitled image" }
                if (!RasterImageFilter.isSupportedRasterImage(mime, original, title)) return@runCatching null
                val page = item["foreign_landing_url"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: original
                val creator = item["creator"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val license = item["license"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val licenseVersion = item["license_version"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val normalizedLicense = when {
                    license.isBlank() -> "UNKNOWN"
                    licenseVersion.isNotBlank() && !license.contains(licenseVersion) -> "${license.uppercase()}-$licenseVersion"
                    else -> license.uppercase()
                }
                val tags = (item["tags"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim() }
                    .filter(String::isNotBlank)
                    .take(10)
                val preview = item["thumbnail"]?.jsonPrimitive?.contentOrNull?.takeIf { RasterImageFilter.isValidHttpsUrl(it) } ?: original
                RemoteAssetResult(
                    id = item["id"]?.jsonPrimitive?.contentOrNull ?: original,
                    title = title,
                    provider = providerName,
                    previewUrl = preview,
                    downloadUrl = original,
                    sourcePageUrl = page,
                    mimeType = mime,
                    creator = creator,
                    licenseId = normalizedLicense,
                    licenseUrl = item["license_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    attribution = item["attribution"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    restrictions = "Openverse aggregates third-party works. Verify the exact licence version, attribution and any non-commercial/share-alike conditions before use.",
                    tags = tags,
                    width = item["width"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                    height = item["height"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                )
            }.getOrNull()
        }
    }
}

/**
 * Art Institute of Chicago API adapter.
 * Sends the documented `AIC-User-Agent` header, filters explicitly to public-domain artworks,
 * and degrades gracefully if the server returns HTTP 403.
 */
class ArtInstituteProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String, Map<String, String>) -> JsonElement = { url, headers ->
        AssetHttpClient.getJsonElement(url, userAgent = AIC_USER_AGENT, headers = headers)
    },
) : AssetProvider {
    override val providerName = "Art Institute of Chicago"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.IMAGE)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit, filter, 1)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank())
        if (filter == AssetMediaFilter.VIDEO || filter == AssetMediaFilter.AUDIO) return emptyList()
        val safePage = page.coerceAtLeast(1)
        val cacheKey = if (safePage == 1) query else "$query#p$safePage"
        cache?.get(providerName, cacheKey, AssetMediaFilter.IMAGE)?.let { return it.take(limit.coerceIn(1, 20)) }
        val url = buildSearchUrl(query, limit, safePage)
        val headers = mapOf("AIC-User-Agent" to AIC_USER_AGENT)
        val root = try {
            jsonFetcher(url, headers)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (http: AssetHttpException) {
            if (http.httpStatus == 403) {
                throw AssetHttpException(
                    httpStatus = 403,
                    message = "Art Institute of Chicago API denied access (HTTP 403); using fallback providers",
                    cause = http,
                )
            }
            throw http
        }
        val results = parseResponse(root)
        cache?.put(providerName, cacheKey, results, filter = AssetMediaFilter.IMAGE)
        return results
    }

    internal fun buildSearchUrl(query: String, limit: Int, page: Int = 1): String =
        "https://api.artic.edu/api/v1/artworks/search?q=${encode(query)}" +
            "&query[term][is_public_domain]=true&limit=${limit.coerceIn(1, 20)}&page=${page.coerceAtLeast(1)}" +
            "&fields=id,title,image_id,artist_title,is_public_domain,date_display,thumbnail"

    internal fun parseResponse(root: JsonElement): List<RemoteAssetResult> {
        val obj = root as? JsonObject ?: return emptyList()
        val iiifBase = (obj["config"] as? JsonObject)?.get("iiif_url")?.jsonPrimitive?.contentOrNull
            ?.trimEnd('/')
            ?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }
            ?: "https://www.artic.edu/iiif/2"
        val items = obj["data"] as? JsonArray ?: return emptyList()
        return items.mapNotNull { raw ->
            runCatching {
                val item = raw as? JsonObject ?: return@runCatching null
                val isPublicDomain = item["is_public_domain"]?.jsonPrimitive?.booleanOrNull ?: true
                if (!isPublicDomain) return@runCatching null
                val imageId = item["image_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (imageId.isBlank()) return@runCatching null
                val id = item["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { imageId }
                val download = "$iiifBase/$imageId/full/1686,/0/default.jpg"
                val preview = "$iiifBase/$imageId/full/400,/0/default.jpg"
                if (!RasterImageFilter.isValidHttpsUrl(download)) return@runCatching null
                val thumb = item["thumbnail"] as? JsonObject
                RemoteAssetResult(
                    id = id,
                    title = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "AIC Artwork $id" },
                    provider = providerName,
                    previewUrl = preview,
                    downloadUrl = download,
                    sourcePageUrl = "https://www.artic.edu/artworks/$id",
                    mimeType = "image/jpeg",
                    creator = item["artist_title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    licenseId = "CC0-1.0",
                    licenseUrl = "https://creativecommons.org/publicdomain/zero/1.0/",
                    attribution = "Art Institute of Chicago",
                    restrictions = "Filtered to public-domain artworks. Observe museum API guidance and any third-party rights.",
                    description = thumb?.get("alt_text")?.jsonPrimitive?.contentOrNull.orEmpty().take(400),
                    width = thumb?.get("width")?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                    height = thumb?.get("height")?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                )
            }.getOrNull()
        }
    }

    companion object {
        const val AIC_USER_AGENT = "StudioAndroid/0.1 (https://github.com/Sarim4151/Studio)"
    }
}

/**
 * The Metropolitan Museum of Art API adapter.
 * Safely handles `JsonNull` / missing `objectIDs` and malformed fields without crashing.
 */
class MetropolitanMuseumProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName = "The Metropolitan Museum of Art"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.IMAGE)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank())
        if (filter == AssetMediaFilter.VIDEO || filter == AssetMediaFilter.AUDIO) return emptyList()
        cache?.get(providerName, query, AssetMediaFilter.IMAGE)?.let { return it.take(limit.coerceIn(1, 12)) }
        val count = limit.coerceIn(1, 12)
        val searchRoot = jsonFetcher(buildSearchUrl(query))
        val ids = parseSearchObjectIds(searchRoot)
        val output = mutableListOf<RemoteAssetResult>()
        for (id in ids.take(count)) {
            val detail = runCatching {
                jsonFetcher("https://collectionapi.metmuseum.org/public/collection/v1/objects/$id")
            }.getOrNull() ?: continue
            parseObjectDetail(id, detail)?.let { output += it }
        }
        cache?.put(providerName, query, output, filter = AssetMediaFilter.IMAGE)
        return output
    }

    internal fun buildSearchUrl(query: String): String =
        "https://collectionapi.metmuseum.org/public/collection/v1/search?q=${encode(query)}&hasImages=true&isPublicDomain=true"

    internal fun parseSearchObjectIds(root: JsonElement): List<String> {
        val obj = root as? JsonObject ?: return emptyList()
        val idsElement = obj["objectIDs"] as? JsonArray ?: return emptyList()
        return idsElement.mapNotNull { el ->
            (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.matches(Regex("[0-9]+")) }
        }
    }

    internal fun parseObjectDetail(id: String, root: JsonElement): RemoteAssetResult? {
        val item = root as? JsonObject ?: return null
        val isPublicDomain = item["isPublicDomain"]?.jsonPrimitive?.booleanOrNull == true
        val primary = item["primaryImage"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val small = item["primaryImageSmall"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val download = small.takeIf { it.isNotBlank() && RasterImageFilter.isValidHttpsUrl(it) }
            ?: primary.takeIf { it.isNotBlank() && RasterImageFilter.isValidHttpsUrl(it) }
            ?: return null
        if (!isPublicDomain) return null
        if (!RasterImageFilter.isSupportedRasterImage("image/jpeg", download)) return null
        val title = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Met Artwork $id" }
        val sourcePage = item["objectURL"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }
            ?: "https://www.metmuseum.org/art/collection/search/$id"
        return RemoteAssetResult(
            id = id,
            title = title,
            provider = providerName,
            previewUrl = small.takeIf { RasterImageFilter.isValidHttpsUrl(it) } ?: download,
            downloadUrl = download,
            sourcePageUrl = sourcePage,
            mimeType = "image/jpeg",
            creator = item["artistDisplayName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            licenseId = "CC0-1.0",
            licenseUrl = "https://creativecommons.org/publicdomain/zero/1.0/",
            attribution = "The Metropolitan Museum of Art",
            restrictions = "Filtered to isPublicDomain=true. Respect any separately stated trademarks, privacy or third-party rights.",
            description = item["medium"]?.jsonPrimitive?.contentOrNull.orEmpty().take(300),
        )
    }
}

/** Cleveland Museum of Art: cc0=1 ensures downloadable image assets are CC0-designated. */
class ClevelandMuseumProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName = "Cleveland Museum of Art"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.IMAGE)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank())
        if (filter == AssetMediaFilter.VIDEO || filter == AssetMediaFilter.AUDIO) return emptyList()
        cache?.get(providerName, query, AssetMediaFilter.IMAGE)?.let { return it.take(limit.coerceIn(1, 30)) }
        val root = jsonFetcher(buildSearchUrl(query, limit))
        val results = parseResponse(root)
        cache?.put(providerName, query, results, filter = AssetMediaFilter.IMAGE)
        return results
    }

    internal fun buildSearchUrl(query: String, limit: Int): String =
        "https://openaccess-api.clevelandart.org/api/artworks/?q=${encode(query)}&cc0=1&has_image=1&limit=${limit.coerceIn(1, 30)}"

    internal fun parseResponse(root: JsonElement): List<RemoteAssetResult> {
        val items = (root as? JsonObject)?.get("data")?.let { it as? JsonArray } ?: return emptyList()
        return items.mapNotNull { raw ->
            runCatching {
                val item = raw as? JsonObject ?: return@runCatching null
                val images = item["images"] as? JsonObject ?: return@runCatching null
                val webObj = images["web"] as? JsonObject
                val printObj = images["print"] as? JsonObject
                val web = webObj?.get("url")?.jsonPrimitive?.contentOrNull?.trim()
                val print = printObj?.get("url")?.jsonPrimitive?.contentOrNull?.trim()
                // Prefer print or web over giant full originals to protect 6 GB phone memory & storage
                val download = print?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }
                    ?: web?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }
                    ?: return@runCatching null
                val preview = web?.takeIf { RasterImageFilter.isValidHttpsUrl(it) } ?: download
                if (!RasterImageFilter.isSupportedRasterImage("image/jpeg", download)) return@runCatching null
                val dimObj = if (download == print) printObj else webObj
                val id = item["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { download }
                val creator = (item["creators"] as? JsonArray)?.firstOrNull()
                    ?.let { it as? JsonObject }
                    ?.get("description")?.jsonPrimitive?.contentOrNull.orEmpty()
                RemoteAssetResult(
                    id = id,
                    title = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Cleveland Artwork $id" },
                    provider = providerName,
                    previewUrl = preview,
                    downloadUrl = download,
                    sourcePageUrl = item["url"]?.jsonPrimitive?.contentOrNull
                        ?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }
                        ?: "https://www.clevelandart.org/art/$id",
                    mimeType = "image/jpeg",
                    creator = creator,
                    licenseId = "CC0-1.0",
                    licenseUrl = "https://creativecommons.org/publicdomain/zero/1.0/",
                    attribution = "Cleveland Museum of Art",
                    restrictions = "Filtered to CC0-designated image records.",
                    description = item["tombstone"]?.jsonPrimitive?.contentOrNull.orEmpty().take(300),
                    width = dimObj?.get("width")?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    height = dimObj?.get("height")?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    fileSizeBytes = dimObj?.get("filesize")?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                )
            }.getOrNull()
        }
    }
}

/** Library of Congress public JSON API; rights statements are preserved as supplied. */
class LibraryOfCongressProvider(
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName = "Library of Congress"
    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val url = "https://www.loc.gov/photos/?q=${encode(query)}&fo=json&c=${limit.coerceIn(1, 30)}"
        val items = (jsonFetcher(url) as? JsonObject)?.get("results")?.let { it as? JsonArray } ?: return emptyList()
        return items.mapNotNull { raw ->
            runCatching {
                val item = raw as? JsonObject ?: return@runCatching null
                val image = (item["image_url"] as? JsonArray)?.lastOrNull()?.jsonPrimitive?.contentOrNull
                    ?: item["image_url"]?.jsonPrimitive?.contentOrNull
                    ?: return@runCatching null
                if (!RasterImageFilter.isValidHttpsUrl(image)) return@runCatching null
                val page = item["id"]?.jsonPrimitive?.contentOrNull ?: image
                val rights = (item["rights"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    ?.joinToString("; ")?.ifBlank { null } ?: "RIGHTS-REVIEW-REQUIRED"
                RemoteAssetResult(
                    id = page,
                    title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    provider = providerName,
                    previewUrl = (item["image_url"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull ?: image,
                    downloadUrl = image,
                    sourcePageUrl = page,
                    mimeType = "image/*",
                    creator = (item["contributor"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull.orEmpty(),
                    licenseId = rights,
                    licenseUrl = item["rights_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    attribution = (item["contributor"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.joinToString("; ").orEmpty(),
                    restrictions = "Library of Congress records have item-specific rights. Read the rights statement on the item page before reuse.",
                )
            }.getOrNull()
        }
    }
}

/** Optional Pexels provider (never mandatory; activates only when user supplies a valid key). */
class PexelsProvider(
    private val apiKey: () -> String?,
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String, Map<String, String>) -> JsonElement = { url, headers ->
        AssetHttpClient.getJsonElement(url, headers = headers)
    },
) : AssetProvider {
    override val providerName = "Pexels"
    override val requiresApiKey = true
    override val isConfigured get() = !apiKey().isNullOrBlank()

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.ALL)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val key = apiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: error("Pexels API key is not configured")
        cache?.get(providerName, query, filter)?.let { return it }
        val headers = mapOf("Authorization" to key)
        val count = limit.coerceIn(1, 12)
        val photos = if (filter == AssetMediaFilter.ALL || filter == AssetMediaFilter.IMAGE) {
            parsePhotos(jsonFetcher("https://api.pexels.com/v1/search?query=${encode(query)}&per_page=$count", headers), query)
        } else emptyList()
        val videos = if (filter == AssetMediaFilter.ALL || filter == AssetMediaFilter.VIDEO) {
            try {
                parseVideos(jsonFetcher("https://api.pexels.com/videos/search?query=${encode(query)}&per_page=$count&size=medium", headers), query)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        } else emptyList()
        val combined = photos + videos
        cache?.put(providerName, query, combined, filter = filter)
        return combined
    }

    internal fun parsePhotos(root: JsonElement, query: String): List<RemoteAssetResult> {
        val photos = (root as? JsonObject)?.get("photos")?.let { it as? JsonArray } ?: return emptyList()
        return photos.mapNotNull { raw ->
            runCatching {
                val item = raw as? JsonObject ?: return@runCatching null
                val src = item["src"] as? JsonObject ?: return@runCatching null
                val url = src["large"]?.jsonPrimitive?.contentOrNull ?: src["original"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                if (!RasterImageFilter.isValidHttpsUrl(url)) return@runCatching null
                val creator = item["photographer"]?.jsonPrimitive?.contentOrNull.orEmpty()
                RemoteAssetResult(
                    id = "pexels-photo-${item["id"]?.jsonPrimitive?.contentOrNull ?: url}",
                    title = item["alt"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: query,
                    provider = providerName,
                    previewUrl = src["medium"]?.jsonPrimitive?.contentOrNull ?: url,
                    downloadUrl = url,
                    sourcePageUrl = item["url"]?.jsonPrimitive?.contentOrNull ?: "https://www.pexels.com/",
                    mimeType = "image/jpeg",
                    creator = creator,
                    licenseId = "PEXELS-CONTENT-LICENSE",
                    licenseUrl = "https://www.pexels.com/license/",
                    attribution = "Photo by $creator on Pexels",
                    restrictions = "Pexels Content License applies. Do not redistribute unmodified copies as standalone files or imply endorsement; review current terms and third-party rights.",
                    width = item["width"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                    height = item["height"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                )
            }.getOrNull()
        }
    }

    internal fun parseVideos(root: JsonElement, query: String): List<RemoteAssetResult> {
        val videos = (root as? JsonObject)?.get("videos")?.let { it as? JsonArray } ?: return emptyList()
        return videos.mapNotNull { raw ->
            runCatching {
                val item = raw as? JsonObject ?: return@runCatching null
                val files = item["video_files"] as? JsonArray ?: return@runCatching null
                val selected = files.mapNotNull { it as? JsonObject }.filter {
                    it["file_type"]?.jsonPrimitive?.contentOrNull?.startsWith("video/mp4") == true &&
                        (it["width"]?.jsonPrimitive?.intOrNull ?: 0) in 480..1920
                }.maxByOrNull { (it["width"]?.jsonPrimitive?.intOrNull ?: 0) * (it["height"]?.jsonPrimitive?.intOrNull ?: 0) }
                    ?: return@runCatching null
                val url = selected["link"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                if (!RasterImageFilter.isValidHttpsUrl(url)) return@runCatching null
                val creator = (item["user"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                val durationSec = item["duration"]?.jsonPrimitive?.longOrNull ?: 0L
                RemoteAssetResult(
                    id = "pexels-video-${item["id"]?.jsonPrimitive?.contentOrNull ?: url}",
                    title = "Pexels video · $query",
                    provider = providerName,
                    previewUrl = item["image"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    downloadUrl = url,
                    sourcePageUrl = item["url"]?.jsonPrimitive?.contentOrNull ?: "https://www.pexels.com/videos/",
                    mimeType = "video/mp4",
                    creator = creator,
                    licenseId = "PEXELS-CONTENT-LICENSE",
                    licenseUrl = "https://www.pexels.com/license/",
                    attribution = "Video by $creator on Pexels",
                    restrictions = "Pexels Content License applies. Review current terms and depicted third-party rights.",
                    assetType = "Video",
                    width = selected["width"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                    height = selected["height"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                    durationMs = durationSec.coerceAtLeast(0L) * 1_000L,
                )
            }.getOrNull()
        }
    }
}

/**
 * Priority Pixabay provider for images and videos.
 * - Enforces 24-hour search caching per Pixabay API terms.
 * - Selects appropriately sized video renditions (720p-1080p, <= 50 MB) for 6 GB mobile devices.
 * - Populates video thumbnails, dimensions, duration, file size, and tags.
 */
class PixabayProvider(
    private val apiKey: () -> String?,
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName = "Pixabay"
    override val requiresApiKey = true
    override val isConfigured get() = !apiKey().isNullOrBlank()

    data class VideoRendition(
        val quality: String,
        val url: String,
        val width: Int,
        val height: Int,
        val sizeBytes: Long,
        val thumbnailUrl: String,
    )

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.ALL)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit, filter, 1)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val key = apiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: error("Pixabay API key is not configured")
        val safePage = page.coerceAtLeast(1)
        val cacheKey = if (safePage == 1) query else "$query#p$safePage"
        cache?.get(providerName, cacheKey, filter)?.let { return it }
        val count = limit.coerceIn(3, 20)
        val photos = if (filter == AssetMediaFilter.ALL || filter == AssetMediaFilter.IMAGE) {
            val photoRoot = jsonFetcher(buildImageSearchUrl(key, query, count, safePage))
            parsePhotosResponse(photoRoot, query)
        } else emptyList()
        val videos = if (filter == AssetMediaFilter.ALL || filter == AssetMediaFilter.VIDEO) {
            try {
                val videoRoot = jsonFetcher(buildVideoSearchUrl(key, query, count, safePage))
                parseVideosResponse(videoRoot, query)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AssetHttpException) {
                if (filter == AssetMediaFilter.VIDEO) throw error
                emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        } else emptyList()
        val combined = photos + videos
        cache?.put(providerName, cacheKey, combined, ttlMs = AssetSearchCache.PIXABAY_TTL_MS, filter = filter)
        return combined
    }

    internal fun buildImageSearchUrl(key: String, query: String, limit: Int, page: Int = 1): String =
        "https://pixabay.com/api/?key=${encode(key)}&q=${encode(query)}&per_page=${limit.coerceIn(3, 20)}&page=${page.coerceAtLeast(1)}&safesearch=true&image_type=photo"

    internal fun buildVideoSearchUrl(key: String, query: String, limit: Int, page: Int = 1): String =
        "https://pixabay.com/api/videos/?key=${encode(key)}&q=${encode(query)}&per_page=${limit.coerceIn(3, 20)}&page=${page.coerceAtLeast(1)}&safesearch=true"

    internal fun parsePhotosResponse(root: JsonElement, query: String): List<RemoteAssetResult> {
        val hits = (root as? JsonObject)?.get("hits")?.let { it as? JsonArray } ?: return emptyList()
        return hits.mapNotNull { raw ->
            runCatching {
                val item = raw as? JsonObject ?: return@runCatching null
                val url = item["largeImageURL"]?.jsonPrimitive?.contentOrNull
                    ?: item["webformatURL"]?.jsonPrimitive?.contentOrNull
                    ?: return@runCatching null
                if (!RasterImageFilter.isValidHttpsUrl(url)) return@runCatching null
                val creator = item["user"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val rawTags = item["tags"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val tagList = rawTags.split(',').map(String::trim).filter(String::isNotBlank)
                val preview = item["previewURL"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { RasterImageFilter.isValidHttpsUrl(it) } ?: url
                RemoteAssetResult(
                    id = "pixabay-image-${item["id"]?.jsonPrimitive?.contentOrNull ?: url}",
                    title = rawTags.takeIf { it.isNotBlank() } ?: query,
                    provider = providerName,
                    previewUrl = preview,
                    downloadUrl = url,
                    sourcePageUrl = item["pageURL"]?.jsonPrimitive?.contentOrNull ?: "https://pixabay.com/",
                    mimeType = "image/jpeg",
                    creator = creator,
                    licenseId = "PIXABAY-CONTENT-LICENSE",
                    licenseUrl = "https://pixabay.com/service/license-summary/",
                    attribution = if (creator.isNotBlank()) "Image by $creator via Pixabay" else "Pixabay",
                    restrictions = "Pixabay Content License applies. Do not redistribute unmodified content as standalone files; review current terms and third-party rights.",
                    tags = tagList,
                    width = item["imageWidth"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0)
                        ?: item["webformatWidth"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                    height = item["imageHeight"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0)
                        ?: item["webformatHeight"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
                    fileSizeBytes = item["imageSize"]?.jsonPrimitive?.longOrNull?.coerceAtLeast(0L) ?: 0L,
                )
            }.getOrNull()
        }
    }

    internal fun parseVideosResponse(root: JsonElement, query: String): List<RemoteAssetResult> {
        val hits = (root as? JsonObject)?.get("hits")?.let { it as? JsonArray } ?: return emptyList()
        return hits.mapNotNull { raw ->
            runCatching {
                val item = raw as? JsonObject ?: return@runCatching null
                val variants = item["videos"] as? JsonObject ?: return@runCatching null
                val selected = selectBestVideoRendition(variants) ?: return@runCatching null
                val creator = item["user"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val rawTags = item["tags"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val tagList = rawTags.split(',').map(String::trim).filter(String::isNotBlank)
                val durationSec = item["duration"]?.jsonPrimitive?.longOrNull?.coerceAtLeast(0L) ?: 0L
                RemoteAssetResult(
                    id = "pixabay-video-${item["id"]?.jsonPrimitive?.contentOrNull ?: selected.url}",
                    title = rawTags.takeIf { it.isNotBlank() } ?: query,
                    provider = providerName,
                    previewUrl = selected.thumbnailUrl,
                    downloadUrl = selected.url,
                    sourcePageUrl = item["pageURL"]?.jsonPrimitive?.contentOrNull ?: "https://pixabay.com/videos/",
                    mimeType = "video/mp4",
                    creator = creator,
                    licenseId = "PIXABAY-CONTENT-LICENSE",
                    licenseUrl = "https://pixabay.com/service/license-summary/",
                    attribution = if (creator.isNotBlank()) "Video by $creator via Pixabay" else "Pixabay",
                    restrictions = "Pixabay Content License applies. Do not redistribute clips as standalone files; review current terms.",
                    assetType = "Video",
                    tags = tagList,
                    width = selected.width,
                    height = selected.height,
                    durationMs = durationSec * 1_000L,
                    fileSizeBytes = selected.sizeBytes,
                )
            }.getOrNull()
        }
    }

    /**
     * Selects a mobile-friendly MP4 rendition: prefers 720p-1080p (`medium`/`large` <= 1920w, <= 50 MB),
     * falling back to `small`/`tiny` when larger renditions are unavailable or oversized.
     */
    internal fun selectBestVideoRendition(
        variants: JsonObject,
        maxWidth: Int = 1920,
        maxSizeBytes: Long = 50_000_000L,
    ): VideoRendition? {
        val order = listOf("medium", "large", "small", "tiny")
        val parsed = order.mapNotNull { quality ->
            val obj = variants[quality] as? JsonObject ?: return@mapNotNull null
            val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (url.isBlank() || !RasterImageFilter.isValidHttpsUrl(url)) return@mapNotNull null
            val width = obj["width"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0
            val height = obj["height"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0
            val size = obj["size"]?.jsonPrimitive?.longOrNull?.coerceAtLeast(0L) ?: 0L
            val thumb = obj["thumbnail"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }.orEmpty()
            VideoRendition(quality, url, width, height, size, thumb)
        }
        if (parsed.isEmpty()) return null
        val preferred = parsed.filter { r ->
            (r.width == 0 || r.width <= maxWidth) && (r.sizeBytes == 0L || r.sizeBytes <= maxSizeBytes)
        }
        val pool = preferred.ifEmpty { parsed }
        // Prefer 720p-1080p sweet spot (medium first, then large if within bounds, then small)
        return pool.firstOrNull { it.quality == "medium" && it.width >= 640 }
            ?: pool.firstOrNull { it.quality == "large" && it.width <= maxWidth }
            ?: pool.firstOrNull { it.quality == "medium" }
            ?: pool.firstOrNull { it.quality == "small" }
            ?: pool.first()
    }
}

/** Freesound search limited to CC0 recordings; downloads use the official token-authenticated endpoint. */
class FreesoundProvider(private val apiKey: () -> String?) : AssetProvider {
    override val providerName = "Freesound"
    override val requiresApiKey = true
    override val isConfigured get() = !apiKey().isNullOrBlank()

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val token = apiKey()?.takeIf { it.isNotBlank() } ?: error("Freesound API key is not configured")
        val fields = "id,name,username,license,previews,url,download,filesize"
        val url = "https://freesound.org/apiv2/search/text/?query=${encode(query)}" +
            "&fields=${encode(fields)}&page_size=${limit.coerceIn(1, 20)}&token=${encode(token)}"
        val items = (AssetHttpClient.getJsonObject(url)["results"] as? JsonArray).orEmpty()
        return items.mapNotNull { raw ->
            runCatching {
                val item = raw as? JsonObject ?: return@runCatching null
                val license = item["license"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (!license.contains("publicdomain/zero", ignoreCase = true) &&
                    !license.contains("creativecommons.org/publicdomain/zero", ignoreCase = true)
                ) return@runCatching null
                val id = item["id"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                val downloadBase = item["download"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                val download = if (downloadBase.contains("?")) "$downloadBase&token=${encode(token)}"
                    else "$downloadBase?token=${encode(token)}"
                val previews = item["previews"] as? JsonObject
                val preview = previews?.get("preview-hq-mp3")?.jsonPrimitive?.contentOrNull.orEmpty()
                val creator = item["username"]?.jsonPrimitive?.contentOrNull.orEmpty()
                RemoteAssetResult(
                    id = "freesound-$id",
                    title = item["name"]?.jsonPrimitive?.contentOrNull ?: "Freesound recording",
                    provider = providerName,
                    previewUrl = preview,
                    downloadUrl = download,
                    sourcePageUrl = "https://freesound.org/people/${encode(creator)}/sounds/$id/",
                    mimeType = "audio/mpeg",
                    creator = creator,
                    licenseId = "CC0-1.0",
                    licenseUrl = "https://creativecommons.org/publicdomain/zero/1.0/",
                    attribution = "Freesound recording by $creator (CC0)",
                    restrictions = "Filtered to Freesound items whose API licence URL identifies CC0/public-domain dedication. Confirm the source page and any identifiable third-party material before publication.",
                    assetType = "Audio",
                )
            }.getOrNull()
        }
    }
}

/**
 * Internet Archive open-licence video adapter (Public Domain & Creative Commons MP4 clips).
 * Works completely free with zero API keys across science, nature, history, and general topics.
 */
class InternetArchiveVideoProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName: String = "Internet Archive Video"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.VIDEO)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit, filter, 1)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank()) { "Search query cannot be blank" }
        if (filter == AssetMediaFilter.IMAGE || filter == AssetMediaFilter.AUDIO) return emptyList()
        val safePage = page.coerceAtLeast(1)
        val cacheKey = if (safePage == 1) query else "$query#p$safePage"
        cache?.get(providerName, cacheKey, AssetMediaFilter.VIDEO)?.let { return it.take(limit.coerceIn(1, 10)) }
        val maxItems = limit.coerceIn(1, 6)
        val searchRoot = jsonFetcher(buildSearchUrl(query, maxItems, safePage))
        val docs = (searchRoot as? JsonObject)
            ?.get("response")?.let { it as? JsonObject }
            ?.get("docs")?.let { it as? JsonArray }
            ?: return emptyList()
        val results = mutableListOf<RemoteAssetResult>()
        for (docElem in docs.take(maxItems)) {
            val doc = docElem as? JsonObject ?: continue
            val identifier = doc["identifier"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (identifier.isBlank()) continue
            val title = doc["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { identifier }
            val creator = when (val c = doc["creator"]) {
                is JsonArray -> c.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }.joinToString(", ")
                else -> c?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            }
            val rawLicenseUrl = doc["licenseurl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val normalizedLicense = normalizeArchiveLicense(rawLicenseUrl)
            val description = when (val d = doc["description"]) {
                is JsonArray -> d.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }.joinToString(" ")
                else -> d?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            }.let { stripHtml(it).take(320) }

            val filesRoot = try {
                jsonFetcher(buildFilesUrl(identifier))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            val selectedMp4 = selectBestArchiveMp4(filesRoot) ?: continue
            val encodedFile = selectedMp4.name.split('/').joinToString("/") { encode(it).replace("+", "%20") }
            val downloadUrl = "https://archive.org/download/${encode(identifier)}/$encodedFile"
            if (!RasterImageFilter.isValidHttpsUrl(downloadUrl)) continue
            results += RemoteAssetResult(
                id = identifier,
                title = title,
                provider = providerName,
                previewUrl = "https://archive.org/services/img/${encode(identifier)}",
                downloadUrl = downloadUrl,
                sourcePageUrl = "https://archive.org/details/${encode(identifier)}",
                mimeType = "video/mp4",
                creator = creator,
                licenseId = normalizedLicense,
                licenseUrl = rawLicenseUrl,
                attribution = listOf(creator, "Internet Archive").filter(String::isNotBlank).joinToString(" · "),
                restrictions = if (normalizedLicense.contains("NC") || normalizedLicense.contains("ND")) {
                    "Verify Internet Archive Creative Commons restrictions before commercial or derivative reuse."
                } else {
                    "Open-licence video from Internet Archive. Retain creator attribution where required."
                },
                assetType = "Video",
                width = selectedMp4.width,
                height = selectedMp4.height,
                durationMs = selectedMp4.durationMs,
                fileSizeBytes = selectedMp4.sizeBytes,
                description = description,
            )
        }
        cache?.put(providerName, cacheKey, results, filter = AssetMediaFilter.VIDEO)
        return results
    }

    internal fun buildSearchUrl(query: String, limit: Int, page: Int = 1): String {
        val fullQuery = "($query) AND mediatype:movies AND (licenseurl:*creativecommons* OR licenseurl:*publicdomain*)"
        return "https://archive.org/advancedsearch.php?q=${encode(fullQuery)}" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=licenseurl&fl[]=description" +
            "&rows=${limit.coerceIn(1, 10)}&page=${page.coerceAtLeast(1)}&output=json"
    }

    internal fun buildFilesUrl(identifier: String): String =
        "https://archive.org/metadata/${encode(identifier)}/files"

    internal data class ArchiveVideoFile(
        val name: String,
        val sizeBytes: Long,
        val width: Int,
        val height: Int,
        val durationMs: Long,
    )

    internal fun selectBestArchiveMp4(filesRoot: JsonElement, maxBytes: Long = 45_000_000L): ArchiveVideoFile? {
        val array = (filesRoot as? JsonObject)?.get("result")?.let { it as? JsonArray }
            ?: (filesRoot as? JsonArray)
            ?: return null
        val candidates = array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!name.lowercase().endsWith(".mp4")) return@mapNotNull null
            val size = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?: obj["size"]?.jsonPrimitive?.longOrNull
                ?: 0L
            if (size <= 0L || size > maxBytes) return@mapNotNull null
            val width = obj["width"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: obj["width"]?.jsonPrimitive?.intOrNull
                ?: 0
            val height = obj["height"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: obj["height"]?.jsonPrimitive?.intOrNull
                ?: 0
            val durationMs = parseArchiveDurationMs(obj["length"]?.jsonPrimitive?.contentOrNull)
            ArchiveVideoFile(name, size, width, height, durationMs)
        }
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(
            compareByDescending<ArchiveVideoFile> { !it.name.lowercase().contains("_512kb") }
                .thenByDescending { it.width in 640..1920 }
                .thenBy { it.sizeBytes },
        ).first()
    }

    internal fun parseArchiveDurationMs(raw: String?): Long {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return 0L
        text.toDoubleOrNull()?.let { return (it.coerceAtLeast(0.0) * 1000.0).toLong() }
        val parts = text.split(':').mapNotNull { it.toDoubleOrNull() }
        val seconds = when (parts.size) {
            2 -> parts[0] * 60.0 + parts[1]
            3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
            else -> 0.0
        }
        return (seconds.coerceAtLeast(0.0) * 1000.0).toLong()
    }

    internal fun normalizeArchiveLicense(licenseUrl: String): String {
        val lower = licenseUrl.lowercase().trim()
        return when {
            lower.contains("publicdomain/zero") || lower.contains("/cc0") -> "CC0-1.0"
            lower.contains("publicdomain/mark") || lower.contains("publicdomain") -> "PUBLIC-DOMAIN"
            lower.contains("/by-nc-nd") -> "CC-BY-NC-ND"
            lower.contains("/by-nc-sa") -> "CC-BY-NC-SA"
            lower.contains("/by-nc") -> "CC-BY-NC"
            lower.contains("/by-nd") -> "CC-BY-ND"
            lower.contains("/by-sa") -> "CC-BY-SA-4.0"
            lower.contains("/by/") -> "CC-BY-4.0"
            lower.isBlank() -> "UNKNOWN"
            else -> licenseUrl
        }
    }
}

/**
 * Openverse Audio adapter — free, zero-API-key Creative Commons & CC0 background music and sound effects.
 */
class OpenverseAudioProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName: String = "Openverse Audio"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.AUDIO)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit, filter, 1)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank()) { "Search query cannot be blank" }
        if (filter == AssetMediaFilter.IMAGE || filter == AssetMediaFilter.VIDEO) return emptyList()
        val safePage = page.coerceAtLeast(1)
        val cacheKey = if (safePage == 1) query else "$query#p$safePage"
        cache?.get(providerName, cacheKey, AssetMediaFilter.AUDIO)?.let { return it.take(limit.coerceIn(1, 20)) }
        val root = jsonFetcher(buildSearchUrl(query, limit, safePage))
        val results = parseResponse(root)
        cache?.put(providerName, cacheKey, results, filter = AssetMediaFilter.AUDIO)
        return results
    }

    internal fun buildSearchUrl(query: String, limit: Int, page: Int = 1): String =
        "https://api.openverse.org/v1/audio/?q=${encode(query)}&license_type=commercial,modification&page_size=${limit.coerceIn(1, 20)}&page=${page.coerceAtLeast(1)}&filter_dead=true"

    internal fun parseResponse(root: JsonElement): List<RemoteAssetResult> {
        val items = (root as? JsonObject)?.get("results")?.let { it as? JsonArray } ?: return emptyList()
        return items.mapNotNull { elem ->
            runCatching {
                val obj = elem as? JsonObject ?: return@runCatching null
                val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (!RasterImageFilter.isValidHttpsUrl(url)) return@runCatching null
                val filetype = obj["filetype"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                val mime = when (filetype) {
                    "mp3", "mpeg" -> "audio/mpeg"
                    "wav" -> "audio/wav"
                    "ogg", "oga" -> "audio/ogg"
                    "m4a", "mp4" -> "audio/mp4"
                    "flac" -> "audio/flac"
                    else -> if (url.lowercase().endsWith(".mp3")) "audio/mpeg" else "audio/mpeg"
                }
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { url }
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Openverse audio" }
                val creator = obj["creator"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val license = obj["license"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
                val version = obj["license_version"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val licenseId = listOf(license, version).filter(String::isNotBlank).joinToString("-").ifBlank { "UNKNOWN" }
                val licenseUrl = obj["license_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val sourcePage = obj["foreign_landing_url"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }
                    ?: "https://openverse.org/audio/${encode(id)}"
                val thumb = obj["thumbnail"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { RasterImageFilter.isValidHttpsUrl(it) }.orEmpty()
                val durationMs = obj["duration"]?.jsonPrimitive?.longOrNull?.coerceAtLeast(0L) ?: 0L
                val tags = (obj["tags"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim() }
                    .take(10)
                RemoteAssetResult(
                    id = id,
                    title = title,
                    provider = providerName,
                    previewUrl = thumb,
                    downloadUrl = url,
                    sourcePageUrl = sourcePage,
                    mimeType = mime,
                    creator = creator,
                    licenseId = licenseId,
                    licenseUrl = licenseUrl,
                    attribution = listOf(creator, "Openverse Audio").filter(String::isNotBlank).joinToString(" · "),
                    restrictions = "Verify Creative Commons attribution/share-alike requirements before publishing.",
                    assetType = "Audio",
                    durationMs = durationMs,
                    tags = tags,
                )
            }.getOrNull()
        }
    }
}

/**
 * Internet Archive open-licence Audio adapter — Public Domain & Creative Commons music and SFX (zero API key).
 */
class InternetArchiveAudioProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName: String = "Internet Archive Audio"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.AUDIO)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit, filter, 1)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank()) { "Search query cannot be blank" }
        if (filter == AssetMediaFilter.IMAGE || filter == AssetMediaFilter.VIDEO) return emptyList()
        val safePage = page.coerceAtLeast(1)
        val cacheKey = if (safePage == 1) query else "$query#p$safePage"
        cache?.get(providerName, cacheKey, AssetMediaFilter.AUDIO)?.let { return it.take(limit.coerceIn(1, 10)) }
        val maxItems = limit.coerceIn(1, 6)
        val searchRoot = jsonFetcher(buildSearchUrl(query, maxItems, safePage))
        val docs = (searchRoot as? JsonObject)
            ?.get("response")?.let { it as? JsonObject }
            ?.get("docs")?.let { it as? JsonArray }
            ?: return emptyList()
        val results = mutableListOf<RemoteAssetResult>()
        val iaVideoHelper = InternetArchiveVideoProvider()
        for (docElem in docs.take(maxItems)) {
            val doc = docElem as? JsonObject ?: continue
            val identifier = doc["identifier"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (identifier.isBlank()) continue
            val title = doc["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { identifier }
            val creator = when (val c = doc["creator"]) {
                is JsonArray -> c.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }.joinToString(", ")
                else -> c?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            }
            val rawLicenseUrl = doc["licenseurl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val normalizedLicense = iaVideoHelper.normalizeArchiveLicense(rawLicenseUrl)
            val filesRoot = try {
                jsonFetcher("https://archive.org/metadata/${encode(identifier)}/files")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            val selectedAudio = selectBestArchiveAudio(filesRoot, iaVideoHelper) ?: continue
            val encodedFile = selectedAudio.name.split('/').joinToString("/") { encode(it).replace("+", "%20") }
            val downloadUrl = "https://archive.org/download/${encode(identifier)}/$encodedFile"
            if (!RasterImageFilter.isValidHttpsUrl(downloadUrl)) continue
            results += RemoteAssetResult(
                id = "ia-aud-$identifier",
                title = title,
                provider = providerName,
                previewUrl = "https://archive.org/services/img/${encode(identifier)}",
                downloadUrl = downloadUrl,
                sourcePageUrl = "https://archive.org/details/${encode(identifier)}",
                mimeType = selectedAudio.mimeType,
                creator = creator,
                licenseId = normalizedLicense,
                licenseUrl = rawLicenseUrl,
                attribution = listOf(creator, "Internet Archive Audio").filter(String::isNotBlank).joinToString(" · "),
                restrictions = "Open-licence audio from Internet Archive. Retain creator attribution where required.",
                assetType = "Audio",
                durationMs = selectedAudio.durationMs,
                fileSizeBytes = selectedAudio.sizeBytes,
            )
        }
        cache?.put(providerName, cacheKey, results, filter = AssetMediaFilter.AUDIO)
        return results
    }

    internal fun buildSearchUrl(query: String, limit: Int, page: Int = 1): String {
        val fullQuery = "($query) AND mediatype:audio AND (licenseurl:*creativecommons* OR licenseurl:*publicdomain*)"
        return "https://archive.org/advancedsearch.php?q=${encode(fullQuery)}" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=licenseurl" +
            "&rows=${limit.coerceIn(1, 10)}&page=${page.coerceAtLeast(1)}&output=json"
    }

    internal data class ArchiveAudioFile(
        val name: String,
        val mimeType: String,
        val sizeBytes: Long,
        val durationMs: Long,
    )

    internal fun selectBestArchiveAudio(
        filesRoot: JsonElement,
        helper: InternetArchiveVideoProvider,
        maxBytes: Long = 25_000_000L,
    ): ArchiveAudioFile? {
        val array = (filesRoot as? JsonObject)?.get("result")?.let { it as? JsonArray }
            ?: (filesRoot as? JsonArray)
            ?: return null
        val candidates = array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val lower = name.lowercase()
            val mime = when {
                lower.endsWith(".mp3") -> "audio/mpeg"
                lower.endsWith(".m4a") -> "audio/mp4"
                lower.endsWith(".ogg") -> "audio/ogg"
                else -> return@mapNotNull null
            }
            val size = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?: obj["size"]?.jsonPrimitive?.longOrNull
                ?: 0L
            if (size <= 0L || size > maxBytes) return@mapNotNull null
            val durationMs = helper.parseArchiveDurationMs(obj["length"]?.jsonPrimitive?.contentOrNull)
            ArchiveAudioFile(name, mime, size, durationMs)
        }
        return candidates.sortedWith(
            compareByDescending<ArchiveAudioFile> { it.mimeType == "audio/mpeg" }
                .thenBy { it.sizeBytes },
        ).firstOrNull()
    }
}

/**
 * iNaturalist Open Photos adapter — free, zero-API-key CC0/CC-BY nature, wildlife, plant, and science photos.
 */
class INaturalistProvider(
    private val cache: AssetSearchCache? = null,
    private val jsonFetcher: suspend (String) -> JsonElement = { url -> AssetHttpClient.getJsonElement(url) },
) : AssetProvider {
    override val providerName: String = "iNaturalist Open Photos"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> =
        search(query, limit, AssetMediaFilter.IMAGE)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
    ): List<RemoteAssetResult> = search(query, limit, filter, 1)

    override suspend fun search(
        query: String,
        limit: Int,
        filter: AssetMediaFilter,
        page: Int,
    ): List<RemoteAssetResult> {
        require(query.isNotBlank()) { "Search query cannot be blank" }
        if (filter == AssetMediaFilter.VIDEO || filter == AssetMediaFilter.AUDIO) return emptyList()
        val safePage = page.coerceAtLeast(1)
        val cacheKey = if (safePage == 1) query else "$query#p$safePage"
        cache?.get(providerName, cacheKey, AssetMediaFilter.IMAGE)?.let { return it.take(limit.coerceIn(1, 20)) }
        val root = jsonFetcher(buildSearchUrl(query, limit, safePage))
        val results = parseResponse(root)
        cache?.put(providerName, cacheKey, results, filter = AssetMediaFilter.IMAGE)
        return results
    }

    internal fun buildSearchUrl(query: String, limit: Int, page: Int = 1): String =
        "https://api.inaturalist.org/v1/observations?q=${encode(query)}&photos=true&photo_license=cc0,cc-by,cc-by-sa&per_page=${limit.coerceIn(1, 20)}&page=${page.coerceAtLeast(1)}"

    internal fun parseResponse(root: JsonElement): List<RemoteAssetResult> {
        val items = (root as? JsonObject)?.get("results")?.let { it as? JsonArray } ?: return emptyList()
        return items.mapNotNull { elem ->
            runCatching {
                val obs = elem as? JsonObject ?: return@runCatching null
                val obsId = obs["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val photo = (obs["photos"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@runCatching null
                val rawUrl = photo["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (rawUrl.isBlank()) return@runCatching null
                val largeUrl = rawUrl.replace("/square.", "/large.").replace("/small.", "/large.")
                if (!RasterImageFilter.isValidHttpsUrl(largeUrl)) return@runCatching null
                if (!RasterImageFilter.isSupportedRasterImage("image/jpeg", largeUrl)) return@runCatching null
                val licenseCode = photo["license_code"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                val licenseId = when (licenseCode) {
                    "cc0" -> "CC0-1.0"
                    "cc-by" -> "CC-BY-4.0"
                    "cc-by-sa" -> "CC-BY-SA-4.0"
                    else -> return@runCatching null
                }
                val taxon = obs["taxon"] as? JsonObject
                val title = taxon?.get("preferred_common_name")?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: taxon?.get("name")?.jsonPrimitive?.contentOrNull?.trim()
                    ?: obs["species_guess"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: "iNaturalist observation"
                val creator = (obs["user"] as? JsonObject)?.get("login")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val dims = photo["original_dimensions"] as? JsonObject
                val width = dims?.get("width")?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0
                val height = dims?.get("height")?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0
                RemoteAssetResult(
                    id = "inat-$obsId",
                    title = title,
                    provider = providerName,
                    previewUrl = rawUrl.replace("/square.", "/medium."),
                    downloadUrl = largeUrl,
                    sourcePageUrl = "https://www.inaturalist.org/observations/$obsId",
                    mimeType = "image/jpeg",
                    creator = creator,
                    licenseId = licenseId,
                    attribution = listOf(creator, "iNaturalist").filter(String::isNotBlank).joinToString(" · "),
                    restrictions = "Open-licence nature photo from iNaturalist ($licenseId).",
                    assetType = "Image",
                    width = width,
                    height = height,
                )
            }.getOrNull()
        }
    }
}

/** Registry for official stock APIs and open asset catalogues. */
object AssetProviderCatalog {
    @Volatile private var appContext: android.content.Context? = null
    @Volatile private var searchCache: AssetSearchCache? = null

    fun configure(context: android.content.Context) {
        val app = context.applicationContext
        appContext = app
        searchCache = AssetSearchCache(File(app.cacheDir, "asset_search_cache.json"))
    }

    fun saveApiKey(provider: String, value: String) {
        val context = requireNotNull(appContext) { "Provider catalogue is not configured" }
        AssetApiKeyStore(context).put(provider, value)
    }

    private fun apiKey(provider: String): String? = appContext?.let { AssetApiKeyStore(it).get(provider) }

    val providers: List<AssetProvider>
        get() {
            val cache = searchCache
            return listOf(
                PixabayProvider({ apiKey("Pixabay") }, cache = cache),
                PexelsProvider({ apiKey("Pexels") }, cache = cache),
                InternetArchiveVideoProvider(cache = cache),
                OpenverseAudioProvider(cache = cache),
                InternetArchiveAudioProvider(cache = cache),
                INaturalistProvider(cache = cache),
                WikimediaCommonsProvider(cache = cache),
                OpenverseImagesProvider(cache = cache),
                NasaImagesProvider(cache = cache),
                MetropolitanMuseumProvider(cache = cache),
                ArtInstituteProvider(cache = cache),
                ClevelandMuseumProvider(cache = cache),
                LibraryOfCongressProvider(),
                FreesoundProvider { apiKey("Freesound") },
                PolyHavenProvider(),
            )
        }
}

/**
 * Poly Haven's public API supplies CC0 HDRIs, PBR texture sets and 3D models.
 * Its API requires a distinctive User-Agent and a visible Powered by Poly Haven credit.
 */
class PolyHavenProvider : AssetProvider {
    override val providerName = "Poly Haven"

    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val terms = query.lowercase().split(Regex("\\s+")).filter(String::isNotBlank)
        val types = listOf("hdris", "textures", "models")
        val results = mutableListOf<RemoteAssetResult>()
        val ua = "StudioAndroid/0.1 (+https://github.com/Sarim4151/Studio; Poly Haven API)"
        for (type in types) {
            val catalogue = AssetHttpClient.getJsonObject("https://api.polyhaven.com/assets?type=$type", userAgent = ua)
            val matches = catalogue.entries.mapNotNull { (id, raw) ->
                val item = raw as? JsonObject ?: return@mapNotNull null
                val name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val description = item["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val category = item["category"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val tags = (item["tags"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.joinToString(" ").orEmpty()
                val haystack = "$id $name $description $category $tags".lowercase()
                if (terms.all(haystack::contains)) id to item else null
            }.take(limit.coerceIn(1, 12))

            for ((id, item) in matches) {
                val files = runCatching { AssetHttpClient.getJsonObject("https://api.polyhaven.com/files/$id", userAgent = ua) }.getOrNull()
                    ?: continue
                val file = selectBestPolyHavenFile(files, type) ?: continue
                val authors = (item["authors"] as? JsonObject)?.keys?.joinToString(", ").orEmpty()
                val preview = item["thumbnail_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val title = item["name"]?.jsonPrimitive?.contentOrNull ?: id
                val assetKind = when (type) {
                    "hdris" -> "HDRI"
                    "textures" -> "PBR texture set"
                    else -> "3D model"
                }
                results += RemoteAssetResult(
                    id = id,
                    title = title,
                    provider = providerName,
                    previewUrl = preview,
                    downloadUrl = file.first,
                    sourcePageUrl = "https://polyhaven.com/a/$id",
                    mimeType = file.second,
                    creator = authors,
                    licenseId = "CC0-1.0",
                    licenseUrl = "https://creativecommons.org/publicdomain/zero/1.0/",
                    attribution = "Poly Haven (CC0 asset)",
                    restrictions = "Asset is CC0. Studio uses the live Poly Haven API; the app must visibly credit 'Powered by Poly Haven'. Downloaded archives/models can be large.",
                    assetType = assetKind,
                )
            }
        }
        return results
    }
}

private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

private fun stripHtml(value: String): String =
    value.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

private fun selectBestPolyHavenFile(root: JsonObject, type: String): Pair<String, String>? {
    data class Candidate(val url: String, val mime: String, val path: String)
    val candidates = mutableListOf<Candidate>()
    fun visit(element: JsonElement, path: String) {
        when (element) {
            is JsonObject -> {
                val url = element["url"]?.jsonPrimitive?.contentOrNull
                if (url != null && url.startsWith("https://")) {
                    val lower = "$path $url".lowercase()
                    val mime = when {
                        lower.contains(".zip") -> "application/zip"
                        lower.contains(".glb") -> "model/gltf-binary"
                        lower.contains(".gltf") -> "model/gltf+json"
                        lower.contains(".hdr") -> "image/vnd.radiance"
                        lower.contains(".exr") -> "image/x-exr"
                        lower.contains(".jpg") || lower.contains(".jpeg") -> "image/jpeg"
                        lower.contains(".png") -> "image/png"
                        lower.contains(".blend") -> "application/x-blender"
                        else -> "application/octet-stream"
                    }
                    candidates += Candidate(url, mime, lower)
                }
                element.forEach { (key, value) -> visit(value, "$path/$key") }
            }
            is JsonArray -> element.forEachIndexed { index, value -> visit(value, "$path/$index") }
            else -> Unit
        }
    }
    visit(root, "")
    if (candidates.isEmpty()) return null

    val preferred = when (type) {
        "hdris" -> candidates.filter { it.mime == "image/vnd.radiance" || it.mime == "image/x-exr" }
            .sortedBy { resolutionRank(it.path) }
        "textures" -> candidates.filter { it.mime == "application/zip" }
            .sortedBy { resolutionRank(it.path) }
        else -> candidates.filter { it.mime == "model/gltf-binary" || it.mime == "model/gltf+json" || it.mime == "application/x-blender" }
            .sortedBy { modelFormatRank(it.mime) }
    }
    val selected = preferred.firstOrNull() ?: candidates
        .filter { it.mime.startsWith("image/") || it.mime == "application/zip" }
        .minByOrNull { resolutionRank(it.path) }
        ?: return null
    return selected.url to selected.mime
}

private fun resolutionRank(path: String): Int {
    val match = Regex("(1k|2k|4k|8k|16k|24k)").find(path)?.value ?: return 99
    return when (match) { "2k" -> 0; "4k" -> 1; "1k" -> 2; "8k" -> 3; "16k" -> 4; else -> 5 }
}

private fun modelFormatRank(mime: String): Int = when (mime) {
    "model/gltf-binary" -> 0
    "model/gltf+json" -> 1
    "application/x-blender" -> 2
    else -> 9
}
