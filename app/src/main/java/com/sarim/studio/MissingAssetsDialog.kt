package com.sarim.studio

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sarim.studio.data.AssetStore
import com.sarim.studio.editor.ManualAssetAcquisitionEngine
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetRequirementStatus
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.launch

/**
 * Dedicated Missing Assets & Manual Acquisition dashboard.
 * Lists missing scene visual requirements with specific depictions and legitimate source/search links,
 * supports Android SAF import (without deleting original downloads), validates media, runs automatic
 * scene-recognition matching with confidence/uncertainty indicators, and lets the user confirm,
 * detach, or reassign assets in both portrait and landscape layouts.
 */
@Composable
fun MissingAssetsDialog(
    project: StudioProject,
    assetStore: AssetStore,
    onProjectUpdated: (StudioProject) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf("MISSING") }
    var libraryAssets by remember { mutableStateOf<List<AssetRecord>>(emptyList()) }
    var pendingMatchAsset by remember { mutableStateOf<AssetRecord?>(null) }
    var pendingSuggestions by remember { mutableStateOf<List<ManualAssetAcquisitionEngine.AssetMatchSuggestion>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        libraryAssets = assetStore.list()
    }

    val availableIds = remember(libraryAssets) { libraryAssets.map { it.id }.toSet() }
    val requirements = remember(project, availableIds) {
        ManualAssetAcquisitionEngine.buildMissingRequirements(
            project = project,
            availableAssetIds = availableIds,
        )
    }
    val missingCount = requirements.count { it.status != AssetRequirementStatus.ATTACHED }
    val categories = remember(libraryAssets, project) {
        ManualAssetAcquisitionEngine.categorizeLibraryAssets(libraryAssets, project)
    }

    val safImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            statusMessage = "Validating and importing asset into Studio library…"
            scope.launch {
                runCatching {
                    val imported = assetStore.importUri(uri)
                    require(imported.type == AssetType.IMAGE || imported.type == AssetType.VIDEO) {
                        "Unsupported file format (${imported.mimeType}). Select a JPEG, PNG, WebP image or MP4 video."
                    }
                    if (imported.type == AssetType.IMAGE) {
                        require(imported.imageWidth > 0 && imported.imageHeight > 0) {
                            "Image could not be decoded; file may be corrupted or an unsupported format (e.g. SVG/PDF)."
                        }
                    }
                    libraryAssets = assetStore.list()
                    val projectWithReqs = project.copy(assetRequirements = requirements)
                    val suggestions = ManualAssetAcquisitionEngine.matchImportedAssetToRequirements(
                        asset = imported,
                        project = projectWithReqs,
                    )
                    pendingMatchAsset = imported
                    pendingSuggestions = suggestions
                    statusMessage = "Imported '${imported.title}' (${imported.type.name}). Confirm which scene to attach it to."
                }.onFailure { err ->
                    statusMessage = "Import rejected: ${err.message ?: "Invalid media file"}"
                    Toast.makeText(context, err.message ?: "Import failed", Toast.LENGTH_LONG).show()
                }
                importing = false
            }
        }
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            Toast.makeText(context, "Could not open browser link", Toast.LENGTH_SHORT).show()
        }
    }

    fun attachConfirmed(asset: AssetRecord, sceneId: String, requirementId: String?) {
        runCatching {
            val uri = assetStore.uriFor(asset).toString()
            val baseProject = project.copy(assetRequirements = requirements)
            val updated = ManualAssetAcquisitionEngine.attachAssetToScene(
                project = baseProject,
                asset = asset,
                sceneId = sceneId,
                assetUri = uri,
                requirementId = requirementId,
            )
            onProjectUpdated(updated)
            pendingMatchAsset = null
            pendingSuggestions = emptyList()
            statusMessage = "Attached '${asset.title}' to scene."
            Toast.makeText(context, "Asset attached and saved to scene", Toast.LENGTH_SHORT).show()
        }.onFailure { err ->
            Toast.makeText(context, err.message ?: "Could not attach asset", Toast.LENGTH_LONG).show()
        }
    }

    fun detachConfirmed(sceneId: String, assetId: String) {
        runCatching {
            val baseProject = project.copy(assetRequirements = requirements)
            val updated = ManualAssetAcquisitionEngine.detachAssetFromScene(
                project = baseProject,
                sceneId = sceneId,
                assetId = assetId,
            )
            onProjectUpdated(updated)
            statusMessage = "Detached asset from scene (kept in Studio library)."
            Toast.makeText(context, "Asset detached from scene", Toast.LENGTH_SHORT).show()
        }.onFailure { err ->
            Toast.makeText(context, err.message ?: "Could not detach asset", Toast.LENGTH_LONG).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Missing Assets · $missingCount needed") },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "header-controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (activeTab == "MISSING") {
                                Button(onClick = { activeTab = "MISSING" }, modifier = Modifier.weight(1f)) {
                                    Text("Missing ($missingCount)", maxLines = 1)
                                }
                                OutlinedButton(onClick = { activeTab = "LIBRARY" }, modifier = Modifier.weight(1f)) {
                                    Text("Assets (${libraryAssets.size})", maxLines = 1)
                                }
                            } else {
                                OutlinedButton(onClick = { activeTab = "MISSING" }, modifier = Modifier.weight(1f)) {
                                    Text("Missing ($missingCount)", maxLines = 1)
                                }
                                Button(onClick = { activeTab = "LIBRARY" }, modifier = Modifier.weight(1f)) {
                                    Text("Assets (${libraryAssets.size})", maxLines = 1)
                                }
                            }
                        }

                        Button(
                            enabled = !importing,
                            onClick = { safImportLauncher.launch(arrayOf("image/*", "video/*")) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (importing) "Importing & validating…" else "＋ Import Asset (Image / Video)")
                        }

                        statusMessage?.let { msg ->
                            Text(msg, color = Color(0xFF83D9C4), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                // Confirmation panel for newly imported or selected asset
                pendingMatchAsset?.let { asset ->
                    item(key = "pending-match-${asset.id}") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF232234)),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("CONFIRM SCENE MATCH · ${asset.title}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, color = Color(0xFFFFC66D))
                                Text(
                                    buildString {
                                        append("${asset.type.name} · ${asset.mimeType}")
                                        if (asset.imageWidth > 0 && asset.imageHeight > 0) append(" · ${asset.imageWidth}×${asset.imageHeight}")
                                        if (asset.durationMs > 0L) append(" · ${asset.durationMs / 1000}s")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.LightGray,
                                )
                                val top = pendingSuggestions.firstOrNull()
                                if (top != null) {
                                    Text(
                                        "Top suggestion: Scene ${top.sceneNumber} (${top.sceneName}) · ${top.confidencePercent}% confidence" +
                                            if (top.uncertain) " · uncertain (please confirm)" else "",
                                        color = if (top.uncertain) Color(0xFFFFC66D) else Color(0xFF83D9C4),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    if (top.matchedSignals.isNotEmpty()) {
                                        Text("Signals: ${top.matchedSignals.joinToString("; ")}", style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    pendingSuggestions.forEach { suggestion ->
                                        OutlinedButton(onClick = {
                                            attachConfirmed(asset, suggestion.sceneId, suggestion.requirementId)
                                        }) {
                                            Text("Attach S${suggestion.sceneNumber} (${suggestion.confidencePercent}%)")
                                        }
                                    }
                                    TextButton(onClick = { pendingMatchAsset = null; pendingSuggestions = emptyList() }) {
                                        Text("Keep unmatched")
                                    }
                                }
                            }
                        }
                    }
                }

                if (activeTab == "MISSING") {
                    items(requirements, key = { it.id }) { req ->
                        Column(
                            modifier = Modifier.fillMaxWidth()
                                .background(Color(0xFF1D1D28), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "${req.id} · Scene ${req.sceneNumber}: ${req.sceneName} · ${req.status.name.replace('_', ' ')}",
                                color = if (req.status == AssetRequirementStatus.ATTACHED) Color(0xFF83D9C4) else Color(0xFFFFC66D),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(req.depiction, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text("Why needed: ${req.sceneNeedReason}", style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                            Text(
                                "Type: ${req.mediaType.name} · Aspect: ${req.preferredAspectRatio} · Min: ${req.minRecommendedResolution} · Format: ${req.preferredFormat}",
                                style = MaterialTheme.typography.labelSmall, color = Color(0xFFAAAAB8),
                            )
                            if (req.searchKeywords.isNotEmpty()) {
                                Text("Keywords: ${req.searchKeywords.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8FC8FF))
                            }
                            if (req.autoDownloadAttempted && req.autoFailureReason.isNotBlank()) {
                                Text("Auto-download failed: ${req.autoFailureReason}", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFF8A80))
                            }
                            val attachedId = req.attachedAssetId
                            if (req.status == AssetRequirementStatus.ATTACHED && !attachedId.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        "Attached asset: $attachedId",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF83D9C4),
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                                    TextButton(onClick = { detachConfirmed(req.sceneId, attachedId) }) {
                                        Text("Detach", color = Color(0xFFFF8A80), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    req.candidates.forEach { candidate ->
                                        TextButton(onClick = { openUrl(candidate.sourcePageUrl) }) {
                                            Text(
                                                if (candidate.directDownloadUrl != null) "Source: ${candidate.provider}"
                                                else "Search ${candidate.provider}",
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                        candidate.directDownloadUrl?.let { dlUrl ->
                                            TextButton(onClick = { openUrl(dlUrl) }) {
                                                Text("Direct DL", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    item(key = "library-summary") {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "Imported images: ${categories.importedImages.size} · Imported videos: ${categories.importedVideos.size} · Auto-downloaded: ${categories.autoDownloaded.size}",
                                style = MaterialTheme.typography.labelSmall, color = Color(0xFF83D9C4),
                            )
                            Text(
                                "Assigned to scenes: ${categories.assignedToScenes.size} · Unmatched: ${categories.unmatched.size} · Unused: ${categories.unused.size} · Invalid: ${categories.invalid.size}",
                                style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFC66D),
                            )
                        }
                    }
                    items(libraryAssets, key = { it.id }) { asset ->
                        val isAssigned = categories.assignedToScenes.any { it.id == asset.id }
                        val categoryPath = ManualAssetAcquisitionEngine.logicalCategoryPath(asset, isAssigned)
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .background(Color(0xFF1D1D28), RoundedCornerShape(8.dp))
                                .padding(8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(asset.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                Text(
                                    "${asset.type.name} · ${asset.provider} · ${if (isAssigned) "Assigned" else "Unused"}",
                                    style = MaterialTheme.typography.labelSmall, color = Color.LightGray,
                                )
                                Text(
                                    categoryPath,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF8FC8FF),
                                )
                            }
                            TextButton(onClick = {
                                pendingMatchAsset = asset
                                pendingSuggestions = ManualAssetAcquisitionEngine.matchImportedAssetToRequirements(
                                    asset,
                                    project.copy(assetRequirements = requirements),
                                )
                            }) { Text("Match") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
