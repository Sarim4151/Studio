package com.sarim.studio.phase6

import com.sarim.studio.audio.production.AiSoundDirector
import com.sarim.studio.audio.production.NarrationScriptDocument
import com.sarim.studio.audio.production.NarrationSegment
import com.sarim.studio.audio.production.SpeakerProfile
import com.sarim.studio.audio.production.SubtitleTrack
import com.sarim.studio.audio.production.VoiceProductionManager
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.model.StudioProject

data class AutoAudiovisualResult(
    val project: StudioProject,
    val narrationDocument: NarrationScriptDocument,
    val subtitleTrack: SubtitleTrack,
    val generatedVoiceClips: Int,
    val cachedVoiceClips: Int,
    val voiceWarnings: List<String>,
)

/**
 * Connects Phase 6 AI Automatic Production directly to the Audio, Narration & Gemini TTS engine:
 * 1. Converts the validated DirectorEditPlan's scene/shot scripts into a NarrationScriptDocument.
 * 2. Automatically synthesizes (or reuses SHA-256 cached) voiceover WAVs via VoiceProductionManager.
 * 3. Places every generated narration clip automatically onto each scene's Audio track with
 *    ducked music, transition SFX, synchronized captions, and multi-speaker 2D character lip-sync.
 */
object Phase6AudioPipelineBridge {

    suspend fun generateAndPlaceAutoNarration(
        project: StudioProject,
        plan: DirectorEditPlan,
        config: AutoProductionConfig,
        voiceManager: VoiceProductionManager?,
        packManager: AssetPackManager? = null,
        selectedVoiceId: String = "Kore",
        speakerTone: String = "Clear, natural narrator",
        ttsProviderId: String = "gemini-tts",
    ): AutoAudiovisualResult {
        val primaryRigId = project.scenes.firstOrNull()?.characterRigs?.firstOrNull()?.id
        val defaultSpeaker = SpeakerProfile(
            id = "ai_narrator_1",
            displayName = "Narrator",
            voiceId = selectedVoiceId,
            providerId = ttsProviderId,
            languageCode = if (config.language.equals("Hindi", ignoreCase = true)) "hi-IN" else "en-US",
            defaultTone = speakerTone.ifBlank { "${config.genre.label} narrator" },
            linkedCharacterRigId = primaryRigId,
        )

        val segments = mutableListOf<NarrationSegment>()
        var order = 0
        for (scene in plan.scenes) {
            for (shot in scene.shots) {
                val text = shot.narrationText.trim()
                if (text.isBlank()) continue
                segments += NarrationSegment(
                    id = "seg_${shot.shotId}",
                    sceneId = scene.sceneId,
                    orderIndex = order++,
                    speakerId = defaultSpeaker.id,
                    text = text,
                    languageCode = defaultSpeaker.languageCode,
                    toneInstruction = defaultSpeaker.defaultTone,
                    audioDurationMs = (shot.durationSeconds * 1000f).toLong().coerceAtLeast(1000L),
                )
            }
        }

        var doc = NarrationScriptDocument(
            title = config.title,
            speakers = listOf(defaultSpeaker),
            segments = segments,
        )

        var generatedCount = 0
        var cachedCount = 0
        val warnings = mutableListOf<String>()

        if (config.includeNarration && voiceManager != null) {
            val updatedSegments = doc.segments.map { seg ->
                val result = voiceManager.generateSegmentAudio(doc, seg)
                result.fold(
                    onSuccess = { synth ->
                        if (synth.fromCache) cachedCount++ else generatedCount++
                        seg.copy(
                            cachedAudioPath = synth.audioFile.absolutePath,
                            audioDurationMs = synth.durationMs.coerceAtLeast(500L),
                        )
                    },
                    onFailure = { err ->
                        warnings += "Segment '${seg.id}': ${err.message ?: "Voice synthesis unavailable"}"
                        seg
                    },
                )
            }
            doc = doc.copy(segments = updatedSegments)
        }

        val (finalProject, subtitleTrack) = AiSoundDirector.assembleAudioProduction(
            project = project,
            document = doc,
            packManager = packManager,
            includeMusic = config.includeMusicAndSfx,
            includeTransitionSfx = config.includeMusicAndSfx,
            manuallyEditedAudioClipIds = config.manuallyEditedClipIds,
        )

        return AutoAudiovisualResult(
            project = finalProject,
            narrationDocument = doc,
            subtitleTrack = subtitleTrack,
            generatedVoiceClips = generatedCount,
            cachedVoiceClips = cachedCount,
            voiceWarnings = warnings,
        )
    }

    /**
     * Upgrade 1 — Voice-First Exact Shot Timing.
     * Synthesizes (or retrieves cached) voiceover audio BEFORE timeline layout and updates every
     * shot's durationSeconds to match the exact spoken WAV duration + breath pause (zero A/V drift).
     */
    suspend fun synthesizeAndTimePlan(
        plan: DirectorEditPlan,
        config: AutoProductionConfig,
        voiceManager: VoiceProductionManager?,
        selectedVoiceId: String = "Kore",
        ttsProviderId: String = "cascade-tts",
        breathPauseMs: Long = 350L,
    ): Pair<DirectorEditPlan, List<String>> {
        if (!config.includeNarration || voiceManager == null) return plan to emptyList()
        val speaker = SpeakerProfile(
            id = "ai_narrator_1",
            displayName = "Narrator",
            voiceId = selectedVoiceId,
            providerId = ttsProviderId,
            languageCode = if (config.language.equals("Hindi", ignoreCase = true)) "hi-IN" else "en-US",
            defaultTone = "${config.genre.label} narrator",
        )
        val warnings = mutableListOf<String>()
        val timedScenes = plan.scenes.map { sc ->
            val timedShots = sc.shots.mapIndexed { idx, sh ->
                val text = sh.narrationText.trim()
                if (text.isBlank()) return@mapIndexed sh
                val seg = NarrationSegment(
                    id = "seg_${sh.shotId}",
                    sceneId = sc.sceneId,
                    orderIndex = idx,
                    speakerId = speaker.id,
                    text = text,
                    languageCode = speaker.languageCode,
                    toneInstruction = speaker.defaultTone,
                    audioDurationMs = (sh.durationSeconds * 1000f).toLong().coerceAtLeast(1000L),
                )
                val tempDoc = NarrationScriptDocument(title = config.title, speakers = listOf(speaker), segments = listOf(seg))
                val res = voiceManager.generateSegmentAudio(tempDoc, seg)
                res.fold(
                    onSuccess = { synth ->
                        val exactSec = ((synth.durationMs + breathPauseMs) / 1000f).coerceIn(1.2f, 30f)
                        sh.copy(durationSeconds = exactSec)
                    },
                    onFailure = { err ->
                        warnings += "Voice timing fallback for '${sh.shotId}': ${err.message}"
                        sh
                    },
                )
            }
            sc.copy(shots = timedShots)
        }
        return plan.copy(scenes = timedScenes) to warnings
    }
}
