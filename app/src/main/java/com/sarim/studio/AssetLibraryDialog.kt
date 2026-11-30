package com.sarim.studio

import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sarim.studio.data.AssetStore
import com.sarim.studio.library.AssetApplyParams
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.library.AssetParamKey
import com.sarim.studio.library.AssetPreviewKind
import com.sarim.studio.library.LibraryAssetMetadata
import com.sarim.studio.library.LibraryCategory
import com.sarim.studio.library.LibraryFilterQuery
import com.sarim.studio.library.LibraryStorageSummary
import com.sarim.studio.library.LibraryUserState
import com.sarim.studio.library.UnifiedAssetRegistry
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.StudioScene
import kotlinx.coroutines.launch
import java.io.File

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AssetLibraryDialog(
    assetStore: AssetStore,
    onDismiss: () -> Unit,
    onAddToTimeline: (AssetRecord) -> Unit,
    activeScene: StudioScene? = null,
    selectedTrackId: String? = null,
    selectedClipId: String? = null,
    currentFrame: Int = 0,
    fps: Int = 24,
    onSceneUpdated: ((StudioScene, String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val packManager = remember(context) { AssetPackManager(context) }
    var importedAssets by remember { mutableStateOf<List<AssetRecord>>(emptyList()) }
    var catalog by remember { mutableStateOf<List<LibraryAssetMetadata>>(emptyList()) }
    var userState by remember { mutableStateOf(LibraryUserState()) }
    var storageSummary by remember { mutableStateOf(LibraryStorageSummary(0L, 0L, 0, 0)) }
    var referencedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var projectScanSucceeded by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<LibraryCategory?>(null) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var recentsOnly by remember { mutableStateOf(false) }
    var installedOnly by remember { mutableStateOf(false) }
    var selectedAsset by remember { mutableStateOf<LibraryAssetMetadata?>(null) }
    var deleteTarget by remember { mutableStateOf<AssetRecord?>(null) }
    var statusMessage by remember { mutableStateOf("Loading Creative Asset Library…") }

    // Customizable parameters for selected asset
    var paramDuration by remember { mutableFloatStateOf(0.5f) }
    var paramIntensity by remember { mutableFloatStateOf(0.7f) }
    var paramCustomText by remember { mutableStateOf("") }

    val scope = rememberCoroutineScope()
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) {
        onDispose { runCatching { previewPlayer?.release() } }
    }

    LaunchedEffect(assetStore, packManager) {
        runCatching {
            val loaded = assetStore.list()
            val used = assetStore.referencedAssetIds()
            val state = packManager.loadState()
            val all = UnifiedAssetRegistry.collectCatalog(packManager, loaded)
            val summary = packManager.storageSummary(loaded.sumOf { it.byteSize }, used.size)
            Triple(loaded, used, Triple(state, all, summary))
        }.onSuccess { (loaded, used, rest) ->
            importedAssets = loaded
            referencedIds = used
            userState = rest.first
            catalog = rest.second
            storageSummary = rest.third
            projectScanSucceeded = true
            if (selectedAsset == null) selectedAsset = rest.second.firstOrNull()
            statusMessage = "${rest.second.size} creative assets ready offline (${rest.third.totalBytes / 1024L} KB stored)."
        }.onFailure {
            statusMessage = "Library scan error: ${it.message}. Deletion disabled until scan succeeds."
        }
    }

    val filtered = remember(catalog, searchQuery, selectedCategory, favoritesOnly, recentsOnly, installedOnly, userState) {
        UnifiedAssetRegistry.filterCatalog(
            catalog,
            LibraryFilterQuery(
                searchQuery = searchQuery,
                category = selectedCategory,
                installedOnly = installedOnly,
                favoritesOnly = favoritesOnly,
                recentsOnly = recentsOnly,
            ),
            userState,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Creative Asset Library · ${catalog.size}")
                Text(
                    "Storage: ${storageSummary.totalBytes / 1024L} KB · Protected: ${storageSummary.protectedAssetCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth().heightIn(max = 580.dp)) {
                val isLandscape = maxWidth >= 560.dp

                val listPane: @Composable (Modifier) -> Unit = { mod ->
                    Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Search transitions, VFX, LUTs, rigs, audio…") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FilterChip(selected = !favoritesOnly && !recentsOnly && !installedOnly, onClick = {
                                favoritesOnly = false; recentsOnly = false; installedOnly = false
                            }, label = { Text("All") })
                            FilterChip(selected = favoritesOnly, onClick = { favoritesOnly = !favoritesOnly }, label = { Text("★ Favorites") })
                            FilterChip(selected = recentsOnly, onClick = { recentsOnly = !recentsOnly }, label = { Text("Recent") })
                            FilterChip(selected = installedOnly, onClick = { installedOnly = !installedOnly }, label = { Text("Offline") })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FilterChip(selected = selectedCategory == null, onClick = { selectedCategory = null }, label = { Text("All Categories") })
                            LibraryCategory.entries.forEach { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                    label = { Text(cat.label) },
                                )
                            }
                        }
                        Text(statusMessage, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            items(filtered, key = { it.id }) { item ->
                                val isFav = item.id in userState.favoriteIds
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedAsset = item
                                            paramDuration = if (item.category == LibraryCategory.PARTICLES_VFX) 4f else 0.5f
                                            paramCustomText = ""
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(8.dp).fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color(item.accentHex)),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(item.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "${item.category.label} · ${item.licenseId}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        TextButton(onClick = { userState = packManager.toggleFavorite(item.id) }) {
                                            Text(if (isFav) "★" else "☆")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val detailPane: @Composable (Modifier) -> Unit = { mod ->
                    val current = selectedAsset
                    Column(
                        modifier = mod.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (current == null) {
                            Text("Select an asset to preview, customize, and apply.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            if (current.previewKind == AssetPreviewKind.MEDIA_THUMBNAIL && current.externalAssetId != null) {
                                val rec = importedAssets.firstOrNull { it.id == current.externalAssetId }
                                if (rec != null) {
                                    AsyncImage(
                                        model = runCatching { assetStore.uriFor(rec) }.getOrNull(),
                                        contentDescription = current.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(8.dp)),
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(current.accentHex)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(current.previewKind.name.replace('_', ' '), color = Color.White, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Text(current.name, style = MaterialTheme.typography.titleMedium)
                            Text(current.description, style = MaterialTheme.typography.bodySmall)
                            Text("Creator: ${current.creator} · v${current.version}", style = MaterialTheme.typography.labelSmall)
                            Text("License: ${current.licenseId} · ${current.attributionText}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                            if (AssetParamKey.DURATION_SECONDS in current.supportedParams) {
                                Text("Duration: ${String.format(java.util.Locale.US, "%.1f", paramDuration)}s", style = MaterialTheme.typography.labelSmall)
                                Slider(value = paramDuration, onValueChange = { paramDuration = it }, valueRange = 0.2f..10f)
                            }
                            if (AssetParamKey.INTENSITY in current.supportedParams) {
                                Text("Intensity: ${(paramIntensity * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                                Slider(value = paramIntensity, onValueChange = { paramIntensity = it }, valueRange = 0.1f..1f)
                            }
                            if (AssetParamKey.CUSTOM_TEXT in current.supportedParams) {
                                OutlinedTextField(
                                    value = paramCustomText,
                                    onValueChange = { paramCustomText = it },
                                    label = { Text("Custom Text") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            if (current.previewKind == AssetPreviewKind.AUDIO_WAVEFORM && current.localRelativePath.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            previewPlayer?.release()
                                            previewPlayer = MediaPlayer().apply {
                                                setDataSource(File(current.localRelativePath).absolutePath)
                                                prepare()
                                                start()
                                            }
                                            statusMessage = "Playing preview: ${current.name}"
                                        }.onFailure { statusMessage = "Preview error: ${it.message}" }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("▶ Preview Audio") }
                            }

                            Button(
                                onClick = {
                                    userState = packManager.recordRecent(current.id)
                                    val rec = current.externalAssetId?.let { extId -> importedAssets.firstOrNull { it.id == extId } }
                                    if (rec != null) {
                                        onAddToTimeline(rec)
                                    } else if (activeScene != null && onSceneUpdated != null) {
                                        val (updated, msg) = UnifiedAssetRegistry.applyAsset(
                                            scene = activeScene,
                                            asset = current,
                                            selectedTrackId = selectedTrackId,
                                            selectedClipId = selectedClipId,
                                            currentFrame = currentFrame,
                                            fps = fps,
                                            params = AssetApplyParams(
                                                durationSeconds = paramDuration.coerceIn(0.1f, 30f),
                                                intensity = paramIntensity.coerceIn(0f, 1f),
                                                customText = paramCustomText,
                                            ),
                                        )
                                        onSceneUpdated(updated, msg)
                                        statusMessage = msg
                                    } else {
                                        statusMessage = "Open a project scene to apply ${current.name}."
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Apply to Timeline / Scene") }

                            current.externalAssetId?.let { extId ->
                                val rec = importedAssets.firstOrNull { it.id == extId }
                                if (rec != null) {
                                    TextButton(
                                        enabled = projectScanSucceeded && extId !in referencedIds,
                                        onClick = { deleteTarget = rec },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(if (extId in referencedIds) "Used by saved project" else "Delete unused imported asset")
                                    }
                                }
                            }
                        }
                    }
                }

                if (isLandscape) {
                    Row(modifier = Modifier.fillMaxWidth().fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        listPane(Modifier.weight(1.15f).fillMaxHeight())
                        detailPane(Modifier.weight(0.85f).fillMaxHeight())
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listPane(Modifier.fillMaxWidth().weight(1f, fill = false))
                        detailPane(Modifier.fillMaxWidth().heightIn(max = 210.dp))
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
            text = { Text("Delete ${target.title} from offline storage? Assets referenced by saved projects are protected.") },
            confirmButton = {
                TextButton(onClick = {
                    val deleting = target
                    deleteTarget = null
                    scope.launch {
                        runCatching { assetStore.deleteUnusedAsset(deleting.id) }
                            .onSuccess { result ->
                                if (result == AssetStore.AssetDeleteResult.DELETED) {
                                    importedAssets = importedAssets.filterNot { it.id == deleting.id }
                                    catalog = UnifiedAssetRegistry.collectCatalog(packManager, importedAssets)
                                    selectedAsset = catalog.firstOrNull()
                                    statusMessage = "Deleted unused asset."
                                } else {
                                    statusMessage = "Kept asset: $result"
                                }
                            }
                            .onFailure { statusMessage = "Delete failed: ${it.message}" }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}
