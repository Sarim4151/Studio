package com.sarim.studio

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import com.sarim.studio.data.AssetProvider
import com.sarim.studio.data.NasaImagesProvider
import com.sarim.studio.data.RemoteAssetResult
import com.sarim.studio.data.WikimediaCommonsProvider
import kotlinx.coroutines.launch

@Composable
fun AssetBrowserDialog(
    downloadManager: AssetDownloadManager,
    onDismiss: () -> Unit,
    onDownloadQueued: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selectedProvider by remember { mutableStateOf("commons") }
    var results by remember { mutableStateOf<List<RemoteAssetResult>>(emptyList()) }
    var message by remember { mutableStateOf("Search Wikimedia Commons or NASA's image library.") }
    var searching by remember { mutableStateOf(false) }

    val provider: AssetProvider = if (selectedProvider == "nasa") NasaImagesProvider() else WikimediaCommonsProvider()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Online asset library") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 540.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search images") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { selectedProvider = "commons" }) {
                        Text(if (selectedProvider == "commons") "✓ Wikimedia" else "Wikimedia")
                    }
                    TextButton(onClick = { selectedProvider = "nasa" }) {
                        Text(if (selectedProvider == "nasa") "✓ NASA" else "NASA")
                    }
                }
                Button(
                    onClick = {
                        searching = true
                        message = "Searching $selectedProvider…"
                        scope.launch {
                            runCatching { provider.search(query) }
                                .onSuccess {
                                    results = it
                                    message = if (it.isEmpty()) "No results. Try another search." else "${it.size} results"
                                }
                                .onFailure { message = "Search failed: ${it.message}" }
                            searching = false
                        }
                    },
                    enabled = query.isNotBlank() && !searching,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (searching) "Searching…" else "Search online") }
                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(results, key = RemoteAssetResult::id) { asset ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(asset.title, style = MaterialTheme.typography.titleSmall)
                                Text("By: ${asset.creator.ifBlank { "Creator not supplied" }}", style = MaterialTheme.typography.bodySmall)
                                Text("Licence: ${asset.licenseId}", style = MaterialTheme.typography.bodySmall)
                                if (asset.restrictions.isNotBlank()) {
                                    Text(asset.restrictions, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(asset.sourcePageUrl)))
                                    }) { Text("Source") }
                                    TextButton(onClick = {
                                        runCatching { downloadManager.enqueue(asset) }
                                            .onSuccess {
                                                message = "Download queued: ${asset.title}"
                                                onDownloadQueued()
                                            }
                                            .onFailure { message = "Download failed: ${it.message}" }
                                    }) { Text("Download") }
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
