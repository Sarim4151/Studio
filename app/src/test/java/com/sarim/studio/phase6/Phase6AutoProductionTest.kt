package com.sarim.studio.phase6

import com.sarim.studio.ai.DirectorModelProvider
import com.sarim.studio.ai.DirectorPlan
import com.sarim.studio.ai.ProductionBrief
import com.sarim.studio.ai.ProductionScript
import com.sarim.studio.ai.ScriptBeat
import com.sarim.studio.ai.StoryboardScene
import com.sarim.studio.ai.StoryboardShot
import com.sarim.studio.audio.Pcm16AudioFile
import com.sarim.studio.audio.Pcm16FileIO
import com.sarim.studio.data.ProjectEditHistory
import com.sarim.studio.editor.SceneModality
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.model.AssetRecord
import com.sarim.studio.model.AssetType
import com.sarim.studio.model.ClipTransitionType
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.sin

class Phase6AutoProductionTest {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    private fun sampleAssets(): List<AssetRecord> = listOf(
        AssetRecord(
            id = "vid-ocean",
            title = "Ocean Waves Drone",
            type = AssetType.VIDEO,
            mimeType = "video/mp4",
            relativePath = "originals/ocean.mp4",
            byteSize = 4_000_000L,
            sha256 = "hash-vid-1",
            imageWidth = 1920,
            imageHeight = 1080,
            durationMs = 12_000L,
        ),
        AssetRecord(
            id = "vid-dup",
            title = "Ocean Waves Copy",
            type = AssetType.VIDEO,
            mimeType = "video/mp4",
            relativePath = "originals/ocean_copy.mp4",
            byteSize = 4_000_000L,
            sha256 = "hash-vid-1", // duplicate hash
            imageWidth = 1920,
            imageHeight = 1080,
            durationMs = 12_000L,
        ),
        AssetRecord(
            id = "img-low",
            title = "Tiny Thumbnail",
            type = AssetType.IMAGE,
            mimeType = "image/jpeg",
            relativePath = "originals/tiny.jpg",
            byteSize = 15_000L,
            sha256 = "hash-img-low",
            imageWidth = 160,
            imageHeight = 120,
        ),
    )

