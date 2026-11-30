package com.sarim.studio

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sarim.studio.audio.VideoAudioExtractor
import com.sarim.studio.audio.VoiceoverRecorder
import com.sarim.studio.data.AssetStore
import com.sarim.studio.data.ProjectStore
import com.sarim.studio.editor.CreativeAssetCategory
import com.sarim.studio.editor.CreativeAssetLibrary
import com.sarim.studio.editor.PipPreset
import com.sarim.studio.editor.TimelineEditor
import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.model.ClipBlendMode
import com.sarim.studio.model.ClipColorGrade
import com.sarim.studio.model.ClipCrop
import com.sarim.studio.model.ClipMaskShape
import com.sarim.studio.model.ClipTransition
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.SpeedRampPoint
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.coroutines.launch
import java.io.File

/**
 * Real KineMaster-style inline multitrack timeline panel mounted DIRECTLY BELOW the video preview.
 * Keeps the preview visible at all times while giving immediate access to all tracks, clips,
 * playhead scrubbing, context-sensitive clip editing, audio tools, and the Creative Asset Library.
 */
@Composable
fun KineMasterTimelinePanel(
    project: StudioProject,
    currentFrame: Float,
    timelineZoom: Float,
    selectedTrackId: String?,
    selectedClipId: String?,
    assetStore: AssetStore,
    projectStore: ProjectStore,
    onFrameChanged: (Float) -> Unit,
    onZoomChanged: (Float) -> Unit,
    onSelectClip: (String?, String?) -> Unit,
    onProjectUpdated: (StudioProject) -> Unit,
    onOpenCreativeLibrary: () -> Unit,
    onOpenAiAutoEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fps = project.framesPerSecond.coerceAtLeast(1)
    val scene = project.scenes.firstOrNull() ?: return
    val totalFrames = scene.durationFrames.coerceAtLeast(1)
    val safeFrame = currentFrame.coerceIn(0f, (totalFrames - 1).toFloat())
    val timelineScroll = rememberScrollState()
    var isRecording by remember { mutableStateOf(false) }
    var hasAutosave by remember(project.id) { mutableStateOf(projectStore.hasAutosave(project.id)) }
    val recorder = remember { VoiceoverRecorder(context) }

    DisposableEffect(Unit) {
        onDispose { recorder.stopAndDiscard() }
    }

    fun updateScene(transform: (StudioScene) -> StudioScene) {
        val nextScene = transform(scene)
        val nextScenes = project.scenes.mapIndexed { idx, s -> if (idx == 0) nextScene else s }
        onProjectUpdated(
            project.copy(
                durationFrames = nextScenes.sumOf { it.durationFrames },
                scenes = nextScenes,
            ),
        )
    }

    val replaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tId = selectedTrackId
        val cId = selectedClipId
        if (uri != null && tId != null && cId != null) {
            scope.launch {
                runCatching {
                    val imported = assetStore.importUri(uri)
                    val storedUri = assetStore.uriFor(imported).toString()
                    updateScene { s ->
                        TimelineEditor.replaceClipSource(
                            scene = s,
                            trackId = tId,
                            clipId = cId,
                            newSourceUri = storedUri,
                            newMimeType = imported.mimeType,
                            newAssetId = imported.id,
                            newDurationMs = imported.durationMs.takeIf { it > 0L },
                            newWidth = imported.imageWidth.takeIf { it > 0 },
                            newHeight = imported.imageHeight.takeIf { it > 0 },
                        )
                    }
                    Toast.makeText(context, "Replaced with ${imported.title}", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, "Replace failed: ${err.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runCatching {
                recorder.start()
                isRecording = true
                Toast.makeText(context, "Recording voiceover… tap Stop Rec when done", Toast.LENGTH_SHORT).show()
            }.onFailure { Toast.makeText(context, "Mic error: ${it.message}", Toast.LENGTH_SHORT).show() }
        } else {
            Toast.makeText(context, "Microphone permission required for voiceover", Toast.LENGTH_SHORT).show()
        }
    }

    val selectedTrack = scene.tracks.firstOrNull { it.id == selectedTrackId }
    val selectedClip = selectedTrack?.clips?.firstOrNull { it.id == selectedClipId }
    val trackWidthDp = ((totalFrames.toFloat() / fps) * 26f * timelineZoom).coerceIn(280f, 2400f).dp

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        // ROW 1: Ultra-compact 28dp KineMaster Control Strip (scenes, +tracks, voiceover, ratio, zoom, FX, AI)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .background(Color(0x991B1F30), RoundedCornerShape(10.dp)).border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(10.dp))
                .padding(horizontal = 4.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Scene chips
            project.scenes.forEachIndexed { idx, s ->
                CompactPill(
                    label = "S${idx + 1}",
                    bg = if (idx == 0) Color(0xFF5D4BB5) else Color(0xFF232333),
                    fg = Color.White,
                    onClick = { onFrameChanged(0f) },
                )
            }
            CompactPill("+Scene", Color(0xFF232333), Color(0xFFB8A6FF)) {
                onProjectUpdated(project.copy(scenes = project.scenes + StudioScene(title = "Scene ${project.scenes.size + 1}")))
            }
            // Add track quick pills
            listOf(
                TimelineTrackKind.VIDEO to "+Vid",
                TimelineTrackKind.IMAGE to "+Img",
                TimelineTrackKind.TEXT to "+Txt",
                TimelineTrackKind.AUDIO to "+Aud",
            ).forEach { (kind, lbl) ->
                CompactPill(lbl, Color(0xFF1E2233), Color(0xFF8FC8FF)) {
                    val num = scene.tracks.count { it.kind == kind } + 1
                    val track = TimelineTrack(name = "${kind.name.lowercase().replaceFirstChar { it.uppercase() }} $num", kind = kind)
                    updateScene { TimelineEditor.addTrack(it, track) }
                }
            }
            // Voiceover
            CompactPill(
                label = if (isRecording) "■ Stop" else "● Rec",
                bg = if (isRecording) Color(0xFFC93B3B) else Color(0xFF2B1F2E),
                fg = Color(0xFFFFB4B4),
            ) {
                if (!isRecording) {
                    val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (ok) {
                        runCatching { recorder.start(); isRecording = true }
                            .onFailure { Toast.makeText(context, "Mic error: ${it.message}", Toast.LENGTH_SHORT).show() }
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                } else {
                    isRecording = false
                    val saved = recorder.stopAndSave()
                    if (saved != null) {
                        scope.launch {
                            runCatching {
                                val imported = assetStore.importUri(Uri.fromFile(saved))
                                val uri = assetStore.uriFor(imported).toString()
                                updateScene { s ->
                                    var next = s
                                    val layer = next.layers.firstOrNull { it.kind == LayerKind.AUDIO }
                                        ?: StudioLayer(name = "Voiceover", kind = LayerKind.AUDIO).also { next = TimelineEditor.addLayer(next, it) }
                                    val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.AUDIO }
                                        ?: TimelineTrack(name = "Voiceover", kind = TimelineTrackKind.AUDIO).also { next = TimelineEditor.addTrack(next, it) }
                                    val dur = if (imported.durationMs > 0L) ((imported.durationMs * fps) / 1000L).toInt().coerceAtLeast(fps) else fps * 4
                                    TimelineEditor.insertClip(
                                        next, track.id,
                                        TimelineClip(layerId = layer.id, startFrame = safeFrame.toInt(), durationFrames = dur, sourceUri = uri, sourceMimeType = imported.mimeType, assetId = imported.id),
                                    )
                                }
                                Toast.makeText(context, "Voiceover added at F${safeFrame.toInt()}", Toast.LENGTH_SHORT).show()
                            }.onFailure { Toast.makeText(context, "Voiceover failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                        }
                    }
                }
            }
            // Aspect ratio cycle pill
            val curPreset = AspectRatioPreset.entries.firstOrNull { it.width == project.width && it.height == project.height }
                ?: AspectRatioPreset.LANDSCAPE_16_9
            CompactPill(curPreset.label, Color(0xFF232333), Color(0xFFE4E1EF)) {
                val next = AspectRatioPreset.entries[(AspectRatioPreset.entries.indexOf(curPreset) + 1) % AspectRatioPreset.entries.size]
                onProjectUpdated(TimelineEditor.setProjectAspectRatio(project, next))
                Toast.makeText(context, "Canvas: ${next.label}", Toast.LENGTH_SHORT).show()
            }
            // Frame step & Zoom
            CompactPill("−1f", Color(0xFF232333), Color(0xFFD6CEFF)) { onFrameChanged((safeFrame - 1f).coerceAtLeast(0f)) }
            CompactPill("+1f", Color(0xFF232333), Color(0xFFD6CEFF)) { onFrameChanged((safeFrame + 1f).coerceAtMost((totalFrames - 1).toFloat())) }
            CompactPill("−", Color(0xFF232333), Color(0xFFD6CEFF)) { onZoomChanged((timelineZoom / 1.3f).coerceIn(0.5f, 4f)) }
            Text("${(timelineZoom * 100).toInt()}%", color = Color(0xFFAAAAB8), fontSize = 10.sp)
            CompactPill("+", Color(0xFF232333), Color(0xFFD6CEFF)) { onZoomChanged((timelineZoom * 1.3f).coerceIn(0.5f, 4f)) }
            // Creative FX & AI Auto Edit
            CompactPill("✦ Creative FX", Color(0xFF3A2859), Color(0xFFE0B7FF), onClick = onOpenCreativeLibrary)
            CompactPill("⚡ AI Auto", Color(0xFF4A3318), Color(0xFFFFC66D), onClick = onOpenAiAutoEdit)
            if (hasAutosave) {
                CompactPill("↺ Restore", Color(0xFF1F3B36), Color(0xFF83D9C4)) {
                    scope.launch {
                        projectStore.loadAutosave(project.id)?.let { recovered ->
                            onProjectUpdated(recovered)
                            hasAutosave = false
                            Toast.makeText(context, "Autosave restored", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }

        // ROW 2: Inline Context Clip Inspector Strip (appears ONLY when a clip is selected — never blocks preview!)
        if (selectedTrack != null && selectedClip != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .background(Color(0xFF221F35), RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0xFF4B4378), RoundedCornerShape(8.dp))
                    .padding(horizontal = 5.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(selectedTrack.name.take(8), color = Color(0xFFFFC66D), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                CompactPill("Split", Color(0xFF39325C), Color.White) {
                    val off = TimelineEditor.clipLocalFrame(selectedClip, safeFrame.toInt())
                    if (off != null && off in 1 until selectedClip.durationFrames) {
                        updateScene { TimelineEditor.splitClip(it, selectedTrack.id, selectedClip.id, off) }
                    } else {
                        Toast.makeText(context, "Move playhead inside clip to split", Toast.LENGTH_SHORT).show()
                    }
                }
                CompactPill("TrimIn", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    updateScene { TimelineEditor.trimClipStart(it, selectedTrack.id, selectedClip.id, selectedClip.startFrame + 12) }
                }
                CompactPill("TrimOut", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    updateScene { TimelineEditor.trimClip(it, selectedTrack.id, selectedClip.id, (selectedClip.durationFrames - 12).coerceAtLeast(1)) }
                }
                CompactPill("Dup", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    updateScene { TimelineEditor.duplicateClip(it, selectedTrack.id, selectedClip.id) }
                }
                CompactPill("Replace", Color(0xFF2D2B42), Color(0xFF83D9C4)) {
                    replaceLauncher.launch(arrayOf("video/*", "image/*", "audio/*"))
                }
                CompactPill("Speed:${selectedClip.playbackRate}×", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    val speeds = listOf(0.5f, 1f, 1.5f, 2f)
                    val next = speeds[(speeds.indexOf(selectedClip.playbackRate).coerceAtLeast(0) + 1) % speeds.size]
                    updateScene { TimelineEditor.setPlaybackRate(it, selectedTrack.id, selectedClip.id, next) }
                }
                CompactPill(if (selectedClip.speedRamp.isEmpty()) "Ramp" else "Ramp:ON", Color(0xFF2D2B42), Color(0xFF8FC8FF)) {
                    val ramp = if (selectedClip.speedRamp.isEmpty()) {
                        listOf(SpeedRampPoint(0, 0.5f), SpeedRampPoint((selectedClip.durationFrames / 2).coerceAtLeast(1), 2f), SpeedRampPoint((selectedClip.durationFrames - 1).coerceAtLeast(1), 0.8f))
                    } else emptyList()
                    updateScene { TimelineEditor.setClipSpeedRamp(it, selectedTrack.id, selectedClip.id, ramp) }
                }
                CompactPill(if (selectedClip.reversed) "Rev:ON" else "Rev", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    updateScene { TimelineEditor.setClipReversed(it, selectedTrack.id, selectedClip.id, !selectedClip.reversed) }
                }
                CompactPill(if (selectedClip.freezeFrameSourceMs != null) "Freeze:ON" else "Freeze", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    val nextFreeze = if (selectedClip.freezeFrameSourceMs == null) ((selectedClip.sourceInFrame.toLong() * 1000L) / fps).coerceAtLeast(0L) else null
                    updateScene { TimelineEditor.setClipFreezeFrame(it, selectedTrack.id, selectedClip.id, nextFreeze) }
                }
                CompactPill("Tr:${selectedClip.transitionIn.type.name.take(5)}", Color(0xFF273954), Color(0xFF8FC8FF)) {
                    val types = ClipTransitionType.entries
                    val next = types[(types.indexOf(selectedClip.transitionIn.type) + 1) % types.size]
                    updateScene { TimelineEditor.setClipTransitionIn(it, selectedTrack.id, selectedClip.id, ClipTransition(next, 12)) }
                }
                CompactPill("Color:${selectedClip.colorGrade.preset}", Color(0xFF422E1F), Color(0xFFFFC66D)) {
                    val presets = listOf("NONE", "CINEMATIC", "VIVID", "WARM", "COOL", "NOIR")
                    val next = presets[(presets.indexOf(selectedClip.colorGrade.preset).coerceAtLeast(0) + 1) % presets.size]
                    updateScene { TimelineEditor.setClipColorGrade(it, selectedTrack.id, selectedClip.id, ClipColorGrade(preset = next)) }
                }
                CompactPill("PiP", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    updateScene { TimelineEditor.applyPipPreset(it, selectedTrack.id, selectedClip.id, PipPreset.TOP_RIGHT) }
                }
                CompactPill("Crop", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    val next = if (selectedClip.crop == ClipCrop()) ClipCrop(0.1f, 0.1f, 0.9f, 0.9f) else ClipCrop()
                    updateScene { TimelineEditor.setClipCrop(it, selectedTrack.id, selectedClip.id, next) }
                }
                CompactPill("Mask:${selectedClip.maskShape.name.take(4)}", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    val m = ClipMaskShape.entries
                    updateScene { TimelineEditor.setClipMask(it, selectedTrack.id, selectedClip.id, m[(m.indexOf(selectedClip.maskShape) + 1) % m.size]) }
                }
                CompactPill("Blend:${selectedClip.blendMode.name.take(4)}", Color(0xFF2D2B42), Color(0xFFE4E1EF)) {
                    val b = ClipBlendMode.entries
                    updateScene { TimelineEditor.setClipBlendMode(it, selectedTrack.id, selectedClip.id, b[(b.indexOf(selectedClip.blendMode) + 1) % b.size]) }
                }
                CompactPill(if (selectedClip.chromaKey.enabled) "Key:ON" else "ChromaKey", Color(0xFF1D3B2B), Color(0xFF83D9C4)) {
                    updateScene { TimelineEditor.setClipChromaKey(it, selectedTrack.id, selectedClip.id, selectedClip.chromaKey.copy(enabled = !selectedClip.chromaKey.enabled)) }
                }
                if (selectedTrack.kind == TimelineTrackKind.VIDEO && !selectedClip.sourceUri.isNullOrBlank()) {
                    CompactPill("ExtractAud", Color(0xFF1F3B36), Color(0xFF83D9C4)) {
                        val clipUri = selectedClip.sourceUri ?: return@CompactPill
                        scope.launch {
                            runCatching {
                                val outFile = File(context.cacheDir, "ext_${System.currentTimeMillis()}.m4a")
                                VideoAudioExtractor.extractAudioTrackToM4a(context, Uri.parse(clipUri), outFile)
                                val imported = assetStore.importUri(Uri.fromFile(outFile))
                                val uri = assetStore.uriFor(imported).toString()
                                updateScene { s ->
                                    var next = s
                                    val layer = next.layers.firstOrNull { it.kind == LayerKind.AUDIO }
                                        ?: StudioLayer(name = "Extracted", kind = LayerKind.AUDIO).also { next = TimelineEditor.addLayer(next, it) }
                                    val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.AUDIO }
                                        ?: TimelineTrack(name = "Extracted", kind = TimelineTrackKind.AUDIO).also { next = TimelineEditor.addTrack(next, it) }
                                    TimelineEditor.insertClip(
                                        next, track.id,
                                        TimelineClip(layerId = layer.id, startFrame = selectedClip.startFrame, durationFrames = selectedClip.durationFrames, sourceUri = uri, sourceMimeType = imported.mimeType, assetId = imported.id),
                                    )
                                }
                                Toast.makeText(context, "Audio extracted to Audio track", Toast.LENGTH_SHORT).show()
                            }.onFailure { Toast.makeText(context, "Extract: ${it.message}", Toast.LENGTH_SHORT).show() }
                        }
                    }
                }
                if (selectedTrack.kind == TimelineTrackKind.AUDIO) {
                    CompactPill("+VolKey", Color(0xFF1F3B36), Color(0xFF83D9C4)) {
                        val lf = TimelineEditor.clipLocalFrame(selectedClip, safeFrame.toInt()) ?: 0
                        updateScene { TimelineEditor.setKeyframe(it, selectedTrack.id, selectedClip.id, lf, AnimatedProperty.AUDIO_VOLUME, 0.5f) }
                        Toast.makeText(context, "Volume keyframe added", Toast.LENGTH_SHORT).show()
                    }
                }
                CompactPill("FX", Color(0xFF3A2859), Color(0xFFE0B7FF), onClick = onOpenCreativeLibrary)
                CompactPill("Del", Color(0xFF4D1E24), Color(0xFFFF8A80)) {
                    updateScene { TimelineEditor.deleteClip(it, selectedTrack.id, selectedClip.id) }
                    onSelectClip(null, null)
                }
                CompactPill("✕", Color(0xFF2A2A38), Color.LightGray) { onSelectClip(null, null) }
            }
        }

        // ROW 3: Crisp KineMaster Time Ruler + Red Playhead
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .background(Color(0xAA121521), RoundedCornerShape(8.dp)).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(8.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.width(74.dp).fillMaxHeight().background(Color(0xFF181824)),
                contentAlignment = Alignment.Center,
            ) {
                Text("${"%.1f".format(safeFrame / fps)}s", color = Color(0xFFE05A52), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(timelineScroll)) {
                Canvas(
                    modifier = Modifier
                        .width(trackWidthDp)
                        .fillMaxHeight()
                        .pointerInput(scene.id, totalFrames, trackWidthDp) {
                            detectTapGestures { pt ->
                                onFrameChanged((pt.x / size.width * totalFrames).coerceIn(0f, (totalFrames - 1).toFloat()))
                            }
                        }
                        .pointerInput(scene.id, totalFrames, trackWidthDp) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                onFrameChanged((change.position.x / size.width * totalFrames).coerceIn(0f, (totalFrames - 1).toFloat()))
                            }
                        },
                ) {
                    val totalSecs = (totalFrames / fps).coerceAtLeast(1)
                    val stepSec = when {
                        totalSecs > 60 -> 10
                        totalSecs > 20 -> 5
                        else -> 1
                    }
                    var s = 0
                    while (s <= totalSecs) {
                        val x = (s.toFloat() * fps / totalFrames) * size.width
                        drawLine(Color(0xFF646478), Offset(x, 4f), Offset(x, size.height), 1.dp.toPx())
                        s += stepSec
                    }
                    val playheadX = (safeFrame / totalFrames).coerceIn(0f, 1f) * size.width
                    drawLine(Color(0xFFE05A52), Offset(playheadX, 0f), Offset(playheadX, size.height), 2.5.dp.toPx())
                }
            }
        }

        // ROW 4: Scrollable Multitrack Lanes (100% of remaining vertical space!)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            contentPadding = PaddingValues(bottom = 4.dp),
        ) {
            if (scene.tracks.isEmpty()) {
                item(key = "empty-tracks") {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(52.dp).background(Color(0xFF151520), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Tap +Vid, +Img, +Txt, +Aud, Media, or ⚡ AI Auto to add clips to the timeline",
                            color = Color(0xFF8C8CA0),
                            fontSize = 11.sp,
                        )
                    }
                }
            }
            items(scene.tracks, key = { it.id }) { track ->
                val laneColor = when (track.kind) {
                    TimelineTrackKind.VIDEO -> Color(0xFF4F91D8)
                    TimelineTrackKind.IMAGE -> Color(0xFF4EAA91)
                    TimelineTrackKind.AUDIO -> Color(0xFFB58A4C)
                    TimelineTrackKind.TEXT -> Color(0xFF9A7BD0)
                    TimelineTrackKind.VECTOR -> Color(0xFF5DA6B4)
                    else -> Color(0xFFC47E9A)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .background(Color(0x8C181C2B), RoundedCornerShape(10.dp)).border(1.dp, Color(0x1EFFFFFF), RoundedCornerShape(10.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Left compact track header (74dp)
                    Row(
                        modifier = Modifier
                            .width(74.dp)
                            .fillMaxHeight()
                            .background(Color(0xCC202538), RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp))
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(Modifier.width(3.dp).height(28.dp).background(laneColor, RoundedCornerShape(2.dp)))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.name.take(9),
                                color = if (!track.visible || track.muted) Color.Gray else Color(0xFFE4E2EF),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    if (track.visible) "V" else "×",
                                    color = if (track.visible) Color(0xFF83D9C4) else Color.Gray,
                                    fontSize = 9.sp,
                                    modifier = Modifier.clickable { updateScene { TimelineEditor.setTrackVisible(it, track.id, !track.visible) } },
                                )
                                Text(
                                    if (track.muted) "M" else "S",
                                    color = if (track.muted) Color(0xFFFF8A80) else Color(0xFFAAAAB8),
                                    fontSize = 9.sp,
                                    modifier = Modifier.clickable { updateScene { TimelineEditor.setTrackMuted(it, track.id, !track.muted) } },
                                )
                                Text(
                                    if (track.locked) "L" else "U",
                                    color = if (track.locked) Color(0xFFFFC66D) else Color(0xFFAAAAB8),
                                    fontSize = 9.sp,
                                    modifier = Modifier.clickable { updateScene { TimelineEditor.setTrackLocked(it, track.id, !track.locked) } },
                                )
                            }
                        }
                    }

                    // Right horizontally scrollable clip lane synced with Time Ruler
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalScroll(timelineScroll),
                    ) {
                        Box(modifier = Modifier.width(trackWidthDp).fillMaxHeight()) {
                            track.clips.forEach { clip ->
                                val isSel = clip.id == selectedClipId && track.id == selectedTrackId
                                val startFraction = (clip.startFrame.toFloat() / totalFrames).coerceIn(0f, 0.99f)
                                val widthFraction = (clip.durationFrames.toFloat() / totalFrames).coerceIn(0.03f, 1f)
                                val leftOffset = trackWidthDp * startFraction
                                val clipW = (trackWidthDp * widthFraction).coerceAtLeast(44.dp)
                                Column(
                                    modifier = Modifier
                                        .offset(x = leftOffset)
                                        .width(clipW)
                                        .fillMaxHeight()
                                        .padding(vertical = 3.dp, horizontal = 1.dp)
                                        .background(laneColor.copy(alpha = if (clip.visible) 0.42f else 0.16f), RoundedCornerShape(6.dp))
                                        .border(
                                            width = if (isSel) 2.dp else 1.dp,
                                            color = if (isSel) Color(0xFFFFC66D) else laneColor.copy(alpha = 0.7f),
                                            shape = RoundedCornerShape(6.dp),
                                        )
                                        .clickable { onSelectClip(track.id, clip.id) }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    val badge = buildList {
                                        add("${clip.durationFrames / fps}s")
                                        if (clip.colorGrade.preset != "NONE") add(clip.colorGrade.preset.take(4))
                                        if (clip.transitionIn.type != ClipTransitionType.NONE) add(clip.transitionIn.type.name.take(4))
                                        if (clip.playbackRate != 1f) add("${clip.playbackRate}×")
                                        if (clip.reversed) add("REV")
                                    }.joinToString("·")
                                    Text(badge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    if (track.kind == TimelineTrackKind.AUDIO) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().height(11.dp),
                                            horizontalArrangement = Arrangement.spacedBy(1.dp),
                                            verticalAlignment = Alignment.Bottom,
                                        ) {
                                            val seed = clip.id.hashCode()
                                            repeat(10) { i ->
                                                val bh = (3 + (((seed + i * 29) and 0x7FFFFFFF) % 8)).dp
                                                Box(Modifier.weight(1f).height(bh).background(Color(0xFF83D9C4), RoundedCornerShape(1.dp)))
                                            }
                                        }
                                    }
                                }
                            }
                            // Playhead overlay across lane
                            val playheadOffset = trackWidthDp * (safeFrame / totalFrames).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .offset(x = playheadOffset)
                                    .width(2.dp)
                                    .fillMaxHeight()
                                    .background(Color(0xFFE05A52)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactPill(
    label: String,
    bg: Color,
    fg: Color,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        color = fg,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .background(bg.copy(alpha = 0.72f), RoundedCornerShape(8.dp)).border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp),
    )
}

/**
 * Built-in Creative Asset Library browser: Transitions, Color Grading/Filters, Motion FX,
 * Animated Titles/Captions, Graphic Overlays/Backgrounds, and Masks/PiP templates.
 */
@Composable
fun CreativeLibraryDialog(
    project: StudioProject,
    currentFrame: Int,
    selectedTrackId: String?,
    selectedClipId: String?,
    onProjectUpdated: (StudioProject) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scene = project.scenes.firstOrNull() ?: return
    val fps = project.framesPerSecond.coerceAtLeast(1)
    var activeCategory by remember { mutableStateOf(CreativeAssetCategory.TRANSITIONS) }
    var customTitleText by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Creative Asset Library") },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "cat-tabs") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CreativeAssetCategory.entries.forEach { cat ->
                                if (activeCategory == cat) {
                                    Button(onClick = {}, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                        Text(cat.label, style = MaterialTheme.typography.labelSmall)
                                    }
                                } else {
                                    OutlinedButton(onClick = { activeCategory = cat }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                        Text(cat.label, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        if (activeCategory == CreativeAssetCategory.TITLES) {
                            OutlinedTextField(
                                value = customTitleText,
                                onValueChange = { customTitleText = it },
                                label = { Text("Custom title / caption text (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        feedback?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF83D9C4)) }
                    }
                }
                items(CreativeAssetLibrary.itemsIn(activeCategory), key = { it.id }) { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable {
                            val (updatedScene, msg) = CreativeAssetLibrary.applyItem(
                                scene = scene,
                                itemId = item.id,
                                selectedTrackId = selectedTrackId,
                                selectedClipId = selectedClipId,
                                currentFrame = currentFrame,
                                fps = fps,
                                customText = customTitleText,
                            )
                            feedback = msg
                            if (updatedScene != scene) {
                                val nextScenes = project.scenes.mapIndexed { idx, s -> if (idx == 0) updatedScene else s }
                                onProjectUpdated(project.copy(durationFrames = nextScenes.sumOf { it.durationFrames }, scenes = nextScenes))
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1D1D2A)),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(Color(item.accentHex), RoundedCornerShape(8.dp)),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                Text(item.subtitle, style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                            }
                            Text("Apply", color = Color(0xFF83D9C4), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
