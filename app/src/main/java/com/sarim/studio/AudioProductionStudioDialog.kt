package com.sarim.studio

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.sarim.studio.audio.production.AndroidOfflineNeuralTtsProvider
import com.sarim.studio.audio.production.CascadingVoiceProvider
import com.sarim.studio.audio.production.OfflineSpeechTranscriber
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sarim.studio.ai.CustomAiConfigStore
import com.sarim.studio.ai.GeminiKeyManager
import com.sarim.studio.editor.TimelineEditor
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import com.sarim.studio.audio.VoiceoverRecorder
import com.sarim.studio.audio.production.AiSoundDirector
import com.sarim.studio.audio.production.AudioDspPreset
import com.sarim.studio.audio.production.GeminiNativeTtsProvider
import com.sarim.studio.audio.production.OpenAiCompatibleTtsProvider
import com.sarim.studio.audio.production.NarrationScriptDirector
import com.sarim.studio.audio.production.PronunciationDictionary
import com.sarim.studio.audio.production.PronunciationEntry
import com.sarim.studio.audio.production.RecordingQualityPreset
import com.sarim.studio.audio.production.RecordingStudioManager
import com.sarim.studio.audio.production.SpeakerProfile
import com.sarim.studio.audio.production.SubtitleAndTranscriptEngine
import com.sarim.studio.audio.production.VoiceProductionManager
import com.sarim.studio.data.AssetApiKeyStore
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.model.StudioProject
import kotlinx.coroutines.launch
import java.io.File

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AudioProductionStudioDialog(
    project: StudioProject,
    onDismiss: () -> Unit,
    onProjectUpdated: (StudioProject, String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val packManager = remember(context) { AssetPackManager(context) }
    val keyManager = remember(context) { GeminiKeyManager(AssetApiKeyStore(context)) }
    val customAiStore = remember(context) { CustomAiConfigStore(context) }
    val savedAi = remember(customAiStore) { customAiStore.load() }
    val recorder = remember(context) { VoiceoverRecorder(context) }
    val takeManager = remember { RecordingStudioManager() }
    val ttsManager = remember(context) {
        val offlineProvider = AndroidOfflineNeuralTtsProvider(context)
        val geminiProvider = GeminiNativeTtsProvider(apiKeyProvider = { keyManager.getKey() })
        val cascadeProvider = CascadingVoiceProvider(offlineProvider, geminiProvider, providerId = "cascade-tts")
        VoiceProductionManager(
            cacheDir = File(context.filesDir, "tts_cache"),
            providers = mapOf(
                cascadeProvider.providerId to cascadeProvider,
                geminiProvider.providerId to geminiProvider,
                offlineProvider.providerId to offlineProvider,
            ),
        )
    }
    var useOfflineFirst by remember { mutableStateOf(true) }

    var rawScript by remember { mutableStateOf("") }
    var selectedVoice by remember { mutableStateOf(savedAi.voiceId) }
    var useCustomTtsApi by remember { mutableStateOf(savedAi.useCustomTts) }
    var customTtsEndpoint by remember { mutableStateOf(savedAi.ttsEndpoint) }
    var customTtsModel by remember { mutableStateOf(savedAi.ttsModel) }
    var customTtsKey by remember { mutableStateOf(customAiStore.getCustomTtsKey()) }
    var latestRecordedFile by remember { mutableStateOf<File?>(null) }
    var toneStyle by remember { mutableStateOf("Clear, natural documentary narrator") }
    var pronunciationTerm by remember { mutableStateOf("") }
    var pronunciationPhonetic by remember { mutableStateOf("") }
    var dspPreset by remember { mutableStateOf(AudioDspPreset.PODCAST_VOICE) }
    var recQuality by remember { mutableStateOf(RecordingQualityPreset.STUDIO_44K) }
    var includeMusic by remember { mutableStateOf(true) }
    var includeSfx by remember { mutableStateOf(true) }
    var isRecording by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var srtPreview by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("Enter a script or record voiceover to build your audiovisual mix.") }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runCatching {
                recorder.start(sampleRate = recQuality.sampleRate, bitRate = recQuality.bitRate, noiseReduction = true)
                isRecording = true; isPaused = false
                statusMessage = "Recording voiceover (${recQuality.label})…"
            }.onFailure { statusMessage = "Recorder error: ${it.message}" }
        } else {
            statusMessage = "Microphone permission is required to record voiceover."
        }
    }

    var scriptDoc by remember {
        mutableStateOf(
            NarrationScriptDirector.createFromBrief(
                title = project.title.ifBlank { "Studio Narration" },
                rawText = "Welcome to ${project.title.ifBlank { "Studio" }}.",
                sceneIds = project.scenes.map { it.id },
                speakers = listOf(SpeakerProfile(id = "narrator_1", displayName = "Narrator", voiceId = selectedVoice)),
            ),
        )
    }

    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { previewPlayer?.release() }
            runCatching { recorder.stopAndDiscard() }
        }
    }

    val featuredVoices = remember { listOf("Kore", "Puck", "Charon", "Fenrir", "Aoede", "Zephyr", "Orus", "Leda") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Voice & Audio Studio", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Gemini Free TTS · Custom APIs · Multi-Take Mic · DSP · SRT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 580.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("1. Script & Multi-Speaker Breakdown", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = rawScript,
                    onValueChange = { rawScript = it },
                    label = { Text("Narration script (prefix 'Speaker:' for multi-speaker)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = toneStyle,
                    onValueChange = { toneStyle = it },
                    label = { Text("Delivery / Tone instruction") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = pronunciationTerm,
                        onValueChange = { pronunciationTerm = it },
                        label = { Text("Term") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = pronunciationPhonetic,
                        onValueChange = { pronunciationPhonetic = it },
                        label = { Text("Pronunciation") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Button(
                    onClick = {
                        val dict = if (pronunciationTerm.isNotBlank() && pronunciationPhonetic.isNotBlank()) {
                            PronunciationDictionary(listOf(PronunciationEntry(pronunciationTerm.trim(), pronunciationPhonetic.trim())))
                        } else scriptDoc.pronunciationDictionary
                        val speakers = listOf(
                            SpeakerProfile(
                                id = "narrator_1",
                                displayName = "Narrator",
                                voiceId = selectedVoice,
                                defaultTone = toneStyle,
                                linkedCharacterRigId = project.scenes.firstOrNull()?.characterRigs?.firstOrNull()?.id,
                            ),
                        )
                        scriptDoc = NarrationScriptDirector.createFromBrief(
                            title = project.title.ifBlank { "Studio Narration" },
                            rawText = rawScript.ifBlank { "Welcome to ${project.title}." },
                            sceneIds = project.scenes.map { it.id },
                            speakers = speakers,
                            defaultTone = toneStyle,
                        ).copy(pronunciationDictionary = dict)
                        srtPreview = SubtitleAndTranscriptEngine.exportSrt(
                            SubtitleAndTranscriptEngine.buildTrackFromNarration(scriptDoc),
                        )
                        statusMessage = "Split script into ${scriptDoc.segments.size} scene-linked segment(s)."
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Build Narration Segments & SRT") }

                Text("2. AI Voiceover Provider (Gemini or Any TTS API)", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Offline Neural First → Gemini Fallback")
                    Switch(checked = useOfflineFirst, onCheckedChange = { useOfflineFirst = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Use Custom TTS API (/v1/audio/speech)")
                    Switch(checked = useCustomTtsApi, onCheckedChange = { useCustomTtsApi = it })
                }
                if (useCustomTtsApi) {
                    OutlinedTextField(value = customTtsEndpoint, onValueChange = { customTtsEndpoint = it }, label = { Text("TTS Endpoint URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(value = customTtsModel, onValueChange = { customTtsModel = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = customTtsKey, onValueChange = { customTtsKey = it }, label = { Text("API Key") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = selectedVoice, onValueChange = { selectedVoice = it }, label = { Text("Voice ID (e.g. alloy, nova, Kore)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    featuredVoices.forEach { v ->
                        FilterChip(
                            selected = selectedVoice == v,
                            onClick = {
                                selectedVoice = v
                                scriptDoc = scriptDoc.copy(
                                    speakers = scriptDoc.speakers.map { sp -> sp.copy(voiceId = v, defaultTone = toneStyle) },
                                )
                            },
                            label = { Text(v) },
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            statusMessage = "Generating cached voiceover with Gemini TTS ($selectedVoice)…"
                            var updatedSegments = scriptDoc.segments
                            var okCount = 0
                            var lastErr = ""
                            for (seg in scriptDoc.segments) {
                                val activeMgr = if (useCustomTtsApi && customTtsEndpoint.isNotBlank()) {
                                val cp = OpenAiCompatibleTtsProvider(customTtsEndpoint.trim(), customTtsModel.trim(), { customTtsKey.trim() })
                                VoiceProductionManager(File(context.filesDir, "tts_cache"), mapOf(cp.providerId to cp))
                            } else ttsManager
                            val targetProvider = when {
                                useCustomTtsApi -> "custom-tts"
                                useOfflineFirst -> "cascade-tts"
                                else -> "gemini-tts"
                            }
                            val activeDoc = scriptDoc.copy(speakers = scriptDoc.speakers.map { it.copy(providerId = targetProvider, voiceId = selectedVoice) })
                            val res = activeMgr.generateSegmentAudio(activeDoc, seg)
                                res.onSuccess { synth ->
                                    okCount++
                                    updatedSegments = updatedSegments.map {
                                        if (it.id == seg.id) it.copy(cachedAudioPath = synth.audioFile.absolutePath, audioDurationMs = synth.durationMs) else it
                                    }
                                }.onFailure { err ->
                                    lastErr = err.message ?: "Voice generation failed"
                                }
                            }
                            scriptDoc = scriptDoc.copy(segments = updatedSegments)
                            statusMessage = if (okCount > 0) {
                                "Generated/cached $okCount/${scriptDoc.segments.size} segment(s) with $selectedVoice."
                            } else {
                                "Voice generation failed: $lastErr"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Generate / Cache Gemini Voiceover") }

                scriptDoc.segments.firstOrNull { !it.cachedAudioPath.isNullOrBlank() }?.let { firstReady ->
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                previewPlayer?.release()
                                previewPlayer = MediaPlayer().apply {
                                    setDataSource(firstReady.cachedAudioPath)
                                    prepare()
                                    start()
                                }
                                statusMessage = "Playing generated voiceover preview…"
                            }.onFailure { statusMessage = "Preview error: ${it.message}" }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("▶ Preview Generated Voice") }
                }

                Text("3. Recording Studio (Multi-Take)", style = MaterialTheme.typography.titleSmall)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecordingQualityPreset.entries.forEach { q ->
                        FilterChip(selected = recQuality == q, onClick = { recQuality = q }, label = { Text(q.label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            if (!isRecording) {
                                val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                if (!hasPerm) {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    runCatching {
                                        recorder.start(sampleRate = recQuality.sampleRate, bitRate = recQuality.bitRate, noiseReduction = true)
                                        isRecording = true; isPaused = false
                                        statusMessage = "Recording voiceover (${recQuality.label})…"
                                    }.onFailure { statusMessage = "Recorder error: ${it.message}" }
                                }
                            } else {
                                val saved = recorder.stopAndSave()
                                isRecording = false
                                isPaused = false
                                if (saved != null) {
                                    latestRecordedFile = saved
                                    val take = takeManager.recordTake(saved, 3000L, scriptDoc.segments.firstOrNull()?.id, recQuality)
                                    statusMessage = "Saved Take #${take.takeNumber} (${saved.name}). Tap Insert Take to place on timeline."
                                } else {
                                    statusMessage = "Recording stopped (no audio saved)."
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(if (isRecording) "■ Stop & Save Take" else "● Record Mic") }
                    if (isRecording) {
                        OutlinedButton(
                            onClick = {
                                if (!isPaused) {
                                    if (recorder.pause()) { isPaused = true; statusMessage = "Recording paused." }
                                } else {
                                    if (recorder.resume()) { isPaused = false; statusMessage = "Recording resumed." }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (isPaused) "▶ Resume" else "❚❚ Pause") }
                    }
                }

                latestRecordedFile?.let { recFile ->
                    OutlinedButton(
                        onClick = {
                            val firstScene = project.scenes.firstOrNull() ?: return@OutlinedButton
                            var sc = firstScene
                            val layer = sc.layers.firstOrNull { it.kind == LayerKind.AUDIO }
                                ?: StudioLayer(name = "Voiceover", kind = LayerKind.AUDIO).also { sc = TimelineEditor.addLayer(sc, it) }
                            val track = sc.tracks.firstOrNull { it.kind == TimelineTrackKind.AUDIO }
                                ?: TimelineTrack(name = "Voiceover", kind = TimelineTrackKind.AUDIO).also { sc = TimelineEditor.addTrack(sc, it) }
                            val clip = TimelineClip(
                                layerId = layer.id,
                                startFrame = 0,
                                durationFrames = (project.framesPerSecond * 4).coerceAtLeast(24),
                                sourceUri = recFile.toURI().toString(),
                                sourceMimeType = "audio/mp4",
                                sourceDurationMs = 4000L,
                            )
                            sc = sc.copy(tracks = sc.tracks.map { t -> if (t.id == track.id) t.copy(clips = t.clips + clip) else t })
                            val updated = project.copy(scenes = project.scenes.map { if (it.id == firstScene.id) sc else it })
                            onProjectUpdated(updated, "Inserted recorded take '${recFile.name}' on audio track.")
                            statusMessage = "Inserted '${recFile.name}' into timeline!"
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("+ Insert Recorded Take to Timeline") }
                }

                OutlinedButton(
                    onClick = {
                        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (!hasPerm) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            scope.launch {
                                statusMessage = "Listening offline (Speech-to-Text)…"
                                val res = OfflineSpeechTranscriber.dictateOfflineOnce(context)
                                res.onSuccess { spoken ->
                                    rawScript = if (rawScript.isBlank()) spoken else "$rawScript $spoken"
                                    val track = OfflineSpeechTranscriber.alignTranscriptToSpeechWindows(rawScript, emptyList())
                                    srtPreview = SubtitleAndTranscriptEngine.exportSrt(track)
                                    val updated = OfflineSpeechTranscriber.applyKaraokeSubtitlesAndLipSync(project, track)
                                    onProjectUpdated(updated, "Transcribed offline -> Karaoke captions + lip-sync applied.")
                                    statusMessage = "Transcribed: ${spoken.take(60)}"
                                }.onFailure { err ->
                                    statusMessage = "Offline STT: ${err.message}"
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Offline Speech-to-Text → Karaoke SRT & Lip-Sync") }

                Text("4. Mixing, DSP & AI Sound Director", style = MaterialTheme.typography.titleSmall)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AudioDspPreset.entries.forEach { preset ->
                        FilterChip(selected = dspPreset == preset, onClick = { dspPreset = preset }, label = { Text(preset.label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Include Ducked Background Music")
                    Switch(checked = includeMusic, onCheckedChange = { includeMusic = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Include Transition SFX")
                    Switch(checked = includeSfx, onCheckedChange = { includeSfx = it })
                }

                Button(
                    onClick = {
                        val (updatedProject, track) = AiSoundDirector.assembleAudioProduction(
                            project = project,
                            document = scriptDoc,
                            packManager = packManager,
                            includeMusic = includeMusic,
                            includeTransitionSfx = includeSfx,
                        )
                        srtPreview = SubtitleAndTranscriptEngine.exportSrt(track, includeSpeakerPrefix = true)
                        onProjectUpdated(updatedProject, "Synced narration, subtitles, music/SFX, and lip-sync (${dspPreset.label}).")
                        statusMessage = "Applied AI Sound Director mix to timeline!"
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Assemble Audio Mix, Subtitles & Lip-Sync") }

                if (srtPreview.isNotBlank()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp)) {
                            Text("SRT Subtitle Preview", style = MaterialTheme.typography.labelMedium)
                            Text(srtPreview.take(360), style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
                                        val srtFile = File(exportDir, "${project.title.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "subtitles" }}.srt")
                                        srtFile.writeText(srtPreview)
                                        statusMessage = "Exported SRT to ${srtFile.name}"
                                    }.onFailure { statusMessage = "SRT export failed: ${it.message}" }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Save .SRT Subtitle File") }
                        }
                    }
                }

                Text(statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
