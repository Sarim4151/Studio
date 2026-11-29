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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    var message by remember { mutableStateOf("Search stock photos, video clips and open-media catalogues.") }
    var searching by remember { mutableStateOf(false) }
    var showApiKeys by remember { mutableStateOf(false) }
    var pexelsKey by remember { mutableStateOf("") }
    var pixabayKey by remember { mutableStateOf("") }
    var freesoundKey by remember { mutableStateOf("") }
    var keysMessage by remember { mutableStateOf("") }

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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { showApiKeys = true }, modifier = Modifier.weight(1f)) { Text("API keys") }
                    Text("Pixabay (recommended) & Pexels (optional) use encrypted API keys", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
                Button(
                    onClick = {
                        searching = true
                        results = emptyList()
                        message = "Searching selected free catalogues…"
                        scope.launch {
                            val requested = if (selectedProvider == "all") providers else providers.filter { it.providerName == selectedProvider }
                            val sources = requested.filter { !it.requiresApiKey || it.isConfigured }
                            val missingKeys = requested.filter { it.requiresApiKey && !it.isConfigured }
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
                                append("${results.size} results from ${sources.size} available sources")
                                if (missingKeys.isNotEmpty()) append(" · API key needed: ${missingKeys.joinToString { it.providerName }}")
                                if (failures.isNotEmpty()) append(" · ${failures.size} sources unavailable")
                                if (results.isEmpty() && failures.isEmpty()) append(" · Try a broader search")
                            }
                            searching = false
                        }
                    },
                    enabled = query.isNotBlank() && !searching,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (searching) "Searching…" else if (selectedProvider == "all") "Search all sources" else "Search source") }
                Text("Powered by Poly Haven · CC0 HDRIs, PBR textures and 3D models", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(results, key = { "${it.provider}:${it.id}" }) { asset ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    AsyncImage(
                                        model = asset.previewUrl.takeIf { it.startsWith("https://", ignoreCase = true) },
                                        contentDescription = "Preview of ${asset.title}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(88.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(asset.title, style = MaterialTheme.typography.titleSmall)
                                        Text("${asset.provider}  ·  ${asset.assetType}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        val metaLine = buildString {
                                            append(asset.mimeType)
                                            if (asset.width > 0 && asset.height > 0) append(" · ${asset.width}×${asset.height}")
                                            if (asset.durationMs > 0L) append(" · ${asset.durationMs / 1000}s")
                                        }
                                        Text(metaLine, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                Text("By: ${asset.creator.ifBlank { "Creator not supplied" }}", style = MaterialTheme.typography.bodySmall)
                                Text("Rights: ${asset.licenseId}", style = MaterialTheme.typography.bodySmall)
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
    if (showApiKeys) {
        AlertDialog(
            onDismissRequest = { showApiKeys = false },
            title = { Text("Stock library API keys") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter your own keys. They are encrypted with Android Keystore and kept on this device.", style = MaterialTheme.typography.bodySmall)
                    Text("Pexels: ${if (providers.first { it.providerName == "Pexels" }.isConfigured) "configured" else "not configured"} · Pixabay: ${if (providers.first { it.providerName == "Pixabay" }.isConfigured) "configured" else "not configured"} · Freesound: ${if (providers.first { it.providerName == "Freesound" }.isConfigured) "configured" else "not configured"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(
                        value = pexelsKey, onValueChange = { pexelsKey = it },
                        label = { Text("Pexels API key") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = pixabayKey, onValueChange = { pixabayKey = it },
                        label = { Text("Pixabay API key") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.pexels.com/api/"))) }) { Text("Get Pexels API key") }
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://pixabay.com/api/docs/"))) }) { Text("Get Pixabay API key") }
                    OutlinedTextField(
                        value = freesoundKey, onValueChange = { freesoundKey = it },
                        label = { Text("Freesound API token") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://freesound.org/apiv2/apply"))) }) { Text("Get Freesound API token") }
                    if (keysMessage.isNotBlank()) Text(keysMessage, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching {
                        if (pexelsKey.isNotBlank()) AssetProviderCatalog.saveApiKey("Pexels", pexelsKey)
                        if (pixabayKey.isNotBlank()) AssetProviderCatalog.saveApiKey("Pixabay", pixabayKey)
                        if (freesoundKey.isNotBlank()) AssetProviderCatalog.saveApiKey("Freesound", freesoundKey)
                    }.onSuccess { keysMessage = "Encrypted keys saved."; showApiKeys = false }
                        .onFailure { keysMessage = "Could not save keys: ${it.message}" }
                }) { Text("Save keys") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        runCatching {
                            AssetProviderCatalog.saveApiKey("Pexels", "")
                            AssetProviderCatalog.saveApiKey("Pixabay", "")
                            AssetProviderCatalog.saveApiKey("Freesound", "")
                        }.onSuccess { pexelsKey = ""; pixabayKey = ""; keysMessage = "All three API keys cleared." }
                            .onFailure { keysMessage = "Could not clear keys: ${it.message}" }
                    }) { Text("Clear keys") }
                    TextButton(onClick = { showApiKeys = false }) { Text("Cancel") }
                }
            },
        )
    }
}
