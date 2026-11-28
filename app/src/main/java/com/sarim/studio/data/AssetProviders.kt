package com.sarim.studio.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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
                val center = data["center"]?.jsonPrimitive?.content.orEmpty()
                RemoteAssetResult(
                    id = id,
                    title = title,
                    provider = providerName,
                    previewUrl = preview,
                    downloadUrl = originalUrl,
                    sourcePageUrl = "https://images.nasa.gov/details/$id",
                    mimeType = "image/*",
                    creator = center,
                    licenseId = "NASA-MEDIA-TERMS-REVIEW",
                    licenseUrl = "https://www.nasa.gov/nasa-brand-center/images-and-media/",
                    attribution = "NASA / $center",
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


/** Openverse aggregates openly licensed images from many catalogues. Licence remains item-specific. */
class OpenverseImagesProvider : AssetProvider {
    override val providerName = "Openverse"
    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val url = "https://api.openverse.org/v1/images/?q=${encode(query)}&page_size=${limit.coerceIn(1,20)}&filter_dead=true"
        val items = getJsonObject(url)["results"]?.jsonArray ?: JsonArray(emptyList())
        return items.mapNotNull { raw ->
            runCatching {
                val item = raw.jsonObject
                val original = item["url"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                val page = item["foreign_landing_url"]?.jsonPrimitive?.contentOrNull ?: original
                val title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Untitled image" }
                val creator = item["creator"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val license = item["license"]?.jsonPrimitive?.contentOrNull.orEmpty()
                RemoteAssetResult(
                    id = item["id"]?.jsonPrimitive?.contentOrNull ?: original,
                    title = title,
                    provider = providerName,
                    previewUrl = item["thumbnail"]?.jsonPrimitive?.contentOrNull ?: original,
                    downloadUrl = original,
                    sourcePageUrl = page,
                    mimeType = item["filetype"]?.jsonPrimitive?.contentOrNull?.let { "image/$it" } ?: "image/*",
                    creator = creator,
                    licenseId = if (license.isBlank()) "UNKNOWN" else license.uppercase(),
                    licenseUrl = item["license_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    attribution = item["attribution"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    restrictions = "Openverse aggregates third-party works. Check the exact licence version, attribution and any non-commercial/share-alike conditions before use.",
                )
            }.getOrNull()
        }
    }
}

/** Art Institute of Chicago: search explicitly filters to public-domain works. */
class ArtInstituteProvider : AssetProvider {
    override val providerName = "Art Institute of Chicago"
    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val url = "https://api.artic.edu/api/v1/artworks/search?query[term][is_public_domain]=true&query[bool][must][0][match][title]=${encode(query)}&limit=${limit.coerceIn(1,20)}&fields=id,title,image_id,artist_title,is_public_domain,date_display"
        val items = getJsonObject(url)["data"]?.jsonArray ?: JsonArray(emptyList())
        return items.mapNotNull { raw ->
            val item = raw.jsonObject
            val imageId = item["image_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val id = item["id"]?.jsonPrimitive?.contentOrNull ?: imageId
            val image = "https://www.artic.edu/iiif/2/$imageId/full/2000,/0/default.jpg"
            RemoteAssetResult(
                id = id.toString(), title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                provider = providerName, previewUrl = "https://www.artic.edu/iiif/2/$imageId/full/400,/0/default.jpg",
                downloadUrl = image, sourcePageUrl = "https://www.artic.edu/artworks/$id",
                mimeType = "image/jpeg", creator = item["artist_title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                licenseId = "CC0-1.0", licenseUrl = "https://creativecommons.org/publicdomain/zero/1.0/",
                attribution = "Art Institute of Chicago",
                restrictions = "API result is filtered to public-domain artworks. Observe the museum's API image-request guidance and any third-party rights.",
            )
        }
    }
}

/** The Met's current paginated v1.1 API; only records marked public domain are returned. */
class MetropolitanMuseumProvider : AssetProvider {
    override val providerName = "The Metropolitan Museum of Art"
    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val count = limit.coerceIn(1,12)
        val searchUrl = "https://collectionapi.metmuseum.org/public/collection/v1.1/search?q=${encode(query)}&hasImages=true&isPublicDomain=true&limit=$count"
        val ids = getJsonObject(searchUrl)["objectIDs"]?.jsonArray ?: JsonArray(emptyList())
        val output = mutableListOf<RemoteAssetResult>()
        for (idElement in ids.take(count)) {
            val id = idElement.jsonPrimitive.content
            val item = runCatching {
                getJsonObject("https://collectionapi.metmuseum.org/public/collection/v1/objects/$id")
            }.getOrNull() ?: continue
            val isPublicDomain = item["isPublicDomain"]?.jsonPrimitive?.booleanOrNull == true
            val image = item["primaryImage"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (!isPublicDomain || image.isBlank()) continue
            output += RemoteAssetResult(
                id = id, title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                provider = providerName,
                previewUrl = item["primaryImageSmall"]?.jsonPrimitive?.contentOrNull?.ifBlank { image } ?: image,
                downloadUrl = image,
                sourcePageUrl = item["objectURL"]?.jsonPrimitive?.contentOrNull ?: "https://www.metmuseum.org/art/collection/search/$id",
                mimeType = "image/jpeg",
                creator = item["artistDisplayName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                licenseId = "CC0-1.0", licenseUrl = "https://creativecommons.org/publicdomain/zero/1.0/",
                attribution = "The Metropolitan Museum of Art",
                restrictions = "Filtered to isPublicDomain=true. Respect any separately stated trademarks, privacy or third-party rights.",
            )
        }
        return output
    }
}

/** Cleveland Museum of Art: cc0=1 ensures downloadable image assets are CC0-designated. */
class ClevelandMuseumProvider : AssetProvider {
    override val providerName = "Cleveland Museum of Art"
    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val url = "https://openaccess-api.clevelandart.org/api/artworks/?q=${encode(query)}&cc0=1&has_image=1&limit=${limit.coerceIn(1,30)}"
        val items = getJsonObject(url)["data"]?.jsonArray ?: JsonArray(emptyList())
        return items.mapNotNull { raw ->
            val item = raw.jsonObject
            val images = item["images"]?.jsonObject ?: return@mapNotNull null
            val web = images["web"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            val print = images["print"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            val full = images["full"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            val best = full ?: print ?: web ?: return@mapNotNull null
            val id = item["id"]?.jsonPrimitive?.contentOrNull ?: best
            RemoteAssetResult(
                id = id.toString(), title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                provider = providerName, previewUrl = web ?: print ?: best, downloadUrl = best,
                sourcePageUrl = item["url"]?.jsonPrimitive?.contentOrNull ?: "https://www.clevelandart.org/art/$id",
                mimeType = "image/jpeg",
                creator = item["creators"]?.jsonArray?.firstOrNull()?.jsonObject?.get("description")?.jsonPrimitive?.contentOrNull.orEmpty(),
                licenseId = "CC0-1.0", licenseUrl = "https://creativecommons.org/publicdomain/zero/1.0/",
                attribution = "Cleveland Museum of Art",
                restrictions = "API query is filtered to CC0-designated image records. Full-resolution originals can be large; use the print version if storage or bandwidth is limited.",
            )
        }
    }
}

/** Library of Congress public JSON API; rights statements are preserved as supplied. */
class LibraryOfCongressProvider : AssetProvider {
    override val providerName = "Library of Congress"
    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val url = "https://www.loc.gov/photos/?q=${encode(query)}&fo=json&c=${limit.coerceIn(1,30)}"
        val items = getJsonObject(url)["results"]?.jsonArray ?: JsonArray(emptyList())
        return items.mapNotNull { raw ->
            val item = raw.jsonObject
            val image = item["image_url"]?.jsonArray?.lastOrNull()?.jsonPrimitive?.contentOrNull
                ?: item["image_url"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val page = item["id"]?.jsonPrimitive?.contentOrNull ?: image
            val rights = item["rights"]?.jsonArray?.joinToString("; ") { it.jsonPrimitive.content } ?: "RIGHTS-REVIEW-REQUIRED"
            RemoteAssetResult(
                id = page, title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                provider = providerName, previewUrl = item["image_url"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull ?: image,
                downloadUrl = image, sourcePageUrl = page, mimeType = "image/*",
                creator = item["contributor"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull.orEmpty(),
                licenseId = rights, licenseUrl = item["rights_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                attribution = item["contributor"]?.jsonArray?.joinToString("; ") { it.jsonPrimitive.content }.orEmpty(),
                restrictions = "Library of Congress records have item-specific rights. Read the rights statement on the item page before reuse.",
            )
        }
    }
}

/** Central registry. New provider adapters can be added without changing the downloader. */
object AssetProviderCatalog {
    val providers: List<AssetProvider> = listOf(
        WikimediaCommonsProvider(),
        OpenverseImagesProvider(),
        NasaImagesProvider(),
        LibraryOfCongressProvider(),
        ArtInstituteProvider(),
        MetropolitanMuseumProvider(),
        ClevelandMuseumProvider(),
    )
}
