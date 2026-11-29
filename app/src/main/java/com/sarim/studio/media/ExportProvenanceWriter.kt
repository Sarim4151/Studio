package com.sarim.studio.media

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.sarim.studio.data.AssetStore
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.StudioProject
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Serializable
data class ExportAssetProvenance(
    val assetId: String, val title: String, val type: String, val sha256: String,
    val provider: String, val creator: String, val sourceUrl: String, val licenseId: String,
    val licenseUrl: String, val attribution: String, val restrictions: String, val relativePath: String,
)

@Serializable
data class ExportProvenanceReport(
    val schemaVersion: Int = 1, val projectId: String, val projectTitle: String,
    val exportedAtEpochMs: Long, val exportSha256: String,
    val assets: List<ExportAssetProvenance>, val unresolvedAssetIds: List<String>,
    val warnings: List<String>,
)

/** Writes an auditable provenance sidecar beside a completed MP4. */
object ExportProvenanceWriter {
    private val json = Json { prettyPrint = true; encodeDefaults = true }

    suspend fun write(
        context: Context, project: StudioProject, directoryTreeUri: Uri,
        finalVideoUri: Uri, planId: String, additionalWarnings: List<String> = emptyList(),
        parentDocumentId: String? = null,
    ): Uri {
        val assetStore = AssetStore(context)
        val allAssets = assetStore.list()
        val referencedIds = project.scenes.flatMap { scene ->
            scene.images.map { it.assetId } + scene.tracks.flatMap { track ->
                track.clips.mapNotNull { it.assetId }
            }
        }.toSet()
        val byId = allAssets.associateBy(AssetRecord::id)
        val referencedRecords = referencedIds.mapNotNull(byId::get)
        val missingFileIds = referencedRecords.filterNot { asset ->
            runCatching { assetStore.uriFor(asset) }.isSuccess
        }.map { it.id }.toSet()
        val resolved = referencedRecords.filterNot { it.id in missingFileIds }.distinctBy(AssetRecord::id)
        val missingIds = ((referencedIds - byId.keys) + missingFileIds).sorted()
        val digest = MessageDigest.getInstance("SHA-256")
        val input = context.contentResolver.openInputStream(finalVideoUri)
            ?: error("Cannot read the finished MP4 to create its provenance report")
        input.use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val untrackedMediaCount = project.scenes.sumOf { scene ->
            scene.tracks.sumOf { track -> track.clips.count { !it.sourceUri.isNullOrBlank() && it.assetId.isNullOrBlank() } }
        }
        val warnings = buildList {
            add("This report records provenance for every timeline or scene asset that retains a catalogue asset ID. Procedural graphics and generated motion have no external asset licence.")
            if (untrackedMediaCount > 0) add("$untrackedMediaCount media clip(s) have no catalogue asset ID; imported-source provenance could not be attributed automatically.")
            addAll(project.productionAuditNotes)
            addAll(additionalWarnings)
            if ((referencedIds - byId.keys).isNotEmpty()) add("Some referenced asset IDs were not found in the local asset catalogue.")
            if (missingFileIds.isNotEmpty()) add("Some referenced assets are catalogued but their original files are missing or outside the managed library.")
            if (resolved.any { it.licenseId.isBlank() || it.licenseId.equals("UNKNOWN", true) }) {
                add("At least one used asset has unknown licence metadata; verify its reuse rights before publication.")
            }
        }
        val report = ExportProvenanceReport(
            projectId = project.id, projectTitle = project.title,
            exportedAtEpochMs = System.currentTimeMillis(),
            exportSha256 = digest.digest().joinToString("") { "%02x".format(it) },
            assets = resolved.map { asset ->
                ExportAssetProvenance(
                    assetId = asset.id, title = asset.title, type = asset.type.name, sha256 = asset.sha256,
                    provider = asset.provider, creator = asset.creator, sourceUrl = asset.sourceUrl,
                    licenseId = asset.licenseId, licenseUrl = asset.licenseUrl,
                    attribution = asset.attribution, restrictions = asset.restrictions,
                    relativePath = asset.relativePath,
                )
            },
            unresolvedAssetIds = missingIds, warnings = warnings,
        )
        val targetParentId = parentDocumentId ?: DocumentsContract.getTreeDocumentId(directoryTreeUri)
        val parent = DocumentsContract.buildDocumentUriUsingTree(directoryTreeUri, targetParentId)
        val prefix = "studio-provenance-${project.id.take(8)}-${planId.take(8)}"
        val name = "$prefix-${System.currentTimeMillis()}.json"
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(directoryTreeUri, targetParentId)
        // Keep the previous valid report until the replacement has been fully written.
        val previousReports = runCatching {
            buildList {
                context.contentResolver.query(
                    children,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null, null, null,
                )?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val existingName = cursor.getString(nameColumn)
                        if (existingName == prefix + ".json" || existingName.startsWith("$prefix-")) {
                            add(DocumentsContract.buildDocumentUriUsingTree(
                                directoryTreeUri, cursor.getString(idColumn),
                            ))
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
        val uri = DocumentsContract.createDocument(context.contentResolver, parent, "application/json", name)
            ?: error("Could not create the export provenance sidecar")
        try {
            context.contentResolver.openOutputStream(uri, "w")?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(json.encodeToString(report))
            } ?: error("Could not write the export provenance sidecar")
        } catch (error: Throwable) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            throw error
        }
        previousReports.forEach { oldUri ->
            if (oldUri != uri) runCatching { DocumentsContract.deleteDocument(context.contentResolver, oldUri) }
        }
        return uri
    }

    /** Attempts to place the provenance JSON beside a user-selected single-file MP4. */
    suspend fun writeBesideDocument(
        context: Context,
        project: StudioProject,
        finalVideoUri: Uri,
    ): Uri? = withContext(Dispatchers.IO) {
        if (android.os.Build.VERSION.SDK_INT < 26 || finalVideoUri.scheme != "content") return@withContext null
        try {
            val path = DocumentsContract.findDocumentPath(context.contentResolver, finalVideoUri)
                ?: return@withContext null
            val authority = finalVideoUri.authority ?: return@withContext null
            val parentId = path.path.dropLast(1).lastOrNull() ?: path.rootId
            val treeUri = DocumentsContract.buildTreeDocumentUri(authority, path.rootId)
            val planId = MessageDigest.getInstance("SHA-256")
                .digest((project.id + project.createdAtEpochMs).toByteArray(Charsets.UTF_8))
                .take(8).joinToString("") { "%02x".format(it) }
            write(context, project, treeUri, finalVideoUri, planId,
                additionalWarnings = listOf("Provenance report was written beside a single-file export."),
                parentDocumentId = parentId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

}
