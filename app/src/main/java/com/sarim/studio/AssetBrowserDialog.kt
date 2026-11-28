package com.sarim.studio

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sarim.studio.data.AssetDownloadManager
import com.sarim.studio.data.AssetProviderCatalog
import com.sarim.studio.data.RemoteAssetResult
import kotlinx.coroutines.launch

@Composable
fun AssetBrowserDialog(
    downloadManager: AssetDownloadManager,
    onDismiss: () -> Unit,
    onDownloadQueued: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val providers = remember { AssetProviderCatalog.providers }
    var query by remember { mutableStateOf("") }
    var selectedProvider by remember { mutableStateOf("all") }
    var results by remember { mutableStateOf<List<RemoteAssetResult>>(emptyList()) }
    var message by remember { mutableStateOf("Search across free image collections and open-media catalogues.") }
    var searching by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Online asset library") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 560.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search images, artwork, space, textures…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(onClick = { selectedProvider = "all" }) {
                        Text(if (selectedProvider == "all") "✓ All sources" else "All sources")
                    }
                    providers.forEach { source ->
                        TextButton(onClick = { selectedProvider = source.providerName }) {
                            Text(if (selectedProvider == source.providerName) "✓ ${source.providerName}" else source.providerName)
                        }
                    }
                }
                Button(
                    onClick = {
                        searching = true
                        results = emptyList()
                        message = "Searching selected free catalogues…"
                        scope.launch {
                            val sources = if (selectedProvider == "all") providers else providers.filter { it.providerName == selectedProvider }
                            val merged = mutableListOf<RemoteAssetResult>()
                            val failures = mutableListOf<String>()
                            // Query sources one at a time to respect provider rate limits and keep phone networking modest.
                            for (source in sources) {
                                runCatching { source.search(query, limit = 8) }
                                    .onSuccess { merged += it }
                                    .onFailure { failures += "${source.providerName}: ${it.message ?: "unavailable"}" }
                            }
                            results = merged.distinctBy { "${it.provider}:${it.id}" }
                            message = buildString {
                                append("${results.size} results from ${sources.size} selected sources")
                                if (failures.isNotEmpty()) append(" · ${failures.size} sources unavailable")
                                if (results.isEmpty() && failures.isEmpty()) append(" · Try a broader search")
                            }
                            searching = false
                        }
                    },
                    enabled = query.isNotBlank() && !searching,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (searching) "Searching…" else if (selectedProvider == "all") "Search all sources" else "Search source") }
                Text("Powered by Poly Haven · CC0 HDRIs, PBR textures and 3D models", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)\n                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(results, key = { "${it.provider}:${it.id}" }) { asset ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(asset.title, style = MaterialTheme.typography.titleSmall)
                                Text("${asset.provider}  ·  ${asset.assetType}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text("By: ${asset.creator.ifBlank { "Creator not supplied" }}", style = MaterialTheme.typography.bodySmall)
                                Text("Rights: ${asset.licenseId}", style = MaterialTheme.typography.bodySmall)\n                                Text("Format: ${asset.mimeType}", style = MaterialTheme.typography.bodySmall)
                                if (asset.restrictions.isNotBlank()) {
                                    Text(asset.restrictions, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(asset.sourcePageUrl)))
                                    }) { Text("Source / rights") }
                                    TextButton(onClick = {
                                        runCatching { downloadManager.enqueue(asset) }
                                            .onSuccess {
                                                message = "Best available source file queued: ${asset.title}"
                                                onDownloadQueued()
                                            }
                                            .onFailure { message = "Download failed: ${it.message}" }
                                    }) { Text("Download best quality") }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
