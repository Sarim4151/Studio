package com.sarim.studio

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SkipPrevious
import com.sarim.studio.data.AssetDownloadManager
import com.sarim.studio.data.AssetStore
import com.sarim.studio.data.AssetProviderCatalog
import com.sarim.studio.data.ProjectStore
import com.sarim.studio.data.ProjectEditHistory
import com.sarim.studio.ai.DirectorPlan
import com.sarim.studio.ai.ProductionBrief
import com.sarim.studio.ai.ResearchRepository
import com.sarim.studio.ai.executeTracked
import com.sarim.studio.editor.Phase2DirectorOrchestrator
import com.sarim.studio.editor.TimelineEditor
import com.sarim.studio.editor.MotionPreset
import com.sarim.studio.editor.AssetTimelineAttachment
import com.sarim.studio.editor.TimelinePlaybackClock
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.ArtworkMaskPoint
import com.sarim.studio.model.ArtworkPartDefinition
import com.sarim.studio.editor.ArtworkDecomposer
import com.sarim.studio.editor.ColorRegionSegmenter
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.ParticleEmitter
import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigBoneRole
import com.sarim.studio.model.DrawingPoint
import com.sarim.studio.model.DrawingStroke
import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.FrameDrawingTrack
import com.sarim.studio.model.CameraKeyframe
import com.sarim.studio.model.SceneCamera
import com.sarim.studio.model.SceneImage
import com.sarim.studio.model.SceneEffect
import com.sarim.studio.model.SceneEffectType
import com.sarim.studio.editor.FrameDrawingEditor
import com.sarim.studio.model.BoneInfluence
import com.sarim.studio.model.CharacterIKConstraint
import com.sarim.studio.render.CharacterMeshFactory
import com.sarim.studio.model.RigKeyframe
import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.KeyframeEasing
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import com.sarim.studio.render.ProceduralGraphicRenderer
import com.sarim.studio.render.CharacterRigSampler
import com.sarim.studio.render.CameraSampler
import com.sarim.studio.render.CameraPose
import com.sarim.studio.render.SceneFrameResolver
import com.sarim.studio.editor.CharacterMeshEditor
import com.sarim.studio.editor.CharacterRigEditor
import com.sarim.studio.editor.LocomotionAnimationGenerator
import com.sarim.studio.editor.RigMotionPreset
import com.sarim.studio.editor.AutoMotionBrief
import com.sarim.studio.editor.AutoMotionDataPoint
import com.sarim.studio.editor.AutoMotionStyle
import com.sarim.studio.editor.AutoMotionPreset
import com.sarim.studio.editor.AutoMotionGraphicsGenerator
import com.sarim.studio.editor.ResearchAssistedProductionPipeline
import com.sarim.studio.editor.AutoMotionAssetPlanner
import com.sarim.studio.editor.AutoMotionVideoAttachment
import com.sarim.studio.editor.AutoMotionVideoSource
import com.sarim.studio.editor.AutoMotionNarrationAudio
import com.sarim.studio.media.VideoPreviewDialog
import com.sarim.studio.media.Mp4VideoExporter
import com.sarim.studio.media.VideoExportValidator
import com.sarim.studio.media.SegmentedRenderCoordinator
import com.sarim.studio.media.AudioPreviewDialog
import com.sarim.studio.media.OnDeviceNarrationSynthesizer
import com.sarim.studio.media.TimelineAudioResolver
import com.sarim.studio.media.readAudioSourceMetadata
import com.sarim.studio.media.readVideoSourceMetadata
import com.sarim.studio.media.VideoTiming
import com.sarim.studio.media.TimelineMediaResolver
import com.sarim.studio.media.VideoFrameCompositor
import com.sarim.studio.media.SceneFrameRenderer
import com.sarim.studio.plugins.PluginBrowserDialog
import com.sarim.studio.device.DeviceCapabilityDialog
import com.sarim.studio.device.DeviceCapabilityProfiler
import com.sarim.studio.device.AdaptivePreviewDimensions
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

private data class AudioPreviewRequest(val uri: String, val positionMs: Long, val playbackRate: Float, val volume: Float)

private class AdaptivePreviewBitmapHolder {
    private var bitmap: Bitmap? = null
    fun obtain(width: Int, height: Int): Bitmap {
        val current = bitmap
        if (current == null || current.width != width || current.height != height || current.isRecycled) {
            current?.recycle()
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap = it }
        }
        return current
    }
    fun release() {
        bitmap?.takeUnless { it.isRecycled }?.recycle()
        bitmap = null
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val projectStore = ProjectStore(applicationContext)
        val assetStore = AssetStore(applicationContext)
        AssetProviderCatalog.configure(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFFB8A6FF),
                secondary = Color(0xFF83D9C4),
                background = Color(0xFF0B0B10),
                surface = Color(0xFF171720),
            )) {
                StudioApp(projectStore, assetStore)
            }
        }
    }
}