    @Test
    fun mediaAnalysisDetectsDuplicatesLowQualityShotBoundariesAndAudioSpeech() {
        val tempDir = File.createTempFile("p6_media", "").apply { delete(); mkdirs() }
        try {
            val pcmFile = File(tempDir, "narration.pcm")
            val samples = FloatArray(32_000) { i -> 0.2f * sin(i * 0.05f) }
            pcmFile.outputStream().use { Pcm16FileIO.writeFloatChunk(it, samples) }
            val audioAsset = AssetRecord(
                id = "aud-1",
                title = "Narration Track",
                type = AssetType.AUDIO,
                mimeType = "audio/wav",
                relativePath = "originals/narration.wav",
                byteSize = 32_000L,
                sha256 = "hash-aud-1",
                durationMs = 1000L,
            )

            val report = MediaIntelligenceAnalyzer.analyzeAssets(
                assets = sampleAssets() + audioAsset,
                pcmFilesByAssetId = mapOf("aud-1" to Pcm16AudioFile(pcmFile, 16_000, 16_000L)),
            )

            assertEquals(2, report.videos.size)
            assertFalse(report.videos[0].isDuplicate)
            assertTrue(report.videos[1].isDuplicate)
            assertTrue(report.videos[0].shotBoundaries.size >= 3)
            assertTrue(report.images.first().qualityIssues.any { "Low image resolution" in it })
            assertEquals(1, report.audio.size)
            assertTrue(report.audio.first().segments.isNotEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun multiGenreAiDirectorAndOfflineFallbackProduceValidatedPlans() = runBlocking {
        val tempDir = File.createTempFile("p6_dir", "").apply { delete(); mkdirs() }
        try {
            val packManager = AssetPackManager(tempDir)
            val analysis = MediaIntelligenceAnalyzer.analyzeAssets(sampleAssets())

            // 1. Offline multi-genre (Storytelling -> character, Social Media -> fast)
            val config = AutoProductionConfig(
                title = "Myth of Icarus",
                script = "Icarus dreamed of flying above the ocean. His father built wings with wax. The sun melted the wings.",
                genre = ProductionFormatGenre.STORYTELLING,
                aspectRatio = AspectRatioPreset.PORTRAIT_9_16,
                targetDurationSeconds = 30,
            )
            val offlinePlan = Phase6AiDirector.createEditPlan(config, analysis, provider = null, packManager = packManager)
            assertFalse(offlinePlan.usedGeminiBackend)
            assertTrue(Phase6AiDirector.validateEditPlan(offlinePlan).valid)
            assertTrue(offlinePlan.scenes.flatMap { it.shots }.any { it.modality == SceneModality.RIGGED_CHARACTER })

            // 2. Failing Gemini provider gracefully falls back to offline plan
            val failingProvider = object : DirectorModelProvider {
                override val providerName = "MockFailingGemini"
                override suspend fun createPlan(brief: ProductionBrief): DirectorPlan {
                    throw RuntimeException("Quota exceeded")
                }
            }
            val fallbackPlan = Phase6AiDirector.createEditPlan(config, analysis, provider = failingProvider, packManager = packManager)
            assertFalse(fallbackPlan.usedGeminiBackend)
            assertTrue(fallbackPlan.warnings.isNotEmpty())

            // 3. Working Gemini provider populates storyboard
            val workingProvider = object : DirectorModelProvider {
                override val providerName = "MockGemini"
                override suspend fun createPlan(brief: ProductionBrief): DirectorPlan = DirectorPlan(
                    brief = brief,
                    script = ProductionScript(
                        title = brief.topic,
                        logline = "Test logline",
                        narration = listOf(ScriptBeat(id = "b1", narrationText = "Ocean waves crash", estimatedStartSeconds = 0f, estimatedDurationSeconds = 4f)),
                        estimatedDurationSeconds = 30,
                    ),
                    storyboard = listOf(
                        StoryboardScene(
                            id = "sc-gem-1",
                            title = "Ocean Intro",
                            purpose = "Establish ocean",
                            narrationBeatIds = listOf("b1"),
                            shots = listOf(StoryboardShot(description = "Ocean waves footage", durationSeconds = 5f)),
                        ),
                    ),
                )
            }
            val geminiPlan = Phase6AiDirector.createEditPlan(config, analysis, provider = workingProvider, packManager = packManager)
            assertTrue(geminiPlan.usedGeminiBackend)
            assertEquals("sc-gem-1", geminiPlan.scenes.first().sceneId)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun timelineAssemblySelectiveRegenerationLocksUndoRedoAndCheckpointsWork() = runBlocking {
        val tempDir = File.createTempFile("p6_asm", "").apply { delete(); mkdirs() }
        try {
            val packManager = AssetPackManager(tempDir)
            val assets = sampleAssets()
            val analysis = MediaIntelligenceAnalyzer.analyzeAssets(assets)
            val config = AutoProductionConfig(
                projectId = "proj-p6",
                title = "Complete Production",
                script = "Ocean waves roll in. Tavi the host explains the data chart. Draw a parabolic trajectory sketch.",
                genre = ProductionFormatGenre.EXPLAINER,
                targetDurationSeconds = 65,
                includeSubtitles = true,
                includeMusicAndSfx = true,
            )
            val plan = Phase6AiDirector.createEditPlan(config, analysis, provider = null, packManager = packManager)
            val baseProject = StudioProject(id = "proj-p6", title = "Base")

            val assembled = Phase6TimelineAssembler.assembleProject(
                baseProject = baseProject,
                config = config,
                plan = plan,
                availableAssets = assets,
                uriResolver = { "file:///${it.relativePath}" },
                packManager = packManager,
            )
            var project = assembled.project
            assertTrue(project.scenes.size >= 2)
            assertTrue(project.scenes.any { it.characterRigs.isNotEmpty() || it.drawingTracks.isNotEmpty() || it.graphics.isNotEmpty() })
            assertTrue(project.scenes.any { sc -> sc.tracks.any { it.kind == TimelineTrackKind.AUDIO && it.clips.isNotEmpty() } })

            // Checkpoint save/load recovery
            val cpStore = ProductionCheckpointStore(tempDir)
            cpStore.save(assembled.checkpoint)
            assertEquals(ProductionRunStatus.COMPLETED, cpStore.load("proj-p6")?.status)

            // Scene locking prevents regeneration of locked scene
            val firstSceneId = project.scenes.first().id
            val lockedConfig = config.copy(lockedSceneIds = setOf(firstSceneId))
            val (afterLockedRegen, lockedCmp) = Phase6RefinementEngine.regenerateSelection(
                project = project,
                sceneId = firstSceneId,
                scope = RegenerationScope.FULL_SCENE,
                config = lockedConfig,
                plan = plan,
                availableAssets = assets,
                uriResolver = { "file:///${it.relativePath}" },
                packManager = packManager,
            )
            assertEquals(null, lockedCmp)
            assertEquals(project, afterLockedRegen)

            // Selective regeneration on unlocked scene + Undo/Redo + JSON persistence
            val unlockedId = project.scenes.last().id
            var history = ProjectEditHistory()
            val (regenerated, cmp) = Phase6RefinementEngine.regenerateSelection(
                project = project,
                sceneId = unlockedId,
                scope = RegenerationScope.CAPTIONS_ONLY,
                config = config,
                plan = plan,
                availableAssets = assets,
                uriResolver = { "file:///${it.relativePath}" },
                packManager = packManager,
            )
            assertNotNull(cmp)
            history = history.record(project, regenerated)
            val (h2, undone) = history.undo(regenerated)
            assertEquals(project.scenes.last().tracks, undone.scenes.last().tracks)
            val (_, redone) = h2.redo(undone)
            assertEquals(regenerated.scenes.last().tracks, redone.scenes.last().tracks)

            // Alternative scene generation
            val altCmp = Phase6RefinementEngine.generateSceneAlternative(project, unlockedId, config)
            assertNotNull(altCmp)
            assertTrue(
                altCmp!!.afterScene.tracks.first { it.kind == TimelineTrackKind.VIDEO }.clips
                    .all { it.transitionIn.type == ClipTransitionType.SLIDE_RIGHT || it.id in config.lockedClipIds },
            )

            // JSON roundtrip persistence
            val encoded = json.encodeToString(regenerated)
            val decoded = json.decodeFromString<StudioProject>(encoded)
            assertEquals(regenerated.id, decoded.id)
            assertEquals(regenerated.scenes.size, decoded.scenes.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun automaticAiProductionGeneratesAndPlacesVoiceoverAudioAndLipSync() = runBlocking {
        val tempDir = File.createTempFile("p6_auto_voice", "").apply { delete(); mkdirs() }
        try {
            val packManager = AssetPackManager(tempDir)
            val mockTts = object : com.sarim.studio.audio.production.VoiceSynthesisProvider {
                override val providerId = "gemini-tts"
                override val supportedVoiceIds = setOf("Kore")
                override suspend fun synthesizeToWav(
                    text: String,
                    voiceId: String,
                    languageCode: String,
                    toneInstruction: String,
                    outputFile: File,
                ): Pair<Int, Long> {
                    com.sarim.studio.audio.production.GeminiNativeTtsProvider.writePcm16MonoAsWav(outputFile, ByteArray(4800), 24_000)
                    return 24_000 to 1200L
                }
            }
            val voiceManager = com.sarim.studio.audio.production.VoiceProductionManager(tempDir, mapOf("gemini-tts" to mockTts))
            val config = AutoProductionConfig(
                title = "Auto Voice Test",
                script = "Tavi welcomes viewers to the cosmos. Data charts compare planetary orbits.",
                genre = ProductionFormatGenre.EXPLAINER,
                includeNarration = true,
                includeMusicAndSfx = true,
            )
            val analysis = MediaIntelligenceAnalyzer.analyzeAssets(sampleAssets())
            val plan = Phase6AiDirector.createEditPlan(config, analysis, provider = null, packManager = packManager)
            val assembled = Phase6TimelineAssembler.assembleProject(
                baseProject = StudioProject(title = "Base"),
                config = config,
                plan = plan,
                availableAssets = sampleAssets(),
                uriResolver = { "file:///${it.relativePath}" },
                packManager = packManager,
            )
            val av = Phase6AudioPipelineBridge.generateAndPlaceAutoNarration(
                project = assembled.project,
                plan = plan,
                config = config,
                voiceManager = voiceManager,
                packManager = packManager,
                selectedVoiceId = "Kore",
            )
            assertTrue(av.generatedVoiceClips >= 1)
            assertTrue(av.voiceWarnings.isEmpty())
            val placedClips = av.project.scenes.flatMap { sc ->
                sc.tracks.filter { it.kind == TimelineTrackKind.AUDIO }.flatMap { it.clips }
            }
            assertTrue(placedClips.any { !it.sourceUri.isNullOrBlank() && it.sourceUri!!.endsWith(".wav") })
            assertTrue(av.subtitleTrack.segments.isNotEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun transparentPngCompositorRemovesOpaqueBorderAndPreservesCenterSubject() {
        val w = 16
        val h = 16
        val white = 0xFFFFFFFF.toInt()
        val redSubject = 0xFFE03030.toInt()
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 5..10 && y in 5..10) redSubject else white
        }
        val (out, transparentRatio) = com.sarim.studio.media.TransparentPngCompositor.removeBackgroundToAlphaArgb(pixels, w, h)
        assertTrue(transparentRatio > 0.5f)
        // Corner pixel became transparent
        assertEquals(0, (out[0] ushr 24) and 0xFF)
        // Center subject pixel remained fully opaque
        assertEquals(255, (out[8 * w + 8] ushr 24) and 0xFF)
    }

    @Test
    fun topicAwareModelRouterSelectsOptimalModelByTopicAndGateway() {
        val sciGemini = com.sarim.studio.ai.TopicAwareModelRouter.selectBestModel(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            "Quantum Physics Black Holes",
            ProductionFormatGenre.EXPLAINER,
        )
        assertEquals("gemini-2.5-flash", sciGemini.selectedModel)

        val shortGroq = com.sarim.studio.ai.TopicAwareModelRouter.selectBestModel(
            "https://api.groq.com/openai/v1/chat/completions",
            "Quick Coffee Promo",
            ProductionFormatGenre.SOCIAL_MEDIA,
        )
        assertEquals("llama-3.1-8b-instant", shortGroq.selectedModel)

        val openRouter = com.sarim.studio.ai.TopicAwareModelRouter.selectBestModel(
            "https://openrouter.ai/api/v1/chat/completions",
            "Ancient Greek Mythology",
            ProductionFormatGenre.DOCUMENTARY,
        )
        assertEquals("openrouter/free", openRouter.selectedModel)
    }
}
