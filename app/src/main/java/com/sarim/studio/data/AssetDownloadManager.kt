package com.sarim.studio.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.sarim.studio.model.AssetRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.URL

/** Uses Android's system download service so downloads continue outside the editor process. */
class AssetDownloadManager(context: Context) {
    private val appContext = context.applicationContext
    private val manager = requireNotNull(appContext.getSystemService(DownloadManager::class.java))
    private val preferences = appContext.getSharedPreferences("asset_downloads", Context.MODE_PRIVATE)
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun enqueue(asset: RemoteAssetResult): Long {
        val uri = Uri.parse(asset.downloadUrl)
        AssetRemoteUrlPolicy.validate(URL(uri.toString()))
        val titleExtension = asset.title.substringAfterLast('.', "").lowercase()
            .takeIf { it.matches(Regex("[a-z0-9]{1,8}")) }
        val mimeExtension = when {
            asset.mimeType.startsWith("image/") -> "jpg"
            asset.mimeType.startsWith("video/") -> "mp4"
            asset.mimeType.startsWith("audio/") -> "mp3"
            asset.mimeType == "application/zip" -> "zip"
            asset.mimeType == "model/gltf-binary" -> "glb"
            asset.mimeType == "model/gltf+json" -> "gltf"
            asset.mimeType == "image/vnd.radiance" -> "hdr"
            asset.mimeType == "image/x-exr" -> "exr"
            asset.mimeType == "application/x-blender" -> "blend"
            else -> "bin"
        }
        val extension = titleExtension ?: mimeExtension
        val safeName = asset.title.replace(Regex("[^A-Za-z0-9._-]"), "_").take(72).ifBlank { "asset" }
        val request = DownloadManager.Request(uri)
            .setTitle(asset.title)
            .setDescription("Downloading from ${asset.provider}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setDestinationInExternalFilesDir(
                appContext,
                Environment.DIRECTORY_DOWNLOADS,
                "$safeName-${System.currentTimeMillis()}.$extension",
            )
        val id = manager.enqueue(request)
        // The Freesound download URL carries its API token. It is needed only by the
        // system download request; never persist that credential-bearing URL in app metadata.
        val storedMetadata = if (asset.provider == "Freesound") asset.copy(downloadUrl = asset.sourcePageUrl) else asset
        preferences.edit().putString(id.toString(), json.encodeToString(storedMetadata)).apply()
        return id
    }

    fun pendingDownloadIds(): List<Long> =
        preferences.all.keys.mapNotNull(String::toLongOrNull)

    suspend fun importCompletedDownloads(assetStore: AssetStore): List<AssetRecord> =
        withContext(Dispatchers.IO) {
            pruneTerminalDownloadRecords()
            pendingDownloadIds().mapNotNull { id ->
                if (status(id) == DownloadState.COMPLETE) runCatching {
                    importCompleted(id, assetStore)
                }.getOrNull() else null
            }
        }

    /**
     * Remove metadata only when DownloadManager definitively reports a missing row or
     * STATUS_FAILED. A null/throwing query is treated as transient and retained.
     * Successful rows remain available for retry if importing into AssetStore fails.
     */
    private fun pruneTerminalDownloadRecords() {
        pendingDownloadIds().forEach { id ->
            val cursor = runCatching {
                manager.query(DownloadManager.Query().setFilterById(id))
            }.getOrNull() ?: return@forEach
            val row = runCatching {
                cursor.use {
                    if (!it.moveToFirst()) false to 0
                    else true to it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                }
            }.getOrNull() ?: return@forEach

            if (AssetImportPolicy.shouldPruneDownloadMetadata(
                    querySucceeded = true,
                    rowExists = row.first,
                    status = row.second,
                    failedStatus = DownloadManager.STATUS_FAILED,
                )
            ) {
                if (row.first) manager.remove(id)
                preferences.edit().remove(id.toString()).apply()
            }
        }
    }

    suspend fun importCompleted(downloadId: Long, assetStore: AssetStore): AssetRecord? =
        withContext(Dispatchers.IO) {
            val cursor = manager.query(DownloadManager.Query().setFilterById(downloadId)) ?: return@withContext null
            cursor.use {
                if (!it.moveToFirst()) return@withContext null
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                if (status != DownloadManager.STATUS_SUCCESSFUL) return@withContext null
                val localUri = manager.getUriForDownloadedFile(downloadId) ?: return@withContext null
                val metadata = preferences.getString(downloadId.toString(), null)
                    ?.let { value -> runCatching { json.decodeFromString<RemoteAssetResult>(value) }.getOrNull() }
                    ?: return@withContext null
                val record = assetStore.importUri(
                    localUri,
                    AssetStore.AssetProvenance(
                        sourceUrl = metadata.sourcePageUrl,
                        provider = metadata.provider,
                        creator = metadata.creator,
                        licenseId = metadata.licenseId,
                        licenseUrl = metadata.licenseUrl,
                        attribution = metadata.attribution,
                        restrictions = metadata.restrictions,
                        assetTypeHint = metadata.assetType,
                    ),
                )
                manager.remove(downloadId)
                preferences.edit().remove(downloadId.toString()).apply()
                record
            }
        }

    fun status(downloadId: Long): DownloadState {
        val cursor = manager.query(DownloadManager.Query().setFilterById(downloadId)) ?: return DownloadState.UNKNOWN
        cursor.use {
            if (!it.moveToFirst()) return DownloadState.UNKNOWN
            return when (it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                DownloadManager.STATUS_PENDING -> DownloadState.PENDING
                DownloadManager.STATUS_RUNNING -> DownloadState.RUNNING
                DownloadManager.STATUS_PAUSED -> DownloadState.PAUSED
                DownloadManager.STATUS_SUCCESSFUL -> DownloadState.COMPLETE
                DownloadManager.STATUS_FAILED -> DownloadState.FAILED
                else -> DownloadState.UNKNOWN
            }
        }
    }

    enum class DownloadState { UNKNOWN, PENDING, RUNNING, PAUSED, COMPLETE, FAILED }
}
