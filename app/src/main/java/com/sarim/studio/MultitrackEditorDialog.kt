package com.sarim.studio

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sarim.studio.audio.VideoAudioExtractor
import com.sarim.studio.audio.VoiceoverRecorder
import com.sarim.studio.data.AssetStore
import com.sarim.studio.data.ProjectStore
import com.sarim.studio.editor.AiAutoEditConfig
import com.sarim.studio.editor.AiAutoEditPacing
import com.sarim.studio.editor.AiAutoEditorEngine
import com.sarim.studio.editor.AiEditStyle
import com.sarim.studio.editor.AutoMotionAssetPlanner
import com.sarim.studio.editor.AutoMotionBrief
import com.sarim.studio.editor.MotionPreset
import com.sarim.studio.editor.PipPreset
import com.sarim.studio.editor.TimelineEditor
import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.ChromaKeySettings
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
import java.util.UUID

/**
 * Full Phase 4 Manual Multitrack Timeline & Clip Inspector dialog.
 * Designed for CMF Phone 1 touch ergonomics in both portrait and landscape orientations.
 */
@Composable
fun MultitrackEditorDialog(
    project: StudioProject,
    currentFrame: Int,
    canUndo: Boolean,
    canRedo: Boolean,
    assetStore: AssetStore,
    projectStore: ProjectStore,
    onFrameChanged: (Int) -> Unit,
    onProjectUpdated: (StudioProject) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scene = project.scenes.firstOrNull() ?: return
    var zoomScale by remember { mutableStateOf(1f) }
    var selectedTrackId by remember { mutableStateOf(scene.tracks.firstOrNull()?.id) }
    var selectedClipId by remember { mutableStateOf(scene.tracks.firstOrNull()?.clips?.firstOrNull()?.id) }
    var textDraft by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf<String?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var hasAutosave by remember { mutableStateOf(projectStore.hasAutosave(project.id)) }
    val recorder = remember { VoiceoverRecorder(context) }

    DisposableEffect(Unit) {
        onDispose { recorder.stopAndDiscard() }
    }

    fun updateScene(transform: (StudioScene) -> StudioScene) {
        val nextScene = transform(scene)
        val nextScenes = project.scenes.mapIndexed { idx, s -> if (idx == 0) nextScene else s }
        val nextProject = project.copy(
            durationFrames = nextScenes.sumOf { it.durationFrames },
            scenes = nextScenes,
        )
        onProjectUpdated(nextProject)
    }

    val replaceMediaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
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
                    statusText = "Replaced clip source with '${imported.title}'."
                }.onFailure { err ->
                    statusText = "Replace failed: ${err.message}"
                }
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runCatching {
                recorder.start()
                isRecording = true
                statusText = "Recording voiceover… tap Stop Voiceover when finished."
            }.onFailure { statusText = "Recorder error: ${it.message}" }
        } else {
            Toast.makeText(context, "Microphone permission is needed to record voiceover", Toast.LENGTH_SHORT).show()
        }
    }

    val selectedTrack = scene.tracks.firstOrNull { it.id == selectedTrackId }
    val selectedClip = selectedTrack?.clips?.firstOrNull { it.id == selectedClipId }
    val fps = project.framesPerSecond.coerceAtLeast(1)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Multitrack Editor · ${project.width}×${project.height}") },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 1. Top transport, undo/redo, zoom, aspect ratio & autosave recovery
                item(key = "top-bar") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(onClick = onUndo, enabled = canUndo) { Text("Undo") }
                            OutlinedButton(onClick = onRedo, enabled = canRedo) { Text("Redo") }
                            OutlinedButton(onClick = { onFrameChanged((currentFrame - 1).coerceAtLeast(0)) }) { Text("-1f") }
                            Text("F$currentFrame (${"%.2f".format(currentFrame.toFloat() / fps)}s)", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFC66D))
                            OutlinedButton(onClick = { onFrameChanged((currentFrame + 1).coerceAtMost(scene.durationFrames)) }) { Text("+1f") }
                            OutlinedButton(onClick = { zoomScale = (zoomScale / 1.4f).coerceIn(0.5f, 4f) }) { Text("Zoom −") }
                            OutlinedButton(onClick = { zoomScale = (zoomScale * 1.4f).coerceIn(0.5f, 4f) }) { Text("Zoom +") }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AspectRatioPreset.entries.forEach { preset ->
                                val active = project.width == preset.width && project.height == preset.height
                                if (active) {
                                    Button(onClick = {}) { Text(preset.label) }
                                } else {
                                    OutlinedButton(onClick = {
                                        onProjectUpdated(TimelineEditor.setProjectAspectRatio(project, preset))
                                        statusText = "Canvas set to ${preset.label} (${preset.width}×${preset.height})"
                                    }) { Text(preset.label) }
                                }
                            }
                        }
                        if (hasAutosave) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = {
                                    scope.launch {
                                        projectStore.loadAutosave(project.id)?.let { recovered ->
                                            onProjectUpdated(recovered)
                                            statusText = "Restored autosave snapshot."
                                        }
                                    }
                                }) { Text("Restore Autosave") }
                                TextButton(onClick = {
                                    scope.launch {
                                        projectStore.clearAutosave(project.id)
                                        hasAutosave = false
                                    }
                                }) { Text("Discard") }
                            }
                        }
                        statusText?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = Color(0xFF83D9C4))
                        }
                    }
                }

                // 2. Add Track & Audio Recording / Extraction toolbar
                item(key = "track-and-audio-bar") {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            TimelineTrackKind.VIDEO to "+ Video Track",
                            TimelineTrackKind.IMAGE to "+ Overlay Track",
                            TimelineTrackKind.TEXT to "+ Text Track",
                            TimelineTrackKind.AUDIO to "+ Audio Track",
                        ).forEach { (kind, label) ->
                            OutlinedButton(onClick = {
                                val nextNum = scene.tracks.count { it.kind == kind } + 1
                                val newTrack = TimelineTrack(name = "${kind.name.lowercase().replaceFirstChar { it.uppercase() }} $nextNum", kind = kind)
                                updateScene { TimelineEditor.addTrack(it, newTrack) }
                                selectedTrackId = newTrack.id
                                statusText = "Added ${newTrack.name}."
                            }) { Text(label) }
                        }
                        Button(onClick = {
                            if (!isRecording) {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    runCatching {
                                        recorder.start()
                                        isRecording = true
                                        statusText = "Recording voiceover… tap Stop Voiceover to place on Audio track."
                                    }.onFailure { statusText = "Recorder failed: ${it.message}" }
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            } else {
                                isRecording = false
                                val savedFile = recorder.stopAndSave()
                                if (savedFile != null) {
                                    scope.launch {
                                        runCatching {
                                            val imported = assetStore.importUri(Uri.fromFile(savedFile))
                                            val uri = assetStore.uriFor(imported).toString()
                                            updateScene { s ->
                                                var next = s
                                                val audioLayer = next.layers.firstOrNull { it.kind == LayerKind.AUDIO }
                                                    ?: StudioLayer(name = "Voiceover", kind = LayerKind.AUDIO).also { next = TimelineEditor.addLayer(next, it) }
                                                val audioTrack = next.tracks.firstOrNull { it.kind == TimelineTrackKind.AUDIO }
                                                    ?: TimelineTrack(name = "Voiceover", kind = TimelineTrackKind.AUDIO).also { next = TimelineEditor.addTrack(next, it) }
                                                val durFrames = if (imported.durationMs > 0L) ((imported.durationMs * fps) / 1000L).toInt().coerceAtLeast(fps) else fps * 4
                                                val clip = TimelineClip(
                                                    layerId = audioLayer.id,
                                                    startFrame = currentFrame,
                                                    durationFrames = durFrames,
                                                    sourceUri = uri,
                                                    sourceMimeType = imported.mimeType,
                                                    sourceDurationMs = imported.durationMs.takeIf { it > 0L },
                                                    assetId = imported.id,
                                                )
                                                TimelineEditor.insertClip(next, audioTrack.id, clip)
                                            }
                                            statusText = "Saved voiceover and placed at frame $currentFrame."
                                        }.onFailure { statusText = "Voiceover import failed: ${it.message}" }
                                    }
                                } else {
                                    statusText = "Voiceover recording was empty."
                                }
                            }
                        }) { Text(if (isRecording) "■ Stop Voiceover" else "● Voiceover") }
                    }
                }

                // 3. Multitrack Lanes (zoomable + horizontally scrollable)
                items(scene.tracks, key = { it.id }) { track ->
                    val trackIdx = scene.tracks.indexOfFirst { it.id == track.id }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (track.id == selectedTrackId) Color(0xFF25243A) else Color(0xFF1A1A26),
                        ),
                    ) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${track.name} (${track.kind.name})",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFE4E1EF),
                                    modifier = Modifier.clickable { selectedTrackId = track.id },
                                )
                                TextButton(onClick = { updateScene { TimelineEditor.setTrackVisible(it, track.id, !track.visible) } }) {
                                    Text(if (track.visible) "Vis:ON" else "Vis:OFF", style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = { updateScene { TimelineEditor.setTrackMuted(it, track.id, !track.muted) } }) {
                                    Text(if (track.muted) "Muted" else "Audio", style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = { updateScene { TimelineEditor.setTrackLocked(it, track.id, !track.locked) } }) {
                                    Text(if (track.locked) "Locked" else "Open", style = MaterialTheme.typography.labelSmall)
                                }
                                if (track.kind == TimelineTrackKind.AUDIO) {
                                    TextButton(onClick = {
                                        val nextVol = if (track.volume >= 1.5f) 0.5f else (track.volume + 0.25f).coerceAtMost(2f)
                                        updateScene { TimelineEditor.setTrackVolume(it, track.id, nextVol) }
                                    }) { Text("Vol ${(track.volume * 100).toInt()}%", style = MaterialTheme.typography.labelSmall) }
                                }
                                if (trackIdx > 0) {
                                    TextButton(onClick = { updateScene { TimelineEditor.reorderTrack(it, track.id, trackIdx - 1) } }) { Text("↑") }
                                }
                                if (trackIdx < scene.tracks.lastIndex) {
                                    TextButton(onClick = { updateScene { TimelineEditor.reorderTrack(it, track.id, trackIdx + 1) } }) { Text("↓") }
                                }
                            }
                            // Clips strip
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (track.clips.isEmpty()) {
                                    Text("No clips on this track", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                }
                                track.clips.forEach { clip ->
                                    val isSel = clip.id == selectedClipId && track.id == selectedTrackId
                                    val widthDp = ((clip.durationFrames.toFloat() / fps) * 34f * zoomScale).coerceIn(72f, 360f).dp
                                    val bg = when (track.kind) {
                                        TimelineTrackKind.VIDEO -> Color(0xFF2B4C7E)
                                        TimelineTrackKind.AUDIO -> Color(0xFF1F6652)
                                        TimelineTrackKind.TEXT -> Color(0xFF6B3F69)
                                        else -> Color(0xFF47416B)
                                    }
                                    Column(
                                        modifier = Modifier
                                            .width(widthDp)
                                            .background(bg, RoundedCornerShape(8.dp))
                                            .border(if (isSel) 2.dp else 1.dp, if (isSel) Color(0xFFFFC66D) else Color(0xFF3E3E56), RoundedCornerShape(8.dp))
                                            .clickable {
                                                selectedTrackId = track.id
                                                selectedClipId = clip.id
                                            }
                                            .padding(6.dp),
                                    ) {
                                        Text(
                                            "F${clip.startFrame}..${clip.startFrame + clip.durationFrames}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                        )
                                        val badges = buildList {
                                            if (clip.playbackRate != 1f) add("${clip.playbackRate}×")
                                            if (clip.reversed) add("REV")
                                            if (clip.freezeFrameSourceMs != null) add("FREEZE")
                                            if (clip.chromaKey.enabled) add("KEY")
                                            if (clip.colorGrade.preset != "NONE") add(clip.colorGrade.preset)
                                            if (clip.transitionIn.type != ClipTransitionType.NONE) add(clip.transitionIn.type.name.take(4))
                                        }.joinToString(" · ")
                                        if (badges.isNotBlank()) {
                                            Text(badges, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFE082), maxLines = 1)
                                        }
                                        // Deterministic audio waveform bars on audio clips
                                        if (track.kind == TimelineTrackKind.AUDIO) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().height(16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                verticalAlignment = Alignment.Bottom,
                                            ) {
                                                val seed = clip.id.hashCode()
                                                repeat(12) { i ->
                                                    val barH = (4 + (((seed + i * 31) and 0x7FFFFFFF) % 12)).dp
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(barH)
                                                            .background(Color(0xFF83D9C4), RoundedCornerShape(2.dp)),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Quick Styled Text / Lower Third / Caption Creator
                item(key = "text-creator") {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1F1E2E))) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Add Title / Lower Third / Caption at F$currentFrame", style = MaterialTheme.typography.labelMedium, color = Color(0xFFFFC66D))
                            OutlinedTextField(
                                value = textDraft,
                                onValueChange = { textDraft = it },
                                label = { Text("Enter title or caption text") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    enabled = textDraft.isNotBlank(),
                                    onClick = {
                                        updateScene { s ->
                                            var next = s
                                            val layer = next.layers.firstOrNull { it.kind == LayerKind.TEXT }
                                                ?: StudioLayer(name = "Text", kind = LayerKind.TEXT).also { next = TimelineEditor.addLayer(next, it) }
                                            val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
                                                ?: TimelineTrack(name = "Text", kind = TimelineTrackKind.TEXT).also { next = TimelineEditor.addTrack(next, it) }
                                            TimelineEditor.addLowerThird(next, track.id, layer.id, textDraft.trim(), currentFrame, fps * 4)
                                        }
                                        textDraft = ""
                                        statusText = "Added animated Lower Third."
                                    },
                                ) { Text("+ Lower Third") }
                                OutlinedButton(
                                    enabled = textDraft.isNotBlank(),
                                    onClick = {
                                        updateScene { s ->
                                            var next = s
                                            val layer = next.layers.firstOrNull { it.kind == LayerKind.TEXT }
                                                ?: StudioLayer(name = "Text", kind = LayerKind.TEXT).also { next = TimelineEditor.addLayer(next, it) }
                                            val track = next.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
                                                ?: TimelineTrack(name = "Text", kind = TimelineTrackKind.TEXT).also { next = TimelineEditor.addTrack(next, it) }
                                            TimelineEditor.addCaption(next, track.id, layer.id, textDraft.trim(), currentFrame, fps * 3)
                                        }
                                        textDraft = ""
                                        statusText = "Added styled Caption."
                                    },
                                ) { Text("+ Caption") }
                            }
                        }
                    }
                }

                // 5. Context-Sensitive Selected Clip Inspector
                if (selectedTrack != null && selectedClip != null) {
                    item(key = "clip-inspector-${selectedClip.id}") {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF232234))) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "SELECTED CLIP · ${selectedTrack.name} · F${selectedClip.startFrame}..${selectedClip.startFrame + selectedClip.durationFrames}",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFFFC66D),
                                )
                                // Core Trim / Split / Duplicate / Replace / Delete
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    OutlinedButton(onClick = { updateScene { TimelineEditor.trimClipStart(it, selectedTrack.id, selectedClip.id, selectedClip.startFrame + 12) } }) { Text("Trim In +12f") }
                                    OutlinedButton(onClick = { updateScene { TimelineEditor.trimClip(it, selectedTrack.id, selectedClip.id, (selectedClip.durationFrames - 12).coerceAtLeast(1)) } }) { Text("Trim Out -12f") }
                                    OutlinedButton(
                                        enabled = TimelineEditor.clipLocalFrame(selectedClip, currentFrame)?.let { it in 1 until selectedClip.durationFrames } == true,
                                        onClick = {
                                            val offset = TimelineEditor.clipLocalFrame(selectedClip, currentFrame) ?: return@OutlinedButton
                                            updateScene { TimelineEditor.splitClip(it, selectedTrack.id, selectedClip.id, offset) }
                                            statusText = "Split clip at frame $currentFrame."
                                        },
                                    ) { Text("Split") }
                                    OutlinedButton(onClick = {
                                        updateScene { TimelineEditor.duplicateClip(it, selectedTrack.id, selectedClip.id) }
                                        statusText = "Duplicated clip."
                                    }) { Text("Duplicate") }
                                    OutlinedButton(onClick = { replaceMediaLauncher.launch(arrayOf("video/*", "image/*", "audio/*")) }) { Text("Replace") }
                                    TextButton(onClick = {
                                        updateScene { TimelineEditor.deleteClip(it, selectedTrack.id, selectedClip.id) }
                                        selectedClipId = null
                                        statusText = "Deleted clip."
                                    }) { Text("Delete", color = Color(0xFFFF8A80)) }
                                }
                                // Speed, Reverse, Freeze Frame, Extract Audio
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(0.5f, 1f, 1.5f, 2f).forEach { rate ->
                                        OutlinedButton(onClick = { updateScene { TimelineEditor.setPlaybackRate(it, selectedTrack.id, selectedClip.id, rate) } }) {
                                            Text("${rate}×")
                                        }
                                    }
                                    OutlinedButton(onClick = {
                                        val ramp = if (selectedClip.speedRamp.isEmpty()) {
                                            listOf(
                                                SpeedRampPoint(0, 0.5f),
                                                SpeedRampPoint((selectedClip.durationFrames / 2).coerceAtLeast(1), 2.0f),
                                                SpeedRampPoint((selectedClip.durationFrames - 1).coerceAtLeast(1), 0.75f),
                                            )
                                        } else emptyList()
                                        updateScene { TimelineEditor.setClipSpeedRamp(it, selectedTrack.id, selectedClip.id, ramp) }
                                        statusText = if (ramp.isNotEmpty()) "Applied speed ramp curve." else "Cleared speed ramp."
                                    }) { Text(if (selectedClip.speedRamp.isEmpty()) "Speed Ramp" else "Clear Ramp") }
                                    OutlinedButton(onClick = {
                                        updateScene { TimelineEditor.setClipReversed(it, selectedTrack.id, selectedClip.id, !selectedClip.reversed) }
                                    }) { Text(if (selectedClip.reversed) "Reverse:ON" else "Reverse") }
                                    OutlinedButton(onClick = {
                                        val nextFreeze = if (selectedClip.freezeFrameSourceMs == null) {
                                            ((selectedClip.sourceInFrame.toLong() * 1000L) / fps).coerceAtLeast(0L)
                                        } else null
                                        updateScene { TimelineEditor.setClipFreezeFrame(it, selectedTrack.id, selectedClip.id, nextFreeze) }
                                    }) { Text(if (selectedClip.freezeFrameSourceMs != null) "Unfreeze" else "Freeze") }
                                    if (selectedTrack.kind == TimelineTrackKind.VIDEO && !selectedClip.sourceUri.isNullOrBlank()) {
                                        OutlinedButton(onClick = {
                                            val clipUri = selectedClip.sourceUri ?: return@OutlinedButton
                                            scope.launch {
                                                runCatching {
                                                    val outFile = File(context.cacheDir, "extracted_${System.currentTimeMillis()}.m4a")
                                                    VideoAudioExtractor.extractAudioTrackToM4a(context, Uri.parse(clipUri), outFile)
                                                    val imported = assetStore.importUri(Uri.fromFile(outFile))
                                                    val uri = assetStore.uriFor(imported).toString()
                                                    updateScene { s ->
                                                        var next = s
                                                        val audioLayer = next.layers.firstOrNull { it.kind == LayerKind.AUDIO }
                                                            ?: StudioLayer(name = "Extracted Audio", kind = LayerKind.AUDIO).also { next = TimelineEditor.addLayer(next, it) }
                                                        val audioTrack = next.tracks.firstOrNull { it.kind == TimelineTrackKind.AUDIO }
                                                            ?: TimelineTrack(name = "Extracted Audio", kind = TimelineTrackKind.AUDIO).also { next = TimelineEditor.addTrack(next, it) }
                                                        TimelineEditor.insertClip(
                                                            next,
                                                            audioTrack.id,
                                                            TimelineClip(
                                                                layerId = audioLayer.id,
                                                                startFrame = selectedClip.startFrame,
                                                                durationFrames = selectedClip.durationFrames,
                                                                sourceUri = uri,
                                                                sourceMimeType = imported.mimeType,
                                                                assetId = imported.id,
                                                            ),
                                                        )
                                                    }
                                                    statusText = "Extracted audio track onto Audio timeline."
                                                }.onFailure { err ->
                                                    statusText = "Extract audio: ${err.message}"
                                                }
                                            }
                                        }) { Text("Extract Audio") }
                                    }
                                }
                                // PiP, Crop, Flip, Mask, Blend, Chroma Key
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    PipPreset.entries.forEach { preset ->
                                        OutlinedButton(onClick = { updateScene { TimelineEditor.applyPipPreset(it, selectedTrack.id, selectedClip.id, preset) } }) {
                                            Text("PiP:${preset.name.take(4)}")
                                        }
                                    }
                                    OutlinedButton(onClick = {
                                        val nextCrop = if (selectedClip.crop == ClipCrop()) ClipCrop(0.1f, 0.1f, 0.9f, 0.9f) else ClipCrop()
                                        updateScene { TimelineEditor.setClipCrop(it, selectedTrack.id, selectedClip.id, nextCrop) }
                                    }) { Text(if (selectedClip.crop == ClipCrop()) "Crop 80%" else "Reset Crop") }
                                    OutlinedButton(onClick = { updateScene { TimelineEditor.setClipFlip(it, selectedTrack.id, selectedClip.id, flipHorizontal = !selectedClip.flipHorizontal) } }) { Text("Flip H") }
                                    OutlinedButton(onClick = {
                                        val shapes = ClipMaskShape.entries
                                        val next = shapes[(shapes.indexOf(selectedClip.maskShape) + 1) % shapes.size]
                                        updateScene { TimelineEditor.setClipMask(it, selectedTrack.id, selectedClip.id, next) }
                                    }) { Text("Mask:${selectedClip.maskShape.name.take(5)}") }
                                    OutlinedButton(onClick = {
                                        val modes = ClipBlendMode.entries
                                        val next = modes[(modes.indexOf(selectedClip.blendMode) + 1) % modes.size]
                                        updateScene { TimelineEditor.setClipBlendMode(it, selectedTrack.id, selectedClip.id, next) }
                                    }) { Text("Blend:${selectedClip.blendMode.name.take(4)}") }
                                    OutlinedButton(onClick = {
                                        val nextKey = selectedClip.chromaKey.copy(enabled = !selectedClip.chromaKey.enabled)
                                        updateScene { TimelineEditor.setClipChromaKey(it, selectedTrack.id, selectedClip.id, nextKey) }
                                    }) { Text(if (selectedClip.chromaKey.enabled) "Chroma:ON" else "Chroma Key") }
                                }
                                // Transitions, Color Grading & Audio Envelope Keyframe
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ClipTransitionType.entries.forEach { tType ->
                                        OutlinedButton(onClick = {
                                            updateScene { TimelineEditor.setClipTransitionIn(it, selectedTrack.id, selectedClip.id, ClipTransition(tType, 12)) }
                                        }) { Text("Tr:${tType.name.take(5)}") }
                                    }
                                    listOf("NONE", "VIVID", "WARM", "COOL", "NOIR", "CINEMATIC").forEach { preset ->
                                        OutlinedButton(onClick = {
                                            updateScene { TimelineEditor.setClipColorGrade(it, selectedTrack.id, selectedClip.id, ClipColorGrade(preset = preset)) }
                                        }) { Text(preset) }
                                    }
                                    if (selectedTrack.kind == TimelineTrackKind.AUDIO) {
                                        OutlinedButton(onClick = {
                                            val localF = TimelineEditor.clipLocalFrame(selectedClip, currentFrame) ?: 0
                                            updateScene {
                                                TimelineEditor.setKeyframe(it, selectedTrack.id, selectedClip.id, localF, AnimatedProperty.AUDIO_VOLUME, 0.5f)
                                            }
                                            statusText = "Added AUDIO_VOLUME envelope keyframe (50%) at local frame $localF."
                                        }) { Text("+ Vol Keyframe") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/**
 * Editable, undoable AI Automatic Editing Mode dialog.
 * Lets the user assemble a complete multitrack video from topic/script + imported assets,
 * then inspect, regenerate, or undo individual AI editing decisions.
 */
@Composable
fun AiAutoEditDialog(
    project: StudioProject,
    assetStore: AssetStore,
    onProjectUpdated: (StudioProject) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var topic by remember { mutableStateOf(project.title) }
    var script by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(AiEditStyle.DOCUMENTARY) }
    var aspectRatio by remember { mutableStateOf(AspectRatioPreset.LANDSCAPE_16_9) }
    var pacing by remember { mutableStateOf(AiAutoEditPacing.BALANCED) }
    var colorPreset by remember { mutableStateOf("CINEMATIC") }
    var transitionType by remember { mutableStateOf(ClipTransitionType.CROSS_DISSOLVE) }
    var autoFetchOnline by remember { mutableStateOf(true) }
    var includeAutoDucking by remember { mutableStateOf(true) }
    var includeHookAndOutro by remember { mutableStateOf(true) }
    var assets by remember { mutableStateOf<List<AssetRecord>>(emptyList()) }
    var assembling by remember { mutableStateOf(false) }
    var regenerateCounter by remember { mutableStateOf(1) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        assets = assetStore.list()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI Automatic Editing Mode") },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "ai-config") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Assembles real editable clips, transitions, titles, captions, hook/outro cards, color grading, and auto-ducked music. Can automatically fetch free online videos, photos & music with zero API keys.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.LightGray,
                        )
                        OutlinedTextField(
                            value = topic,
                            onValueChange = { topic = it },
                            label = { Text("Video topic or title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = script,
                            onValueChange = { script = it },
                            label = { Text("Optional script / caption lines (sentences)") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        // Smart Style Presets
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AiEditStyle.entries.forEach { st ->
                                if (style == st) {
                                    Button(onClick = {}) { Text(st.label) }
                                } else {
                                    OutlinedButton(onClick = {
                                        style = st
                                        aspectRatio = st.defaultAspectRatio
                                        pacing = st.defaultPacing
                                        colorPreset = st.defaultColorPreset
                                        transitionType = st.defaultTransition
                                    }) { Text(st.label) }
                                }
                            }
                        }
                        // Feature Toggles
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(onClick = { autoFetchOnline = !autoFetchOnline }) {
                                Text(if (autoFetchOnline) "✓ Auto-Fetch Online" else "Library Only")
                            }
                            OutlinedButton(onClick = { includeAutoDucking = !includeAutoDucking }) {
                                Text(if (includeAutoDucking) "✓ Auto-Duck Music" else "No Ducking")
                            }
                            OutlinedButton(onClick = { includeHookAndOutro = !includeHookAndOutro }) {
                                Text(if (includeHookAndOutro) "✓ Hook & Outro" else "No Outro")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AiAutoEditPacing.entries.forEach { p ->
                                if (pacing == p) Button(onClick = {}) { Text(p.label) }
                                else OutlinedButton(onClick = { pacing = p }) { Text(p.label) }
                            }
                            AspectRatioPreset.entries.take(3).forEach { ar ->
                                if (aspectRatio == ar) Button(onClick = {}) { Text(ar.label) }
                                else OutlinedButton(onClick = { aspectRatio = ar }) { Text(ar.label) }
                            }
                        }
                        Button(
                            enabled = !assembling && topic.isNotBlank(),
                            onClick = {
                                assembling = true
                                status = if (autoFetchOnline) "Fetching free online videos, photos & music for '${topic.trim()}'…" else "Assembling editable timeline…"
                                scope.launch {
                                    runCatching {
                                        if (autoFetchOnline) {
                                            val brief = AutoMotionBrief(
                                                topic = topic.trim(),
                                                keyPoints = script.split(Regex("[.!?\n]+")).map { it.trim() }.filter { it.isNotBlank() }.take(4),
                                            )
                                            val targetAr = aspectRatio.width.toFloat() / aspectRatio.height.coerceAtLeast(1)
                                            runCatching { AutoMotionAssetPlanner.discoverAndImportVideos(brief, assetStore, maxAssets = 3, targetAspectRatio = targetAr) }
                                            runCatching { AutoMotionAssetPlanner.discoverAndImportImages(brief, assetStore, maxAssets = 4, targetAspectRatio = targetAr) }
                                            runCatching { AutoMotionAssetPlanner.discoverAndImportAudio(brief, assetStore, maxAssets = 1) }
                                        }
                                        val latestAssets = assetStore.list()
                                        assets = latestAssets
                                        val updated = AiAutoEditorEngine.assembleEditableEdit(
                                            project = project,
                                            availableAssets = latestAssets,
                                            uriResolver = { assetStore.uriFor(it).toString() },
                                            config = AiAutoEditConfig(
                                                topic = topic,
                                                script = script,
                                                style = style,
                                                aspectRatio = aspectRatio,
                                                pacing = pacing,
                                                colorPreset = colorPreset,
                                                transitionType = transitionType,
                                                includeAutoDucking = includeAutoDucking,
                                                includeHookAndOutro = includeHookAndOutro,
                                                includeLetterbox = style.letterbox,
                                            ),
                                        )
                                        onProjectUpdated(updated)
                                        status = "Applied ${updated.aiEditDecisions.count { it.applied }} editable AI decision(s) using ${latestAssets.size} library asset(s)."
                                    }.onFailure { err ->
                                        status = "AI Auto-Edit error: ${err.message}"
                                    }
                                    assembling = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (assembling) "Fetching & Assembling…" else "⚡ Auto-Assemble Editable Video") }
                        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF83D9C4)) }
                    }
                }
                if (project.aiEditDecisions.isNotEmpty()) {
                    item(key = "decisions-header") {
                        Text(
                            "AI Editing Decisions (${project.aiEditDecisions.count { it.applied }} active)",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFFFC66D),
                        )
                    }
                    items(project.aiEditDecisions, key = { it.id }) { decision ->
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1D1D28))) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "${decision.category} · ${if (decision.applied) "Active" else "Undone"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (decision.applied) Color(0xFF83D9C4) else Color.Gray,
                                )
                                Text(decision.summary, style = MaterialTheme.typography.bodySmall)
                                if (decision.applied) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = {
                                            val next = AiAutoEditorEngine.regenerateDecision(project, decision.id, regenerateCounter++)
                                            onProjectUpdated(next)
                                        }) { Text("Regenerate") }
                                        TextButton(onClick = {
                                            val next = AiAutoEditorEngine.undoDecision(project, decision.id)
                                            onProjectUpdated(next)
                                        }) { Text("Undo decision", color = Color(0xFFFF8A80)) }
                                    }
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
