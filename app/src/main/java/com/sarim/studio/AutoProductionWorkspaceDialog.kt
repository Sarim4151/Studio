package com.sarim.studio

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sarim.studio.ai.AiProviderPresets
import com.sarim.studio.ai.CustomAiConfigStore
import com.sarim.studio.ai.DirectorModelProvider
import com.sarim.studio.ai.ReferenceKnowledgeStore
import com.sarim.studio.ai.SavedCustomAiConfig
import com.sarim.studio.ai.TopicAwareModelRouter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import com.sarim.studio.ai.GeminiKeyManager
import com.sarim.studio.ai.OpenAiCompatibleDirectorProvider
import com.sarim.studio.audio.production.GeminiNativeTtsProvider
import com.sarim.studio.audio.production.AndroidOfflineNeuralTtsProvider
import com.sarim.studio.audio.production.CascadingVoiceProvider
import com.sarim.studio.audio.production.OpenAiCompatibleTtsProvider
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.sarim.studio.audio.production.OfflineSpeechTranscriber
import com.sarim.studio.audio.production.VoiceRoutingMode
import com.sarim.studio.editor.AutoReframeEngine
import com.sarim.studio.media.AutoThumbnailGenerator
import com.sarim.studio.media.MlKitSubjectCutout
import com.sarim.studio.phase6.BeatSyncCutEngine
import com.sarim.studio.phase6.Phase6StockAutoFetcher
import com.sarim.studio.audio.production.VoiceProductionManager
import com.sarim.studio.data.AssetApiKeyStore
import com.sarim.studio.phase6.Phase6AudioPipelineBridge
import com.sarim.studio.data.AssetStore
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.StudioProject
import com.sarim.studio.phase6.AnimationIntensity
import com.sarim.studio.phase6.AutoProductionConfig
import com.sarim.studio.phase6.AutomationDegree
import com.sarim.studio.phase6.DirectorEditPlan
import com.sarim.studio.phase6.MediaAnalysisReport
import com.sarim.studio.phase6.MediaIntelligenceAnalyzer
import com.sarim.studio.phase6.Phase6AiDirector
import com.sarim.studio.phase6.Phase6RefinementEngine
import com.sarim.studio.phase6.Phase6TimelineAssembler
import com.sarim.studio.phase6.PreviewQualityPreset
import com.sarim.studio.phase6.ProductionCheckpointState
import com.sarim.studio.phase6.ProductionCheckpointStore
import com.sarim.studio.phase6.ProductionFormatGenre
import com.sarim.studio.phase6.ProductionRunStatus
import com.sarim.studio.phase6.RefinementSuggestion
import com.sarim.studio.phase6.RegenerationScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AutoProductionWorkspaceDialog(
    project: StudioProject,
    assetStore: AssetStore,
    directorProvider: DirectorModelProvider?,
    onDismiss: () -> Unit,
    onProjectUpdated: (StudioProject, String) -> Unit,
    onExportRequested: (PreviewQualityPreset) -> Unit,
) {
    val context = LocalContext.current
    val packManager = remember(context) { AssetPackManager(context) }
    val checkpointStore = remember(context) { ProductionCheckpointStore(File(context.filesDir, "phase6_checkpoints")) }
    val customAiStore = remember(context) { CustomAiConfigStore(context) }
    val initialSavedAi = remember(customAiStore) { customAiStore.load() }
    val voiceManager = remember(context) {
        val keyManager = GeminiKeyManager(AssetApiKeyStore(context))
        val offlineTts = AndroidOfflineNeuralTtsProvider(context)
        val geminiTts = GeminiNativeTtsProvider(apiKeyProvider = { keyManager.getKey() })
        val cascadeTts = CascadingVoiceProvider(primaryProvider = offlineTts, fallbackProvider = geminiTts, providerId = "cascade-tts")
        VoiceProductionManager(
            cacheDir = File(context.filesDir, "tts_cache"),
            providers = mapOf(
                cascadeTts.providerId to cascadeTts,
                geminiTts.providerId to geminiTts,
                offlineTts.providerId to offlineTts,
            ),
        )
    }
    val scope = rememberCoroutineScope()

    var title by remember { mutableStateOf(project.title.ifBlank { "New Studio Production" }) }
    var description by remember { mutableStateOf("") }
    var scriptText by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf(ProductionFormatGenre.DOCUMENTARY) }
    var aspectRatio by remember { mutableStateOf(AspectRatioPreset.LANDSCAPE_16_9) }
    var durationSeconds by remember { mutableStateOf("45") }
    var fpsText by remember { mutableStateOf(project.framesPerSecond.toString()) }
    var animationIntensity by remember { mutableStateOf(AnimationIntensity.MODERATE) }
    var automationDegree by remember { mutableStateOf(AutomationDegree.BALANCED) }
    var previewQuality by remember { mutableStateOf(PreviewQualityPreset.BALANCED_540P) }
    var includeSubtitles by remember { mutableStateOf(true) }
    var includeAutoVoiceover by remember { mutableStateOf(true) }
    var autoSelectBestModel by remember { mutableStateOf(true) }
    var autoPngCutout by remember { mutableStateOf(true) }
    var voiceRoutingMode by remember { mutableStateOf(VoiceRoutingMode.OFFLINE_FIRST_GEMINI_FALLBACK) }
    var autoAcquireStock by remember { mutableStateOf(true) }
    var beatSyncCuts by remember { mutableStateOf(true) }
    var useCustomLlmApi by remember { mutableStateOf(initialSavedAi.useCustomLlm) }
    var customLlmEndpoint by remember { mutableStateOf(initialSavedAi.llmEndpoint) }
    var customLlmModel by remember { mutableStateOf(initialSavedAi.llmModel) }
    var customLlmApiKey by remember { mutableStateOf(customAiStore.getCustomLlmKey()) }
    var useCustomTtsApi by remember { mutableStateOf(initialSavedAi.useCustomTts) }
    var customTtsEndpoint by remember { mutableStateOf(initialSavedAi.ttsEndpoint) }
    var customTtsModel by remember { mutableStateOf(initialSavedAi.ttsModel) }
    var customTtsApiKey by remember { mutableStateOf(customAiStore.getCustomTtsKey()) }
    var selectedVoiceId by remember { mutableStateOf(initialSavedAi.voiceId) }
    var includeMusicSfx by remember { mutableStateOf(true) }
    var lockedSceneIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var assets by remember { mutableStateOf<List<AssetRecord>>(emptyList()) }
    var analysisReport by remember { mutableStateOf<MediaAnalysisReport?>(null) }
    var editPlan by remember { mutableStateOf<DirectorEditPlan?>(null) }
    var suggestions by remember { mutableStateOf<List<RefinementSuggestion>>(emptyList()) }
    var checkpoint by remember { mutableStateOf(checkpointStore.load(project.id)) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var statusMessage by remember { mutableStateOf("Configure your production brief, style, and inputs to begin.") }
    val dictatePermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scope.launch {
                statusMessage = "Listening offline for script dictation…"
                OfflineSpeechTranscriber.dictateOfflineOnce(context)
                    .onSuccess { spoken ->
                        scriptText = if (scriptText.isBlank()) spoken else "$scriptText $spoken"
                        statusMessage = "Dictated script offline!"
                    }
                    .onFailure { statusMessage = "Offline STT: ${it.message}" }
            }
        } else {
            statusMessage = "Microphone permission is needed to dictate script."
        }
    }

    LaunchedEffect(assetStore) {
        runCatching { assetStore.list() }.onSuccess { loaded ->
            assets = loaded
            analysisReport = MediaIntelligenceAnalyzer.analyzeAssets(loaded)
        }
    }

    fun buildConfig(): AutoProductionConfig = AutoProductionConfig(
        projectId = project.id,
        title = title.trim().ifBlank { "Untitled Production" },
        description = description.trim(),
        script = scriptText.trim(),
        genre = genre,
        aspectRatio = aspectRatio,
        framesPerSecond = fpsText.toIntOrNull()?.coerceIn(12, 60) ?: 24,
        targetDurationSeconds = durationSeconds.toIntOrNull()?.coerceIn(5, 3600) ?: 45,
        animationIntensity = animationIntensity,
        automationDegree = automationDegree,
        includeSubtitles = includeSubtitles,
        includeNarration = includeAutoVoiceover,
        includeMusicAndSfx = includeMusicSfx,
        lockedSceneIds = lockedSceneIds,
        previewQuality = previewQuality,
    )

    fun startProduction(resumeFromCheckpoint: Boolean) {
        activeJob?.cancel()
        activeJob = scope.launch {
            val cfg = buildConfig()
            val cpStart = if (resumeFromCheckpoint) checkpoint else null
            statusMessage = "Analyzing ${assets.size} media assets…"
            val analysis = MediaIntelligenceAnalyzer.analyzeAssets(assets, targetAspectRatio = cfg.aspectRatio.width.toFloat() / cfg.aspectRatio.height)
            analysisReport = analysis

            val runningCp = ProductionCheckpointState(
                projectId = project.id,
                status = ProductionRunStatus.PLANNING,
                completedSceneIds = cpStart?.completedSceneIds.orEmpty(),
                currentSceneTitle = "Planning scenes & shots",
                progressFraction = 0.35f,
            )
            checkpoint = runningCp
            checkpointStore.save(runningCp)

            statusMessage = "Planning multi-scene edit (${cfg.genre.label})…"
            customAiStore.save(
                SavedCustomAiConfig(
                    useCustomLlm = useCustomLlmApi,
                    llmEndpoint = customLlmEndpoint,
                    llmModel = customLlmModel,
                    useCustomTts = useCustomTtsApi,
                    ttsEndpoint = customTtsEndpoint,
                    ttsModel = customTtsModel,
                    voiceId = selectedVoiceId,
                ),
            )
            if (customLlmApiKey.isNotBlank()) customAiStore.saveCustomLlmKey(customLlmApiKey)
            if (customTtsApiKey.isNotBlank()) customAiStore.saveCustomTtsKey(customTtsApiKey)
            val routedDecision = TopicAwareModelRouter.selectBestModel(
                endpointUrl = if (useCustomLlmApi) customLlmEndpoint else "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
                topic = "${cfg.title} ${cfg.description}",
                genre = cfg.genre,
                scriptLengthChars = cfg.script.length,
            )
            val resolvedModel = if (autoSelectBestModel) routedDecision.selectedModel else customLlmModel.trim().ifBlank { routedDecision.selectedModel }
            val activeDirectorProvider = if (useCustomLlmApi && customLlmEndpoint.isNotBlank()) {
                runCatching {
                    OpenAiCompatibleDirectorProvider(
                        endpoint = customLlmEndpoint.trim(),
                        model = resolvedModel,
                        apiKey = customLlmApiKey.trim().ifBlank { null },
                        knowledgeContextProvider = { b ->
                            ReferenceKnowledgeStore(context).retrieveRelevantExcerpts("${b.topic} ${b.visualDirection} ${b.keyPoints.joinToString(" ")}")
                        },
                    )
                }.getOrNull() ?: directorProvider
            } else directorProvider
            var plan = Phase6AiDirector.createEditPlan(cfg, analysis, activeDirectorProvider, packManager)
            var workingAssets = assets
            // Upgrade 2: Automatic free Wikimedia stock media acquisition for shots missing local footage
            if (autoAcquireStock) {
                statusMessage = "Auto-fetching licensed stock visuals (Pexels/Pixabay/Wikimedia)…"
                val fetched = Phase6StockAutoFetcher.fetchMissingAssetsForPlan(
                    plan = plan,
                    assetStore = assetStore,
                    maxDownloads = 8,
                    apiKeyStore = AssetApiKeyStore(context),
                )
                plan = fetched.updatedPlan
                if (fetched.importedAssets.isNotEmpty()) {
                    workingAssets = (workingAssets + fetched.importedAssets).distinctBy { it.id }
                    assets = workingAssets
                    statusMessage = "Downloaded ${fetched.importedAssets.size} stock visual(s); animating scenes…"
                } else if (fetched.warnings.isNotEmpty()) {
                    statusMessage = "Stock fetch note: ${fetched.warnings.first()} — using Anime 2D Cel Engine…"
                }
            }
            // Upgrade 1: Voice-First Exact Shot Timing (zero A/V drift)
            val activeTtsProviderId = when {
                useCustomTtsApi || voiceRoutingMode == VoiceRoutingMode.CUSTOM_API -> "custom-tts"
                voiceRoutingMode == VoiceRoutingMode.GEMINI_FREE_FIRST -> "gemini-tts"
                else -> "cascade-tts"
            }
            if (cfg.includeNarration && !useCustomTtsApi) {
                statusMessage = "Timing shots to spoken voiceover duration…"
                val (timedPlan, _) = Phase6AudioPipelineBridge.synthesizeAndTimePlan(
                    plan = plan,
                    config = cfg,
                    voiceManager = voiceManager,
                    selectedVoiceId = selectedVoiceId,
                    ttsProviderId = activeTtsProviderId,
                )
                plan = timedPlan
            }
            // Upgrade 3: Beat-Sync Cut Snapping
            if (beatSyncCuts && cfg.includeMusicAndSfx) {
                val totalMs = (plan.scenes.sumOf { it.totalDurationSeconds.toDouble() } * 1000.0).toLong().coerceAtLeast(4000L)
                val bpm = when (cfg.genre) {
                    ProductionFormatGenre.SOCIAL_MEDIA, ProductionFormatGenre.MUSIC_VIDEO, ProductionFormatGenre.PROMOTIONAL -> 128f
                    ProductionFormatGenre.STORYTELLING, ProductionFormatGenre.CINEMATIC -> 92f
                    else -> 110f
                }
                plan = BeatSyncCutEngine.snapPlanCutsToBeats(plan, BeatSyncCutEngine.generateBpmBeatGridMs(totalMs, bpm))
            }
            editPlan = plan

            val validation = Phase6AiDirector.validateEditPlan(plan)
            if (!validation.valid) {
                val failedCp = runningCp.copy(status = ProductionRunStatus.FAILED, lastError = validation.errors.joinToString())
                checkpoint = failedCp
                checkpointStore.save(failedCp)
                statusMessage = "Plan validation failed: ${validation.errors.joinToString()}"
                return@launch
            }

            statusMessage = "Assembling editable multitrack timeline…"
            val pngCacheDir = File(context.filesDir, "png_cutouts").apply { mkdirs() }
            if (autoPngCutout) {
                statusMessage = "Running on-device AI PNG cutouts (ML Kit)…"
                assets.filter { it.type == com.sarim.studio.model.AssetType.IMAGE }.take(12).forEach { imgRec ->
                    val f = File(File(context.filesDir, "assets"), imgRec.relativePath)
                    if (f.isFile) runCatching { MlKitSubjectCutout.ensureSmartTransparentPng(f, pngCacheDir) }
                }
            }
            val result = Phase6TimelineAssembler.assembleProject(
                baseProject = project,
                config = cfg,
                plan = plan,
                availableAssets = workingAssets,
                uriResolver = { rec -> assetStore.uriFor(rec).toString() },
                packManager = packManager,
                existingCheckpoint = cpStart,
                pngCutoutDir = File(context.filesDir, "png_cutouts"),
                fileResolver = { rec -> File(File(context.filesDir, "assets"), rec.relativePath).takeIf { it.isFile } },
                autoConvertImagesToPng = autoPngCutout,
            )
            val finalProject: StudioProject
            val finalStatus: String
            if (cfg.includeNarration) {
                statusMessage = "Generating & placing Gemini voiceover ($selectedVoiceId) + lip-sync…"
                val activeVoiceManager = if (useCustomTtsApi && customTtsEndpoint.isNotBlank()) {
                    val customProvider = OpenAiCompatibleTtsProvider(
                        endpointUrl = customTtsEndpoint.trim(),
                        model = customTtsModel.trim().ifBlank { "tts-1" },
                        apiKeyProvider = { customTtsApiKey.trim() },
                    )
                    VoiceProductionManager(
                        cacheDir = File(context.filesDir, "tts_cache"),
                        providers = mapOf(customProvider.providerId to customProvider),
                    )
                } else voiceManager
                val audioRes = Phase6AudioPipelineBridge.generateAndPlaceAutoNarration(
                    project = result.project,
                    plan = plan,
                    config = cfg,
                    voiceManager = activeVoiceManager,
                    packManager = packManager,
                    selectedVoiceId = selectedVoiceId,
                    ttsProviderId = when {
                        useCustomTtsApi || voiceRoutingMode == VoiceRoutingMode.CUSTOM_API -> "custom-tts"
                        voiceRoutingMode == VoiceRoutingMode.GEMINI_FREE_FIRST -> "gemini-tts"
                        else -> "cascade-tts"
                    },
                )
                finalProject = audioRes.project
                val voiceNote = if (audioRes.generatedVoiceClips + audioRes.cachedVoiceClips > 0) {
                    " · Voiceover placed (${audioRes.generatedVoiceClips} new, ${audioRes.cachedVoiceClips} cached)"
                } else if (audioRes.voiceWarnings.isNotEmpty()) {
                    " · Voice skipped (${audioRes.voiceWarnings.first()})"
                } else ""
                finalStatus = result.statusMessage + voiceNote
            } else {
                finalProject = result.project
                finalStatus = result.statusMessage
            }
            checkpoint = result.checkpoint
            checkpointStore.save(result.checkpoint)
            suggestions = Phase6RefinementEngine.suggestRefinements(finalProject, cfg)
            onProjectUpdated(finalProject, finalStatus)
            statusMessage = finalStatus
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("AI Production Studio", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Multi-model Director · Auto PNG Cutout · Full FX, LUTs & Voice",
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
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Project Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Creative Brief / Topic") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = scriptText, onValueChange = { scriptText = it }, label = { Text("Script / Storyboard Notes (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = {
                        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (!hasPerm) {
                            dictatePermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            scope.launch {
                                statusMessage = "Listening offline for script dictation…"
                                OfflineSpeechTranscriber.dictateOfflineOnce(context)
                                    .onSuccess { spoken ->
                                        scriptText = if (scriptText.isBlank()) spoken else "$scriptText $spoken"
                                        statusMessage = "Dictated script offline!"
                                    }
                                    .onFailure { statusMessage = "Offline STT: ${it.message}" }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("🎤 Dictate Script Offline (Speech-to-Text)") }

                Text("Format / Genre", style = MaterialTheme.typography.labelMedium)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProductionFormatGenre.entries.forEach { g ->
                        FilterChip(selected = genre == g, onClick = { genre = g }, label = { Text(g.label) })
                    }
                }

                Text("Aspect Ratio & Preview Quality", style = MaterialTheme.typography.labelMedium)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AspectRatioPreset.entries.forEach { ar ->
                        FilterChip(selected = aspectRatio == ar, onClick = { aspectRatio = ar }, label = { Text(ar.label) })
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PreviewQualityPreset.entries.forEach { pq ->
                        FilterChip(selected = previewQuality == pq, onClick = { previewQuality = pq }, label = { Text(pq.label) })
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = durationSeconds, onValueChange = { durationSeconds = it }, label = { Text("Duration (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = fpsText, onValueChange = { fpsText = it }, label = { Text("FPS") }, singleLine = true, modifier = Modifier.weight(1f))
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Subtitles & Captions")
                    Switch(checked = includeSubtitles, onCheckedChange = { includeSubtitles = it })
                }
                val liveRoute = remember(useCustomLlmApi, customLlmEndpoint, title, description, genre, scriptText) {
                    TopicAwareModelRouter.selectBestModel(
                        endpointUrl = if (useCustomLlmApi) customLlmEndpoint else "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
                        topic = "$title $description",
                        genre = genre,
                        scriptLengthChars = scriptText.length,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Smart Model Router · ${liveRoute.selectedModel}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(liveRoute.rationale, style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Auto-pick Best Model for Topic", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = autoSelectBestModel, onCheckedChange = { autoSelectBestModel = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Auto PNG Cutout (ML Kit AI)", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = autoPngCutout, onCheckedChange = { autoPngCutout = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Auto-Fetch Free Stock Media", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = autoAcquireStock, onCheckedChange = { autoAcquireStock = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Music Beat-Sync Cut Snapping", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = beatSyncCuts, onCheckedChange = { beatSyncCuts = it })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Use Custom AI LLM API (Any Provider)")
                    Switch(checked = useCustomLlmApi, onCheckedChange = { useCustomLlmApi = it })
                }
                if (useCustomLlmApi) {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AiProviderPresets.freeLlmPresets.forEach { preset ->
                            FilterChip(
                                selected = customLlmEndpoint == preset.endpointUrl,
                                onClick = {
                                    customLlmEndpoint = preset.endpointUrl
                                    customLlmModel = preset.defaultModel
                                },
                                label = { Text(preset.label) },
                            )
                        }
                    }
                    OutlinedTextField(value = customLlmEndpoint, onValueChange = { customLlmEndpoint = it }, label = { Text("LLM Endpoint URL (OpenAI-compatible)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(value = customLlmModel, onValueChange = { customLlmModel = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = customLlmApiKey, onValueChange = { customLlmApiKey = it }, label = { Text("API Key") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Auto AI Voiceover")
                    Switch(checked = includeAutoVoiceover, onCheckedChange = { includeAutoVoiceover = it })
                }
                if (includeAutoVoiceover) {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VoiceRoutingMode.entries.forEach { mode ->
                            FilterChip(
                                selected = voiceRoutingMode == mode,
                                onClick = {
                                    voiceRoutingMode = mode
                                    useCustomTtsApi = (mode == VoiceRoutingMode.CUSTOM_API)
                                },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                    if (useCustomTtsApi) {
                        OutlinedTextField(value = customTtsEndpoint, onValueChange = { customTtsEndpoint = it }, label = { Text("TTS Endpoint URL (/v1/audio/speech)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(value = customTtsModel, onValueChange = { customTtsModel = it }, label = { Text("TTS Model") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = customTtsApiKey, onValueChange = { customTtsApiKey = it }, label = { Text("TTS Key") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = selectedVoiceId, onValueChange = { selectedVoiceId = it }, label = { Text("Voice Name (e.g. alloy, nova, af_bella)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    } else {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Kore", "Puck", "Charon", "Fenrir", "Aoede", "Zephyr").forEach { v ->
                                FilterChip(selected = selectedVoiceId == v, onClick = { selectedVoiceId = v }, label = { Text(v) })
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Auto Music & Starter SFX")
                    Switch(checked = includeMusicSfx, onCheckedChange = { includeMusicSfx = it })
                }

                analysisReport?.let { rep ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Media Intelligence (${assets.size} imported)", style = MaterialTheme.typography.labelMedium)
                            Text("Videos: ${rep.videos.size} · Images: ${rep.images.size} · Audio: ${rep.audio.size}", style = MaterialTheme.typography.bodySmall)
                            if (rep.warnings.isNotEmpty()) Text(rep.warnings.first(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }

                checkpoint?.let { cp ->
                    LinearProgressIndicator(progress = { cp.progressFraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text("Status: ${cp.status.name} · ${cp.completedSceneIds.size} scene(s) done", style = MaterialTheme.typography.labelSmall)
                }
                Text(statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { startProduction(false) }, modifier = Modifier.weight(1f)) { Text("Auto Produce") }
                    if (checkpoint != null && checkpoint?.status != ProductionRunStatus.IDLE) {
                        OutlinedButton(onClick = { startProduction(true) }, modifier = Modifier.weight(1f)) { Text("Resume") }
                    }
                }

                if (activeJob?.isActive == true) {
                    OutlinedButton(onClick = {
                        activeJob?.cancel()
                        checkpoint = checkpoint?.copy(status = ProductionRunStatus.CANCELLED)?.also { checkpointStore.save(it) }
                        statusMessage = "Production cancelled; checkpoint saved."
                    }, modifier = Modifier.fillMaxWidth()) { Text("Pause / Cancel") }
                }

                // Scene Locks & Selective Regeneration
                if (project.scenes.isNotEmpty() && editPlan != null) {
                    Text("Scene Locks & Selective Regeneration", style = MaterialTheme.typography.labelMedium)
                    project.scenes.forEach { sc ->
                        val isLocked = sc.id in lockedSceneIds
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(sc.title, style = MaterialTheme.typography.titleSmall)
                                    TextButton(onClick = {
                                        lockedSceneIds = if (isLocked) lockedSceneIds - sc.id else lockedSceneIds + sc.id
                                    }) { Text(if (isLocked) "🔒 Locked" else "🔓 Lock") }
                                }
                                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(
                                        RegenerationScope.FULL_SCENE to "Regen Scene",
                                        RegenerationScope.CAPTIONS_ONLY to "Captions",
                                        RegenerationScope.ANIMATION_ONLY to "Animation",
                                    ).forEach { (scScope, label) ->
                                        OutlinedButton(
                                            enabled = !isLocked,
                                            onClick = {
                                                val plan = editPlan ?: return@OutlinedButton
                                                val (updated, cmp) = Phase6RefinementEngine.regenerateSelection(
                                                    project = project,
                                                    sceneId = sc.id,
                                                    scope = scScope,
                                                    config = buildConfig(),
                                                    plan = plan,
                                                    availableAssets = assets,
                                                    uriResolver = { r -> assetStore.uriFor(r).toString() },
                                                    packManager = packManager,
                                                )
                                                if (cmp != null) {
                                                    onProjectUpdated(updated, cmp.summary)
                                                    statusMessage = cmp.summary
                                                }
                                            },
                                        ) { Text(label) }
                                    }
                                }
                            }
                        }
                    }
                }

                if (suggestions.isNotEmpty()) {
                    Text("AI Refinement Suggestions", style = MaterialTheme.typography.labelMedium)
                    suggestions.take(3).forEach { sug ->
                        OutlinedButton(
                            onClick = {
                                val updated = Phase6RefinementEngine.applyRefinement(project, sug, buildConfig(), packManager)
                                onProjectUpdated(updated, "Applied refinement: ${sug.description}")
                                statusMessage = "Applied: ${sug.description}"
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Apply: ${sug.description}") }
                    }
                }

                OutlinedButton(
                    onClick = {
                        runCatching {
                            val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
                            val cutout = File(context.filesDir, "png_cutouts").listFiles()?.firstOrNull { it.extension.equals("png", true) }
                            val safeName = title.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "studio" }
                            val outFile = AutoThumbnailGenerator.generateThumbnailPng(
                                title = title,
                                genre = genre,
                                aspectRatio = aspectRatio,
                                outputFile = File(exportDir, "${safeName}_thumbnail.png"),
                                subjectCutoutPng = cutout,
                            )
                            statusMessage = "Saved YouTube thumbnail: ${outFile.name}"
                        }.onFailure { statusMessage = "Thumbnail error: ${it.message}" }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Generate YouTube Thumbnail (${aspectRatio.label})") }

                OutlinedButton(
                    onClick = {
                        val reframed = AutoReframeEngine.reframeProject(project, AspectRatioPreset.PORTRAIT_9_16)
                        aspectRatio = AspectRatioPreset.PORTRAIT_9_16
                        onProjectUpdated(reframed, "Auto-Reframed project to 9:16 Short with centered rigs & Karaoke captions.")
                        statusMessage = "Auto-Reframed to 9:16 vertical Short!"
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Auto-Reframe 16:9 → 9:16 Short (Karaoke)") }

                OutlinedButton(
                    onClick = { onExportRequested(previewQuality) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Export Master Project (${previewQuality.label})") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done (Edit Manually)") } },
    )
}
