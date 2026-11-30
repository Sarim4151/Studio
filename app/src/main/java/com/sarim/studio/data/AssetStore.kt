package com.sarim.studio.data

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** App-private asset catalogue. Originals stay on disk; this class never decodes them into bitmaps. */
class AssetStore(context: Context) {
    private val resolver: ContentResolver = context.applicationContext.contentResolver
    private val root = File(context.filesDir, "assets").apply { mkdirs() }
    private val originals = File(root, "originals").apply { mkdirs() }
    private val indexFile = File(root, "assets.json")
    private val projectsDirectory = File(context.filesDir, "projects").apply { mkdirs() }
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }
    // AssetStore instances share one catalogue; per-instance locks can lose concurrent index updates.
    private val mutex: Mutex = processMutex

    suspend fun list(): List<AssetRecord> = withContext(Dispatchers.IO) {
        mutex.withLock {
            cleanupStaleTemporaryFilesLocked(System.currentTimeMillis())
            readIndex().sortedByDescending(AssetRecord::importedAtEpochMs)
        }
    }

    suspend fun find(id: String): AssetRecord? = withContext(Dispatchers.IO) {
        mutex.withLock { readIndex().firstOrNull { it.id == id } }
    }

    /** Scans saved project references; malformed projects make the scan fail closed. */
    suspend fun referencedAssetIds(): Set<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            ProjectAssetReferenceGuard.withProjectReadLock { readReferencedAssetIdsLocked() }
        }
    }

    /** Deletes only unreferenced catalogue entries and never removes a shared original. */
    suspend fun deleteUnusedAsset(assetId: String): AssetDeleteResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            ProjectAssetReferenceGuard.withProjectReadLock {
                val records = readIndex()
                val target = records.firstOrNull { it.id == assetId }
                    ?: return@withProjectReadLock AssetDeleteResult.NOT_FOUND
                val referencedIds = readReferencedAssetIdsLocked()
                if (!AssetLibraryPolicy.canDeleteAsset(assetId, referencedIds)) {
                    return@withProjectReadLock AssetDeleteResult.IN_USE
                }
                val remaining = records.filterNot { it.id == assetId }
                if (AssetLibraryPolicy.shouldDeleteOriginal(
                        target.relativePath, remaining.map { it.relativePath }.toSet()
                    )
                ) {
                    val file = File(root, target.relativePath).canonicalFile
                    // Validate before mutating the catalogue. An unsafe path or failed
                    // filesystem deletion must leave the record available for recovery.
                    if (!AssetLibraryPolicy.isSafeOriginalPath(originals.canonicalPath, file.path)) {
                        return@withProjectReadLock AssetDeleteResult.CLEANUP_PENDING
                    }
                    if (file.exists() && !file.delete()) {
                        return@withProjectReadLock AssetDeleteResult.CLEANUP_PENDING
                    }
                }
                writeIndex(remaining)
                AssetDeleteResult.DELETED
            }
        }
    }

    private fun readReferencedAssetIdsLocked(): Set<String> {
        check(projectsDirectory.isDirectory && projectsDirectory.canRead()) {
            "Saved projects directory is unavailable; asset deletion is unsafe"
        }
        val files = projectsDirectory.listFiles { file -> file.isFile && file.extension == "studio" }
            ?: error("Could not enumerate saved projects; asset deletion is unsafe")
        val projects = files.map { file ->
            json.decodeFromString<StudioProject>(file.readText())
        }
        return AssetLibraryPolicy.collectReferencedAssetIds(projects)
    }

    enum class AssetDeleteResult { DELETED, IN_USE, NOT_FOUND, CLEANUP_PENDING }

    suspend fun importUri(
        uri: Uri,
        provenance: AssetProvenance = AssetProvenance(),
        maxBytes: Long = AssetImportPolicy.DEFAULT_MAX_BYTES,
    ): AssetRecord = withContext(Dispatchers.IO) {
            AssetImportPolicy.validateLimit(maxBytes)
            mutex.withLock {
                val displayName = queryDisplayName(uri) ?: "import-${UUID.randomUUID()}"
                val mimeType = resolver.getType(uri) ?: "application/octet-stream"
                AssetImportPolicy.validateDeclaredSize(queryDeclaredSize(uri), maxBytes)
                val extension = safeExtension(displayName, mimeType)
                val temporary = File(originals, "${UUID.randomUUID()}.part")
                activeTemporaryPaths.add(temporary.absolutePath)
                val digest = MessageDigest.getInstance("SHA-256")
                var byteCount = 0L
                try {
                    val input = resolver.openInputStream(uri) ?: error("Cannot open selected asset")
                    input.use { source ->
                        temporary.outputStream().buffered().use { target ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = source.read(buffer)
                                if (count < 0) break
                                byteCount = AssetImportPolicy.nextByteCount(byteCount, count, maxBytes)
                                digest.update(buffer, 0, count)
                                target.write(buffer, 0, count)
                            }
                        }
                    }
                    require(byteCount > 0L) { "Selected asset is empty" }
                    val isVisualCandidate = mimeType.startsWith("image/", ignoreCase = true) ||
                        mimeType.startsWith("video/", ignoreCase = true) ||
                        extension in setOf("jpg", "jpeg", "png", "webp", "svg", "pdf", "mp4", "mov")
                    val manualValidation = if (isVisualCandidate) {
                        com.sarim.studio.editor.ManualAssetAcquisitionEngine.validateManualMediaFile(
                            file = temporary,
                            mimeType = mimeType,
                            fileName = displayName,
                        )
                    } else null
                    if (manualValidation != null && !manualValidation.valid) {
                        throw IllegalArgumentException(manualValidation.reason)
                    }
                    val effectiveMime = manualValidation?.normalizedMimeType?.takeIf { it.isNotBlank() } ?: mimeType
                    val imageBounds = if (effectiveMime.startsWith("image/", ignoreCase = true)) {
                        BitmapFactory.Options().apply { inJustDecodeBounds = true }.also {
                            BitmapFactory.decodeFile(temporary.absolutePath, it)
                        }
                    } else null
                    if (effectiveMime.startsWith("image/", ignoreCase = true)) {
                        require(
                            imageBounds != null &&
                                imageBounds.outWidth in 1..30_000 &&
                                imageBounds.outHeight in 1..30_000,
                        ) { "Selected image could not be decoded or has unsafe dimensions" }
                    }
                    var videoWidth = 0
                    var videoHeight = 0
                    var videoDurationMs = 0L
                    if (effectiveMime.startsWith("video/", ignoreCase = true)) {
                        val retriever = android.media.MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(temporary.absolutePath)
                            videoWidth = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                            videoHeight = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                            videoDurationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        } catch (_: Exception) {
                            // Keep header-validated MP4 even if device retriever cannot extract optional metadata
                        } finally {
                            runCatching { retriever.release() }
                        }
                    }
                    val imageWidth = imageBounds?.outWidth?.takeIf { it in 1..30_000 } ?: videoWidth
                    val imageHeight = imageBounds?.outHeight?.takeIf { it in 1..30_000 } ?: videoHeight
                    val checksum = digest.digest().joinToString("") { "%02x".format(it) }
                    val existing = readIndex().firstOrNull { it.sha256 == checksum }
                    if (existing != null) {
                        temporary.delete()
                        return@withLock existing
                    }
                    val destinationName = "$checksum.$extension"
                    val destination = File(originals, destinationName)
                    if (destination.exists()) temporary.delete()
                    else check(temporary.renameTo(destination)) { "Could not store imported asset" }

                    val record = AssetRecord(
                        id = UUID.randomUUID().toString(),
                        title = displayName,
                        type = inferType(effectiveMime, extension, provenance.assetTypeHint),
                        mimeType = effectiveMime,
                        relativePath = "originals/$destinationName",
                        byteSize = byteCount,
                        sha256 = checksum,
                        sourceUrl = provenance.sourceUrl,
                        provider = provenance.provider,
                        creator = provenance.creator,
                        licenseId = provenance.licenseId,
                        licenseUrl = provenance.licenseUrl,
                        attribution = provenance.attribution,
                        restrictions = provenance.restrictions,
                        imageWidth = imageWidth,
                        imageHeight = imageHeight,
                        durationMs = videoDurationMs,
                        downloadStatus = "COMPLETED",
                        validationStatus = "VALIDATED",
                    )
                    writeIndex(readIndex() + record)
                    record
                } catch (error: Throwable) {
                    temporary.delete()
                    throw error
                } finally {
                    activeTemporaryPaths.remove(temporary.absolutePath)
                }
            }
        }

    /** Downloads one provider result directly into the provenance catalogue with a strict byte cap. */
    suspend fun importRemoteAsset(
        asset: RemoteAssetResult,
        maxBytes: Long = 15_000_000L,
    ): AssetRecord = withContext(Dispatchers.IO) {
        require(maxBytes in 1_000_000L..25_000_000L)
        require(RasterImageFilter.isSupportedRasterImage(asset.mimeType, asset.downloadUrl, asset.title)) {
            "Automatic asset import accepts supported raster images (JPEG/PNG/WebP) only"
        }
        // Prevent duplicate downloads if an identical source was already imported and still exists on disk
        mutex.withLock {
            readIndex().firstOrNull { existing ->
                existing.type == AssetType.IMAGE &&
                    existing.sourceUrl.isNotBlank() &&
                    existing.sourceUrl == asset.sourcePageUrl &&
                    existing.title.equals(asset.title, ignoreCase = true) &&
                    File(root, existing.relativePath).isFile
            }
        }?.let { return@withContext it }
        require(inFlightDownloadUrls.add(asset.downloadUrl)) {
            "Download already in progress for ${asset.title}"
        }
        val remote = URL(asset.downloadUrl)
        val downloadUa = if (remote.host.lowercase().contains("wikimedia.org") || remote.host.lowercase().contains("wikipedia.org")) {
            WikimediaCommonsProvider.WIKIMEDIA_USER_AGENT
        } else {
            AssetHttpClient.DEFAULT_USER_AGENT
        }
        val connection = try {
            openSafeAssetConnectionWithRetry(
                remote,
                downloadUa,
                "image/jpeg,image/png,image/webp,image/*",
            )
        } catch (error: Throwable) {
            inFlightDownloadUrls.remove(asset.downloadUrl)
            throw error
        }
        val temporary = File(originals, "${UUID.randomUUID()}.part")
        activeTemporaryPaths.add(temporary.absolutePath)
        try {
            check(connection.responseCode in 200..299) { "Image provider returned HTTP ${connection.responseCode}" }
            require(connection.url.protocol.equals("https", ignoreCase = true)) { "Image provider redirected to an insecure URL" }
            val declaredLength = connection.contentLengthLong
            require(declaredLength <= 0L || declaredLength <= maxBytes) {
                "Image exceeds the automatic import size limit"
            }
            val responseMime = connection.contentType?.substringBefore(';')?.trim().orEmpty()
            require(responseMime.isBlank() || responseMime.startsWith("image/", ignoreCase = true) ||
                responseMime.equals("application/octet-stream", ignoreCase = true)) {
                "Image provider returned a non-image response"
            }
            val mimeType = responseMime.takeIf { it.startsWith("image/", ignoreCase = true) } ?: asset.mimeType
            val extension = safeExtension(asset.title, mimeType)
            val digest = MessageDigest.getInstance("SHA-256")
            var byteCount = 0L
            connection.inputStream.use { source ->
                temporary.outputStream().buffered().use { target ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        byteCount = AssetImportPolicy.nextByteCount(byteCount, count, maxBytes)
                        digest.update(buffer, 0, count)
                        target.write(buffer, 0, count)
                    }
                }
            }
            require(byteCount > 0L) { "Image provider returned an empty file" }
            val imageBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temporary.absolutePath, imageBounds)
            require(imageBounds.outWidth in 1..30_000 && imageBounds.outHeight in 1..30_000) {
                "Downloaded asset is not a supported image or has unsafe dimensions"
            }
            val checksum = digest.digest().joinToString("") { "%02x".format(it) }
            mutex.withLock {
                val existing = readIndex().firstOrNull { it.sha256 == checksum }
                if (existing != null) {
                    temporary.delete()
                    return@withLock existing
                }
                val destinationName = "$checksum.$extension"
                val destination = File(originals, destinationName)
                if (destination.exists()) temporary.delete()
                else check(temporary.renameTo(destination)) { "Could not store downloaded image" }
                val record = AssetRecord(
                    id = UUID.randomUUID().toString(),
                    title = asset.title,
                    type = AssetType.IMAGE,
                    mimeType = mimeType,
                    relativePath = "originals/$destinationName",
                    byteSize = byteCount,
                    sha256 = checksum,
                    sourceUrl = asset.sourcePageUrl,
                    provider = asset.provider,
                    creator = asset.creator,
                    licenseId = asset.licenseId,
                    licenseUrl = asset.licenseUrl,
                    attribution = asset.attribution,
                    restrictions = asset.restrictions,
                    imageWidth = imageBounds.outWidth,
                    imageHeight = imageBounds.outHeight,
                    description = asset.description.take(400),
                    thumbnailUrl = asset.previewUrl.take(512),
                    downloadStatus = "COMPLETED",
                    validationStatus = "VALIDATED",
                )
                writeIndex(readIndex() + record)
                record
            }
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        } finally {
            activeTemporaryPaths.remove(temporary.absolutePath)
            inFlightDownloadUrls.remove(asset.downloadUrl)
            connection.disconnect()
        }
    }



    /** Downloads provider-licensed MP4 footage into the asset catalogue with provenance. */
    suspend fun importRemoteVideoAsset(
        asset: RemoteAssetResult,
        maxBytes: Long = 80_000_000L,
    ): AssetRecord = withContext(Dispatchers.IO) {
        require(maxBytes in 5_000_000L..150_000_000L)
        require(asset.assetType.equals("Video", ignoreCase = true))
        val allowedVideoProviders = setOf(
            "Pexels",
            "Pixabay",
            "Internet Archive Video",
            "NASA Image and Video Library",
            "Wikimedia Commons",
        )
        require(asset.provider in allowedVideoProviders) { "Unsupported video provider: ${asset.provider}" }
        val isPermittedVideoLicense =
            com.sarim.studio.editor.AutoMotionAssetPlanner.isAutoUsableOpenLicense(asset.licenseId, asset.provider) ||
                (asset.provider == "NASA Image and Video Library" && asset.licenseId == "NASA-MEDIA-TERMS-REVIEW")
        require(isPermittedVideoLicense) { "Video licence '${asset.licenseId}' is not eligible for automatic download" }
        require(asset.mimeType.equals("video/mp4", ignoreCase = true))
        mutex.withLock {
            readIndex().firstOrNull { existing ->
                existing.type == AssetType.VIDEO &&
                    existing.sourceUrl.isNotBlank() &&
                    existing.sourceUrl == asset.sourcePageUrl &&
                    existing.title.equals(asset.title, ignoreCase = true) &&
                    File(root, existing.relativePath).isFile
            }
        }?.let { return@withContext it }
        require(inFlightDownloadUrls.add(asset.downloadUrl)) {
            "Video download already in progress for ${asset.title}"
        }
        val remote = URL(asset.downloadUrl)
        val connection = try {
            openSafeAssetConnectionWithRetry(
                remote,
                AssetHttpClient.DEFAULT_USER_AGENT,
                "video/mp4,application/octet-stream",
            )
        } catch (error: Throwable) {
            inFlightDownloadUrls.remove(asset.downloadUrl)
            throw error
        }
        val temporary = File(originals, "${UUID.randomUUID()}.part")
        activeTemporaryPaths.add(temporary.absolutePath)
        try {
            check(connection.responseCode in 200..299) { "Video provider returned HTTP ${connection.responseCode}" }
            require(connection.url.protocol.equals("https", ignoreCase = true)) { "Video provider redirected to an insecure URL" }
            val declaredLength = connection.contentLengthLong
            require(declaredLength <= 0L || declaredLength <= maxBytes) {
                "Video exceeds the automatic import size limit"
            }
            val responseMime = connection.contentType?.substringBefore(';')?.trim().orEmpty()
            require(responseMime.isBlank() || responseMime.startsWith("video/", ignoreCase = true) ||
                responseMime.equals("application/octet-stream", ignoreCase = true)) {
                "Video provider returned a non-video response"
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var byteCount = 0L
            connection.inputStream.use { source ->
                temporary.outputStream().buffered().use { target ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        byteCount = AssetImportPolicy.nextByteCount(byteCount, count, maxBytes)
                        digest.update(buffer, 0, count)
                        target.write(buffer, 0, count)
                    }
                }
            }
            require(byteCount > 1024L) { "Video provider returned an empty or invalid file" }
            val header = ByteArray(12)
            temporary.inputStream().use { it.read(header) }
            require(header.size >= 12 && String(header, 4, 4, Charsets.US_ASCII) == "ftyp") {
                "Downloaded footage is not a supported MP4 file"
            }
            val checksum = digest.digest().joinToString("") { "%02x".format(it) }
            mutex.withLock {
                val existing = readIndex().firstOrNull { it.sha256 == checksum }
                if (existing != null) {
                    temporary.delete()
                    return@withLock existing
                }
                val destinationName = "$checksum.mp4"
                val destination = File(originals, destinationName)
                if (destination.exists()) temporary.delete()
                else check(temporary.renameTo(destination)) { "Could not store downloaded footage" }
                var resolvedWidth = asset.width.coerceAtLeast(0)
                var resolvedHeight = asset.height.coerceAtLeast(0)
                var resolvedDurationMs = asset.durationMs.coerceAtLeast(0L)
                if (resolvedWidth == 0 || resolvedHeight == 0 || resolvedDurationMs == 0L) {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(destination.absolutePath)
                        if (resolvedWidth == 0) {
                            resolvedWidth = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                        }
                        if (resolvedHeight == 0) {
                            resolvedHeight = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                        }
                        if (resolvedDurationMs == 0L) {
                            resolvedDurationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        }
                    } catch (_: Exception) {
                        // Keep header-validated MP4 even if optional metadata extraction fails
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                val record = AssetRecord(
                    id = UUID.randomUUID().toString(),
                    title = asset.title,
                    type = AssetType.VIDEO,
                    mimeType = "video/mp4",
                    relativePath = "originals/$destinationName",
                    byteSize = byteCount,
                    sha256 = checksum,
                    sourceUrl = asset.sourcePageUrl,
                    provider = asset.provider,
                    creator = asset.creator,
                    licenseId = asset.licenseId,
                    licenseUrl = asset.licenseUrl,
                    attribution = asset.attribution,
                    restrictions = asset.restrictions,
                    imageWidth = resolvedWidth,
                    imageHeight = resolvedHeight,
                    description = asset.description.take(400),
                    durationMs = resolvedDurationMs,
                    thumbnailUrl = asset.previewUrl.take(512),
                    downloadStatus = "COMPLETED",
                    validationStatus = "VALIDATED",
                )
                writeIndex(readIndex() + record)
                record
            }
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        } finally {
            activeTemporaryPaths.remove(temporary.absolutePath)
            inFlightDownloadUrls.remove(asset.downloadUrl)
            connection.disconnect()
        }
    }


    /** Downloads one open-licence remote audio track (music/SFX) with strict HTTPS, size, and SHA-256 checks. */
    suspend fun importRemoteAudioAsset(
        asset: RemoteAssetResult,
        maxBytes: Long = 25_000_000L,
    ): AssetRecord = withContext(Dispatchers.IO) {
        require(maxBytes in 1_000_000L..50_000_000L)
        require(asset.assetType.equals("Audio", ignoreCase = true) || asset.mimeType.startsWith("audio/", ignoreCase = true))
        require(com.sarim.studio.editor.AutoMotionAssetPlanner.isAutoUsableOpenLicense(asset.licenseId, asset.provider)) {
            "Audio licence '${asset.licenseId}' is not eligible for automatic download"
        }
        mutex.withLock {
            readIndex().firstOrNull { existing ->
                existing.type == AssetType.AUDIO &&
                    existing.sourceUrl.isNotBlank() &&
                    existing.sourceUrl == asset.sourcePageUrl &&
                    File(root, existing.relativePath).isFile
            }
        }?.let { return@withContext it }
        require(inFlightDownloadUrls.add(asset.downloadUrl)) {
            "Audio download already in progress for ${asset.title}"
        }
        val remote = URL(asset.downloadUrl)
        val connection = try {
            openSafeAssetConnectionWithRetry(
                remote,
                AssetHttpClient.DEFAULT_USER_AGENT,
                "audio/mpeg,audio/mp4,audio/ogg,audio/wav,audio/*,application/octet-stream",
            )
        } catch (error: Throwable) {
            inFlightDownloadUrls.remove(asset.downloadUrl)
            throw error
        }
        val temporary = File(originals, "${UUID.randomUUID()}.part")
        activeTemporaryPaths.add(temporary.absolutePath)
        try {
            check(connection.responseCode in 200..299) { "Audio provider returned HTTP ${connection.responseCode}" }
            require(connection.url.protocol.equals("https", ignoreCase = true)) { "Audio provider redirected to an insecure URL" }
            val declaredLength = connection.contentLengthLong
            require(declaredLength <= 0L || declaredLength <= maxBytes) { "Audio exceeds automatic import size limit" }
            val digest = MessageDigest.getInstance("SHA-256")
            var byteCount = 0L
            connection.inputStream.use { source ->
                temporary.outputStream().buffered().use { target ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        byteCount = AssetImportPolicy.nextByteCount(byteCount, count, maxBytes)
                        digest.update(buffer, 0, count)
                        target.write(buffer, 0, count)
                    }
                }
            }
            require(byteCount > 512L) { "Audio provider returned an empty file" }
            val checksum = digest.digest().joinToString("") { "%02x".format(it) }
            val ext = when {
                asset.mimeType.contains("mp4", true) || asset.downloadUrl.lowercase().endsWith(".m4a") -> "m4a"
                asset.mimeType.contains("ogg", true) || asset.downloadUrl.lowercase().endsWith(".ogg") -> "ogg"
                asset.mimeType.contains("wav", true) || asset.downloadUrl.lowercase().endsWith(".wav") -> "wav"
                else -> "mp3"
            }
            mutex.withLock {
                val existing = readIndex().firstOrNull { it.sha256 == checksum }
                if (existing != null) {
                    temporary.delete()
                    return@withLock existing
                }
                val destinationName = "$checksum.$ext"
                val destination = File(originals, destinationName)
                if (destination.exists()) temporary.delete()
                else check(temporary.renameTo(destination)) { "Could not store downloaded audio" }
                var resolvedDurationMs = asset.durationMs.coerceAtLeast(0L)
                if (resolvedDurationMs == 0L) {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(destination.absolutePath)
                        resolvedDurationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    } catch (_: Exception) {
                        // Optional metadata
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                val record = AssetRecord(
                    id = UUID.randomUUID().toString(),
                    title = asset.title,
                    type = AssetType.AUDIO,
                    mimeType = asset.mimeType.ifBlank { "audio/mpeg" },
                    relativePath = "originals/$destinationName",
                    byteSize = byteCount,
                    sha256 = checksum,
                    sourceUrl = asset.sourcePageUrl,
                    provider = asset.provider,
                    creator = asset.creator,
                    licenseId = asset.licenseId,
                    licenseUrl = asset.licenseUrl,
                    attribution = asset.attribution,
                    restrictions = asset.restrictions,
                    durationMs = resolvedDurationMs,
                    downloadStatus = "COMPLETED",
                    validationStatus = "VALIDATED",
                )
                writeIndex(readIndex() + record)
                record
            }
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        } finally {
            activeTemporaryPaths.remove(temporary.absolutePath)
            inFlightDownloadUrls.remove(asset.downloadUrl)
            connection.disconnect()
        }
    }

    /** Returns an app-private file URI only for files indexed inside this asset store. */
    fun uriFor(record: AssetRecord): Uri {
        val rootPath = originals.canonicalPath + File.separator
        val file = File(root, record.relativePath).canonicalFile
        require(file.path.startsWith(rootPath) && file.isFile) { "Asset file is missing or outside the library" }
        return Uri.fromFile(file)
    }

    private suspend fun openSafeAssetConnectionWithRetry(
        initialUrl: URL,
        userAgent: String,
        accept: String,
        retryPolicy: BoundedAssetRetryPolicy = BoundedAssetRetryPolicy(maxAttempts = 3, initialDelayMs = 400L, maxDelayMs = 4_000L),
    ): HttpURLConnection = AssetHttpClient.executeWithBackoff(policy = retryPolicy) {
        val connection = openSafeAssetConnection(initialUrl, userAgent, accept)
        val code = connection.responseCode
        if (code == 429 || code == 408 || code in 500..599) {
            val retryAfter = AssetHttpClient.parseRetryAfterMs(connection.getHeaderField("Retry-After"))
            connection.disconnect()
            throw AssetHttpException(code, retryAfter, "Asset server returned HTTP $code")
        }
        connection
    }

    private fun openSafeAssetConnection(
        initialUrl: URL,
        userAgent: String,
        accept: String,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(AssetRemoteUrlPolicy.MAX_REDIRECTS + 1) { redirectCount ->
            AssetRemoteUrlPolicy.validate(currentUrl)
            val connection = currentUrl.openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 45_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", accept)
            val status = connection.responseCode
            if (status in setOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                check(redirectCount < AssetRemoteUrlPolicy.MAX_REDIRECTS) {
                    "Asset server exceeded the redirect limit"
                }
                currentUrl = AssetRemoteUrlPolicy.resolveRedirect(currentUrl, location)
            } else {
                return connection
            }
        }
        error("Asset server exceeded the redirect limit")
    }

    /** Removes abandoned import files without touching files currently being written. */
    private fun cleanupStaleTemporaryFilesLocked(nowEpochMs: Long) {
        originals.listFiles()?.forEach { file ->
            if (file.isFile &&
                !activeTemporaryPaths.contains(file.absolutePath) &&
                AssetImportPolicy.shouldDeleteTemporaryFile(
                    fileName = file.name,
                    lastModifiedEpochMs = file.lastModified(),
                    nowEpochMs = nowEpochMs,
                )
            ) {
                file.delete()
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun queryDeclaredSize(uri: Uri): Long? =
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }

    private fun readIndex(): List<AssetRecord> {
        if (!indexFile.exists()) return emptyList()
        return json.decodeFromString(ListSerializer(AssetRecord.serializer()), indexFile.readText())
    }

    private fun writeIndex(records: List<AssetRecord>) {
        val temporary = File(root, "assets.json.tmp")
        temporary.writeText(json.encodeToString(ListSerializer(AssetRecord.serializer()), records))
        Os.rename(temporary.absolutePath, indexFile.absolutePath)
    }

    private fun safeExtension(name: String, mime: String): String {
        val fromName = name.substringAfterLast('.', "").lowercase()
            .takeIf { it.matches(Regex("[a-z0-9]{1,8}")) }
        val fromMime = mime.substringAfter('/', "").substringBefore(';').lowercase()
            .takeIf { it.matches(Regex("[a-z0-9.+-]{1,12}")) }
        return fromName ?: fromMime ?: "bin"
    }

    private fun inferType(mime: String, extension: String, hint: String): AssetType = when {
        hint.contains("texture", ignoreCase = true) -> AssetType.TEXTURE
        hint.contains("hdri", ignoreCase = true) -> AssetType.HDRI
        hint.contains("3d model", ignoreCase = true) -> AssetType.MODEL_3D
        mime.startsWith("image/") || extension == "svg" -> AssetType.IMAGE
        mime.startsWith("video/") -> AssetType.VIDEO
        mime.startsWith("audio/") -> AssetType.AUDIO
        extension in setOf("glb", "gltf", "blend", "fbx", "obj") -> AssetType.MODEL_3D
        extension in setOf("hdr", "exr") -> AssetType.HDRI
        extension == "zip" -> AssetType.ARCHIVE
        extension in setOf("ttf", "otf", "woff", "woff2") -> AssetType.FONT
        else -> AssetType.OTHER
    }

    companion object {
        // All instances share the same filesDir catalogue, so all index mutations must serialize.
        private val processMutex = Mutex()
        // Shared across AssetStore instances in this app process; process death clears abandoned entries.
        private val activeTemporaryPaths = ConcurrentHashMap.newKeySet<String>()
        private val inFlightDownloadUrls = ConcurrentHashMap.newKeySet<String>()
    }

    data class AssetProvenance(
        val sourceUrl: String = "",
        val provider: String = "Local import",
        val creator: String = "",
        val licenseId: String = "UNKNOWN",
        val licenseUrl: String = "",
        val attribution: String = "",
        val restrictions: String = "",
        val assetTypeHint: String = "",
    )
}
