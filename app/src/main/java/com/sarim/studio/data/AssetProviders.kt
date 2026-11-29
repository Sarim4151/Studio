package com.sarim.studio.data

import kotlinx.coroutines.CancellationException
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
    val assetType: String = "Image",
)

interface AssetProvider {
    val providerName: String
    val requiresApiKey: Boolean get() = false
    val isConfigured: Boolean get() = true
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

private suspend fun getJsonObject(
    url: String,
    userAgent: String = "StudioAndroid/0.1 (asset discovery)",
    headers: Map<String, String> = emptyMap(),
): JsonObject = withContext(Dispatchers.IO) {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 12_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("User-Agent", userAgent)
        connection.setRequestProperty("Accept", "application/json")
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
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


class PexelsProvider(private val apiKey: () -> String?) : AssetProvider {
    override val providerName = "Pexels"
    override val requiresApiKey = true
    override val isConfigured get() = !apiKey().isNullOrBlank()
    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val key = apiKey()?.takeIf { it.isNotBlank() } ?: error("Pexels API key is not configured")
        val headers = mapOf("Authorization" to key)
        val count = limit.coerceIn(1, 12)
        val photos = getJsonObject("https://api.pexels.com/v1/search?query=${encode(query)}&per_page=$count", headers = headers)
            ["photos"]?.jsonArray.orEmpty().mapNotNull { raw ->
                runCatching {
                    val item = raw.jsonObject
                    val src = item["src"]?.jsonObject ?: return@runCatching null
                    val url = src["large"]?.jsonPrimitive?.contentOrNull ?: src["original"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                    val creator = item["photographer"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    RemoteAssetResult(
                        id = "pexels-photo-${item["id"]?.jsonPrimitive?.contentOrNull ?: url}",
                        title = item["alt"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: query,
                        provider = providerName, previewUrl = src["medium"]?.jsonPrimitive?.contentOrNull ?: url,
                        downloadUrl = url, sourcePageUrl = item["url"]?.jsonPrimitive?.contentOrNull ?: "https://www.pexels.com/",
                        mimeType = "image/jpeg", creator = creator, licenseId = "PEXELS-CONTENT-LICENSE",
                        licenseUrl = "https://www.pexels.com/license/", attribution = "Photo by $creator on Pexels",
                        restrictions = "Pexels Content License applies. Do not redistribute unmodified copies as standalone files or imply endorsement; review current terms and third-party rights.",
                    )
                }.getOrNull()
            }
        val videos = try {
            getJsonObject("https://api.pexels.com/videos/search?query=${encode(query)}&per_page=$count&size=medium", headers = headers)
            ["videos"]?.jsonArray.orEmpty().mapNotNull { raw ->
                runCatching {
                    val item = raw.jsonObject
                    val files = item["video_files"]?.jsonArray ?: return@runCatching null
                    val selected = files.map { it.jsonObject }.filter {
                        it["file_type"]?.jsonPrimitive?.contentOrNull?.startsWith("video/mp4") == true &&
                            (it["width"]?.jsonPrimitive?.intOrNull ?: 0) <= 1920
                    }.maxByOrNull { (it["width"]?.jsonPrimitive?.intOrNull ?: 0) * (it["height"]?.jsonPrimitive?.intOrNull ?: 0) }
                        ?: return@runCatching null
                    val url = selected["link"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                    val creator = item["user"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                    RemoteAssetResult(
                        id = "pexels-video-${item["id"]?.jsonPrimitive?.contentOrNull ?: url}",
                        title = "Pexels video · $query", provider = providerName,
                        previewUrl = item["image"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        downloadUrl = url, sourcePageUrl = item["url"]?.jsonPrimitive?.contentOrNull ?: "https://www.pexels.com/videos/",
                        mimeType = "video/mp4", creator = creator, licenseId = "PEXELS-CONTENT-LICENSE",
                        licenseUrl = "https://www.pexels.com/license/", attribution = "Video by $creator on Pexels",
                        restrictions = "Pexels Content License applies. Review current terms and depicted third-party rights.",
                        assetType = "Video",
                    )
                }.getOrNull()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        return photos + videos
    }
}

class PixabayProvider(private val apiKey: () -> String?) : AssetProvider {
    override val providerName = "Pixabay"
    override val requiresApiKey = true
    override val isConfigured get() = !apiKey().isNullOrBlank()
    override suspend fun search(query: String, limit: Int): List<RemoteAssetResult> {
        require(query.isNotBlank())
        val key = apiKey()?.takeIf { it.isNotBlank() } ?: error("Pixabay API key is not configured")
        val count = limit.coerceIn(1, 20)
        val root = "https://pixabay.com/api/?key=${encode(key)}&q=${encode(query)}&per_page=$count&safesearch=true"
        val photos = getJsonObject("$root&image_type=photo")["hits"]?.jsonArray.orEmpty().mapNotNull { raw ->
            runCatching {
                val item = raw.jsonObject
                val url = item["largeImageURL"]?.jsonPrimitive?.contentOrNull ?: item["webformatURL"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                val creator = item["user"]?.jsonPrimitive?.contentOrNull.orEmpty()
                RemoteAssetResult(
                    id = "pixabay-image-${item["id"]?.jsonPrimitive?.contentOrNull ?: url}",
                    title = item["tags"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: query,
                    provider = providerName, previewUrl = item["previewURL"]?.jsonPrimitive?.contentOrNull ?: url,
                    downloadUrl = url, sourcePageUrl = item["pageURL"]?.jsonPrimitive?.contentOrNull ?: "https://pixabay.com/",
                    mimeType = "image/jpeg", creator = creator, licenseId = "PIXABAY-CONTENT-LICENSE",
                    licenseUrl = "https://pixabay.com/service/license-summary/", attribution = "Image by $creator via Pixabay",
                    restrictions = "Pixabay Content License applies. Do not redistribute unmodified content as standalone files; review current terms and third-party rights.",
                )
            }.getOrNull()
        }
        val videos = try {
            val videoRoot = getJsonObject("https://pixabay.com/api/videos/?key=${encode(key)}&q=${encode(query)}&per_page=$count&safesearch=true")
            videoRoot["hits"]?.jsonArray.orEmpty().mapNotNull { raw ->
                runCatching {
                    val item = raw.jsonObject
                    val variants = item["videos"]?.jsonObject ?: return@runCatching null
                    val selected = variants["medium"]?.jsonObject ?: variants["small"]?.jsonObject ?: return@runCatching null
                    val url = selected["url"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                    val creator = item["user"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    RemoteAssetResult(
                        id = "pixabay-video-${item["id"]?.jsonPrimitive?.contentOrNull ?: url}",
                        title = item["tags"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: query,
                        provider = providerName, previewUrl = "", downloadUrl = url,
                        sourcePageUrl = item["pageURL"]?.jsonPrimitive?.contentOrNull ?: "https://pixabay.com/videos/",
                        mimeType = "video/mp4", creator = creator, licenseId = "PIXABAY-CONTENT-LICENSE",
                        licenseUrl = "https://pixabay.com/service/license-summary/", attribution = "Video by $creator via Pixabay",
                        restrictions = "Pixabay Content License applies. Do not redistribute clips as standalone files; review current terms.",
                        assetType = "Video",
                    )
                }.getOrNull()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        return photos + videos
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
            "&fields=${encode(fields)}&page_size=${limit.coerceIn(1,20)}&token=${encode(token)}"
        val items = getJsonObject(url)["results"]?.jsonArray.orEmpty()
        return items.mapNotNull { raw ->
            runCatching {
                val item = raw.jsonObject
                val license = item["license"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (!license.contains("publicdomain/zero", ignoreCase = true) &&
                    !license.contains("creativecommons.org/publicdomain/zero", ignoreCase = true)
                ) return@runCatching null
                val id = item["id"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                val downloadBase = item["download"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                val download = if (downloadBase.contains("?")) "$downloadBase&token=${encode(token)}"
                    else "$downloadBase?token=${encode(token)}"
                val previews = item["previews"]?.jsonObject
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

/** Registry for official stock APIs and open asset catalogues. */
object AssetProviderCatalog {
    @Volatile private var appContext: android.content.Context? = null
    fun configure(context: android.content.Context) { appContext = context.applicationContext }
    fun saveApiKey(provider: String, value: String) {
        val context = requireNotNull(appContext) { "Provider catalogue is not configured" }
        AssetApiKeyStore(context).put(provider, value)
    }
    private fun apiKey(provider: String): String? = appContext?.let { AssetApiKeyStore(it).get(provider) }
    val providers: List<AssetProvider>
        get() = listOf(
            PexelsProvider { apiKey("Pexels") },
            PixabayProvider { apiKey("Pixabay") },
            FreesoundProvider { apiKey("Freesound") },
            WikimediaCommonsProvider(), OpenverseImagesProvider(), NasaImagesProvider(),
            LibraryOfCongressProvider(), ArtInstituteProvider(), MetropolitanMuseumProvider(),
            ClevelandMuseumProvider(), PolyHavenProvider(),
        )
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
        for (type in types) {
            val catalogue = getJsonObject("https://api.polyhaven.com/assets?type=$type", "StudioAndroid/0.1 (+https://github.com/Sarim4151/Studio; Poly Haven API)")
            val matches = catalogue.entries.mapNotNull { (id, raw) ->
                val item = raw.jsonObject
                val name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val description = item["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val category = item["category"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val tags = item["tags"]?.jsonArray?.joinToString(" ") { it.jsonPrimitive.content }.orEmpty()
                val haystack = "$id $name $description $category $tags".lowercase()
                if (terms.all(haystack::contains)) id to item else null
            }.take(limit.coerceIn(1, 12))

            for ((id, item) in matches) {
                val files = runCatching { getJsonObject("https://api.polyhaven.com/files/$id", "StudioAndroid/0.1 (+https://github.com/Sarim4151/Studio; Poly Haven API)") }.getOrNull()
                    ?: continue
                val file = selectBestPolyHavenFile(files, type) ?: continue
                val authors = item["authors"]?.jsonObject?.keys?.joinToString(", ").orEmpty()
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

/** Pick a useful medium/high-quality downloadable rendition without selecting enormous 16K+ files. */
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
