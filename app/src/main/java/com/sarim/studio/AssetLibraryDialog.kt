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

@Composable
fun AssetLibraryDialog(
    assetStore: AssetStore,
    onDismiss: () -> Unit,
    onAddToTimeline: (AssetRecord) -> Unit,
) {
    var assets by remember { mutableStateOf<List<AssetRecord>>(emptyList()) }
    var message by remember { mutableStateOf("Loading your imported assets…") }
    var filter by remember { mutableStateOf("ALL") }
    LaunchedEffect(assetStore) {
        runCatching { assetStore.list() }
            .onSuccess { assets = it; message = if (it.isEmpty()) "No assets imported yet. Browse online or import files first." else "${it.size} assets in your library." }
            .onFailure { message = "Could not read asset library: ${it.message}" }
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
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
