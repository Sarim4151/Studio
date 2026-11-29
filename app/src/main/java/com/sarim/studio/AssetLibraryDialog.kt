package com.sarim.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.sarim.studio.data.AssetStore
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@Composable
fun AssetLibraryDialog(
    assetStore: AssetStore,
    onDismiss: () -> Unit,
    onAddToTimeline: (AssetRecord) -> Unit,
) {
    var assets by remember { mutableStateOf<List<AssetRecord>>(emptyList()) }
    var message by remember { mutableStateOf("Loading your imported assets…") }
    var filter by remember { mutableStateOf("ALL") }
    var referencedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var projectScanSucceeded by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<AssetRecord?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(assetStore) {
        runCatching {
            val loadedAssets = assetStore.list()
            val usedIds = assetStore.referencedAssetIds()
            loadedAssets to usedIds
        }.onSuccess { (loadedAssets, usedIds) ->
            assets = loadedAssets
            referencedIds = usedIds
            projectScanSucceeded = true
            message = if (loadedAssets.isEmpty()) "No assets imported yet. Browse online or import files first." else "${loadedAssets.size} assets in your library."
        }.onFailure { message = "Could not safely inspect projects and assets: ${it.message}. Deletion is disabled until the scan succeeds." }
    }
    val visible = assets.filter { asset ->
        (filter == "ALL" || asset.type.name == filter) &&
            asset.type in setOf(AssetType.IMAGE, AssetType.TEXTURE, AssetType.VIDEO, AssetType.AUDIO)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Asset library · ${assets.size}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 560.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("ALL", "IMAGE", "VIDEO", "AUDIO").forEach { type ->
                        TextButton(onClick = { filter = type }) {
                            Text(if (filter == type) "✓ $type" else type)
                        }
                    }
                }
                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(visible, key = { it.id }) { asset ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    if (asset.type == AssetType.IMAGE || asset.type == AssetType.TEXTURE) {
                                        AsyncImage(
                                            model = runCatching { assetStore.uriFor(asset) }.getOrNull(),
                                            contentDescription = "Preview of ${asset.title}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(88.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(asset.title, style = MaterialTheme.typography.titleSmall)
                                        Text("${asset.type} · ${asset.provider}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        Text("${asset.byteSize / 1_000_000L} MB · ${asset.licenseId}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                if (asset.attribution.isNotBlank()) Text(asset.attribution, style = MaterialTheme.typography.bodySmall)
                                if (asset.restrictions.isNotBlank()) Text(asset.restrictions, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(
                                    onClick = { onAddToTimeline(asset) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(if (asset.type == AssetType.AUDIO) "Add audio track" else if (asset.type == AssetType.VIDEO) "Add video track" else "Add image layer") }
                                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                    TextButton(
                                        enabled = projectScanSucceeded && asset.id !in referencedIds,
                                        onClick = { deleteTarget = asset },
                                    ) { Text(if (asset.id in referencedIds) "Used by project" else "Delete unused asset") }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete asset?") },
            text = { Text("Delete ${target.title} from the offline library? Saved projects are checked first. Assets referenced by a project cannot be deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    val deleting = target
                    deleteTarget = null
                    message = "Checking saved projects before deletion…"
                    projectScanSucceeded = false
                    scope.launch {
                        runCatching { assetStore.deleteUnusedAsset(deleting.id) }
                            .onSuccess { result ->
                                when (result) {
                                    AssetStore.AssetDeleteResult.DELETED -> {
                                        assets = assets.filterNot { it.id == deleting.id }
                                        projectScanSucceeded = true
                                        message = "Asset deleted from the offline library."
                                    }
                                    AssetStore.AssetDeleteResult.IN_USE -> {
                                        runCatching { assetStore.referencedAssetIds() }
                                            .onSuccess {
                                                referencedIds = it
                                                projectScanSucceeded = true
                                                message = "This asset is used by a saved project and was kept."
                                            }
                                            .onFailure {
                                                projectScanSucceeded = false
                                                message = "This asset is in use. The project scan could not be refreshed, so deletion remains disabled."
                                            }
                                    }
                                    AssetStore.AssetDeleteResult.NOT_FOUND -> message = "Asset was already removed."
                                    AssetStore.AssetDeleteResult.CLEANUP_PENDING -> {
                                        projectScanSucceeded = true
                                        message = "The asset was kept in the library because its original file could not be safely deleted. Check storage access and retry later."
                                    }
                                }
                            }
                            .onFailure {
                                projectScanSucceeded = false
                                message = "Could not safely delete asset: ${it.message}. Deletion is disabled until the project scan succeeds."
                            }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}
