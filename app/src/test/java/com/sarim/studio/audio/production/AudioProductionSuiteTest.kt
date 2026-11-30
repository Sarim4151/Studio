package com.sarim.studio.audio.production

import com.sarim.studio.editor.CharacterAnimationEngine
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.LipSyncViseme
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class AudioProductionSuiteTest {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun scriptToNarrationMappingPronunciationAndApprovalLockWork() {
        val speakers = listOf(
            SpeakerProfile(id = "sp_host", displayName = "Host", voiceId = "Kore"),
            SpeakerProfile(id = "sp_guest", displayName = "Guest", voiceId = "Puck"),
        )
        var doc = NarrationScriptDirector.createFromBrief(
            title = "Cosmos",
            rawText = "Host: Welcome to Oumuamua research. Guest: It came from interstellar space.",
            sceneIds = listOf("sc1", "sc2"),
            speakers = speakers,
        ).copy(
            pronunciationDictionary = PronunciationDictionary(
                listOf(PronunciationEntry("Oumuamua", "oh-MOO-ah-MOO-ah")),
            ),
        )
        assertEquals(2, doc.segments.size)
        assertEquals("sp_host", doc.segments[0].speakerId)
        assertEquals("sp_guest", doc.segments[1].speakerId)
        assertTrue(doc.pronunciationDictionary.applyTo(doc.segments[0].text).contains("oh-MOO-ah-MOO-ah"))

        // Approve & lock first segment -> edits must be rejected unless authorized
        val segId = doc.segments[0].id
        doc = NarrationScriptDirector.approveSegment(doc, segId, locked = true)
        assertTrue(NarrationScriptDirector.updateSegmentText(doc, segId, "Sneaky change").isFailure)
        assertTrue(NarrationScriptDirector.updateSegmentText(doc, segId, "Authorized edit", allowModifyApproved = true).isSuccess)
    }

    @Test
    fun voiceConsistencyCachingConsentGuardAndNoSilentSubstitutionWork() = runBlocking {
        val tempDir = File.createTempFile("audio_tts", "").apply { delete(); mkdirs() }
        try {
            var synthCalls = 0
            val mockProvider = object : VoiceSynthesisProvider {
                override val providerId = "gemini-tts"
                override val supportedVoiceIds = setOf("Kore", "Puck")
                override suspend fun synthesizeToWav(
                    text: String,
                    voiceId: String,
                    languageCode: String,
                    toneInstruction: String,
                    outputFile: File,
                ): Pair<Int, Long> {
                    synthCalls++
                    GeminiNativeTtsProvider.writePcm16MonoAsWav(outputFile, ByteArray(4800), 24_000)
                    return 24_000 to 1000L
                }
            }
            val manager = VoiceProductionManager(tempDir, mapOf("gemini-tts" to mockProvider))
            val doc = NarrationScriptDirector.createFromBrief(
                title = "Voice Test",
                rawText = "Hello world from Studio.",
                sceneIds = listOf("sc1"),
                speakers = listOf(SpeakerProfile(id = "n1", displayName = "Narrator", voiceId = "Kore")),
            )
            val seg = doc.segments.first()

            // First call synthesizes; second hits SHA-256 cache
            val r1 = manager.generateSegmentAudio(doc, seg).getOrThrow()
            assertFalse(r1.fromCache)
            assertEquals(1, synthCalls)
            val r2 = manager.generateSegmentAudio(doc, seg).getOrThrow()
            assertTrue(r2.fromCache)
            assertEquals(1, synthCalls)

            // Unavailable voice must fail explicitly (never silently substitute)
            val badVoiceDoc = doc.copy(speakers = listOf(SpeakerProfile(id = "n1", displayName = "Narrator", voiceId = "NonExistentVoice")))
            assertTrue(manager.generateSegmentAudio(badVoiceDoc, seg).isFailure)

            // Unconsented cloned voice must be rejected
            val unconsentedDoc = doc.copy(
                speakers = listOf(SpeakerProfile(id = "n1", displayName = "Clone", voiceId = "Kore", isClonedVoice = true, consentVerifiedForCloning = false)),
            )
            val err = manager.generateSegmentAudio(unconsentedDoc, seg).exceptionOrNull() as? VoiceSynthesisException
            assertEquals(VoiceErrorKind.CONSENT_REQUIRED, err?.kind)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun recordingTakesNonDestructiveTrimDspChainAndQualityExportWork() {
        val tempDir = File.createTempFile("audio_rec_dsp", "").apply { delete(); mkdirs() }
        try {
            val takeFile = File(tempDir, "take1.m4a").apply { writeBytes(ByteArray(256)) }
            val studio = RecordingStudioManager()
            val t1 = studio.recordTake(takeFile, 5000L, segmentId = "seg1")
            val trimmed = studio.trimTakeNonDestructive(t1.id, 500L, 4200L)!!
            assertEquals(3700L, trimmed.trimmedDurationMs)
            assertEquals(takeFile.absolutePath, trimmed.originalFilePath) // original preserved

            // DSP chain + peak limiting
            val sr = 44_100
            val stereo = FloatArray(sr * 2) { i -> (0.95 * sin(2.0 * PI * 440.0 * (i / 2) / sr)).toFloat() }
            val processed = AudioDspChain.processStereo(stereo, sr, AudioDspSettings.forPreset(AudioDspPreset.PODCAST_VOICE))
            val report = AudioExportQualityInspector.inspectMix(processed, sr, expectedDurationMs = 1000L)
            assertTrue(report.passed)
            assertEquals(0, report.clippedSamples)

            // Standalone WAV audio-only export
            val wavOut = AudioExportQualityInspector.writeWavExport(
                processed,
                AudioExportConfig(sampleRate = sr, channels = 2, audioOnlyWav = true),
                File(tempDir, "master.wav"),
            )
            assertTrue(wavOut.isFile && wavOut.length() > 44L)
            assertEquals("RIFF", wavOut.readBytes().take(4).toByteArray().decodeToString())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun srtSubtitlesKaraokeMultiSpeakerLipSyncAndAiSoundDirectorWork() {
        val tempDir = File.createTempFile("audio_dir", "").apply { delete(); mkdirs() }
        try {
            val packManager = AssetPackManager(tempDir)
            val rigA = CharacterAnimationEngine.createTaviRig("Host")
            val rigB = CharacterAnimationEngine.createRobotRig("Bot")
            val manualClip = TimelineClip(id = "manual_audio_1", layerId = "l_aud", startFrame = 0, durationFrames = 24)
            val scene = StudioScene(
                id = "sc1",
                title = "Dialogue Scene",
                durationFrames = 144,
                layers = listOf(StudioLayer(id = "l_aud", name = "Audio", kind = LayerKind.AUDIO)),
                tracks = listOf(TimelineTrack(id = "t_aud", name = "Narration", kind = TimelineTrackKind.AUDIO, clips = listOf(manualClip))),
                characterRigs = listOf(rigA, rigB),
            )
            val project = StudioProject(title = "Audiovisual Test", scenes = listOf(scene))
            val doc = NarrationScriptDirector.createFromBrief(
                title = "Dialogue",
                rawText = "Host: Amazing ocean waves ahead! Bot: Computing orbital trajectory now.",
                sceneIds = listOf("sc1"),
                speakers = listOf(
                    SpeakerProfile(id = "sp1", displayName = "Host", voiceId = "Kore", linkedCharacterRigId = rigA.id),
                    SpeakerProfile(id = "sp2", displayName = "Bot", voiceId = "Puck", linkedCharacterRigId = rigB.id),
                ),
            )

            // AI Sound Director preserves manual_audio_1, adds narration, music/SFX, captions, and multi-speaker lip-sync
            val (assembled, subTrack) = AiSoundDirector.assembleAudioProduction(
                project = project,
                document = doc,
                packManager = packManager,
                manuallyEditedAudioClipIds = setOf("manual_audio_1"),
            )
            val outScene = assembled.scenes.first()
            assertTrue(outScene.tracks.first { it.kind == TimelineTrackKind.AUDIO }.clips.any { it.id == "manual_audio_1" })
            assertTrue(outScene.characterRigs[0].facialKeyframes.any { it.viseme != LipSyncViseme.X_REST })
            assertTrue(outScene.characterRigs[1].facialKeyframes.any { it.viseme != LipSyncViseme.X_REST })

            // Retiming shifts lip-sync frames accurately
            val retimed = DialogueLipSyncCoordinator.retimeLipSync(outScene.characterRigs[0], deltaFrames = 12)
            assertEquals(outScene.characterRigs[0].facialKeyframes.first().frame + 12, retimed.facialKeyframes.first().frame)

            // SRT export + import roundtrip + karaoke word index
            val srt = SubtitleAndTranscriptEngine.exportSrt(subTrack, includeSpeakerPrefix = true)
            val parsed = SubtitleAndTranscriptEngine.parseSrt(srt)
            assertEquals(subTrack.segments.size, parsed.segments.size)
            val firstSeg = parsed.segments.first()
            assertTrue(SubtitleAndTranscriptEngine.activeWordIndexAt(firstSeg, firstSeg.startMs + 10L) >= 0)

            // Persistence roundtrip
            val decodedDoc = json.decodeFromString<NarrationScriptDocument>(json.encodeToString(doc))
            assertEquals(doc.segments.size, decodedDoc.segments.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun customOpenAiCompatibleTtsProviderValidatesHttpsAndAcceptsAnyVoiceId() = runBlocking {
        val tempDir = File.createTempFile("custom_tts", "").apply { delete(); mkdirs() }
        try {
            val insecure = OpenAiCompatibleTtsProvider("http://example.com/v1/audio/speech", "tts-1", { "key" })
            assertTrue(insecure.supportedVoiceIds.isEmpty())
            val res = runCatching {
                insecure.synthesizeToWav("Hi", "any-custom-voice", "en-US", "", File(tempDir, "out.wav"))
            }
            assertTrue(res.isFailure)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun audioMixEngineAppliesMasterDspAndProviderPresetsAreHttps() {
        val sr = 44_100
        val clipPcm = FloatArray(sr * 2) { i -> (0.8 * sin(2.0 * PI * 330.0 * (i / 2) / sr)).toFloat() }
        val clip = com.sarim.studio.audio.AudioMixEngine.PcmClip(
            startFrame = 0,
            durationFrames = 24,
            sourceStartSample = 0,
            interleavedStereo = clipPcm,
        )
        val mixed = com.sarim.studio.audio.AudioMixEngine.mix(
            clips = listOf(clip),
            sampleRate = sr,
            framesPerSecond = 24,
            totalFrames = 24,
            masterDsp = AudioDspSettings.forPreset(AudioDspPreset.BROADCAST_MASTER),
        )
        assertTrue(mixed.interleavedStereo.isNotEmpty())
        assertEquals(0, mixed.clippedSampleCount)
        assertTrue(com.sarim.studio.ai.AiProviderPresets.freeLlmPresets.size >= 4)
        assertTrue(com.sarim.studio.ai.AiProviderPresets.freeLlmPresets.all { it.endpointUrl.startsWith("https://") })
    }
}
