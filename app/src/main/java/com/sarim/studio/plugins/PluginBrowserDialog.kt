package com.sarim.studio.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun PluginBrowserDialog(
    registry: StudioPluginRegistry = remember { StudioPluginRegistry.builtInCatalog() },
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<PluginCategory?>(null) }
    val categories = listOf(
        null to "All",
        PluginCategory.VISUALS to "Visuals",
        PluginCategory.ANIMATION to "Animation",
        PluginCategory.AUDIO to "Audio",
        PluginCategory.THREE_D to "3D",
        PluginCategory.AI_ASSISTANCE to "AI",
        PluginCategory.ASSET_SOURCES to "Assets",
        PluginCategory.WORKFLOW to "Workflow",
    )
    val visiblePlugins = registry.all().filter { plugin ->
        (selectedCategory == null || plugin.category == selectedCategory) &&
            (query.isBlank() || plugin.name.contains(query, true) ||
                plugin.description.contains(query, true) || plugin.id.contains(query, true))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Plugin Library") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Explore Studio tools and planned extensions. Planned entries are a roadmap, not installed features.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.LightGray,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search plugins") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories) { (category, label) ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text(label) },
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 430.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(visiblePlugins, key = StudioPluginDescriptor::id) { plugin ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF171720)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                androidx.compose.foundation.layout.Row {
                                    Text(plugin.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        if (plugin.maturity == PluginMaturity.INTEGRATED) "INTEGRATED" else "PLANNED",
                                        color = if (plugin.maturity == PluginMaturity.INTEGRATED) Color(0xFF83D9C4) else Color(0xFFFFCC80),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                Text(plugin.description, style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                                Text(
                                    "${plugin.category.name.replace('_', ' ')}  ·  ${if (plugin.worksOffline) "Offline capable" else "Network may be required"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFAAAAB8),
                                )
                                Text(
                                    plugin.capabilities.joinToString(" · ") { it.name.lowercase().replace('_', ' ') },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.Gray,
                                )
                            }
                        }
                    }
                    if (visiblePlugins.isEmpty()) item { Text("No plugins match this search.", color = Color.Gray) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