@Composable
private fun StudioApp(projectStore: ProjectStore, assetStore: AssetStore) {
    val scope = rememberCoroutineScope()
    var projects by remember { mutableStateOf<List<StudioProject>>(emptyList()) }
    var selected by remember { mutableStateOf<StudioProject?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var showDeviceProfile by remember { mutableStateOf(false) }

    suspend fun refresh() {
        projects = projectStore.listProjects()
        loading = false
    }

    LaunchedEffect(Unit) { refresh() }

    Surface(Modifier.fillMaxSize(), color = Color(0xFF0B0B10)) {
        if (selected == null) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(22.dp)) {
                Text("STUDIO", color = Color(0xFFB8A6FF), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("Make something\nextraordinary.", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text("Your motion graphics workspace", color = Color(0xFFAAAAB8))
                Spacer(Modifier.height(24.dp))
                Button(onClick = { showCreate = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("＋  New project")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { showDeviceProfile = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Device & rendering profile")
                }
                Spacer(Modifier.height(24.dp))
                Text("RECENT PROJECTS", color = Color(0xFFAAAAB8), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(10.dp))
                when {
                    loading -> Text("Loading projects…", color = Color.LightGray)
                    projects.isEmpty() -> Text("Your projects will appear here.", color = Color.Gray)
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(projects, key = StudioProject::id) { project ->
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable { selected = project },
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF171720)),
                            ) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(project.title, fontWeight = FontWeight.SemiBold)
                                    Text("${project.width} × ${project.height}  •  ${project.framesPerSecond} fps  •  ${project.scenes.size} scenes",
                                        color = Color(0xFFAAAAB8), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            ProjectEditor(
                project = selected!!,
                assetStore = assetStore,
                onBack = { selected = null },
                onSave = { updated ->
                    projectStore.save(updated)
                    selected = updated
                    refresh()
                },
            )
        }
    }

    if (showDeviceProfile) {
        DeviceCapabilityDialog(onDismiss = { showDeviceProfile = false })
    }

    if (showCreate) {
        var title by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("New project") },
            text = {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Project name") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    showCreate = false
                    scope.launch {
                        selected = projectStore.create(title)
                        refresh()
                    }
                }) { Text("Create") }
            },
            dismissButton = { OutlinedButton(onClick = { showCreate = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ProjectEditor(
    project: StudioProject,
    assetStore: AssetStore,
    onBack: () -> Unit,
    onSave: suspend (StudioProject) -> Unit,
) {
    var current by remember(project.id) { mutableStateOf(project) }
    var history by remember(project.id) { mutableStateOf(ProjectEditHistory()) }
    var saveStatus by remember(project.id) { mutableStateOf("All changes saved") }
    var currentFrame by remember(project.id) { mutableStateOf(0f) }
    var selectedTimelineClipId by remember(project.id) { mutableStateOf<String?>(null) }
    var selectedKeyframeProperty by remember(project.id) { mutableStateOf(AnimatedProperty.OPACITY) }
    var showMotionMenu by remember(project.id) { mutableStateOf(false) }
    var timelineZoom by remember(project.id) { mutableStateOf(1f) }
    var showAddMenu by remember(project.id) { mutableStateOf(false) }
    var showNarrationDraft by remember(project.id) { mutableStateOf(false) }
    var isGeneratingNarration by remember(project.id) { mutableStateOf(false) }
    var isPlaying by remember(project.id) { mutableStateOf(false) }
    var selectedBoneId by remember(project.id) { mutableStateOf("upper_arm_r") }
    var selectedRigId by remember(project.id) { mutableStateOf<String?>(null) }
    var showBoneRoleMenu by remember(project.id) { mutableStateOf(false) }
    var showFrameDrawingDialog by remember(project.id) { mutableStateOf(false) }
    var selectedDrawingTrackId by remember(project.id) { mutableStateOf<String?>(null) }
    var boneRotationDraft by remember(project.id) { mutableStateOf(125f) }
    var boneLengthDraft by remember(project.id) { mutableStateOf(0.14f) }
    var boneRestRotationDraft by remember(project.id) { mutableStateOf(0f) }
    var cameraZoomDraft by remember(project.id) { mutableStateOf(1f) }
    var cameraOffsetXDraft by remember(project.id) { mutableStateOf(0f) }
    var cameraOffsetYDraft by remember(project.id) { mutableStateOf(0f) }
    var cameraRotationDraft by remember(project.id) { mutableStateOf(0f) }
    var ikTargetX by remember(project.id) { mutableStateOf(0.72f) }
    var ikTargetY by remember(project.id) { mutableStateOf(0.40f) }
    var draggedIkTarget by remember(project.id) { mutableStateOf<Offset?>(null) }
    var draggedMeshVertex by remember(project.id) { mutableStateOf<Int?>(null) }
    var draggedMeshVertexPosition by remember(project.id) { mutableStateOf<Offset?>(null) }
    var selectedMeshVertex by remember(project.id) { mutableStateOf(0) }
    var selectedSceneImageId by remember(project.id) { mutableStateOf<String?>(null) }
    var imageXDraft by remember(project.id) { mutableStateOf(0.58f) }
    var imageYDraft by remember(project.id) { mutableStateOf(0.28f) }
    var imageWidthDraft by remember(project.id) { mutableStateOf(0.34f) }
    var imageHeightDraft by remember(project.id) { mutableStateOf(0.48f) }
    var imageOpacityDraft by remember(project.id) { mutableStateOf(0.96f) }
    var triangleA by remember(project.id) { mutableStateOf(0) }
    var triangleB by remember(project.id) { mutableStateOf(1) }
    var triangleC by remember(project.id) { mutableStateOf(2) }
    var selectedMeshTriangle by remember(project.id) { mutableStateOf(0) }
    var meshVertexX by remember(project.id) { mutableStateOf(0.5f) }
    var meshVertexY by remember(project.id) { mutableStateOf(0.5f) }
    var meshWeightBoneId by remember(project.id) { mutableStateOf("upper_arm_r") }
    var meshWeight by remember(project.id) { mutableStateOf(1f) }
    var meshBrushRadius by remember(project.id) { mutableStateOf(0.35f) }
    var assetCount by remember { mutableStateOf(0) }
    var pendingCount by remember { mutableStateOf(0) }
    var showAutoGenerator by remember { mutableStateOf(false) }
    var isGeneratingAuto by remember { mutableStateOf(false) }
    var autoGenerationStatus by remember { mutableStateOf<String?>(null) }
    var showProductionAuditNotes by remember { mutableStateOf(false) }
    var productionAuditNotesForDialog by remember { mutableStateOf<List<String>>(emptyList()) }
    var showAssetBrowser by remember { mutableStateOf(false) }
    var showMissingAssets by remember { mutableStateOf(false) }
    var showMultitrackEditor by remember { mutableStateOf(false) }
    var showAiAutoEdit by remember { mutableStateOf(false) }
    var showAssetLibrary by remember { mutableStateOf(false) }
    var showDirector by remember { mutableStateOf(false) }
    var isGeneratingDirector by remember { mutableStateOf(false) }
    var directorGenerationStatus by remember { mutableStateOf<String?>(null) }
    var executingDirectorActionId by remember(project.id) { mutableStateOf<String?>(null) }
    var showPluginBrowser by remember { mutableStateOf(false) }
    var previewVideoRequest by remember { mutableStateOf<Triple<String, Long, Float>?>(null) }
    var previewAudioRequest by remember { mutableStateOf<AudioPreviewRequest?>(null) }
    var exportProgress by remember { mutableStateOf<Float?>(null) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var pendingSegmentTreeUri by remember { mutableStateOf<Uri?>(null) }
    var pendingSegmentProject by remember { mutableStateOf<StudioProject?>(null) }
    var pendingSingleExportProject by remember { mutableStateOf<StudioProject?>(null) }
    var pendingArtworkAsset by remember(project.id) { mutableStateOf<AssetRecord?>(null) }
    val context = LocalContext.current
    val autosaveStore = remember(context) { ProjectStore(context.applicationContext) }
    var renderPolicy by remember(context) { mutableStateOf(DeviceCapabilityProfiler.currentRenderPolicy(context)) }
    val previewBitmapHolder = remember(project.id) { AdaptivePreviewBitmapHolder() }
    val previewBitmapPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    }
    DisposableEffect(previewBitmapHolder) {
        onDispose { previewBitmapHolder.release() }
    }
    val maxFrame = (current.scenes.sumOf { it.durationFrames.toLong() }
        .takeIf { it > 0L } ?: current.durationFrames.toLong()).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt() - 1
    val previewFps = minOf(current.framesPerSecond.coerceIn(1, 240), renderPolicy.previewFrameRate)
    val selectedTimelineClip = current.scenes.firstNotNullOfOrNull { scene ->
        scene.tracks.firstNotNullOfOrNull { track ->
            track.clips.firstOrNull { it.id == selectedTimelineClipId }?.let { Triple(scene, track, it) }
        }
    }
    val renderer = remember(context) { ProceduralGraphicRenderer(context.filesDir.resolve("assets")) }
    val previewVideoCompositor = remember(context, renderPolicy.maxConcurrentVideoDecoders) {
        VideoFrameCompositor(context, renderPolicy.maxConcurrentVideoDecoders)
    }
    DisposableEffect(previewVideoCompositor) {
        onDispose { previewVideoCompositor.close() }
    }
    val scope = rememberCoroutineScope()
    val directorTools = remember { com.sarim.studio.ai.DirectorProductionTools.createRegistry() }
    val downloadManager = remember(context) { AssetDownloadManager(context) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        if (uri != null) {
            val exportProject = pendingSingleExportProject ?: current
            pendingSingleExportProject = null
            exportProgress = 0f
            exportJob = scope.launch {
                try {
                    val result = Mp4VideoExporter.export(context, exportProject, uri) { completed, total ->
                        exportProgress = completed.toFloat() / total.coerceAtLeast(1)
                    }
                    Toast.makeText(
                        context,
                        "MP4 exported · ${result.width}×${result.height} · ${result.framesPerSecond} fps" +
                            if (result.provenanceUri != null) " · provenance report saved" else " · provenance sidecar unavailable for this document provider",
                        Toast.LENGTH_LONG,
                    ).show()
                } catch (cancelled: CancellationException) {
                    Toast.makeText(context, "Export cancelled", Toast.LENGTH_SHORT).show()
                    throw cancelled
                } catch (error: Throwable) {
                    Toast.makeText(context, "Export failed: ${error.message}", Toast.LENGTH_LONG).show()
                } finally {
                    exportProgress = null
                    exportJob = null
                }
            }
        } else {
            pendingSingleExportProject = null
        }
    }

    val segmentedFinalPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { finalUri ->
        val treeUri = pendingSegmentTreeUri
        val exportProject = pendingSegmentProject
        if (finalUri != null && treeUri != null && exportProject != null) {
            exportProgress = 0f
            exportJob = scope.launch {
                try {
                    val result = SegmentedRenderCoordinator.renderAndStitch(
                        context, exportProject, treeUri, finalUri,
                    ) { completedSegments, totalSegments, segmentFrame, segmentFrames ->
                        val fraction = (completedSegments + segmentFrame.toFloat() / segmentFrames.coerceAtLeast(1)) /
                            totalSegments.coerceAtLeast(1)
                        exportProgress = fraction.coerceIn(0f, 1f)
                    }
                    Toast.makeText(
                        context,
                        "Segmented MP4 complete · ${result.segmentCount} sections · ${result.framesPerSecond} fps · provenance report saved",
                        Toast.LENGTH_LONG,
                    ).show()
                } catch (cancelled: CancellationException) {
                    Toast.makeText(context, "Segmented render cancelled; completed sections are checkpointed", Toast.LENGTH_LONG).show()
                    throw cancelled
                } catch (error: Throwable) {
                    Toast.makeText(context, "Segmented render failed: ${error.message}", Toast.LENGTH_LONG).show()
                } finally {
                    exportProgress = null
                    exportJob = null
                    pendingSegmentTreeUri = null
                    pendingSegmentProject = null
                }
            }
        } else {
            pendingSegmentTreeUri = null
            pendingSegmentProject = null
        }
    }

    val segmentFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                pendingSegmentTreeUri = treeUri
                val safeName = pendingSegmentProject?.title
                    ?.replace(Regex("[^A-Za-z0-9 _-]"), "")?.trim()?.ifBlank { "Studio" } ?: "Studio"
                segmentedFinalPicker.launch("${safeName}_final.mp4")
            }.onFailure {
                pendingSegmentTreeUri = null
                pendingSegmentProject = null
                Toast.makeText(context, "Could not access the selected folder: ${it.message}", Toast.LENGTH_LONG).show()
            }
        } else {
            pendingSegmentProject = null
        }
    }

    val assetPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching { assetStore.importUri(uri) }
                    .onSuccess {
                        assetCount = assetStore.list().size
                        Toast.makeText(context, "Asset added to library", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure {
                        Toast.makeText(context, "Import failed: ${it.message}", Toast.LENGTH_LONG).show()
                    }
            }
        }
    }

    LaunchedEffect(isPlaying) {
        renderPolicy = withContext(Dispatchers.IO) { DeviceCapabilityProfiler.currentRenderPolicy(context) }
        while (isPlaying) {
            delay(5_000)
            renderPolicy = withContext(Dispatchers.IO) { DeviceCapabilityProfiler.currentRenderPolicy(context) }
        }
    }

    LaunchedEffect(isPlaying, previewFps, maxFrame) {
        if (isPlaying) {
            while (isPlaying) {
                delay(TimelinePlaybackClock.frameDurationMs(previewFps))
                currentFrame = TimelinePlaybackClock.nextFrame(currentFrame.toInt(), maxFrame + 1, loop = true).toFloat()
            }
        }
    }

    LaunchedEffect(current) {
        saveStatus = "Unsaved changes"
        delay(900)
        runCatching { onSave(current) }
            .onSuccess { saveStatus = "All changes saved" }
            .onFailure { saveStatus = "Save failed · ${it.message ?: "Unknown error"}" }
    }

    fun applyEdit(updated: StudioProject) {
        history = history.record(current, updated)
        current = updated
        scope.launch { runCatching { autosaveStore.saveAutosave(updated) } }
    }

    fun undoEdit() {
        val (nextHistory, restored) = history.undo(current)
        history = nextHistory
        current = restored
    }

    fun redoEdit() {
        val (nextHistory, restored) = history.redo(current)
        history = nextHistory
        current = restored
    }

    LaunchedEffect(assetStore) {
        assetCount = assetStore.list().size
        pendingCount = downloadManager.pendingDownloadIds().size
        val imported = downloadManager.importCompletedDownloads(assetStore)
        if (imported.isNotEmpty()) assetCount = assetStore.list().size
        pendingCount = downloadManager.pendingDownloadIds().size
    }

    fun updateFirstScene(update: (StudioScene) -> StudioScene) {
        val firstScene = current.scenes.firstOrNull() ?: return
        applyEdit(current.copy(
            scenes = current.scenes.map { scene -> if (scene.id == firstScene.id) update(scene) else scene },
        ))
    }

    fun updateScene(sceneId: String, update: (StudioScene) -> StudioScene) {
        val scene = current.scenes.firstOrNull { it.id == sceneId } ?: return
        applyEdit(current.copy(scenes = current.scenes.map { if (it.id == sceneId) update(scene) else it }))
    }

    fun addGraphic(element: GraphicElement) {
        updateFirstScene { scene -> scene.copy(graphics = scene.graphics + element) }
    }

    val artworkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                    assetStore.importUri(uri)
                }.onSuccess { record ->
                    if (record.type == AssetType.IMAGE) pendingArtworkAsset = record
                    else Toast.makeText(context, "Choose an image asset", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Artwork import failed: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                    val metadata = readAudioSourceMetadata(context, uri)
                    val mimeType = context.contentResolver.getType(uri) ?: "audio/*"
                    val scene = current.scenes.firstOrNull() ?: return@runCatching
                    val clipFrames = VideoTiming.framesForDuration(
                        metadata.durationMs, current.framesPerSecond, scene.durationFrames,
                    )
                    val layer = StudioLayer(name = "Audio " + (scene.tracks.size + 1), kind = LayerKind.AUDIO)
                    val clip = TimelineClip(
                        layerId = layer.id,
                        durationFrames = clipFrames,
                        sourceUri = uri.toString(),
                        sourceMimeType = mimeType,
                        sourceDurationMs = metadata.durationMs,
                    )
                    val track = TimelineTrack(name = layer.name, kind = TimelineTrackKind.AUDIO, clips = listOf(clip))
                    val updatedScene = TimelineEditor.addTrack(
                        TimelineEditor.addLayer(scene, layer).copy(durationFrames = maxOf(scene.durationFrames, clipFrames)),
                        track,
                    )
                    applyEdit(current.copy(
                        scenes = current.scenes.map { if (it.id == scene.id) updatedScene else it },
                        durationFrames = maxOf(current.durationFrames, clipFrames),
                    ))
                    Toast.makeText(
                        context,
                        "Audio added · " + (metadata.durationMs?.let { "%.1f".format(it / 1000f) + "s" } ?: "duration unavailable"),
                        Toast.LENGTH_SHORT,
                    ).show()
                }.onFailure {
                    Toast.makeText(context, "Audio import failed: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                    val metadata = readVideoSourceMetadata(context, uri)
                    val mimeType = context.contentResolver.getType(uri) ?: "video/*"
                    val scene = current.scenes.firstOrNull() ?: return@runCatching
                    val clipFrames = VideoTiming.framesForDuration(
                        metadata.durationMs,
                        current.framesPerSecond,
                        scene.durationFrames,
                    )
                    val layer = StudioLayer(name = "Video " + (scene.tracks.size + 1), kind = LayerKind.VIDEO)
                    val clip = TimelineClip(
                        layerId = layer.id,
                        durationFrames = clipFrames,
                        sourceUri = uri.toString(),
                        sourceMimeType = mimeType,
                        sourceDurationMs = metadata.durationMs,
                        sourceWidth = metadata.width,
                        sourceHeight = metadata.height,
                        sourceRotationDegrees = metadata.rotationDegrees,
                    )
                    val track = TimelineTrack(name = layer.name, kind = TimelineTrackKind.VIDEO, clips = listOf(clip))
                    val updatedScene = TimelineEditor.addTrack(
                        TimelineEditor.addLayer(scene, layer).copy(durationFrames = maxOf(scene.durationFrames, clipFrames)),
                        track,
                    )
                    applyEdit(current.copy(
                        scenes = current.scenes.map { if (it.id == scene.id) updatedScene else it },
                        durationFrames = maxOf(current.durationFrames, clipFrames),
                    ))
                    previewVideoRequest = Triple(uri.toString(), 0L, 1f)
                    val dimensions = if (metadata.width != null && metadata.height != null) {
                        " · ${metadata.width}×${metadata.height}"
                    } else ""
                    Toast.makeText(
                        context,
                        "Video added · ${"%.1f".format((metadata.durationMs ?: 0L) / 1000f)}s$dimensions",
                        Toast.LENGTH_SHORT,
                    ).show()
                }.onFailure {
                    Toast.makeText(context, "Could not add video: " + it.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }


    fun addLibraryAsset(record: AssetRecord) {
        scope.launch {
            runCatching {
                val uri = assetStore.uriFor(record)
                val metadata = when (record.type) {
                    AssetType.VIDEO -> readVideoSourceMetadata(context, uri)
                    AssetType.AUDIO -> readAudioSourceMetadata(context, uri)
                    else -> null
                }
                val updated = AssetTimelineAttachment.attach(
                    project = current,
                    asset = record,
                    sourceUri = uri.toString(),
                    durationMs = when (metadata) {
                        is com.sarim.studio.media.VideoSourceMetadata -> metadata.durationMs
                        is com.sarim.studio.media.AudioSourceMetadata -> metadata.durationMs
                        else -> null
                    },
                    sourceWidth = (metadata as? com.sarim.studio.media.VideoSourceMetadata)?.width,
                    sourceHeight = (metadata as? com.sarim.studio.media.VideoSourceMetadata)?.height,
                    sourceRotationDegrees = (metadata as? com.sarim.studio.media.VideoSourceMetadata)?.rotationDegrees,
                )
                applyEdit(updated)
                when (record.type) {
                    AssetType.VIDEO -> previewVideoRequest = Triple(uri.toString(), 0L, 1f)
                    AssetType.AUDIO -> previewAudioRequest = AudioPreviewRequest(uri.toString(), 0L, 1f, 1f)
                    else -> Unit
                }
                assetCount = assetStore.list().size
                Toast.makeText(context, "${record.type.name.lowercase().replaceFirstChar { it.uppercase() }} added to timeline", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Could not add asset: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun addTrack(kind: TimelineTrackKind) {
        val firstScene = current.scenes.firstOrNull() ?: return
        val layerKind = when (kind) {
            TimelineTrackKind.VIDEO -> LayerKind.VIDEO
            TimelineTrackKind.IMAGE -> LayerKind.IMAGE
            TimelineTrackKind.TEXT -> LayerKind.TEXT
            TimelineTrackKind.AUDIO -> LayerKind.AUDIO
            TimelineTrackKind.DRAWING -> LayerKind.DRAWING
            TimelineTrackKind.CHARACTER -> LayerKind.CHARACTER
            TimelineTrackKind.EFFECT, TimelineTrackKind.VECTOR -> LayerKind.VECTOR
        }
        val label = kind.name.lowercase().replaceFirstChar { it.uppercase() }
        val track = TimelineTrack(name = "$label ${firstScene.tracks.size + 1}", kind = kind)
        val layer = StudioLayer(id = track.id, name = track.name, kind = layerKind)
        val clip = TimelineClip(layerId = layer.id, durationFrames = firstScene.durationFrames)
        updateFirstScene { scene ->
            val withLayer = TimelineEditor.addLayer(scene, layer)
            TimelineEditor.addTrack(withLayer, track.copy(clips = listOf(clip)))
        }
    }

    fun editClip(sceneId: String, trackId: String, clipId: String, edit: (StudioScene) -> StudioScene) {
        val scene = current.scenes.firstOrNull { it.id == sceneId } ?: return
        applyEdit(current.copy(scenes = current.scenes.map { if (it.id == sceneId) edit(scene) else it }))
    }

    fun addClipKeyframe(
        scene: StudioScene,
        track: TimelineTrack,
        clip: TimelineClip,
        property: AnimatedProperty = selectedKeyframeProperty,
    ) {
        val localFrame = TimelineEditor.clipLocalFrame(clip, currentFrame.toInt()) ?: return
        selectedKeyframeProperty = property
        val value = TimelineEditor.keyframeValueAt(clip, localFrame, property)
        editClip(scene.id, track.id, clip.id) { target ->
            TimelineEditor.setKeyframe(target, track.id, clip.id, localFrame, property, value)
        }
    }

    fun setSelectedKeyframeEasing(scene: StudioScene, track: TimelineTrack, clip: TimelineClip, easing: KeyframeEasing) {
        val localFrame = TimelineEditor.clipLocalFrame(clip, currentFrame.toInt()) ?: return
        editClip(scene.id, track.id, clip.id) { target ->
            TimelineEditor.setKeyframeEasing(target, track.id, clip.id, localFrame, selectedKeyframeProperty, easing)
        }
    }

    val firstScene = current.scenes.firstOrNull()
    val safeFrame = currentFrame.coerceIn(0f, maxFrame.toFloat())
    val previewPosition = current.scenes.takeIf { it.isNotEmpty() }
        ?.let { scenes -> runCatching { SceneFrameResolver.resolve(scenes, safeFrame.toInt()) }.getOrNull() }
    val previewScene = previewPosition?.scene ?: firstScene
    val previewFrame = previewPosition?.localFrame?.toFloat() ?: safeFrame
    val activeSceneImage = previewScene?.images?.firstOrNull { it.id == selectedSceneImageId }
        ?: previewScene?.images?.firstOrNull()
    val activeDrawingTrack = firstScene?.drawingTracks?.firstOrNull { it.id == selectedDrawingTrackId }
        ?: firstScene?.drawingTracks?.firstOrNull()
    val sceneCamera = firstScene?.camera ?: SceneCamera()
    val cameraPose = CameraSampler.sample(sceneCamera, safeFrame)
    val activeRig = firstScene?.characterRigs?.firstOrNull { it.id == selectedRigId }
        ?: firstScene?.characterRigs?.firstOrNull()
    val selectedBone = activeRig?.bones?.firstOrNull { it.id == selectedBoneId }
        ?: activeRig?.bones?.firstOrNull()
    val armIk = activeRig?.ikConstraints?.firstOrNull()
    val sampleArmMesh = activeRig?.meshes?.firstOrNull { it.name == "Right Arm Skin" }
    val editableVertex = sampleArmMesh?.vertices?.getOrNull(selectedMeshVertex)

    LaunchedEffect(activeSceneImage?.id, activeSceneImage?.x, activeSceneImage?.y,
        activeSceneImage?.width, activeSceneImage?.height, activeSceneImage?.opacity) {
        activeSceneImage?.let { image ->
            selectedSceneImageId = image.id
            imageXDraft = image.x
            imageYDraft = image.y
            imageWidthDraft = image.width
            imageHeightDraft = image.height
            imageOpacityDraft = image.opacity
        }
    }

    LaunchedEffect(activeRig?.id) {
        selectedBoneId = activeRig?.bones?.firstOrNull()?.id.orEmpty()
        boneRotationDraft = activeRig?.bones?.firstOrNull()?.restRotationDegrees ?: 0f
        showBoneRoleMenu = false
    }

    fun applyLocomotion(preset: RigMotionPreset) {
        val rig = activeRig ?: return
        runCatching {
            LocomotionAnimationGenerator.applyCycle(
                rig, startFrame = safeFrame.toInt(), cycleFrames = 24, repetitions = 2, preset = preset,
            )
        }.onSuccess { updated ->
            updateFirstScene { scene ->
                scene.copy(characterRigs = scene.characterRigs.map { if (it.id == rig.id) updated else it })
            }
        }.onFailure {
            Toast.makeText(context, it.message ?: "Could not generate motion", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(sampleArmMesh?.vertices?.size, sampleArmMesh?.triangleIndices?.size) {
        val vertexCount = sampleArmMesh?.vertices?.size ?: 0
        if (vertexCount > 0) {
            triangleA = triangleA.coerceIn(0, vertexCount - 1)
            triangleB = triangleB.coerceIn(0, vertexCount - 1)
            triangleC = triangleC.coerceIn(0, vertexCount - 1)
        }
        val triangleCount = (sampleArmMesh?.triangleIndices?.size ?: 0) / 3
        if (triangleCount > 0) selectedMeshTriangle = selectedMeshTriangle.coerceIn(0, triangleCount - 1)
    }

    LaunchedEffect(sampleArmMesh?.id, selectedMeshVertex, editableVertex?.x, editableVertex?.y) {
        editableVertex?.let { meshVertexX = it.x; meshVertexY = it.y }
        if (editableVertex != null && editableVertex.influences.none { it.boneId == meshWeightBoneId }) {
            meshWeightBoneId = editableVertex.influences.first().boneId
        }
        meshWeight = editableVertex?.influences?.firstOrNull { it.boneId == meshWeightBoneId }?.weight ?: 0f
    }

    LaunchedEffect(activeRig?.id, selectedBone?.id, selectedBone?.keyframes, safeFrame) {
        boneRotationDraft = selectedBone?.let { CharacterRigSampler.rotationAt(it, safeFrame) } ?: 0f
    }
    LaunchedEffect(activeRig?.id, selectedBone?.id, selectedBone?.length, selectedBone?.restRotationDegrees) {
        boneLengthDraft = selectedBone?.length ?: 0.14f
        boneRestRotationDraft = selectedBone?.restRotationDegrees ?: 0f
    }
    LaunchedEffect(sceneCamera.keyframes, safeFrame) {
        cameraZoomDraft = cameraPose.zoom
        cameraOffsetXDraft = cameraPose.offsetX
        cameraOffsetYDraft = cameraPose.offsetY
        cameraRotationDraft = ((cameraPose.rotationDegrees + 180f) % 360f + 360f) % 360f - 180f
    }

    fun editSelectedBone(update: (com.sarim.studio.model.RigBone) -> com.sarim.studio.model.RigBone) {
        val rig = activeRig ?: return
        val bone = selectedBone ?: return
        updateFirstScene { scene ->
            scene.copy(characterRigs = scene.characterRigs.map { existing ->
                if (existing.id != rig.id) existing
                else existing.copy(bones = existing.bones.map { if (it.id == bone.id) update(it) else it })
            })
        }
    }

    fun editActiveMesh(update: (com.sarim.studio.model.CharacterMesh) -> com.sarim.studio.model.CharacterMesh) {
        val rig = activeRig ?: return
        val mesh = sampleArmMesh ?: return
        runCatching { update(mesh) }.onSuccess { updated ->
            updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { existing ->
                if (existing.id == rig.id) existing.copy(meshes = existing.meshes.map { if (it.id == mesh.id) updated else it }) else existing
            }) }
        }.onFailure { Toast.makeText(context, it.message ?: "Invalid mesh edit", Toast.LENGTH_SHORT).show() }
    }

    fun commitIkTarget(x: Float, y: Float) {
        val rig = activeRig ?: return
        val constraint = armIk ?: return
        updateFirstScene { scene ->
            scene.copy(characterRigs = scene.characterRigs.map { existing ->
                if (existing.id != rig.id) existing
                else existing.copy(ikConstraints = existing.ikConstraints.map {
                    if (it.id == constraint.id) it.copy(targetX = x.coerceIn(0f, 1f), targetY = y.coerceIn(0f, 1f)) else it
                })
            })
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val editorCompact = maxWidth < 400.dp
        val editorWide = maxWidth >= 600.dp
        val editorShort = maxHeight < 720.dp
        val editorPadding = if (editorCompact) 8.dp else 12.dp
        val timelineCanvasWidth = ((maxWidth - 92.dp).coerceAtLeast(180.dp) * timelineZoom).coerceAtMost(1800.dp)
        val isLandscape = maxWidth > maxHeight
        val previewMaxHeight = when {
            editorWide -> 300.dp
            editorShort -> 160.dp
            editorCompact -> 200.dp
            else -> 225.dp
        }
        var activeWorkspaceTab by remember { mutableStateOf("TIMELINE") }

        val previewCanvasBlock: @Composable (Modifier) -> Unit = { modifier ->
            Box(
                modifier = modifier
                    .background(Color(0xFF09090D), RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0xFF282834), RoundedCornerShape(10.dp))
                    .padding(4.dp),
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            current.title,
                            color = Color(0xFFE4E1EF),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${"%.2f".format(safeFrame / current.framesPerSecond.coerceAtLeast(1))}s · F${safeFrame.toInt()}",
                            color = Color(0xFFE05A52),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "Multitrack",
                            color = Color(0xFF8FC8FF),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .background(Color(0xFF252534), RoundedCornerShape(8.dp))
                                .clickable { showMultitrackEditor = true }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Text(
                            "AI Auto Edit",
                            color = Color(0xFFFFC66D),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .background(Color(0xFF252534), RoundedCornerShape(8.dp))
                                .clickable { showAiAutoEdit = true }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Text(
                            "Missing Assets",
                            color = Color(0xFF83D9C4),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .background(Color(0xFF252534), RoundedCornerShape(8.dp))
                                .clickable { showMissingAssets = true }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        if (current.productionAuditNotes.isNotEmpty()) {
                            Text(
                                "Audit (${current.productionAuditNotes.size})",
                                color = Color(0xFFFFC66D),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier
                                    .background(Color(0xFF252534), RoundedCornerShape(8.dp))
                                    .clickable {
                                        productionAuditNotesForDialog = current.productionAuditNotes
                                        showProductionAuditNotes = true
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                Canvas(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                        .background(Color(0xFF09090D), RoundedCornerShape(8.dp))
                        .pointerInput(armIk?.id, activeRig?.id, sampleArmMesh?.id, selectedMeshVertex) {
                            var draggingTarget = false
                            var draggingVertex = false
                            detectDragGestures(
                                onDragStart = { start ->
                                    val target = draggedIkTarget ?: armIk?.let { Offset(it.targetX, it.targetY) }
                                    if (target != null) {
                                        val dx = start.x - target.x * size.width
                                        val dy = start.y - target.y * size.height
                                        draggingTarget = dx * dx + dy * dy <= 48f * 48f
                                    }
                                    if (!draggingTarget && sampleArmMesh != null) {
                                        val nearest = sampleArmMesh.vertices.indices.minByOrNull { index ->
                                            val vertex = sampleArmMesh.vertices[index]
                                            val dx = start.x - vertex.x * size.width
                                            val dy = start.y - vertex.y * size.height
                                            dx * dx + dy * dy
                                        }
                                        if (nearest != null) {
                                            val vertex = sampleArmMesh.vertices[nearest]
                                            val dx = start.x - vertex.x * size.width
                                            val dy = start.y - vertex.y * size.height
                                            if (dx * dx + dy * dy <= 34f * 34f) {
                                                draggingVertex = true
                                                draggedMeshVertex = nearest
                                                draggedMeshVertexPosition = Offset(vertex.x, vertex.y)
                                                selectedMeshVertex = nearest
                                            }
                                        }
                                    }
                                },
                                onDragEnd = {
                                    if (draggingTarget) draggedIkTarget?.let { commitIkTarget(it.x, it.y) }
                                    if (draggingVertex) {
                                        val index = draggedMeshVertex
                                        val position = draggedMeshVertexPosition
                                        if (index != null && position != null) {
                                            editActiveMesh { CharacterMeshEditor.moveVertex(it, index, position.x, position.y) }
                                        }
                                    }
                                    draggedIkTarget = null
                                    draggedMeshVertex = null
                                    draggedMeshVertexPosition = null
                                    draggingTarget = false
                                    draggingVertex = false
                                },
                                onDragCancel = {
                                    draggedIkTarget = null
                                    draggedMeshVertex = null
                                    draggedMeshVertexPosition = null
                                    draggingTarget = false
                                    draggingVertex = false
                                },
                                onDrag = { change, _ ->
                                    if (draggingTarget) {
                                        draggedIkTarget = Offset(
                                            (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                            (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                                        )
                                        change.consume()
                                    } else if (draggingVertex) {
                                        draggedMeshVertexPosition = Offset(
                                            (change.position.x / size.width.coerceAtLeast(1)).coerceIn(-2f, 3f),
                                            (change.position.y / size.height.coerceAtLeast(1)).coerceIn(-2f, 3f),
                                        )
                                        change.consume()
                                    }
                                },
                            )
                        },
                ) {
                    drawIntoCanvas { composeCanvas ->
                        val viewWidth = size.width.toInt().coerceAtLeast(1)
                        val viewHeight = size.height.toInt().coerceAtLeast(1)
                        val previewDimensions = AdaptivePreviewDimensions.resolve(
                            viewWidth, viewHeight, renderPolicy.previewLongEdgePx,
                        )
                        val renderWidth = previewDimensions.width
                        val renderHeight = previewDimensions.height
                        val previewBitmap = previewBitmapHolder.obtain(renderWidth, renderHeight)
                        previewBitmap.eraseColor(android.graphics.Color.BLACK)
                        val previewCanvas = android.graphics.Canvas(previewBitmap)
                        previewScene?.let { scene ->
                            SceneFrameRenderer.render(
                                canvas = previewCanvas,
                                scene = scene,
                                frame = previewFrame,
                                framesPerSecond = current.framesPerSecond.coerceAtLeast(1),
                                width = renderWidth,
                                height = renderHeight,
                                renderer = renderer,
                                videoCompositor = previewVideoCompositor,
                                cameraOverride = if (scene.id == firstScene?.id)
                                    CameraPose(cameraOffsetXDraft, cameraOffsetYDraft, cameraZoomDraft, cameraRotationDraft) else null,
                                ikTargetOverride = if (scene.id == firstScene?.id) draggedIkTarget?.let { it.x to it.y } else null,
                                meshEditMeshId = if (scene.id == firstScene?.id) sampleArmMesh?.id else null,
                                meshEditSelectedVertex = selectedMeshVertex,
                                meshVertexOverride = if (scene.id == firstScene?.id) draggedMeshVertex?.let { index ->
                                    draggedMeshVertexPosition?.let { index to (it.x to it.y) }
                                } else null,
                            )
                        }
                        composeCanvas.nativeCanvas.drawBitmap(
                            previewBitmap,
                            null,
                            android.graphics.RectF(0f, 0f, size.width, size.height),
                            previewBitmapPaint,
                        )
                    }
                }
                }
            }
        }

        val studioRadialWheelBlock: @Composable (Int, Modifier) -> Unit = { wheelSizeDp, modifier ->
            Box(
                modifier = modifier,
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.size(wheelSizeDp.dp)
                        .background(Color(0xFF23232E), CircleShape)
                        .border(1.5.dp, Color(0xFF3A3A4A), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val pad = size.minDimension * 0.16f
                        drawLine(Color(0xFF3A3A4A), Offset(pad, pad), Offset(size.width - pad, size.height - pad), strokeWidth = 1.5f)
                        drawLine(Color(0xFF3A3A4A), Offset(size.width - pad, pad), Offset(pad, size.height - pad), strokeWidth = 1.5f)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                            .clickable { artworkPicker.launch(arrayOf("image/*")) },
                    ) {
                        Icon(Icons.Filled.Image, contentDescription = "Media", tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("Media", color = Color(0xFFDADAE6), style = MaterialTheme.typography.labelSmall)
                    }
                    Box(modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp)) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { showAddMenu = true },
                        ) {
                            Icon(Icons.Filled.Layers, contentDescription = "Layer", tint = Color.White, modifier = Modifier.size(18.dp))
                            Text("Layer", color = Color(0xFFDADAE6), style = MaterialTheme.typography.labelSmall)
                        }
                        DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                            DropdownMenuItem(text = { Text("▣  Video layer") }, onClick = { showAddMenu = false; videoPicker.launch(arrayOf("video/*")) })
                            DropdownMenuItem(text = { Text("T  Text layer") }, onClick = { showAddMenu = false; addTrack(TimelineTrackKind.TEXT) })
                            DropdownMenuItem(text = { Text("◇  Shape layer") }, onClick = { showAddMenu = false; addTrack(TimelineTrackKind.VECTOR) })
                            DropdownMenuItem(text = { Text("✎  Drawing layer") }, onClick = { showAddMenu = false; addTrack(TimelineTrackKind.DRAWING) })
                        }
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)
                            .clickable { audioPicker.launch(arrayOf("audio/*")) },
                    ) {
                        Icon(Icons.Filled.MusicNote, contentDescription = "Audio", tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("Audio", color = Color(0xFFDADAE6), style = MaterialTheme.typography.labelSmall)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                            .clickable {
                                if (current.directorPlan?.script != null) showNarrationDraft = true
                                else {
                                    autoGenerationStatus = null
                                    showAutoGenerator = true
                                }
                            },
                    ) {
                        Icon(Icons.Filled.Mic, contentDescription = "Script", tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("Script", color = Color(0xFFDADAE6), style = MaterialTheme.typography.labelSmall)
                    }
                    Box(
                        modifier = Modifier.size(54.dp)
                            .background(Color(0xFFE05A52), CircleShape)
                            .border(2.dp, Color(0xFF14141C), CircleShape)
                            .clickable { showDirector = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = "AI Director", tint = Color.White, modifier = Modifier.size(19.dp))
                            Text("AI", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                // Top-Right Satellite: Auto Topic Generator
                Box(
                    modifier = Modifier.align(Alignment.TopEnd).size(36.dp)
                        .background(Color(0xFF23232E), CircleShape)
                        .border(1.dp, Color(0xFF3A3A4A), CircleShape)
                        .clickable {
                            autoGenerationStatus = null
                            showAutoGenerator = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Movie, contentDescription = "Auto Topic", tint = Color(0xFFB8A6FF), modifier = Modifier.size(18.dp))
                }
                // Bottom-Left Satellite: Assets Browser
                Box(
                    modifier = Modifier.align(Alignment.BottomStart).size(36.dp)
                        .background(Color(0xFF23232E), CircleShape)
                        .border(1.dp, Color(0xFF3A3A4A), CircleShape)
                        .clickable { showAssetBrowser = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Assets", tint = Color(0xFF83D9C4), modifier = Modifier.size(18.dp))
                }
                // Bottom-Right Satellite: Play / Pause
                Box(
                    modifier = Modifier.align(Alignment.BottomEnd).size(40.dp)
                        .background(Color(0xFF23232E), CircleShape)
                        .border(1.5.dp, Color(0xFFB8A6FF), CircleShape)
                        .clickable { isPlaying = !isPlaying },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxSize()
                .background(Color(0xFF0B0B10))
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            if (isLandscape) {
                // Landscape Left Vertical Studio Rail
                Column(
                    modifier = Modifier.width(50.dp).fillMaxHeight()
                        .background(Color(0xFF1A1A22))
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = {
                        scope.launch {
                            saveStatus = "Saving…"
                            runCatching { onSave(current) }
                                .onSuccess { saveStatus = "All changes saved"; onBack() }
                                .onFailure { saveStatus = "Save failed · ${it.message ?: "Unknown error"}" }
                        }
                    }) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = Color(0xFFE4E1EF)) }
                    IconButton(onClick = { undoEdit() }, enabled = history.undo.isNotEmpty()) {
                        Icon(Icons.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = { redoEdit() }, enabled = history.redo.isNotEmpty()) {
                        Icon(Icons.Filled.Redo, contentDescription = "Redo")
                    }
                    IconButton(onClick = {
                        scope.launch {
                            saveStatus = "Saving…"
                            runCatching { onSave(current) }
                                .onSuccess { saveStatus = "All changes saved"; Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show() }
                                .onFailure { saveStatus = "Save failed · ${it.message ?: "Unknown error"}" }
                        }
                    }) { Icon(Icons.Filled.Save, contentDescription = "Save", tint = Color(0xFFB8A6FF)) }
                    IconButton(onClick = {
                        activeWorkspaceTab = if (activeWorkspaceTab == "GRAPHICS") "TIMELINE" else "GRAPHICS"
                    }) {
                        Icon(
                            Icons.Filled.Brush,
                            contentDescription = "Graphics & Rigs",
                            tint = if (activeWorkspaceTab == "GRAPHICS") Color(0xFFE05A52) else Color(0xFFAAAAB8),
                        )
                    }
                    IconButton(onClick = {
                        activeWorkspaceTab = if (activeWorkspaceTab == "TOOLS") "TIMELINE" else "TOOLS"
                    }) {
                        Icon(
                            Icons.Filled.Build,
                            contentDescription = "Tools & Export",
                            tint = if (activeWorkspaceTab == "TOOLS") Color(0xFFE05A52) else Color(0xFFAAAAB8),
                        )
                    }
                    IconButton(onClick = { currentFrame = 0f; isPlaying = false }) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Jump to start", tint = Color(0xFFE4E1EF))
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = if (isLandscape) 6.dp else editorPadding, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (isLandscape) {
                    // LANDSCAPE UPPER ZONE: Preview Canvas + Radial Control Wheel
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(0.56f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        previewCanvasBlock(Modifier.weight(1f).fillMaxHeight())
                        studioRadialWheelBlock(160, Modifier.width(216.dp).fillMaxHeight())
                    }
                } else {
                    // PORTRAIT TOP BAR
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().background(Color(0xFF171720), RoundedCornerShape(14.dp)).padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        IconButton(onClick = {
                            scope.launch {
                                saveStatus = "Saving…"
                                runCatching { onSave(current) }
                                    .onSuccess { saveStatus = "All changes saved"; onBack() }
                                    .onFailure { saveStatus = "Save failed · ${it.message ?: "Unknown error"}" }
                            }
                        }) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back") }
                        Column(Modifier.weight(1f)) {
                            Text(current.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("${current.width}×${current.height} · ${current.framesPerSecond}fps",
                                color = Color.Gray, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        IconButton(onClick = { undoEdit() }, enabled = history.undo.isNotEmpty()) {
                            Icon(Icons.Filled.Undo, contentDescription = "Undo")
                        }
                        IconButton(onClick = { redoEdit() }, enabled = history.redo.isNotEmpty()) {
                            Icon(Icons.Filled.Redo, contentDescription = "Redo")
                        }
                        IconButton(onClick = {
                            scope.launch {
                                saveStatus = "Saving…"
                                runCatching { onSave(current) }
                                    .onSuccess { saveStatus = "All changes saved"; Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show() }
                                    .onFailure { saveStatus = "Save failed · ${it.message ?: "Unknown error"}" }
                            }
                        }) { Icon(Icons.Filled.Save, contentDescription = "Save", tint = Color(0xFFB8A6FF)) }
                    }
                    // PORTRAIT PREVIEW
                    previewCanvasBlock(
                        Modifier.fillMaxWidth()
                            .aspectRatio(
                                (current.width.toFloat().coerceAtLeast(1f) / current.height.toFloat().coerceAtLeast(1f))
                                    .coerceIn(0.55f, 2.4f),
                            )
                            .heightIn(max = previewMaxHeight, min = 135.dp),
                    )
                    // PORTRAIT COMPACT RADIAL WHEEL + TRANSPORT STRIP
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.fillMaxWidth().background(Color(0xFF171720), RoundedCornerShape(10.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                IconButton(onClick = { currentFrame = (safeFrame - 1f).coerceAtLeast(0f); isPlaying = false }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.ChevronLeft, contentDescription = "Prev")
                                }
                                Slider(
                                    value = safeFrame,
                                    onValueChange = { currentFrame = it },
                                    valueRange = 0f..maxFrame.toFloat(),
                                    modifier = Modifier.weight(1f).height(24.dp),
                                )
                                IconButton(onClick = { currentFrame = (safeFrame + 1f).coerceAtMost(maxFrame.toFloat()); isPlaying = false }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.ChevronRight, contentDescription = "Next")
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Button(
                                    onClick = { showDirector = true },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) { Text("✦ AI Director", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                                OutlinedButton(
                                    onClick = {
                                        autoGenerationStatus = null
                                        showAutoGenerator = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) { Text("Auto", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                            }
                            if (current.directorPlan?.script != null) {
                                OutlinedButton(
                                    onClick = { showNarrationDraft = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) { Text("Script & Claims", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                        studioRadialWheelBlock(132, Modifier.size(164.dp))
                    }
                    // PORTRAIT WORKSPACE TABS
                    Row(
                        modifier = Modifier.fillMaxWidth().background(Color(0xFF14141C), RoundedCornerShape(10.dp)).padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            "TIMELINE" to "Timeline",
                            "GRAPHICS" to "Graphics & Rigs",
                            "TOOLS" to "Tools & Export",
                        ).forEach { (tabId, label) ->
                            if (activeWorkspaceTab == tabId) {
                                Button(
                                    onClick = { activeWorkspaceTab = tabId },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                ) { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                            } else {
                                TextButton(
                                    onClick = { activeWorkspaceTab = tabId },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                ) { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall, color = Color(0xFFAAAAB8)) }
                            }
                        }
                    }
                }

                if (saveStatus.startsWith("Save failed")) {
                    Text(saveStatus, color = Color(0xFFFF8A80), style = MaterialTheme.typography.labelSmall)
                }
                exportProgress?.let { progress ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Rendering MP4 · ${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.weight(1f))
                    }
                }

                // LOWER WORKSPACE ZONE (Full-Width Timeline by default, or Graphics/Tools)
                Box(
                    modifier = Modifier.fillMaxWidth().weight(if (isLandscape) 0.44f else 1f)
                        .background(Color(0xFF121218), RoundedCornerShape(10.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    Column(Modifier.fillMaxSize()) {
                        if (activeWorkspaceTab == "GRAPHICS") {
                            Column(
                                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
        if (activeSceneImage != null && previewScene != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF171720)),
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("SCENE IMAGE LAYERS", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(previewScene.images, key = SceneImage::id) { image ->
                            if (image.id == activeSceneImage.id) {
                                Button(onClick = { selectedSceneImageId = image.id }) {
                                    Text(image.assetId.take(8))
                                }
                            } else {
                                OutlinedButton(onClick = { selectedSceneImageId = image.id }) {
                                    Text(image.assetId.take(8))
                                }
                            }
                        }
                    }
                    Text("Position X · ${"%.2f".format(imageXDraft)}")
                    Slider(value = imageXDraft, onValueChange = { imageXDraft = it }, valueRange = -0.2f..1.2f)
                    Text("Position Y · ${"%.2f".format(imageYDraft)}")
                    Slider(value = imageYDraft, onValueChange = { imageYDraft = it }, valueRange = -0.2f..1.2f)
                    Text("Width · ${"%.2f".format(imageWidthDraft)}")
                    Slider(value = imageWidthDraft, onValueChange = { imageWidthDraft = it }, valueRange = 0.05f..0.9f)
                    Text("Height · ${"%.2f".format(imageHeightDraft)}")
                    Slider(value = imageHeightDraft, onValueChange = { imageHeightDraft = it }, valueRange = 0.05f..0.9f)
                    Text("Opacity · ${"%.0f".format(imageOpacityDraft * 100f)}%")
                    Slider(value = imageOpacityDraft, onValueChange = { imageOpacityDraft = it }, valueRange = 0f..1f)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            updateScene(previewScene.id) { scene ->
                                scene.copy(images = scene.images.map { image ->
                                    if (image.id == activeSceneImage.id) image.copy(
                                        x = imageXDraft, y = imageYDraft,
                                        width = imageWidthDraft, height = imageHeightDraft,
                                        startX = imageXDraft + 0.04f, startY = imageYDraft + 0.02f,
                                        endX = imageXDraft, endY = imageYDraft,
                                        opacity = imageOpacityDraft,
                                    ) else image
                                })
                            }
                        }) { Text("Apply transform") }
                        OutlinedButton(onClick = {
                            updateScene(previewScene.id) { scene ->
                                scene.copy(images = scene.images.map { image ->
                                    if (image.id == activeSceneImage.id) image.copy(visible = !image.visible) else image
                                })
                            }
                        }) { Text(if (activeSceneImage.visible) "Hide" else "Show") }
                        TextButton(onClick = {
                            val layerId = activeSceneImage.layerId
                            updateScene(previewScene.id) { scene ->
                                scene.copy(
                                    images = scene.images.filterNot { it.id == activeSceneImage.id },
                                    layers = scene.layers.filterNot { it.id == layerId },
                                    tracks = scene.tracks.filterNot { track ->
                                        track.kind == TimelineTrackKind.IMAGE && track.clips.any { it.layerId == layerId }
                                    },
                                )
                            }
                            selectedSceneImageId = null
                        }) { Text("Remove") }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    addGraphic(
                        GraphicElement(
                            kind = GraphicElementKind.ELLIPSE,
                            x = 0.32f, y = 0.22f, width = 0.36f, height = 0.36f,
                            startX = 0.08f, startY = 0.22f, endX = 0.58f, endY = 0.22f,
                            durationSeconds = 2f,
                            colorArgb = 0xFF83D9C4.toInt(),
                        ),
                    )
                },
            ) { Text("＋ Circle") }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    addGraphic(
                        GraphicElement(
                            kind = GraphicElementKind.TEXT,
                            x = 0.12f, y = 0.62f,
                            startAlpha = 0f, endAlpha = 1f,
                            durationSeconds = 1f,
                            text = "Studio",
                            textSize = 0.075f,
                            colorArgb = 0xFFB8A6FF.toInt(),
                        ),
                    )
                },
            ) { Text("＋ Text") }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                updateFirstScene { scene ->
                    scene.copy(particleEmitters = scene.particleEmitters + ParticleEmitter(
                        name = "Floating particles", x = 0.5f, y = 0.72f,
                        angleDegrees = -90f, spreadDegrees = 55f, emissionRate = 10f,
                        lifetimeSeconds = 2.2f, speed = 0.10f, colorArgb = 0xFF83D9C4.toInt(),
                    ))
                }
            }) { Text("＋ Particles") }
            Text("${firstScene?.particleEmitters?.size ?: 0} emitters · deterministic preview",
                modifier = Modifier.align(Alignment.CenterVertically), color = Color.Gray,
                style = MaterialTheme.typography.labelSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                val rig = CharacterRig.humanoidPreset()
                selectedRigId = rig.id
                updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs + rig) }
            }) { Text("＋ Humanoid") }
            OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                val rig = CharacterRig.quadrupedPreset()
                selectedRigId = rig.id
                updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs + rig) }
            }) { Text("＋ Quadruped") }
            OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                val rig = CharacterRig.birdPreset()
                selectedRigId = rig.id
                updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs + rig) }
            }) { Text("＋ Bird") }
        }
        if (!firstScene?.characterRigs.isNullOrEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(firstScene!!.characterRigs, key = { it.id }) { rig ->
                    if (rig.id == activeRig?.id) Button(onClick = { selectedRigId = rig.id }) { Text(rig.name) }
                    else OutlinedButton(onClick = { selectedRigId = rig.id }) { Text(rig.name) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                updateFirstScene { scene ->
                    val rig = scene.characterRigs.firstOrNull() ?: CharacterRig.humanoidPreset()
                    val waveFrames = listOf(
                        RigKeyframe(safeFrame.toInt(), 125f),
                        RigKeyframe(safeFrame.toInt() + 12, 65f),
                        RigKeyframe(safeFrame.toInt() + 24, 125f),
                    )
                    val updated = rig.copy(bones = rig.bones.map { bone ->
                        if (bone.id == "upper_arm_r") bone.copy(keyframes = waveFrames) else bone
                    })
                    val rigs = if (scene.characterRigs.isEmpty()) listOf(updated)
                        else scene.characterRigs.mapIndexed { index, existing -> if (index == 0) updated else existing }
                    scene.copy(characterRigs = rigs)
                }
            }) { Text("Keyframe Wave") }
            Text("Role-tagged rig presets", modifier = Modifier.align(Alignment.CenterVertically),
                color = Color.Gray, style = MaterialTheme.typography.labelSmall)
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF171720)),
        ) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CAMERA & EFFECTS", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                Text("Camera keyframes interpolate pan, zoom and rotation. Effects are timed on the scene frame range.",
                    color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                Text("Zoom · ${"%.2f".format(cameraZoomDraft)}×")
                Slider(value = cameraZoomDraft, onValueChange = { cameraZoomDraft = it }, valueRange = 0.1f..8f)
                Text("Pan X · ${"%.2f".format(cameraOffsetXDraft)}")
                Slider(value = cameraOffsetXDraft, onValueChange = { cameraOffsetXDraft = it }, valueRange = -2f..2f)
                Text("Pan Y · ${"%.2f".format(cameraOffsetYDraft)}")
                Slider(value = cameraOffsetYDraft, onValueChange = { cameraOffsetYDraft = it }, valueRange = -2f..2f)
                Text("Rotation · ${"%.1f".format(cameraRotationDraft)}°")
                Slider(value = cameraRotationDraft, onValueChange = { cameraRotationDraft = it }, valueRange = -180f..180f)
                OutlinedButton(onClick = {
                    val key = CameraKeyframe(
                        frame = safeFrame.toInt(), offsetX = cameraOffsetXDraft,
                        offsetY = cameraOffsetYDraft, zoom = cameraZoomDraft, rotationDegrees = cameraRotationDraft,
                    )
                    updateFirstScene { scene ->
                        scene.copy(camera = scene.camera.copy(
                            keyframes = (scene.camera.keyframes.filterNot { it.frame == key.frame } + key).sortedBy { it.frame },
                        ))
                    }
                }) { Text("Set camera keyframe at ${safeFrame.toInt()}") }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(SceneEffectType.values().toList(), key = { it.name }) { type ->
                        OutlinedButton(onClick = {
                            updateFirstScene { scene ->
                                val start = safeFrame.toInt()
                                val end = maxOf(start + 1, scene.durationFrames)
                                scene.copy(effects = scene.effects + SceneEffect(
                                    type = type, startFrame = start, endFrame = end, intensity = 0.7f,
                                ))
                            }
                        }) { Text(type.name.lowercase().replaceFirstChar { it.uppercase() }) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${firstScene?.effects?.size ?: 0} effects")
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { updateFirstScene { it.copy(effects = emptyList()) } },
                        enabled = !firstScene?.effects.isNullOrEmpty()) { Text("Clear effects") }
                }
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF171720)),
        ) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("FRAME-BY-FRAME DRAWING", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                Text("Draw new vector strokes on individual frames. Onion skin shows neighbouring drawings; exposures hold drawings across frames.",
                    color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        val track = FrameDrawingTrack()
                        selectedDrawingTrackId = track.id
                        updateFirstScene { scene -> scene.copy(drawingTracks = scene.drawingTracks + track) }
                    }) { Text("＋ Drawing track") }
                    OutlinedButton(onClick = { if (activeDrawingTrack != null) showFrameDrawingDialog = true },
                        enabled = activeDrawingTrack != null) { Text("Draw frame ${safeFrame.toInt()}") }
                }
                if (activeDrawingTrack != null) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(firstScene?.drawingTracks.orEmpty(), key = { it.id }) { track ->
                            if (track.id == activeDrawingTrack.id) Button(onClick = { selectedDrawingTrackId = track.id }) { Text(track.name) }
                            else OutlinedButton(onClick = { selectedDrawingTrackId = track.id }) { Text(track.name) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            val source = activeDrawingTrack.frames.lastOrNull { it.frame < safeFrame.toInt() }
                            if (source != null) updateFirstScene { scene ->
                                scene.copy(drawingTracks = scene.drawingTracks.map { track ->
                                    if (track.id == activeDrawingTrack.id)
                                        FrameDrawingEditor.duplicateFrame(track, source.frame, safeFrame.toInt())
                                    else track
                                })
                            }
                        }, enabled = activeDrawingTrack.frames.any { it.frame < safeFrame.toInt() }) { Text("Duplicate previous") }
                        OutlinedButton(onClick = {
                            val blank = DrawingFrame(frame = safeFrame.toInt())
                            updateFirstScene { scene -> scene.copy(drawingTracks = scene.drawingTracks.map { track ->
                                if (track.id == activeDrawingTrack.id) FrameDrawingEditor.upsertFrame(track, blank) else track
                            }) }
                        }) { Text("Blank frame") }
                        OutlinedButton(onClick = {
                            updateFirstScene { scene -> scene.copy(drawingTracks = scene.drawingTracks.map { track ->
                                if (track.id == activeDrawingTrack.id) track.copy(onionSkinEnabled = !track.onionSkinEnabled) else track
                            }) }
                        }) { Text(if (activeDrawingTrack.onionSkinEnabled) "Onion: on" else "Onion: off") }
                    }
                    Text("${activeDrawingTrack.frames.size} drawings · style ${activeDrawingTrack.styleId} · offline vector drawing",
                        color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                }
                Text("AI frame generation is not connected yet; the optional provider contract preserves prompt, style, palette, identity references and adjacent-frame context. No fake generation is shown.",
                    color = Color(0xFFFFC857), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (activeRig != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF171720)),
            ) {
                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                    Text("LOCOMOTION PRESETS", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    Text("Adds editable two-cycle keyframes at the current playhead. Uses semantic bone roles; untagged bones are left untouched.",
                        color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(modifier = Modifier.weight(1f), onClick = { applyLocomotion(RigMotionPreset.WALK) }) { Text("Walk") }
                        OutlinedButton(modifier = Modifier.weight(1f), onClick = { applyLocomotion(RigMotionPreset.RUN) }) { Text("Run") }
                        OutlinedButton(modifier = Modifier.weight(1f), onClick = { applyLocomotion(RigMotionPreset.FLIGHT) }) { Text("Flap") }
                    }
                }
            }
        }
        if (activeRig != null && selectedBone != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF171720)),
            ) {
                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("CHARACTER POSE", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.weight(1f))
                        Text(activeRig.name, color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(activeRig.bones, key = { it.id }) { bone ->
                            if (bone.id == selectedBone.id) {
                                Button(onClick = { selectedBoneId = bone.id }) { Text(bone.name) }
                            } else {
                                OutlinedButton(onClick = { selectedBoneId = bone.id }) { Text(bone.name) }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { showBoneRoleMenu = true }) {
                            Text("Role · ${selectedBone.role.name.replace('_', ' ')}")
                        }
                        DropdownMenu(expanded = showBoneRoleMenu, onDismissRequest = { showBoneRoleMenu = false }) {
                            RigBoneRole.values().forEach { role ->
                                DropdownMenuItem(
                                    text = { Text(role.name.replace('_', ' ')) },
                                    onClick = {
                                        editSelectedBone { it.copy(role = role) }
                                        showBoneRoleMenu = false
                                    },
                                )
                            }
                        }
                        Text("Motion presets use this tag", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                    }
                    Text(
                        "${selectedBone.name} · ${"%.1f".format(boneRotationDraft)}°",
                        color = Color(0xFFB8A6FF),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Slider(
                        value = boneRotationDraft.coerceIn(-360f, 360f),
                        onValueChange = { boneRotationDraft = it },
                        valueRange = -360f..360f,
                    )
                    Text("Bind pose · length ${"%.3f".format(boneLengthDraft)} · angle ${"%.1f".format(boneRestRotationDraft)}°",
                        color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                    Slider(value = boneLengthDraft.coerceIn(0.001f, 1.5f),
                        onValueChange = { boneLengthDraft = it }, valueRange = 0.001f..1.5f)
                    Slider(value = boneRestRotationDraft.coerceIn(-360f, 360f),
                        onValueChange = { boneRestRotationDraft = it }, valueRange = -360f..360f)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            editSelectedBone { CharacterRigEditor.setRestPose(it, boneLengthDraft, boneRestRotationDraft) }
                        }) { Text("Apply rest pose") }
                        OutlinedButton(onClick = {
                            val rig = activeRig
                            val parent = selectedBone
                            if (rig != null && parent != null) {
                                val child = RigBone(name = "Bone ${rig.bones.size + 1}", parentId = parent.id, length = 0.12f)
                                runCatching { CharacterRigEditor.addBone(rig, child) }
                                    .onSuccess { updated ->
                                        updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { if (it.id == rig.id) updated else it }) }
                                        selectedBoneId = child.id
                                    }
                                    .onFailure { Toast.makeText(context, it.message ?: "Could not add bone", Toast.LENGTH_SHORT).show() }
                            }
                        }) { Text("＋ Child bone") }
                        OutlinedButton(onClick = {
                            val rig = activeRig
                            val bone = selectedBone
                            if (rig != null && bone != null) {
                                runCatching { CharacterRigEditor.removeBone(rig, bone.id) }
                                    .onSuccess { updated ->
                                        updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { if (it.id == rig.id) updated else it }) }
                                        selectedBoneId = bone.parentId ?: updated.bones.first().id
                                    }
                                    .onFailure { Toast.makeText(context, it.message ?: "Could not remove bone", Toast.LENGTH_SHORT).show() }
                            }
                        }, enabled = activeRig.bones.size > 1 && activeRig.bones.none { it.parentId == selectedBone.id }) {
                            Text("Delete bone")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            editSelectedBone { CharacterRigEditor.setRotationKeyframe(it, safeFrame.toInt(), boneRotationDraft) }
                        }) { Text("◆ Key at ${safeFrame.toInt()}") }
                        OutlinedButton(onClick = {
                            editSelectedBone { CharacterRigEditor.setRotationKeyframe(it, safeFrame.toInt(), it.restRotationDegrees) }
                            boneRotationDraft = selectedBone.restRotationDegrees
                        }) { Text("Rest") }
                        OutlinedButton(onClick = {
                            editSelectedBone { CharacterRigEditor.removeRotationKeyframe(it, safeFrame.toInt()) }
                        }, enabled = selectedBone.keyframes.any { it.frame == safeFrame.toInt() }) { Text("Remove key") }
                    }
                    Text(
                        "${selectedBone.keyframes.size} rotation keys · changes are undoable and autosaved",
                        color = Color.Gray,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        } else {
            Text("Add a rig preset to edit bone poses.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
        if (activeRig != null) {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF171720))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Text("TWO-BONE IK", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        if (armIk == null) {
                            Text("Move a target point and let the connected arm bones solve their angles.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = {
                                if (activeRig.bones.any { it.id == "upper_arm_r" } && activeRig.bones.any { it.id == "forearm_r" && it.parentId == "upper_arm_r" }) {
                                    updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { rig ->
                                        if (rig.id == activeRig.id) rig.copy(ikConstraints = rig.ikConstraints + CharacterIKConstraint(
                                            rootBoneId = "upper_arm_r", midBoneId = "forearm_r", targetX = 0.72f, targetY = 0.40f))
                                        else rig
                                    }) }
                                } else Toast.makeText(context, "No connected two-bone arm chain found", Toast.LENGTH_SHORT).show()
                            }) { Text("＋ Enable right-arm IK") }
                        } else {
                            LaunchedEffect(armIk.id, armIk.targetX, armIk.targetY) { ikTargetX = armIk.targetX; ikTargetY = armIk.targetY }
                            Text("Drag the yellow target in the preview, or use these fine controls.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                            Text("Target X · " + "%.2f".format(ikTargetX), style = MaterialTheme.typography.labelSmall)
                            Slider(value = ikTargetX, onValueChange = { ikTargetX = it }, valueRange = 0f..1f)
                            Text("Target Y · " + "%.2f".format(ikTargetY), style = MaterialTheme.typography.labelSmall)
                            Slider(value = ikTargetY, onValueChange = { ikTargetY = it }, valueRange = 0f..1f)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = { commitIkTarget(ikTargetX, ikTargetY); draggedIkTarget = null }) { Text("Apply target") }
                                OutlinedButton(onClick = { updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { rig ->
                                    if (rig.id == activeRig.id) rig.copy(ikConstraints = rig.ikConstraints.map { if (it.id == armIk.id) it.copy(bendDirection = -it.bendDirection) else it }) else rig
                                }) } }) { Text("Flip bend") }
                                OutlinedButton(onClick = { updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { rig ->
                                    if (rig.id == activeRig.id) rig.copy(ikConstraints = rig.ikConstraints.filterNot { it.id == armIk.id }) else rig
                                }) } }) { Text("Remove") }
                            }
                            Text("Unreachable targets are clamped to the chain's maximum reach.", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
        }
        if (activeRig != null) {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF171720))) {
                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                    Text("WEIGHTED MESH SKINNING", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    if (sampleArmMesh == null) {
                        Text("Add a polygon skin to the right arm. Its elbow vertices blend upper-arm and forearm transforms.",
                            color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            val mesh = CharacterMeshFactory.rightArmMesh(activeRig, current.width, current.height)
                            if (mesh != null) updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { rig ->
                                if (rig.id == activeRig.id) rig.copy(meshes = rig.meshes + mesh) else rig
                            }) } else Toast.makeText(context, "Right-arm chain not found", Toast.LENGTH_SHORT).show()
                        }) { Text("＋ Add right-arm skin") }
                    } else {
                        Text("${sampleArmMesh.vertices.size} vertices · ${sampleArmMesh.triangleIndices.size / 3} triangles · select and edit bind-pose vertices",
                            color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(sampleArmMesh.vertices.indices.toList()) { index ->
                                if (index == selectedMeshVertex) Button(onClick = { selectedMeshVertex = index }) { Text("V$index") }
                                else OutlinedButton(onClick = { selectedMeshVertex = index }) { Text("V$index") }
                            }
                        }
                        if (editableVertex != null) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                item { OutlinedButton(onClick = { triangleA = (triangleA + 1) % sampleArmMesh.vertices.size }) { Text("A · V$triangleA") } }
                                item { OutlinedButton(onClick = { triangleB = (triangleB + 1) % sampleArmMesh.vertices.size }) { Text("B · V$triangleB") } }
                                item { OutlinedButton(onClick = { triangleC = (triangleC + 1) % sampleArmMesh.vertices.size }) { Text("C · V$triangleC") } }
                                item { Button(onClick = {
                                    runCatching { CharacterMeshEditor.addTriangle(sampleArmMesh, triangleA, triangleB, triangleC) }
                                        .onSuccess { updated -> editActiveMesh { updated } }
                                        .onFailure { Toast.makeText(context, it.message ?: "Invalid triangle", Toast.LENGTH_SHORT).show() }
                                    selectedMeshTriangle = sampleArmMesh.triangleIndices.size / 3
                                }) { Text("＋ Triangle") } }
                            }
                            Text("Triangle topology · ${sampleArmMesh.triangleIndices.size / 3} faces", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                items(sampleArmMesh.triangleIndices.size / 3) { index ->
                                    if (index == selectedMeshTriangle) Button(onClick = { selectedMeshTriangle = index }) { Text("T$index") }
                                    else OutlinedButton(onClick = { selectedMeshTriangle = index }) { Text("T$index") }
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    editActiveMesh { CharacterMeshEditor.removeTriangle(it, selectedMeshTriangle) }
                                    selectedMeshTriangle = (selectedMeshTriangle - 1).coerceAtLeast(0)
                                },
                                enabled = sampleArmMesh.triangleIndices.size / 3 > 1,
                            ) { Text("Delete selected triangle") }
                            Text("Vertex $selectedMeshVertex · X ${"%.3f".format(meshVertexX)} · Y ${"%.3f".format(meshVertexY)}",
                                style = MaterialTheme.typography.labelSmall)
                            Text("Horizontal position", style = MaterialTheme.typography.labelSmall)
                            Slider(value = meshVertexX.coerceIn(-2f, 3f), onValueChange = { meshVertexX = it }, valueRange = -2f..3f)
                            Text("Vertical position", style = MaterialTheme.typography.labelSmall)
                            Slider(value = meshVertexY.coerceIn(-2f, 3f), onValueChange = { meshVertexY = it }, valueRange = -2f..3f)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = { editActiveMesh { CharacterMeshEditor.moveVertex(it, selectedMeshVertex, meshVertexX, meshVertexY) } }) { Text("Apply vertex") }
                                OutlinedButton(onClick = {
                                    editActiveMesh { CharacterMeshEditor.removeVertex(it, selectedMeshVertex) }
                                    selectedMeshVertex = (selectedMeshVertex - 1).coerceAtLeast(0)
                                }, enabled = sampleArmMesh.vertices.size > 3) { Text("Delete vertex") }
                                OutlinedButton(onClick = {
                                    val source = sampleArmMesh.vertices.last()
                                    editActiveMesh { CharacterMeshEditor.addVertex(it, source.x, source.y,
                                        listOf(BoneInfluence(meshWeightBoneId, 1f))) }
                                    selectedMeshVertex = sampleArmMesh.vertices.size
                                }, enabled = sampleArmMesh.vertices.size < 10_000) { Text("＋ Vertex") }
                            }
                            Text("Weight bone · $meshWeightBoneId", style = MaterialTheme.typography.labelSmall)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                items(activeRig.bones, key = { it.id }) { bone ->
                                    if (bone.id == meshWeightBoneId) Button(onClick = { meshWeightBoneId = bone.id }) { Text(bone.name) }
                                    else OutlinedButton(onClick = { meshWeightBoneId = bone.id }) { Text(bone.name) }
                                }
                            }
                            Text("Influence weight · ${"%.2f".format(meshWeight)}", style = MaterialTheme.typography.labelSmall)
                            Slider(value = meshWeight.coerceIn(0f, 1f), onValueChange = { meshWeight = it }, valueRange = 0f..1f)
                            Text("Brush radius · ${"%.2f".format(meshBrushRadius)}", style = MaterialTheme.typography.labelSmall)
                            Slider(value = meshBrushRadius, onValueChange = { meshBrushRadius = it }, valueRange = 0.05f..1.0f)
                            OutlinedButton(onClick = {
                                runCatching { CharacterMeshEditor.paintWeights(sampleArmMesh, selectedMeshVertex, meshWeightBoneId, meshWeight.coerceAtLeast(0.01f), meshBrushRadius) }
                                    .onSuccess { updated -> updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { rig ->
                                        if (rig.id == activeRig.id) rig.copy(meshes = rig.meshes.map { if (it.id == sampleArmMesh.id) updated else it }) else rig
                                    }) } }
                                    .onFailure { Toast.makeText(context, it.message ?: "Weight brush failed", Toast.LENGTH_SHORT).show() }
                            }) { Text("Paint nearby weights") }
                            OutlinedButton(onClick = {
                                runCatching { CharacterMeshEditor.setBoneWeight(sampleArmMesh, selectedMeshVertex, meshWeightBoneId, meshWeight) }
                                    .onSuccess { updated -> updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { rig ->
                                        if (rig.id == activeRig.id) rig.copy(meshes = rig.meshes.map { if (it.id == sampleArmMesh.id) updated else it }) else rig
                                    }) } }
                                    .onFailure { Toast.makeText(context, it.message ?: "Invalid weight", Toast.LENGTH_SHORT).show() }
                            }) { Text("Apply bone weight") }
                        }
                        OutlinedButton(onClick = { updateFirstScene { scene -> scene.copy(characterRigs = scene.characterRigs.map { rig ->
                            if (rig.id == activeRig.id) rig.copy(meshes = rig.meshes.filterNot { it.id == sampleArmMesh.id }) else rig
                        }) } }) { Text("Remove sample skin") }
                    }
                }
            }
        }
        if (activeRig != null) {
            OutlinedButton(onClick = { artworkPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text("＋ Decompose artwork · trace a part and bind it to a bone")
            }
        }
                            }
                        }
                        if (activeWorkspaceTab == "TOOLS") {
                            Column(
                                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Button(onClick = { showDirector = true }) { Text("AI Director") }
            OutlinedButton(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("＋ Video") }
            OutlinedButton(onClick = { assetPicker.launch(arrayOf("*/*")) }) {
                Text("Import · $assetCount")
            }
            OutlinedButton(onClick = { showAssetBrowser = true }) {
                Text("Browse online")
            }
            OutlinedButton(onClick = { showMissingAssets = true }) {
                Text("Missing assets")
            }
            OutlinedButton(onClick = { showAssetLibrary = true }) {
                Text("Asset library")
            }
        }
        OutlinedButton(onClick = { showPluginBrowser = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Plugin Library  ·  Tools and extensions")
        }
        if (pendingCount > 0) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val imported = downloadManager.importCompletedDownloads(assetStore)
                        assetCount = assetStore.list().size
                        pendingCount = downloadManager.pendingDownloadIds().size
                        Toast.makeText(context, "${imported.size} downloaded assets added", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Check downloads  ·  $pendingCount") }
        }
        Text("EXPORT & TRACKS", color = Color(0xFFB8A6FF), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            OutlinedButton(onClick = { addTrack(TimelineTrackKind.VECTOR) }) { Text("＋ Vector") }
            OutlinedButton(onClick = { addTrack(TimelineTrackKind.AUDIO) }) { Text("＋ Audio") }
            OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }) { Text("Import audio") }
            OutlinedButton(
                onClick = {
                    val preflight = VideoExportValidator.inspect(current)
                    if (preflight.canExport) {
                        val safeName = current.title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "Studio" }
                        exportLauncher.launch("$safeName.mp4")
                    } else {
                        Toast.makeText(context, preflight.errors.joinToString(" "), Toast.LENGTH_LONG).show()
                    }
                },
                enabled = exportProgress == null,
            ) { Text(if (exportProgress == null) "Export MP4" else "Exporting…") }
            OutlinedButton(
                onClick = {
                    val preflight = VideoExportValidator.inspect(current, allowAudioTracks = true)
                    if (preflight.canExport) {
                        pendingSegmentProject = current
                        segmentFolderPicker.launch(null)
                    } else {
                        Toast.makeText(context, preflight.errors.joinToString(" "), Toast.LENGTH_LONG).show()
                    }
                },
                enabled = exportProgress == null,
            ) { Text("Segmented render") }
            if (exportProgress != null) {
                OutlinedButton(onClick = { exportJob?.cancel() }) { Text("Cancel export") }
            }
            OutlinedButton(onClick = { addTrack(TimelineTrackKind.TEXT) }) { Text("＋ Text track") }
            OutlinedButton(onClick = {
                applyEdit(current.copy(scenes = current.scenes + StudioScene(title = "Scene ${current.scenes.size + 1}")))
            }) { Text("＋ Scene") }
        }
                            }
                        }
                        if (activeWorkspaceTab == "TIMELINE") {
                            Column(modifier = Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(current.scenes, key = StudioScene::id) { scene ->
                val sceneStart = current.scenes.takeWhile { it.id != scene.id }.sumOf { it.durationFrames }
                if (previewScene?.id == scene.id) {
                    Button(
                        onClick = { currentFrame = sceneStart.toFloat() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) { Text(scene.title.take(18), maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                } else {
                    OutlinedButton(
                        onClick = { currentFrame = sceneStart.toFloat() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) { Text(scene.title.take(18), maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                }
            }
            item {
                OutlinedButton(
                    onClick = {
                        applyEdit(current.copy(scenes = current.scenes + StudioScene(title = "Scene ${current.scenes.size + 1}")))
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) { Text("＋ Scene", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
            }
        }
        Text("TIMELINE · drag clips · tap ruler to seek", color = Color(0xFFB8A6FF),
            style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ZOOM", color = Color(0xFF9292A4), style = MaterialTheme.typography.labelSmall)
            Slider(value = timelineZoom, onValueChange = { timelineZoom = it }, valueRange = 0.5f..3f,
                modifier = Modifier.weight(1f))
            Text("${(timelineZoom * 100).toInt()}%", color = Color(0xFFD6CEFF),
                style = MaterialTheme.typography.labelSmall)
        }
        Text("Locked tracks stay fixed. Zoom and horizontal scrolling keep the timeline navigable on narrow screens.", color = Color.Gray,
            style = MaterialTheme.typography.labelSmall)
        selectedTimelineClip?.let { (scene, track, clip) ->
            Card(modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF242235)),
                shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("SELECTED · ${track.name}", modifier = Modifier.weight(1f),
                            color = Color(0xFFD6CEFF), style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { selectedTimelineClipId = null }) { Text("Clear") }
                    }
                    Text("Start ${clip.startFrame}f · Duration ${clip.durationFrames}f · ${if (clip.visible) "Visible" else "Hidden"}",
                        color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { EditorDockButton(if (clip.visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, if (clip.visible) "Hide" else "Show",
                            enabled = !track.locked, onClick = {
                                editClip(scene.id, track.id, clip.id) { TimelineEditor.setClipVisible(it, track.id, clip.id, !clip.visible) }
                            }) }
                        item { EditorDockButton(Icons.Filled.ChevronLeft, "−12f", enabled = !track.locked && clip.startFrame > 0, onClick = {
                            editClip(scene.id, track.id, clip.id) { TimelineEditor.moveClip(it, track.id, clip.id, clip.startFrame - 12) }
                        }) }
                        item { EditorDockButton(Icons.Filled.ChevronRight, "+12f", enabled = !track.locked, onClick = {
                            editClip(scene.id, track.id, clip.id) { TimelineEditor.moveClip(it, track.id, clip.id, clip.startFrame + 12) }
                        }) }
                        item { EditorDockButton(Icons.Filled.AddCircle, "Opacity KF",
                            enabled = !track.locked && TimelineEditor.clipLocalFrame(clip, safeFrame.toInt()) != null,
                            onClick = { addClipKeyframe(scene, track, clip, AnimatedProperty.OPACITY) }) }
                        item { EditorDockButton(Icons.Filled.AddCircle, "X KF",
                            enabled = !track.locked && TimelineEditor.clipLocalFrame(clip, safeFrame.toInt()) != null,
                            onClick = { addClipKeyframe(scene, track, clip, AnimatedProperty.POSITION_X) }) }
                        item { EditorDockButton(Icons.Filled.AddCircle, "Y KF",
                            enabled = !track.locked && TimelineEditor.clipLocalFrame(clip, safeFrame.toInt()) != null,
                            onClick = { addClipKeyframe(scene, track, clip, AnimatedProperty.POSITION_Y) }) }
                        item { EditorDockButton(Icons.Filled.AddCircle, "Scale KF",
                            enabled = !track.locked && TimelineEditor.clipLocalFrame(clip, safeFrame.toInt()) != null,
                            onClick = {
                                addClipKeyframe(scene, track, clip, AnimatedProperty.SCALE_X)
                                addClipKeyframe(scene, track, clip, AnimatedProperty.SCALE_Y)
                            }) }
                        item { EditorDockButton(Icons.Filled.AddCircle, "Rotate KF",
                            enabled = !track.locked && TimelineEditor.clipLocalFrame(clip, safeFrame.toInt()) != null,
                            onClick = { addClipKeyframe(scene, track, clip, AnimatedProperty.ROTATION_DEGREES) }) }
                        item {
                            Box {
                                EditorDockButton(Icons.Filled.PlayArrow, "Motion", enabled = !track.locked,
                                    onClick = { showMotionMenu = true })
                                DropdownMenu(expanded = showMotionMenu, onDismissRequest = { showMotionMenu = false }) {
                                    MotionPreset.entries.forEach { preset ->
                                        DropdownMenuItem(
                                            text = { Text(preset.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }) },
                                            onClick = {
                                                showMotionMenu = false
                                                editClip(scene.id, track.id, clip.id) { target ->
                                                    TimelineEditor.applyMotionPreset(target, track.id, clip.id, preset)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        item { EditorDockButton(Icons.Filled.ChevronRight, "Extend", enabled = !track.locked, onClick = {
                            editClip(scene.id, track.id, clip.id) { TimelineEditor.trimClip(it, track.id, clip.id, clip.durationFrames + 12) }
                        }) }
                        item { EditorDockButton(Icons.Filled.ContentCut, "Split", enabled = !track.locked &&
                            safeFrame.toInt() > clip.startFrame && safeFrame.toInt() < clip.startFrame + clip.durationFrames,
                            onClick = {
                                val offset = safeFrame.toInt() - clip.startFrame
                                editClip(scene.id, track.id, clip.id) { TimelineEditor.splitClip(it, track.id, clip.id, offset) }
                            }) }
                        item { EditorDockButton(Icons.Filled.Delete, "Delete", enabled = !track.locked, onClick = {
                            editClip(scene.id, track.id, clip.id) { TimelineEditor.deleteClip(it, track.id, clip.id) }
                            selectedTimelineClipId = null
                        }) }
                    }
                    Text("Easing · ${selectedKeyframeProperty.name.replace('_', ' ')}",
                        color = Color(0xFFAAAAB8), style = MaterialTheme.typography.labelSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { OutlinedButton(onClick = { setSelectedKeyframeEasing(scene, track, clip, KeyframeEasing.LINEAR) },
                            enabled = !track.locked, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("Linear") } }
                        item { OutlinedButton(onClick = { setSelectedKeyframeEasing(scene, track, clip, KeyframeEasing.EASE_IN) },
                            enabled = !track.locked, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("Ease in") } }
                        item { OutlinedButton(onClick = { setSelectedKeyframeEasing(scene, track, clip, KeyframeEasing.EASE_OUT) },
                            enabled = !track.locked, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("Ease out") } }
                        item { OutlinedButton(onClick = { setSelectedKeyframeEasing(scene, track, clip, KeyframeEasing.EASE_IN_OUT) },
                            enabled = !track.locked, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("Ease in/out") } }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().background(Color(0xFF11111A), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("TIME", color = Color(0xFF8D8DA0), style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.width(54.dp))
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                Canvas(
                    Modifier.width(timelineCanvasWidth).height(22.dp)
                        .pointerInput(firstScene?.id, firstScene?.durationFrames, timelineCanvasWidth) {
                            detectTapGestures { point ->
                                val total = firstScene?.durationFrames?.coerceAtLeast(1) ?: 1
                                currentFrame = (point.x / size.width * total).coerceIn(0f, (total - 1).toFloat())
                            }
                        }
                        .pointerInput(firstScene?.id, firstScene?.durationFrames, timelineCanvasWidth) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val total = firstScene?.durationFrames?.coerceAtLeast(1) ?: 1
                                currentFrame = (change.position.x / size.width * total).coerceIn(0f, (total - 1).toFloat())
                            }
                        },
                ) {
                    val divisions = 8
                    for (index in 0..divisions) {
                        val x = size.width * index / divisions
                        drawLine(Color(0xFF77778A), Offset(x, 3f), Offset(x, if (index % 2 == 0) size.height else size.height * 0.62f), 1.dp.toPx())
                    }
                    val playheadX = (safeFrame / (firstScene?.durationFrames?.coerceAtLeast(1) ?: 1)).coerceIn(0f, 1f) * size.width
                    drawLine(Color(0xFFB8A6FF), Offset(playheadX, 0f), Offset(playheadX, size.height), 2.dp.toPx())
                }
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(0.65f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(current.scenes, key = StudioScene::id) { scene ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171720))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(scene.title, modifier = Modifier.weight(1f))
                            Text("${scene.graphics.size} graphics", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                        }
                        scene.tracks.forEach { track ->
                            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                val laneColor = when (track.kind) {
                                    TimelineTrackKind.VIDEO -> Color(0xFF4F91D8)
                                    TimelineTrackKind.IMAGE -> Color(0xFF4EAA91)
                                    TimelineTrackKind.AUDIO -> Color(0xFFB58A4C)
                                    TimelineTrackKind.TEXT -> Color(0xFF9A7BD0)
                                    TimelineTrackKind.VECTOR -> Color(0xFF5DA6B4)
                                    TimelineTrackKind.DRAWING -> Color(0xFFC47E9A)
                                    TimelineTrackKind.CHARACTER -> Color(0xFFB58BCB)
                                    TimelineTrackKind.EFFECT -> Color(0xFFB77B55)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .background(Color(0xFF20202B), RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp))
                                        .padding(start = 8.dp, top = 2.dp, end = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.width(4.dp).height(30.dp).background(laneColor, RoundedCornerShape(3.dp)))
                                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                        Text(track.name, color = if (track.muted) Color.Gray else Color(0xFFE4E2EF),
                                            style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                        Text("${track.kind.name} · ${track.clips.size} clips",
                                            color = Color(0xFF858597), style = MaterialTheme.typography.labelSmall)
                                    }
                                    IconButton(onClick = {
                                        applyEdit(current.copy(scenes = current.scenes.map { targetScene ->
                                            if (targetScene.id == scene.id) targetScene.copy(tracks = targetScene.tracks.map {
                                                if (it.id == track.id) it.copy(muted = !track.muted) else it
                                            }) else targetScene
                                        }))
                                    }) {
                                        Icon(if (track.muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                            contentDescription = if (track.muted) "Unmute track" else "Mute track",
                                            tint = if (track.muted) Color(0xFF77778A) else Color(0xFFB9B8C8))
                                    }
                                    IconButton(onClick = {
                                        applyEdit(current.copy(scenes = current.scenes.map { targetScene ->
                                            if (targetScene.id == scene.id) targetScene.copy(tracks = targetScene.tracks.map {
                                                if (it.id == track.id) it.copy(locked = !track.locked) else it
                                            }) else targetScene
                                        }))
                                    }) {
                                        Icon(if (track.locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                            contentDescription = if (track.locked) "Unlock track" else "Lock track",
                                            tint = if (track.locked) Color(0xFFFFC66D) else Color(0xFFB9B8C8))
                                    }
                                }
                                track.clips.forEach { clip ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                        Canvas(
                                            Modifier.width(timelineCanvasWidth).height(28.dp)
                                                .background(Color(0xFF101018), RoundedCornerShape(7.dp))
                                                .pointerInput(scene.id, track.id, clip.id, clip.startFrame, scene.durationFrames) {
                                                    detectTapGestures { point ->
                                                        selectedTimelineClipId = clip.id
                                                        currentFrame = (point.x / size.width * scene.durationFrames.coerceAtLeast(1))
                                                            .coerceIn(0f, (scene.durationFrames - 1).coerceAtLeast(0).toFloat())
                                                    }
                                                }
                                                .pointerInput(scene.id, track.id, clip.id, clip.startFrame, scene.durationFrames, track.locked) {
                                                    var dragPixels = 0f
                                                    detectDragGestures(
                                                        onDragEnd = {
                                                            if (!track.locked && size.width > 0) {
                                                                val frameDelta = TimelineEditor.frameDeltaForDrag(
                                                                    dragPixels,
                                                                    size.width.toFloat(),
                                                                    scene.durationFrames.coerceAtLeast(1),
                                                                )
                                                                if (frameDelta != 0) {
                                                                    editClip(scene.id, track.id, clip.id) { target ->
                                                                        TimelineEditor.moveClip(
                                                                            target, track.id, clip.id, clip.startFrame + frameDelta,
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        },
                                                        onDragCancel = { dragPixels = 0f },
                                                    ) { change, dragAmount ->
                                                        if (!track.locked) {
                                                            change.consume()
                                                            dragPixels += dragAmount.x
                                                        }
                                                    }
                                                },
                                        ) {
                                            val total = scene.durationFrames.coerceAtLeast(1).toFloat()
                                            val left = (clip.startFrame / total).coerceIn(0f, 1f) * size.width
                                            val right = ((clip.startFrame + clip.durationFrames) / total).coerceIn(0f, 1f) * size.width
                                            drawRoundRect(
                                                color = if (clip.visible && !track.muted) laneColor else Color(0xFF555563),
                                                topLeft = androidx.compose.ui.geometry.Offset(left, 3f),
                                                size = androidx.compose.ui.geometry.Size((right - left).coerceAtLeast(4f), size.height - 6f),
                                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(7f),
                                            )
                                            clip.keyframes.forEach { keyframe ->
                                                val segmentLocalFrame = keyframe.frame.toLong() - clip.keyframeFrameOffset.toLong()
                                                if (segmentLocalFrame in 0 until clip.durationFrames.toLong()) {
                                                    val projectFrame = clip.startFrame.toLong() + segmentLocalFrame
                                                    val keyframeX = (projectFrame.toFloat() / total).coerceIn(0f, 1f) * size.width
                                                    drawCircle(
                                                        color = if (keyframe.property == AnimatedProperty.OPACITY) Color(0xFFFFD166) else Color(0xFFE0B7FF),
                                                        radius = 3.5.dp.toPx(),
                                                        center = androidx.compose.ui.geometry.Offset(keyframeX, size.height * 0.5f),
                                                    )
                                                }
                                            }
                                            val playheadX = (safeFrame / total).coerceIn(0f, 1f) * size.width
                                            drawLine(Color(0xFFB8A6FF), androidx.compose.ui.geometry.Offset(playheadX, 0f),
                                                androidx.compose.ui.geometry.Offset(playheadX, size.height), strokeWidth = 2f)
                                        }
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                                .background(if (selectedTimelineClipId == clip.id) Color(0xFF29263D) else Color(0xFF12121A), RoundedCornerShape(8.dp))
                                                .clickable { selectedTimelineClipId = clip.id }
                                                .padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                        ) {
                                            Text(
                                                "${track.kind.name} · ${clip.startFrame}f",
                                                modifier = Modifier.weight(1f),
                                                color = if (selectedTimelineClipId == clip.id) Color(0xFFD6CEFF) else Color.LightGray,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                            )
                                            Text("${clip.durationFrames}f", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                                            if (clip.sourceUri != null && track.kind == TimelineTrackKind.VIDEO) {
                                                IconButton(onClick = {
                                                    val resolved = TimelineMediaResolver.activeVideoClips(
                                                        scene, safeFrame.toInt(), current.framesPerSecond,
                                                    ).firstOrNull { it.clip.id == clip.id }
                                                    val sourcePositionMs = resolved?.sourcePositionMs
                                                        ?: (clip.sourceInFrame.toLong() * 1_000L / current.framesPerSecond.coerceAtLeast(1))
                                                    previewVideoRequest = Triple(clip.sourceUri, sourcePositionMs, clip.playbackRate)
                                                }) { Icon(Icons.Filled.PlayArrow, contentDescription = "Preview clip") }
                                            }
                                            IconButton(
                                                onClick = { addClipKeyframe(scene, track, clip) },
                                                enabled = !track.locked && TimelineEditor.clipLocalFrame(clip, safeFrame.toInt()) != null,
                                            ) {
                                                Icon(Icons.Filled.AddCircle, contentDescription = "Add keyframe")
                                            }
                                        }
                                        LazyRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            item {
                                                OutlinedButton(
                                                    onClick = {
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.trimClipStart(target, track.id, clip.id, clip.startFrame + 12)
                                                        }
                                                    },
                                                    enabled = !track.locked && clip.durationFrames > 1,
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp),
                                                ) { Text("Trim in") }
                                            }
                                            item {
                                                OutlinedButton(
                                                    onClick = {
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.trimClip(target, track.id, clip.id, clip.durationFrames - 12)
                                                        }
                                                    },
                                                    enabled = !track.locked && clip.durationFrames > 1,
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp),
                                                ) { Text("Trim out") }
                                            }
                                        }
                                        if (track.kind == TimelineTrackKind.AUDIO && clip.sourceUri != null) {
                                            Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text("Volume · ${(clip.audioMix.volume * 100).toInt()}%",
                                                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                                                    Text("Pan · ${(clip.audioMix.pan * 100).toInt()}%",
                                                        style = MaterialTheme.typography.labelSmall)
                                                }
                                                Slider(
                                                    value = clip.audioMix.volume,
                                                    onValueChange = { value ->
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.setAudioMix(
                                                                target, track.id, clip.id, clip.audioMix.copy(volume = value),
                                                            )
                                                        }
                                                    },
                                                    valueRange = 0f..2f,
                                                    enabled = !track.locked,
                                                )
                                                Slider(
                                                    value = clip.audioMix.pan,
                                                    onValueChange = { value ->
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.setAudioMix(
                                                                target, track.id, clip.id, clip.audioMix.copy(pan = value),
                                                            )
                                                        }
                                                    },
                                                    valueRange = -1f..1f,
                                                    enabled = !track.locked,
                                                )
                                                Text("Playback speed · ${"%.2f".format(clip.playbackRate)}×", style = MaterialTheme.typography.labelSmall)
                                                Slider(
                                                    value = clip.playbackRate,
                                                    onValueChange = { rate ->
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.setPlaybackRate(target, track.id, clip.id, rate)
                                                        }
                                                    },
                                                    valueRange = 0.5f..2f,
                                                    enabled = !track.locked,
                                                )
                                                Text("Fade in · ${clip.audioMix.fadeInFrames} frames", style = MaterialTheme.typography.labelSmall)
                                                Slider(
                                                    value = clip.audioMix.fadeInFrames.toFloat(),
                                                    onValueChange = { value ->
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.setAudioMix(target, track.id, clip.id,
                                                                clip.audioMix.copy(fadeInFrames = value.toInt()))
                                                        }
                                                    },
                                                    valueRange = 0f..minOf(clip.durationFrames, current.framesPerSecond * 10).toFloat().coerceAtLeast(1f),
                                                    enabled = !track.locked,
                                                )
                                                Text("Fade out · ${clip.audioMix.fadeOutFrames} frames", style = MaterialTheme.typography.labelSmall)
                                                Slider(
                                                    value = clip.audioMix.fadeOutFrames.toFloat(),
                                                    onValueChange = { value ->
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.setAudioMix(target, track.id, clip.id,
                                                                clip.audioMix.copy(fadeOutFrames = value.toInt()))
                                                        }
                                                    },
                                                    valueRange = 0f..minOf(clip.durationFrames, current.framesPerSecond * 10).toFloat().coerceAtLeast(1f),
                                                    enabled = !track.locked,
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    OutlinedButton(onClick = {
                                                        val resolved = TimelineAudioResolver.activeAudioClips(scene, safeFrame.toInt(), current.framesPerSecond)
                                                            .firstOrNull { it.clip.id == clip.id }
                                                        val localFrame = (safeFrame.toInt() - clip.startFrame).coerceIn(0, clip.durationFrames)
                                                        val fallbackSourceFrame = clip.sourceInFrame.toDouble() + localFrame.toDouble() * clip.playbackRate.toDouble()
                                                        val sourcePosition = resolved?.sourcePositionMs
                                                            ?: (fallbackSourceFrame * 1000.0 / current.framesPerSecond.coerceAtLeast(1)).toLong()
                                                        val previewVolume = if (clip.audioMix.muted || track.muted) 0f
                                                            else resolved?.effectiveVolume ?: clip.audioMix.volume
                                                        previewAudioRequest = AudioPreviewRequest(clip.sourceUri, sourcePosition, clip.playbackRate, previewVolume)
                                                    }) { Text("Preview") }
                                                    OutlinedButton(onClick = {
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.setAudioMix(target, track.id, clip.id,
                                                                clip.audioMix.copy(muted = !clip.audioMix.muted))
                                                        }
                                                    }, enabled = !track.locked) { Text(if (clip.audioMix.muted) "Unmute clip" else "Mute clip") }
                                                    OutlinedButton(onClick = {
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.setAudioMix(target, track.id, clip.id,
                                                                clip.audioMix.copy(fadeInFrames = if (clip.audioMix.fadeInFrames > 0) 0 else 24))
                                                        }
                                                    }, enabled = !track.locked) { Text(if (clip.audioMix.fadeInFrames > 0) "No fade-in" else "Fade-in 1s") }
                                                    OutlinedButton(onClick = {
                                                        editClip(scene.id, track.id, clip.id) { target ->
                                                            TimelineEditor.setAudioMix(target, track.id, clip.id,
                                                                clip.audioMix.copy(fadeOutFrames = if (clip.audioMix.fadeOutFrames > 0) 0 else 24))
                                                        }
                                                    }, enabled = !track.locked) { Text(if (clip.audioMix.fadeOutFrames > 0) "No fade-out" else "Fade-out 1s") }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFrameDrawingDialog && activeDrawingTrack != null) {
        FrameDrawingDialog(
            track = activeDrawingTrack,
            frameIndex = safeFrame.toInt(),
            onDismiss = { showFrameDrawingDialog = false },
            onSave = { drawing ->
                updateFirstScene { scene -> scene.copy(drawingTracks = scene.drawingTracks.map { track ->
                    if (track.id == activeDrawingTrack.id) FrameDrawingEditor.upsertFrame(track, drawing) else track
                }) }
                showFrameDrawingDialog = false
            },
        )
    }

    previewVideoRequest?.let { request ->
        VideoPreviewDialog(
            uri = request.first,
            initialPositionMs = request.second,
            playbackRate = request.third,
            onDismiss = { previewVideoRequest = null },
        )
    }

    previewAudioRequest?.let { request ->
        AudioPreviewDialog(
            uri = request.uri,
            initialPositionMs = request.positionMs,
            playbackRate = request.playbackRate,
            volume = request.volume,
            onDismiss = { previewAudioRequest = null },
        )
    }

    pendingArtworkAsset?.let { artworkAsset ->
        activeRig?.let { rig ->
            ArtworkPartMaskDialog(
                asset = artworkAsset,
                rig = rig,
                onDismiss = { pendingArtworkAsset = null },
                onCreate = { partName, boneId, polygon ->
                    runCatching {
                        val part = ArtworkPartDefinition(
                            name = partName,
                            sourceAssetId = artworkAsset.id,
                            textureRelativePath = artworkAsset.relativePath,
                            assignedBoneId = boneId,
                            zOrder = (rig.meshes.maxOfOrNull { it.zOrder } ?: -1) + 1,
                            polygon = polygon,
                        )
                        val mesh = ArtworkDecomposer.createMesh(part)
                        updateFirstScene { scene ->
                            scene.copy(characterRigs = scene.characterRigs.map { existing ->
                                if (existing.id == rig.id) existing.copy(
                                    meshes = existing.meshes + mesh,
                                    artworkParts = existing.artworkParts + part,
                                ) else existing
                            })
                        }
                        pendingArtworkAsset = null
                    }.onFailure {
                        Toast.makeText(context, it.message ?: "Could not create artwork part", Toast.LENGTH_LONG).show()
                    }
                },
            )
        }
    }

    if (showPluginBrowser) {
        PluginBrowserDialog(onDismiss = { showPluginBrowser = false })
    }

    if (showNarrationDraft) {
        val script = current.directorPlan?.script
        AlertDialog(
            onDismissRequest = { showNarrationDraft = false },
            title = { Text("Narration draft") },
            text = {
                Column(Modifier.fillMaxWidth().height(360.dp)) {
                    Text(
                        "FACT CHECK · ${script?.factCheckStatus?.name?.replace('_', ' ') ?: "NOT REVIEWED"} · ${script?.estimatedDurationSeconds ?: 0}s target",
                        color = Color(0xFFFFC66D),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(script?.narration.orEmpty(), key = { it.id }) { beat ->
                            Column {
                                Text(
                                    "SCENE · ${"%.1f".format(beat.estimatedStartSeconds)}s",
                                    color = Color(0xFF8FC8FF),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                Text(beat.narrationText)
                                val relatedSources = script?.researchSources.orEmpty()
                                    .filter {
                                        it.sourceUrl in beat.sourceUrls &&
                                            com.sarim.studio.ai.ResearchRepository.isTrustedSource(it)
                                    }
                                relatedSources.forEach { source ->
                                    TextButton(
                                        enabled = com.sarim.studio.ai.ResearchRepository.isTrustedSource(source),
                                        onClick = {
                                            if (!com.sarim.studio.ai.ResearchRepository.isTrustedSource(source)) {
                                                Toast.makeText(context, "Untrusted research URL blocked", Toast.LENGTH_SHORT).show()
                                            } else {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.sourceUrl)))
                                                }.onFailure {
                                                    Toast.makeText(context, "Could not open source", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                    ) {
                                        Text("Source lead: ${source.title}", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                if (relatedSources.isEmpty()) {
                                    Text(
                                        "No directly matched source lead · verify this beat independently",
                                        color = Color(0xFFFFC66D),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                        item {
                            Text(
                                "CLAIM-LEVEL REVIEW · ${script?.claims?.size ?: 0}",
                                color = Color(0xFFFFC66D),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                "These candidates include user key points, model-assisted clause extraction and sentence-level narration assertions. A source lead is not evidence until you explicitly cite it to a claim and review the original page.",
                                color = Color.LightGray,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        items(script?.claims.orEmpty(), key = { it.id }) { claim ->
                            val evidenceComparisons = script?.researchSources.orEmpty()
                                .map { source ->
                                    source to com.sarim.studio.ai.ResearchRepository.compareClaimToSource(claim.text, source)
                                }
                                .sortedByDescending { it.second.coveragePercent }
                                .take(3)
                            var citationLocator by remember(claim.id, claim.citations) {
                                mutableStateOf(claim.citations.firstOrNull()?.locator.orEmpty())
                            }
                            var reviewerNote by remember(claim.id, claim.reviewerNote) {
                                mutableStateOf(claim.reviewerNote)
                            }
                            Column(
                                modifier = Modifier.fillMaxWidth()
                                    .background(Color(0xFF20202A), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    if (claim.origin == com.sarim.studio.ai.ResearchClaimOrigin.NARRATION_BEAT)
                                        "NARRATION BEAT · ${claim.category.name} (${claim.classificationConfidence}%${if (claim.classificationUncertain) " · uncertain" else ""}) · REVIEW THE FULL PASSAGE"
                                    else "USER-SUPPLIED KEY POINT · ${claim.category.name} (${claim.classificationConfidence}%${if (claim.classificationUncertain) " · uncertain" else ""})",
                                    color = Color(0xFF83D9C4),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                Text(claim.text, fontWeight = FontWeight.SemiBold)
                                if (evidenceComparisons.isNotEmpty()) {
                                    Text(
                                        "SOURCE-TEXT COMPARISON · VOCABULARY ONLY",
                                        color = Color(0xFF83D9C4),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                    evidenceComparisons.forEach { (source, comparison) ->
                                        Text(
                                            "${comparison.coveragePercent}% term overlap · ${comparison.matchedTerms.size} matched / ${comparison.missingTerms.size} missing · ${source.title}",
                                            color = Color.LightGray,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    Text(
                                        "This is a search aid, not evidence of support or contradiction. Check the complete original article and context.",
                                        color = Color(0xFFFFC66D),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Text(
                                    "Status: ${claim.reviewStatus.name.replace('_', ' ')} · ${claim.citations.size} citation(s)",
                                    color = if (claim.reviewStatus == com.sarim.studio.ai.ClaimReviewStatus.SUPPORTED)
                                        Color(0xFF83D9C4) else Color(0xFFFFC66D),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                claim.citations.forEach { citation ->
                                    val cited = script?.researchSources.orEmpty().firstOrNull { it.sourceUrl == citation.sourceUrl }
                                    Text(
                                        "Cited: ${cited?.title ?: citation.sourceUrl}${citation.locator.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                OutlinedTextField(
                                    value = citationLocator,
                                    onValueChange = { citationLocator = it.take(240) },
                                    label = { Text("Citation locator · page, section, table or paragraph") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                )
                                Text("Attach a source from this project's research library:")
                                script?.researchSources.orEmpty().forEach { source ->
                                    TextButton(
                                        enabled = claim.citations.none { it.sourceUrl == source.sourceUrl },
                                        onClick = {
                                            val latest = current.directorPlan?.script ?: return@TextButton
                                            val updatedScript = com.sarim.studio.ai.DirectorPlanReview.attachClaimCitation(
                                                latest, claim.id, source.sourceUrl, citationLocator,
                                            )
                                            val plan = current.directorPlan ?: return@TextButton
                                            applyEdit(current.copy(directorPlan = plan.copy(script = updatedScript)))
                                        },
                                    ) { Text("＋ Cite: ${source.title}", style = MaterialTheme.typography.labelSmall) }
                                    val preview = source.excerpt.ifBlank { source.snippet }
                                    if (preview.isNotBlank()) {
                                        Text(
                                            "Preview only · ${source.provider}${source.publishedYear?.let { " · $it" } ?: ""} · open the original before reviewing\n${preview.take(420)}",
                                            color = Color.LightGray,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = reviewerNote,
                                    onValueChange = { reviewerNote = it.take(1000) },
                                    label = { Text("Reviewer notes") },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 2,
                                    maxLines = 4,
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    TextButton(
                                        enabled = claim.citations.any { it.stance == com.sarim.studio.ai.CitationStance.SUPPORTS } &&
                                            claim.citations.none { it.stance == com.sarim.studio.ai.CitationStance.CONTRADICTS },
                                        onClick = {
                                            val latest = current.directorPlan?.script ?: return@TextButton
                                            val updatedScript = com.sarim.studio.ai.DirectorPlanReview.setClaimReviewStatus(
                                                latest, claim.id, com.sarim.studio.ai.ClaimReviewStatus.SUPPORTED, reviewerNote,
                                            )
                                            val plan = current.directorPlan ?: return@TextButton
                                            applyEdit(current.copy(directorPlan = plan.copy(script = updatedScript)))
                                        },
                                    ) { Text("Supported") }
                                    TextButton(onClick = {
                                        val latest = current.directorPlan?.script ?: return@TextButton
                                        val updatedScript = com.sarim.studio.ai.DirectorPlanReview.setClaimReviewStatus(
                                            latest, claim.id, com.sarim.studio.ai.ClaimReviewStatus.CONTRADICTED, reviewerNote,
                                        )
                                        val plan = current.directorPlan ?: return@TextButton
                                        applyEdit(current.copy(directorPlan = plan.copy(script = updatedScript)))
                                    }) { Text("Contradicted") }
                                    TextButton(onClick = {
                                        val latest = current.directorPlan?.script ?: return@TextButton
                                        val updatedScript = com.sarim.studio.ai.DirectorPlanReview.setClaimReviewStatus(
                                            latest, claim.id, com.sarim.studio.ai.ClaimReviewStatus.CONFLICTING_EVIDENCE, reviewerNote,
                                        )
                                        val plan = current.directorPlan ?: return@TextButton
                                        applyEdit(current.copy(directorPlan = plan.copy(script = updatedScript)))
                                    }) { Text("Conflicting") }
                                    TextButton(onClick = {
                                        val latest = current.directorPlan?.script ?: return@TextButton
                                        val updatedScript = com.sarim.studio.ai.DirectorPlanReview.setClaimReviewStatus(
                                            latest, claim.id, com.sarim.studio.ai.ClaimReviewStatus.INSUFFICIENT_EVIDENCE, reviewerNote,
                                        )
                                        val plan = current.directorPlan ?: return@TextButton
                                        applyEdit(current.copy(directorPlan = plan.copy(script = updatedScript)))
                                    }) { Text("Insufficient") }
                                }
                            }
                        }
                        item {
                            val actions = current.directorPlan?.actions.orEmpty()
                            Text(
                                "DIRECTOR ACTION PROPOSALS · ${actions.size}",
                                color = Color(0xFF83D9C4),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                "Approve each proposal before execution. Studio currently provides allow-listed scene creation, layer creation and camera-keyframe tools; other action types remain non-executable proposals.",
                                color = Color(0xFFFFC66D),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        items(current.directorPlan?.actions.orEmpty(), key = { it.id }) { action ->
                            Column(
                                modifier = Modifier.fillMaxWidth()
                                    .background(Color(0xFF20202A), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(action.type.name.replace('_', ' '), fontWeight = FontWeight.SemiBold)
                                Text(action.rationale, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "Status · ${action.status.name.replace('_', ' ')} · approval required",
                                    color = Color(0xFFFFC66D), style = MaterialTheme.typography.labelSmall,
                                )
                                Text(action.parametersJson, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                                action.resultSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                                    Text(
                                        "Result · $summary",
                                        color = Color(0xFF83D9C4),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                action.errorMessage?.takeIf { it.isNotBlank() }?.let { errMsg ->
                                    Text(
                                        "Error · $errMsg",
                                        color = Color(0xFFFF8A80),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (action.status == com.sarim.studio.ai.DirectorActionStatus.APPROVED &&
                                    directorTools.toolFor(action.type) == null
                                ) {
                                    Text(
                                        "No registered production tool supports this action type yet; it remains non-executable.",
                                        color = Color(0xFFFFC66D),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (action.status == com.sarim.studio.ai.DirectorActionStatus.APPROVED &&
                                    directorTools.toolFor(action.type) != null
                                ) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            if (executingDirectorActionId == action.id) return@launch
                                            executingDirectorActionId = action.id
                                            try {
                                                val plan = current.directorPlan ?: return@launch
                                                val result = directorTools.executeTracked(plan, action.id, current)
                                                applyEdit(result.project)
                                                if (!result.validation.accepted) {
                                                    Toast.makeText(
                                                        context,
                                                        "Director action failed · ${result.validation.message ?: "Validation rejected"}",
                                                        Toast.LENGTH_LONG,
                                                    ).show()
                                                }
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (error: Exception) {
                                                Toast.makeText(context, "Director action failed · ${error.message}", Toast.LENGTH_LONG).show()
                                            } finally {
                                                if (executingDirectorActionId == action.id) {
                                                    executingDirectorActionId = null
                                                }
                                            }
                                        }
                                    }) { Text(if (executingDirectorActionId == action.id) "Executing…" else "Execute approved action") }
                                } else if (action.status == com.sarim.studio.ai.DirectorActionStatus.FAILED &&
                                    action.lastErrorRetryable &&
                                    action.attemptCount < 3
                                ) {
                                    TextButton(onClick = {
                                        val plan = current.directorPlan ?: return@TextButton
                                        runCatching {
                                            com.sarim.studio.ai.DirectorPlanReview.retryFailedAction(plan, action.id)
                                        }.onSuccess { retried ->
                                            applyEdit(current.copy(directorPlan = retried))
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "Cannot retry action", Toast.LENGTH_SHORT).show()
                                        }
                                    }) { Text("Re-approve for retry (${action.attemptCount}/3)") }
                                } else if (action.status == com.sarim.studio.ai.DirectorActionStatus.PROPOSED) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = {
                                            val plan = current.directorPlan ?: return@TextButton
                                            val reviewed = com.sarim.studio.ai.DirectorPlanReview.approveAction(plan, action.id)
                                            applyEdit(current.copy(directorPlan = reviewed))
                                        }) { Text("Approve proposal") }
                                        TextButton(onClick = {
                                            val plan = current.directorPlan ?: return@TextButton
                                            val reviewed = com.sarim.studio.ai.DirectorPlanReview.rejectAction(plan, action.id)
                                            applyEdit(current.copy(directorPlan = reviewed))
                                        }) { Text("Reject") }
                                    }
                                }
                            }
                        }
                        item {
                            Text(
                                "RESEARCH SOURCES · ${script?.researchSources?.size ?: 0}",
                                color = Color(0xFF83D9C4),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        items(script?.researchSources.orEmpty(), key = { it.sourceUrl }) { source ->
                            Column {
                                Text(source.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${source.provider}${source.publishedYear?.let { " · $it" } ?: ""}",
                                    color = Color(0xFFAAAAB8),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                if (source.snippet.isNotBlank()) {
                                    Text(source.snippet, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                                }
                                if (source.excerpt.isNotBlank()) {
                                    Text("SOURCE EXCERPT", color = Color(0xFF83D9C4), style = MaterialTheme.typography.labelSmall)
                                    Text(source.excerpt, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                                }
                                source.retrievedAtEpochMs?.let { retrieved ->
                                    Text(
                                        "Retrieved · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(retrieved))}",
                                        color = Color(0xFFAAAAB8), style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                val trustedSource = com.sarim.studio.ai.ResearchRepository.isTrustedSource(source)
                                TextButton(
                                    enabled = trustedSource,
                                    onClick = {
                                        if (!com.sarim.studio.ai.ResearchRepository.isTrustedSource(source)) {
                                            Toast.makeText(context, "Unrecognized research URL blocked", Toast.LENGTH_SHORT).show()
                                        } else {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.sourceUrl)))
                                            }.onFailure {
                                                Toast.makeText(context, "Could not open source", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                ) { Text(if (trustedSource) "Open source" else "Untrusted source blocked") }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Research required: verify claims and add sources before publishing.",
                        color = Color(0xFFFFC66D),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        if (isGeneratingNarration) "Synthesizing scene narration with an installed offline voice…" else
                            "Narration is a structural draft. Audio synthesis uses an installed offline Android voice.",
                        color = Color(0xFFAAAAB8),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showNarrationDraft = false }, enabled = !isGeneratingNarration) {
                        Text("Close")
                    }
                    Button(
                        enabled = script?.narration?.isNotEmpty() == true && !isGeneratingNarration,
                        onClick = {
                            val narrationScript = script ?: return@Button
                            isGeneratingNarration = true
                            scope.launch {
                                try {
                                    val audioFiles = OnDeviceNarrationSynthesizer(context).synthesize(
                                        narrationScript.narration,
                                        java.io.File(context.filesDir, "narration/${current.id}"),
                                    )
                                    val updated = AutoMotionNarrationAudio.attach(current, audioFiles)
                                    applyEdit(updated)
                                    Toast.makeText(
                                        context,
                                        "Generated ${audioFiles.size} offline narration clips",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Throwable) {
                                    Toast.makeText(
                                        context,
                                        "Narration synthesis failed: ${error.message}",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                } finally {
                                    isGeneratingNarration = false
                                }
                            }
                        },
                    ) { Text(if (isGeneratingNarration) "Generating…" else "Generate offline audio") }
                }
            },
        )
    }

    if (showAutoGenerator) {
        AutoMotionGraphicsDialog(
            isGenerating = isGeneratingAuto,
            statusMessage = autoGenerationStatus,
            onDismiss = { if (!isGeneratingAuto) showAutoGenerator = false },
            onGenerate = { brief, includeOnlineAssets, autoExport, includeNarration ->
                if (!isGeneratingAuto) {
                    isGeneratingAuto = true
                    autoGenerationStatus = "Building editable scenes…"
                    scope.launch {
                        try {
                            autoGenerationStatus = "Generating scenes and finding research leads…"
                            var generated = ResearchAssistedProductionPipeline.prepare(current, brief).project
                            val assetAuditNotes = mutableListOf<String>()
                            val localCatalogue = assetStore.list()
                            val localAssets = AutoMotionAssetPlanner.selectRelevantLocalAssets(
                                brief, localCatalogue,
                            )
                            val selectedLocalIds = localAssets.map { it.id }.toSet()
                            localCatalogue.filter { it.type == com.sarim.studio.model.AssetType.IMAGE && it.id !in selectedLocalIds }
                                .forEach { asset ->
                                    val reason = if (!AutoMotionAssetPlanner.isAutoUsableOpenLicense(asset.licenseId, asset.provider))
                                        "licence is unknown or not approved for automatic reuse"
                                    else "no relevant title match or outside the six-asset selection limit"
                                    assetAuditNotes += "Skipped local asset '${asset.title}': $reason."
                                }
                            var selectedAssets = localAssets
                            var placedVideoCount = 0
                            if (includeOnlineAssets) {
                                autoGenerationStatus = "Searching free image libraries…"
                                val onlineAssets = AutoMotionAssetPlanner.discoverAndImport(
                                    brief, assetStore, onAudit = { assetAuditNotes += it },
                                )
                                val combinedAssets = (localAssets + onlineAssets).distinctBy { it.id }
                                selectedAssets = combinedAssets.take(6)
                                combinedAssets.drop(6).forEach { asset ->
                                    assetAuditNotes += "Skipped asset '${asset.title}': automatic placement is limited to six assets per production."
                                }
                            }
                            if (selectedAssets.isNotEmpty()) {
                                generated = AutoMotionGraphicsGenerator.attachAssets(generated, selectedAssets)
                            } else {
                                assetAuditNotes += "No reusable image assets were selected; procedural vector and typography visuals are the fallback."
                            }
                            if (includeOnlineAssets) {
                                autoGenerationStatus = "Searching free Pexels and Pixabay footage…"
                                val downloadedVideos = AutoMotionAssetPlanner.discoverAndImportVideos(
                                    brief, assetStore, onAudit = { assetAuditNotes += it },
                                )
                                val videoSources = downloadedVideos.mapNotNull { asset ->
                                    try {
                                        val uri = assetStore.uriFor(asset)
                                        val metadata = readVideoSourceMetadata(context, uri)
                                        AutoMotionVideoSource(
                                            asset = asset,
                                            sourceUri = uri.toString(),
                                            durationMs = metadata.durationMs,
                                            width = metadata.width,
                                            height = metadata.height,
                                            rotationDegrees = metadata.rotationDegrees,
                                        )
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        assetAuditNotes += "Skipped downloaded footage '${asset.title}': source metadata could not be read (${error.message ?: "unknown error"})."
                                        null
                                    }
                                }
                                generated = AutoMotionVideoAttachment.attach(generated, videoSources)
                                placedVideoCount = generated.scenes.sumOf { scene ->
                                    scene.tracks.filter { it.kind == TimelineTrackKind.VIDEO }
                                        .sumOf { track -> track.clips.count { it.sourceUri != null } }
                                }
                                val placedVideoIds = generated.scenes.flatMap { scene ->
                                    scene.tracks.flatMap { track -> track.clips.mapNotNull { it.assetId } }
                                }.toSet()
                                downloadedVideos.filterNot { it.id in placedVideoIds }.forEach { asset ->
                                    assetAuditNotes += "Downloaded footage '${asset.title}' was not placed because no scene had a relevant visual-text match."
                                }
                            }
                            generated = generated.copy(
                                productionAuditNotes = (generated.productionAuditNotes + assetAuditNotes)
                                    .distinct().takeLast(200),
                            )
                            assetCount = assetStore.list().size
                            autoGenerationStatus = "Placed ${selectedAssets.size} images and ${placedVideoCount} footage clips"

                            var generatedNarrationCount = 0
                            var narrationWarning: String? = null
                            if (includeNarration) {
                                autoGenerationStatus = "Synthesizing narration with the installed offline voice…"
                                try {
                                    val scriptBeats = generated.directorPlan?.script?.narration.orEmpty()
                                    val audioFiles = OnDeviceNarrationSynthesizer(context).synthesize(
                                        scriptBeats,
                                        java.io.File(context.filesDir, "narration/${generated.id}"),
                                    )
                                    generated = AutoMotionNarrationAudio.attach(generated, audioFiles)
                                    generatedNarrationCount = audioFiles.size
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Throwable) {
                                    narrationWarning = error.message ?: "Offline voice unavailable"
                                }
                            }
                            if (narrationWarning != null) {
                                generated = generated.copy(
                                    productionAuditNotes = (generated.productionAuditNotes +
                                        "Narration fallback: offline voice generation was unavailable ($narrationWarning).")
                                        .distinct().takeLast(200),
                                )
                            }
                            generated = generated.copy(
                                assetRequirements = com.sarim.studio.editor.ManualAssetAcquisitionEngine.buildMissingRequirements(
                                    project = generated,
                                    autoAttempted = includeOnlineAssets,
                                    autoFailureReasonByScene = if (includeOnlineAssets && selectedAssets.isEmpty()) {
                                        generated.scenes.associate { it.id to "Automatic online image download found no usable asset; manual acquisition available." }
                                    } else emptyMap(),
                                ),
                            )
                            productionAuditNotesForDialog = generated.productionAuditNotes
                            showProductionAuditNotes = generated.productionAuditNotes.isNotEmpty()
                            applyEdit(generated)
                            currentFrame = 0f
                            isPlaying = false
                            showAutoGenerator = false
                            Toast.makeText(
                                context,
                                "Generated ${generated.scenes.size} scenes · ${generated.scenes.sumOf { it.images.size }} images · ${generatedNarrationCount} narration clips · ${generated.productionAuditNotes.size} production audit notes saved" +
                                    (narrationWarning?.let { " · narration unavailable: $it" } ?: ""),
                                Toast.LENGTH_LONG,
                            ).show()
                            if (autoExport) {
                                val hasAudioTracks = generated.scenes.any { scene ->
                                    scene.tracks.any { track -> track.kind == TimelineTrackKind.AUDIO &&
                                        track.clips.any { !it.sourceUri.isNullOrBlank() } }
                                }
                                // The segmented path is the only current export path that mixes AAC audio.
                                // Route even short narrated projects through it rather than silently dropping audio.
                                val needsSegmentedExport = brief.durationSeconds > 300 || hasAudioTracks
                                val preflight = VideoExportValidator.inspect(
                                    generated,
                                    allowAudioTracks = needsSegmentedExport,
                                )
                                if (preflight.canExport) {
                                    val safeName = generated.title.replace(Regex("[^A-Za-z0-9 _-]"), "")
                                        .trim().ifBlank { "Studio" }
                                    if (needsSegmentedExport) {
                                        pendingSegmentProject = generated
                                        segmentFolderPicker.launch(null)
                                    } else {
                                        pendingSingleExportProject = generated
                                        exportLauncher.launch("${safeName}.mp4")
                                    }
                                } else {
                                    Toast.makeText(context, preflight.errors.joinToString(" "), Toast.LENGTH_LONG).show()
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            autoGenerationStatus = "Generation failed · ${error.message ?: "Unknown error"}"
                            Toast.makeText(context, error.message ?: "Could not generate motion graphics", Toast.LENGTH_LONG).show()
                        } finally {
                            isGeneratingAuto = false
                        }
                    }
                }
            },
        )
    }

    if (isGeneratingDirector) {
        Text(directorGenerationStatus ?: "AI Director is working…", color = Color(0xFF83D9C4), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
    }

    if (showProductionAuditNotes) {
        AlertDialog(
            onDismissRequest = { showProductionAuditNotes = false },
            title = { Text("Production audit notes · ${productionAuditNotesForDialog.size}") },
            text = {
                LazyColumn(modifier = Modifier.height(360.dp)) {
                    items(productionAuditNotesForDialog) { note ->
                        Text(note, modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProductionAuditNotes = false }) {
                    Text("Close")
                }
            },
        )
    }

    if (showDirector) {
        DirectorBriefDialog(
            existing = current.directorPlan?.brief,
            isGenerating = isGeneratingDirector,
            statusMessage = directorGenerationStatus,
            onDismiss = { showDirector = false },
            onSaveBrief = { brief ->
                applyEdit(current.copy(directorPlan = DirectorPlan(brief = brief)))
                showDirector = false
                Toast.makeText(context, "Production brief saved to project", Toast.LENGTH_SHORT).show()
            },
            onGeneratePlan = { brief, endpoint, model, apiKey ->
                showDirector = false
                isGeneratingDirector = true
                directorGenerationStatus = "Starting Phase 2 research-to-director pipeline…"
                scope.launch {
                    try {
                        val provider: com.sarim.studio.ai.DirectorModelProvider? = runCatching {
                            if (endpoint.equals("litert://local", true)) {
                                val localPath = context.getSharedPreferences(
                                    "director_provider", android.content.Context.MODE_PRIVATE,
                                ).getString("local_model_path", null)
                                    ?: error("Import a local .litertlm model before generating")
                                com.sarim.studio.ai.LocalLiteRtDirectorProvider(
                                    modelFile = java.io.File(localPath),
                                    cacheDirectory = context.cacheDir,
                                    availableMemoryBytes = {
                                        val manager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                                        val memory = android.app.ActivityManager.MemoryInfo()
                                        manager.getMemoryInfo(memory)
                                        memory.availMem
                                    },
                                    thermalStatusProvider = {
                                        val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                                        powerManager?.currentThermalStatus ?: 0
                                    },
                                )
                            } else {
                                val storedKey = com.sarim.studio.ai.GeminiKeyManager(
                                    com.sarim.studio.data.AssetApiKeyStore(context),
                                ).getKey()
                                com.sarim.studio.ai.OpenAiCompatibleDirectorProvider(
                                    endpoint = endpoint,
                                    model = model,
                                    apiKey = apiKey.trim().ifBlank { storedKey },
                                )
                            }
                        }.getOrNull()
                        val outcome = Phase2DirectorOrchestrator.orchestrate(
                            project = current,
                            brief = brief,
                            provider = provider,
                            onProgress = { status -> directorGenerationStatus = status },
                        )
                        applyEdit(outcome.project)
                        directorGenerationStatus = outcome.statusMessage
                        Toast.makeText(context, outcome.statusMessage, Toast.LENGTH_LONG).show()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        val finalMessage = "Director and deterministic fallback failed · ${error.message ?: "Unknown error"}"
                        directorGenerationStatus = finalMessage
                        Toast.makeText(context, finalMessage, Toast.LENGTH_LONG).show()
                    } finally {
                        isGeneratingDirector = false
                    }
                }
            },
        )
    }

    if (showAssetLibrary) {
        AssetLibraryDialog(
            assetStore = assetStore,
            onDismiss = { showAssetLibrary = false },
            onAddToTimeline = { record -> showAssetLibrary = false; addLibraryAsset(record) },
        )
    }

    if (showAssetBrowser) {
        AssetBrowserDialog(
            downloadManager = downloadManager,
            onDismiss = { showAssetBrowser = false },
            onDownloadQueued = { pendingCount = downloadManager.pendingDownloadIds().size },
        )
    }

    if (showMissingAssets) {
        MissingAssetsDialog(
            project = current,
            assetStore = assetStore,
            onProjectUpdated = { updated ->
                applyEdit(updated)
                scope.launch { assetCount = assetStore.list().size }
            },
            onDismiss = { showMissingAssets = false },
        )
    }

    if (showMultitrackEditor) {
        MultitrackEditorDialog(
            project = current,
            currentFrame = safeFrame.toInt(),
            canUndo = history.undo.isNotEmpty(),
            canRedo = history.redo.isNotEmpty(),
            assetStore = assetStore,
            projectStore = autosaveStore,
            onFrameChanged = { f -> currentFrame = f.toFloat(); isPlaying = false },
            onProjectUpdated = { updated -> applyEdit(updated) },
            onUndo = { undoEdit() },
            onRedo = { redoEdit() },
            onDismiss = { showMultitrackEditor = false },
        )
    }

    if (showAiAutoEdit) {
        AiAutoEditDialog(
            project = current,
            assetStore = assetStore,
            onProjectUpdated = { updated -> applyEdit(updated) },
            onDismiss = { showAiAutoEdit = false },
        )
    }
}

@Composable
private fun AutoMotionGraphicsDialog(
    isGenerating: Boolean,
    statusMessage: String?,
    onDismiss: () -> Unit,
    onGenerate: (AutoMotionBrief, Boolean, Boolean, Boolean) -> Unit,
) {
    var topic by remember { mutableStateOf("") }
    var keyPoints by remember { mutableStateOf("") }
    var chartData by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("60") }
    var style by remember { mutableStateOf(AutoMotionStyle.MIDNIGHT) }
    var styleMenu by remember { mutableStateOf(false) }
    var preset by remember { mutableStateOf(AutoMotionPreset.EXPLAINER) }
    var presetMenu by remember { mutableStateOf(false) }
    var includeOnlineAssets by remember { mutableStateOf(true) }
    var includeNarration by remember { mutableStateOf(true) }
    var autoExport by remember { mutableStateOf(true) }
    val seconds = duration.toIntOrNull()
    val points = keyPoints.lines().map(String::trim).filter(String::isNotEmpty)
    val chartLines = chartData.lines().map(String::trim).filter(String::isNotEmpty)
    val dataPoints = chartLines.mapNotNull { line ->
        val parts = line.split(Regex("[,;]"), limit = 2)
        val value = parts.getOrNull(1)?.trim()?.toFloatOrNull()
        if (parts.size == 2 && parts[0].trim().length in 1..24 && value != null &&
            value.isFinite() && value >= 0f
        ) AutoMotionDataPoint(parts[0].trim(), value) else null
    }
    val valid = topic.isNotBlank() && seconds != null && seconds in 15..7200 &&
        points.size <= 24 && points.all { it.length <= 180 } &&
        chartLines.size <= 8 && dataPoints.size == chartLines.size

    AlertDialog(
        onDismissRequest = { if (!isGenerating) onDismiss() },
        title = { Text("Automatic motion-graphics generator") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                item {
                    Text(
                        "Turn a topic and key points into an editable motion-graphics video, discover relevant sources, and optionally synthesize narration offline. Research leads still require human fact-checking.",
                        color = Color.LightGray, style = MaterialTheme.typography.bodySmall,
                    )
                }
                item {
                    OutlinedTextField(
                        value = topic, onValueChange = { topic = it.take(120) },
                        label = { Text("Video topic / title") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(
                        value = keyPoints, onValueChange = { keyPoints = it.take(3000) },
                        label = { Text("Key points · one per line (optional)") },
                        minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(
                        value = chartData, onValueChange = { chartData = it.take(1200) },
                        label = { Text("Infographic data · label,value per line (optional)") },
                        minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Text("For the Infographic format, add up to eight rows such as “Earth, 5” or “Mars, 2”. Values become animated bars.",
                        color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                }
                item {
                    OutlinedTextField(
                        value = duration,
                        onValueChange = { duration = it.filter { character -> character.isDigit() }.take(4) },
                        label = { Text("Video duration · seconds (15–7200)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Box {
                        OutlinedButton(onClick = { presetMenu = true }) {
                            Text("Video format · ${preset.name.lowercase().replace('_', ' ')}")
                        }
                        DropdownMenu(expanded = presetMenu, onDismissRequest = { presetMenu = false }) {
                            AutoMotionPreset.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)) },
                                    onClick = { preset = option; presetMenu = false },
                                )
                            }
                        }
                    }
                }
                item {
                    Box {
                        OutlinedButton(onClick = { styleMenu = true }) { Text("Visual style · ${style.name.lowercase().replace('_', ' ')}") }
                        DropdownMenu(expanded = styleMenu, onDismissRequest = { styleMenu = false }) {
                            AutoMotionStyle.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)) },
                                    onClick = { style = option; styleMenu = false },
                                )
                            }
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = includeOnlineAssets,
                            onCheckedChange = { includeOnlineAssets = it },
                            enabled = !isGenerating,
                        )
                        Column(Modifier.weight(1f)) {
                            Text("Find and download open-licence images online")
                            Text("Downloads matching CC0, public-domain and attribution-required CC BY / CC BY-SA images. Non-commercial and no-derivatives licences are excluded; source and attribution are retained.",
                                color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = includeNarration,
                            onCheckedChange = { includeNarration = it },
                            enabled = !isGenerating,
                        )
                        Column(Modifier.weight(1f)) {
                            Text("Generate narration automatically")
                            Text("Uses an installed offline Android speech voice. If unavailable, video generation continues without narration.",
                                color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = autoExport,
                            onCheckedChange = { autoExport = it },
                            enabled = !isGenerating,
                        )
                        Column(Modifier.weight(1f)) {
                            Text("Render the video after generation")
                            Text("Opens an MP4 save picker automatically; videos longer than five minutes use resumable segmented rendering.",
                                color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (isGenerating || !statusMessage.isNullOrBlank()) {
                    item {
                        Text(statusMessage ?: "Generating…", color = Color(0xFF83D9C4), style = MaterialTheme.typography.bodySmall)
                        if (isGenerating) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                item {
                    Text(
                        if (valid) "Creates an editable ${preset.name.lowercase().replace('_', ' ')} sequence with animated typography, diagrams, shapes and motion accents."
                        else "Enter a topic, a duration from 15 to 7200 seconds, and no more than 24 key points, and valid chart rows if supplied.",
                        color = if (valid) Color(0xFF83D9C4) else Color(0xFFFFB4A9),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = valid && !isGenerating,
                onClick = {
                    onGenerate(
                        AutoMotionBrief(topic.trim(), points, seconds!!, style, preset, dataPoints),
                        includeOnlineAssets,
                        autoExport,
                        includeNarration,
                    )
                },
            ) { Text(if (isGenerating) "Generating…" else "Generate editable video") }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss, enabled = !isGenerating) { Text("Cancel") } },
    )
}

@Composable
private fun DirectorBriefDialog(
    existing: ProductionBrief?,
    isGenerating: Boolean,
    statusMessage: String?,
    onDismiss: () -> Unit,
    onSaveBrief: (ProductionBrief) -> Unit,
    onGeneratePlan: (ProductionBrief, String, String, String) -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("director_provider", android.content.Context.MODE_PRIVATE)
    }
    var topic by remember { mutableStateOf(existing?.topic.orEmpty()) }
    var keyPoints by remember { mutableStateOf(existing?.keyPoints.orEmpty().joinToString("\n")) }
    var audience by remember { mutableStateOf(existing?.audience ?: "General audience") }
    var duration by remember { mutableStateOf((existing?.targetDurationSeconds ?: 600).toString()) }
    var language by remember { mutableStateOf(existing?.language ?: "English") }
    var tone by remember { mutableStateOf(existing?.tone ?: "Clear, engaging documentary") }
    var visual by remember { mutableStateOf(existing?.visualDirection ?: "Cinematic 2D motion graphics") }
    var research by remember { mutableStateOf(existing?.factualResearchRequired ?: true) }
    val geminiKeyManager = remember(context) {
        com.sarim.studio.ai.GeminiKeyManager(com.sarim.studio.data.AssetApiKeyStore(context))
    }
    var endpoint by remember {
        val saved = preferences.getString("endpoint", null).orEmpty()
        val initial = if (saved.isBlank() || saved.contains("your-provider.example")) {
            com.sarim.studio.ai.GeminiKeyManager.DEFAULT_GEMINI_ENDPOINT
        } else saved
        mutableStateOf(initial)
    }
    var model by remember {
        val saved = preferences.getString("model", null).orEmpty()
        mutableStateOf(saved.ifBlank { com.sarim.studio.ai.GeminiKeyManager.DEFAULT_GEMINI_MODEL })
    }
    var apiKey by remember { mutableStateOf("") }
    var maskedSavedKey by remember { mutableStateOf(geminiKeyManager.maskedKey()) }
    var hasSavedKey by remember { mutableStateOf(geminiKeyManager.isConfigured()) }
    var keyTestStatus by remember { mutableStateOf<com.sarim.studio.ai.GeminiKeyTestResult?>(null) }
    var testingKey by remember { mutableStateOf(false) }
    var localModelPath by remember {
        mutableStateOf(preferences.getString("local_model_path", "").orEmpty())
    }
    val scope = rememberCoroutineScope()
    val localModelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val destination = withContext(Dispatchers.IO) {
                    val displayName = context.contentResolver.query(
                        uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }.orEmpty()
                    require(displayName.endsWith(".litertlm", ignoreCase = true)) {
                        "Select a LiteRT-LM .litertlm model file"
                    }
                    val target = java.io.File(context.filesDir, "director-model.litertlm")
                    val temporary = java.io.File(context.filesDir, "director-model.litertlm.part")
                    val input = context.contentResolver.openInputStream(uri)
                        ?: error("Unable to read the selected model file")
                    input.use { source ->
                        temporary.outputStream().use { sink ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                val count = source.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= 2L * 1024L * 1024L * 1024L) {
                                    "Local model exceeds the 2 GB import safety limit"
                                }
                                sink.write(buffer, 0, count)
                            }
                        }
                    }
                    require(temporary.length() >= 16L * 1024L * 1024L) {
                        "Selected file is too small to be a language model"
                    }
                    val backup = java.io.File(context.filesDir, "director-model.litertlm.previous")
                    if (backup.exists() && !backup.delete()) error("Unable to clear the previous model backup")
                    if (target.exists() && !target.renameTo(backup)) error("Unable to preserve the previous local model")
                    if (!temporary.renameTo(target)) {
                        if (backup.exists()) backup.renameTo(target)
                        error("Unable to finish importing the local model")
                    }
                    backup.delete()
                    target
                }
                localModelPath = destination.absolutePath
                preferences.edit()
                    .putString("local_model_path", destination.absolutePath)
                    .putString("endpoint", "litert://local")
                    .putString("model", "local-model")
                    .apply()
                endpoint = "litert://local"
                model = "local-model"
            } catch (cancelled: CancellationException) {
                java.io.File(context.filesDir, "director-model.litertlm.part").delete()
                throw cancelled
            } catch (error: Exception) {
                java.io.File(context.filesDir, "director-model.litertlm.part").delete()
                android.widget.Toast.makeText(context, "Local model import failed: ${error.message}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val durationValue = duration.toIntOrNull()
    val points = keyPoints.lines().map(String::trim).filter(String::isNotEmpty)
    val valid = topic.isNotBlank() && language.isNotBlank() &&
        durationValue != null && durationValue in 15..7200 &&
        points.size <= 24 && points.all { it.length <= 180 }
    val localProviderSelected = endpoint.equals("litert://local", true)
    val providerReady = if (localProviderSelected) localModelPath.isNotBlank()
        else endpoint.isNotBlank() && model.isNotBlank()

    AlertDialog(
        onDismissRequest = { if (!isGenerating) onDismiss() },
        title = { Text("AI Director · Production brief") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(
                        "Gemini API is the primary AI director (fast, free tier via Google AI Studio, zero local RAM load). You can also point to any OpenAI-compatible HTTPS provider. All non-AI features remain usable without a key.",
                        color = Color.LightGray, style = MaterialTheme.typography.bodySmall,
                    )
                }
                item { OutlinedTextField(topic, { topic = it }, label = { Text("Topic") }, modifier = Modifier.fillMaxWidth()) }
                item {
                    OutlinedTextField(
                        keyPoints, { keyPoints = it }, label = { Text("Key points / claims · one per line") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 6,
                    )
                }
                item { OutlinedTextField(audience, { audience = it }, label = { Text("Audience") }, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(duration, { duration = it.filter(Char::isDigit).take(4) }, label = { Text("Target duration (seconds)") }, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(language, { language = it }, label = { Text("Language") }, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(tone, { tone = it }, label = { Text("Tone") }, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(visual, { visual = it }, label = { Text("Visual direction") }, modifier = Modifier.fillMaxWidth()) }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Require factual research", modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(checked = research, onCheckedChange = { research = it })
                    }
                }
                item { Text("GEMINI / AI PROVIDER", color = Color(0xFF83D9C4), style = MaterialTheme.typography.labelMedium) }
                item {
                    Text(
                        "Stored key · $maskedSavedKey (encrypted via Android Keystore AES-256-GCM)",
                        color = if (hasSavedKey) Color(0xFF83D9C4) else Color(0xFFFFC66D),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                item {
                    OutlinedTextField(
                        endpoint, { endpoint = it }, label = { Text("Chat completions endpoint (HTTPS)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                }
                item {
                    OutlinedTextField(
                        model, { model = it }, label = { Text("Model name (e.g. gemini-2.5-flash)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                }
                item {
                    OutlinedTextField(
                        apiKey, { apiKey = it },
                        label = { Text(if (hasSavedKey) "New API key (leave blank to use stored key)" else "Gemini API key") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            enabled = apiKey.isNotBlank() && !testingKey,
                            onClick = {
                                runCatching {
                                    geminiKeyManager.saveKey(apiKey)
                                    maskedSavedKey = geminiKeyManager.maskedKey()
                                    hasSavedKey = geminiKeyManager.isConfigured()
                                    apiKey = ""
                                    keyTestStatus = null
                                }.onFailure { err ->
                                    android.widget.Toast.makeText(context, err.message ?: "Invalid API key", android.widget.Toast.LENGTH_LONG).show()
                                }
                            },
                        ) { Text(if (hasSavedKey) "Replace key" else "Save key") }
                        OutlinedButton(
                            enabled = (hasSavedKey || apiKey.isNotBlank()) && !testingKey,
                            onClick = {
                                testingKey = true
                                keyTestStatus = null
                                scope.launch {
                                    try {
                                        keyTestStatus = geminiKeyManager.testKey(
                                            candidateKey = apiKey.trim().ifBlank { null },
                                            endpoint = endpoint,
                                            model = model,
                                        )
                                    } finally {
                                        testingKey = false
                                    }
                                }
                            },
                        ) { Text(if (testingKey) "Testing…" else "Test key") }
                        if (hasSavedKey) {
                            TextButton(
                                enabled = !testingKey,
                                onClick = {
                                    geminiKeyManager.removeKey()
                                    maskedSavedKey = geminiKeyManager.maskedKey()
                                    hasSavedKey = false
                                    keyTestStatus = null
                                },
                            ) { Text("Remove key", color = Color(0xFFFF8A80)) }
                        }
                        TextButton(
                            enabled = !testingKey,
                            onClick = {
                                endpoint = com.sarim.studio.ai.GeminiKeyManager.DEFAULT_GEMINI_ENDPOINT
                                model = com.sarim.studio.ai.GeminiKeyManager.DEFAULT_GEMINI_MODEL
                            },
                        ) { Text("Reset to Gemini") }
                    }
                    keyTestStatus?.let { result ->
                        Text(
                            result.message,
                            color = if (result.isSuccess) Color(0xFF83D9C4) else Color(0xFFFF8A80),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                item {
                    Text(
                        "Keys are encrypted on-device with Android Keystore, never exported in projects, and never written to logs. Remote endpoints require HTTPS. Your brief is sent only after Generate.",
                        color = Color.LightGray, style = MaterialTheme.typography.bodySmall,
                    )
                }
                item {
                    Text("OPTIONAL ADVANCED · ON-DEVICE MODEL (NOT REQUIRED)", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                    OutlinedButton(
                        onClick = { localModelPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (localModelPath.isBlank()) "Import optional .litertlm model" else "Change optional local model · imported") }
                }
                if (isGenerating && statusMessage != null) {
                    item { Text(statusMessage, color = Color(0xFF83D9C4)) }
                }
                item {
                    Text(
                        if (valid) "Brief ready · ${points.size} user-supplied claim(s) will be tracked."
                        else "Enter a topic, language and duration from 15 to 7200 seconds; use at most 24 key points of 180 characters each.",
                        color = if (valid) Color(0xFF83D9C4) else Color(0xFFFF8A80),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = valid && !isGenerating, onClick = {
                    onSaveBrief(ProductionBrief(
                        topic = topic.trim(),
                        audience = audience.trim().ifBlank { "General audience" },
                        targetDurationSeconds = durationValue!!,
                        language = language.trim(),
                        tone = tone.trim().ifBlank { "Clear, engaging documentary" },
                        visualDirection = visual.trim().ifBlank { "Cinematic 2D motion graphics" },
                        factualResearchRequired = research,
                        keyPoints = points,
                    ))
                }) { Text("Save brief") }
                Button(enabled = valid && providerReady && !isGenerating, onClick = {
                    preferences.edit().putString("endpoint", endpoint.trim()).putString("model", model.trim()).apply()
                    onGeneratePlan(
                        ProductionBrief(
                            topic = topic.trim(),
                            audience = audience.trim().ifBlank { "General audience" },
                            targetDurationSeconds = durationValue!!,
                            language = language.trim(),
                            tone = tone.trim().ifBlank { "Clear, engaging documentary" },
                            visualDirection = visual.trim().ifBlank { "Cinematic 2D motion graphics" },
                            factualResearchRequired = research,
                            keyPoints = points,
                        ),
                        endpoint.trim(), model.trim(), apiKey,
                    )
                }) { Text("Generate with AI") }
            }
        },
        dismissButton = {
            OutlinedButton(enabled = !isGenerating, onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ArtworkPartMaskDialog(
    asset: AssetRecord,
    rig: CharacterRig,
    onDismiss: () -> Unit,
    onCreate: (String, String, List<ArtworkMaskPoint>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(asset.id) { mutableStateOf<Bitmap?>(null) }
    var points by remember(asset.id) { mutableStateOf<List<ArtworkMaskPoint>>(emptyList()) }
    var partName by remember(asset.id) { mutableStateOf("Artwork part") }
    var boneId by remember(rig.id) { mutableStateOf(rig.bones.firstOrNull()?.id.orEmpty()) }
    var loadError by remember(asset.id) { mutableStateOf<String?>(null) }
    var magicSelect by remember(asset.id) { mutableStateOf(false) }
    var isSelecting by remember(asset.id) { mutableStateOf(false) }
    var colourTolerance by remember(asset.id) { mutableStateOf(36f) }
    var selectionMessage by remember(asset.id) { mutableStateOf("") }

    DisposableEffect(bitmap) {
        onDispose { bitmap?.takeIf { !it.isRecycled }?.recycle() }
    }

    LaunchedEffect(asset.id) {
        val file = java.io.File(context.filesDir, "assets/${asset.relativePath}")
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1200) sample *= 2
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }) ?: error("Could not decode image")
            }
        }
        loaded.onSuccess { bitmap = it }.onFailure { loadError = it.message ?: "Image could not be opened" }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Decompose artwork · ${asset.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Create a deformable textured mesh from one artwork part. Use Magic select for an offline colour-connected region, or Trace polygon for precise manual boundaries.",
                    style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                val image = bitmap
                if (image != null) {
                    Box(
                        Modifier.fillMaxWidth().background(Color(0xFF09090D), RoundedCornerShape(8.dp))
                            .aspectRatio(image.width.toFloat() / image.height.toFloat()),
                    ) {
                        Image(
                            bitmap = image.asImageBitmap(),
                            contentDescription = "Source artwork",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Canvas(
                            Modifier.fillMaxSize().pointerInput(image, points, magicSelect, isSelecting, colourTolerance) {
                                detectTapGestures { tap ->
                                    if (isSelecting) return@detectTapGestures
                                    if (!magicSelect) {
                                        if (points.size < 500) points = points + ArtworkMaskPoint(
                                            (tap.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                            (tap.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                                        )
                                    } else {
                                        val scale = minOf(1f, 512f / maxOf(image.width, image.height))
                                        val targetWidth = (image.width * scale).toInt().coerceAtLeast(1)
                                        val targetHeight = (image.height * scale).toInt().coerceAtLeast(1)
                                        val seedX = (tap.x / size.width.coerceAtLeast(1) * targetWidth)
                                            .toInt().coerceIn(0, targetWidth - 1)
                                        val seedY = (tap.y / size.height.coerceAtLeast(1) * targetHeight)
                                            .toInt().coerceIn(0, targetHeight - 1)
                                        scope.launch {
                                            isSelecting = true
                                            selectionMessage = "Selecting connected colour region…"
                                            val result = runCatching {
                                                withContext(Dispatchers.Default) {
                                                    val scaled = if (image.width == targetWidth && image.height == targetHeight) image
                                                        else Bitmap.createScaledBitmap(image, targetWidth, targetHeight, true)
                                                    try {
                                                        val pixels = IntArray(targetWidth * targetHeight)
                                                        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
                                                        ColorRegionSegmenter.selectRegion(
                                                            targetWidth, targetHeight, pixels, seedX, seedY,
                                                            tolerance = colourTolerance.toInt(),
                                                        )
                                                    } finally {
                                                        if (scaled !== image && !scaled.isRecycled) scaled.recycle()
                                                    }
                                                }
                                            }
                                            result.onSuccess {
                                                points = it.polygon
                                                selectionMessage = "Selected ${it.selectedPixelCount} connected pixels · ${it.polygon.size} boundary points"
                                            }.onFailure {
                                                selectionMessage = it.message ?: "Magic select failed; use Trace polygon"
                                            }
                                            isSelecting = false
                                        }
                                    }
                                }
                            },
                        ) {
                            if (points.size >= 2) {
                                val path = Path().apply {
                                    moveTo(points.first().x * size.width, points.first().y * size.height)
                                    points.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                                    if (points.size >= 3) close()
                                }
                                drawPath(path, Color(0xFFFFC857), style = Stroke(width = 3f))
                            }
                            points.forEach { point ->
                                drawCircle(Color(0xFFFFC857), radius = 5f,
                                    center = Offset(point.x * size.width, point.y * size.height))
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { magicSelect = false }, enabled = magicSelect && !isSelecting) {
                            Text("Trace polygon")
                        }
                        OutlinedButton(onClick = { magicSelect = true }, enabled = !magicSelect && !isSelecting) {
                            Text("Magic select")
                        }
                    }
                    if (magicSelect) {
                        Text("Colour tolerance · ${colourTolerance.toInt()}", style = MaterialTheme.typography.labelSmall)
                        Slider(value = colourTolerance, onValueChange = { colourTolerance = it }, valueRange = 4f..100f)
                        Text("Tap inside a flat-colour region. Connected pixels are selected; disconnected matching areas are ignored.",
                            style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                    if (isSelecting || selectionMessage.isNotBlank()) {
                        Text(selectionMessage, style = MaterialTheme.typography.bodySmall,
                            color = if (isSelecting) Color(0xFFFFC857) else Color.LightGray)
                    }
                } else {
                    Text(loadError ?: "Loading artwork…", color = if (loadError != null) Color(0xFFFF8A80) else Color.Gray)
                }
                OutlinedTextField(value = partName, onValueChange = { partName = it },
                    label = { Text("Part name") }, singleLine = true)
                Text("Attach to bone", style = MaterialTheme.typography.labelSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(rig.bones, key = { it.id }) { bone ->
                        if (bone.id == boneId) Button(onClick = { boneId = bone.id }) { Text(bone.name) }
                        else OutlinedButton(onClick = { boneId = bone.id }) { Text(bone.name) }
                    }
                }
                Text("${points.size} polygon points · 3 minimum", color = Color.Gray,
                    style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { points = points.dropLast(1) }, enabled = points.isNotEmpty()) { Text("Undo point") }
                    OutlinedButton(onClick = { points = emptyList() }, enabled = points.isNotEmpty()) { Text("Clear") }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(partName.trim(), boneId, points) },
                enabled = bitmap != null && !isSelecting && partName.isNotBlank() && boneId.isNotBlank() && points.size >= 3,
            ) { Text("Create mesh part") }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } },
    )
}



@Composable
private fun EditorDockButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier.width(64.dp).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier.height(42.dp).fillMaxWidth()
                .background(if (selected) Color(0xFF39304F) else Color(0xFF24242F), RoundedCornerShape(13.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (enabled) Color(0xFFE6E0FF) else Color(0xFF686875),
                modifier = Modifier.height(24.dp))
        }
        Text(label, color = if (enabled) Color(0xFFBFC0CE) else Color(0xFF686875),
            style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun FrameDrawingDialog(
    track: FrameDrawingTrack,
    frameIndex: Int,
    onDismiss: () -> Unit,
    onSave: (DrawingFrame) -> Unit,
) {
    val existing = remember(track.id, frameIndex) {
        track.frames.firstOrNull { it.frame == frameIndex } ?: DrawingFrame(frame = frameIndex)
    }
    var strokes by remember(track.id, frameIndex) { mutableStateOf(existing.strokes) }
    var activePoints by remember(track.id, frameIndex) { mutableStateOf<List<DrawingPoint>>(emptyList()) }
    var colourArgb by remember(track.id) { mutableStateOf(track.paletteArgb.first()) }
    var brushWidth by remember(track.id) { mutableStateOf(0.004f) }
    var exposureFrames by remember(track.id, frameIndex) { mutableStateOf(existing.exposureFrames.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Frame drawing · $frameIndex") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Draw directly on this frame. Each saved stroke is vector data and remains editable.",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                Canvas(
                    Modifier.fillMaxWidth().height(280.dp)
                        .background(Color(0xFF0A0B12), RoundedCornerShape(8.dp))
                        .pointerInput(frameIndex, colourArgb, brushWidth) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    activePoints = listOf(
                                        DrawingPoint(
                                            (start.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                            (start.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                                        ),
                                    )
                                },
                                onDragEnd = {
                                    if (activePoints.isNotEmpty() && strokes.size < 2000) {
                                        strokes = strokes + DrawingStroke(
                                            points = activePoints.take(4096),
                                            colorArgb = colourArgb,
                                            width = brushWidth,
                                        )
                                    }
                                    activePoints = emptyList()
                                },
                                onDragCancel = { activePoints = emptyList() },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val point = DrawingPoint(
                                        (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                        (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                                    )
                                    if (activePoints.size < 4096) activePoints = activePoints + point
                                },
                            )
                        },
                ) {
                    val minDimension = minOf(size.width, size.height)
                    fun drawStroke(points: List<DrawingPoint>, argb: Int, width: Float, opacity: Float = 1f) {
                        if (points.isEmpty()) return
                        val colour = Color(argb).copy(alpha = opacity)
                        val pixelWidth = width * minDimension
                        if (points.size == 1) {
                            drawCircle(colour, radius = pixelWidth * 0.5f,
                                center = Offset(points.first().x * size.width, points.first().y * size.height))
                        } else {
                            points.zipWithNext().forEach { (a, b) ->
                                drawLine(
                                    color = colour,
                                    start = Offset(a.x * size.width, a.y * size.height),
                                    end = Offset(b.x * size.width, b.y * size.height),
                                    strokeWidth = pixelWidth,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                    val onion = FrameDrawingEditor.sample(track, frameIndex)
                    if (track.onionSkinEnabled) {
                        onion.previous?.strokes?.forEach { drawStroke(it.points, it.colorArgb, it.width, 0.16f) }
                        onion.next?.strokes?.forEach { drawStroke(it.points, it.colorArgb, it.width, 0.22f) }
                    }
                    strokes.forEach { drawStroke(it.points, it.colorArgb, it.width, it.opacity) }
                    drawStroke(activePoints, colourArgb, brushWidth)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    track.paletteArgb.forEach { colour ->
                        OutlinedButton(onClick = { colourArgb = colour }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("●", color = Color(colour))
                        }
                    }
                }
                Text("Brush width · ${"%.3f".format(brushWidth)}", style = MaterialTheme.typography.labelSmall)
                Slider(value = brushWidth, onValueChange = { brushWidth = it }, valueRange = 0.001f..0.03f)
                Text("Exposure · ${exposureFrames.toInt()} frames", style = MaterialTheme.typography.labelSmall)
                Slider(value = exposureFrames, onValueChange = { exposureFrames = it }, valueRange = 1f..24f, steps = 22)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { strokes = strokes.dropLast(1) }, enabled = strokes.isNotEmpty()) { Text("Undo stroke") }
                    OutlinedButton(onClick = { strokes = emptyList(); activePoints = emptyList() }) { Text("Clear frame") }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(existing.copy(exposureFrames = exposureFrames.toInt().coerceIn(1, 600), strokes = strokes))
            }) { Text("Save drawing") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
