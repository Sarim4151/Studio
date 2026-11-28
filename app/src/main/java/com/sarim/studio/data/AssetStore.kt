package com.sarim.studio.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** App-private asset catalogue. Originals stay on disk; this class never decodes them into bitmaps. */
class AssetStore(context: Context) {
    private val resolver: ContentResolver = context.applicationContext.contentResolver
    private val root = File(context.filesDir, "assets").apply { mkdirs() }
    private val originals = File(root, "originals").apply { mkdirs() }
    private val indexFile = File(root, "assets.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    suspend fun list(): List<AssetRecord> = withContext(Dispatchers.IO) {
        mutex.withLock { readIndex().sortedByDescending(AssetRecord::importedAtEpochMs) }
    }

    suspend fun find(id: String): AssetRecord? = withContext(Dispatchers.IO) {
        mutex.withLock { readIndex().firstOrNull { it.id == id } }
    }

    suspend fun importUri(uri: Uri, provenance: AssetProvenance = AssetProvenance()): AssetRecord =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val displayName = queryDisplayName(uri) ?: "import-${UUID.randomUUID()}"
                val mimeType = resolver.getType(uri) ?: "application/octet-stream"
                val extension = safeExtension(displayName, mimeType)
                val temporary = File(originals, "${UUID.randomUUID()}.part")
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
                                digest.update(buffer, 0, count)
                                target.write(buffer, 0, count)
                                byteCount += count
                            }
                        }
                    }
                    require(byteCount > 0L) { "Selected asset is empty" }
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
                        type = inferType(mimeType, extension, provenance.assetTypeHint),
                        mimeType = mimeType,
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
                    )
                    writeIndex(readIndex() + record)
                    record
                } catch (error: Throwable) {
                    temporary.delete()
                    throw error
                }
            }
        }

    private fun queryDisplayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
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
