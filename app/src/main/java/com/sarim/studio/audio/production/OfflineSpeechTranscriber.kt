package com.sarim.studio.audio.production

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.sarim.studio.audio.AudioWaveformAnalyzer
import com.sarim.studio.audio.Pcm16AudioFile
import com.sarim.studio.editor.TimelineEditor
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TextAlignment
import com.sarim.studio.model.TextAnimationPreset
import com.sarim.studio.model.TextStyleSettings
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.Locale

data class SpeechActivityWindow(
    val startMs: Long,
    val endMs: Long,
    val peakRms: Float,
)

/**
 * Upgrade #4 — Offline Speech-to-Text & Audio-Aligned Karaoke Subtitle / Lip-Sync Engine.
 * Uses Android's built-in offline SpeechRecognizer (EXTRA_PREFER_OFFLINE=true) for zero-credit
 * dictation, plus disk-backed PCM16 speech-activity detection to align transcript segments
 * directly to spoken audio windows, generate .SRT, place burned-in KARAOKE captions, and sync lip-sync.
 */
object OfflineSpeechTranscriber {

    /**
     * Detects contiguous spoken-audio windows from a disk-backed PCM16 file without loading
     * the full audio track into RAM.
     */
    fun detectSpeechWindows(
        pcm: Pcm16AudioFile,
        rmsThreshold: Float = 0.03f,
        minWindowMs: Long = 200L,
    ): List<SpeechActivityWindow> {
        val totalMs = ((pcm.frameCount * 1000L) / pcm.sampleRate.coerceAtLeast(1)).coerceAtLeast(1L)
        val binCount = (totalMs / 100L).toInt().coerceIn(4, 2400)
        val bins = AudioWaveformAnalyzer.analyze(pcm, binCount)
        val binMs = totalMs.toFloat() / binCount

        val windows = mutableListOf<SpeechActivityWindow>()
        var inSpeech = false
        var startMs = 0L
        var maxRms = 0f

        bins.forEachIndexed { idx, bin ->
            val tMs = (idx * binMs).toLong()
            if (bin.rms >= rmsThreshold) {
                if (!inSpeech) {
                    inSpeech = true
                    startMs = tMs
                    maxRms = bin.rms
                } else if (bin.rms > maxRms) {
                    maxRms = bin.rms
                }
            } else if (inSpeech) {
                val endMs = tMs.coerceAtLeast(startMs + 50L)
                if (endMs - startMs >= minWindowMs) {
                    windows += SpeechActivityWindow(startMs, endMs, maxRms)
                }
                inSpeech = false
                maxRms = 0f
            }
        }
        if (inSpeech && totalMs - startMs >= minWindowMs) {
            windows += SpeechActivityWindow(startMs, totalMs, maxRms)
        }
        return windows
    }

    /**
     * Aligns transcribed phrases onto detected PCM speech windows, producing word-level
     * TranscriptSegments ready for .SRT export and burned-in KARAOKE captions.
     */
    fun alignTranscriptToSpeechWindows(
        transcriptText: String,
        windows: List<SpeechActivityWindow>,
        languageCode: String = "en-US",
    ): SubtitleTrack {
        val phrases = transcriptText
            .split(Regex("(?<=[.!?])\\s+|\\r?\\n+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (phrases.isEmpty()) return SubtitleTrack(languageCode = languageCode, label = "Transcribed")

        val safeWindows = windows.ifEmpty {
            var cursor = 0L
            phrases.map { p ->
                val dur = ((p.split(Regex("\\s+")).size / 2.5f) * 1000f).toLong().coerceAtLeast(1200L)
                SpeechActivityWindow(cursor, cursor + dur, 0.2f).also { cursor += dur + 200L }
            }
        }

        val segments = phrases.mapIndexed { idx, phrase ->
            val w = safeWindows[idx.coerceAtMost(safeWindows.lastIndex)]
            TranscriptSegment(
                startMs = w.startMs,
                endMs = w.endMs.coerceAtLeast(w.startMs + 300L),
                text = phrase,
                words = SubtitleAndTranscriptEngine.distributeWordTimestamps(phrase, w.startMs, w.endMs),
                confidence = 0.90f,
            )
        }
        return SubtitleTrack(languageCode = languageCode, label = "Offline Transcribed", segments = segments, karaokeHighlightEnabled = true)
    }

    /** Places a SubtitleTrack onto the project's active scene as burned-in KARAOKE captions + synced lip-sync. */
    fun applyKaraokeSubtitlesAndLipSync(
        project: StudioProject,
        track: SubtitleTrack,
    ): StudioProject {
        val firstScene = project.scenes.firstOrNull() ?: return project
        val fps = project.framesPerSecond.coerceAtLeast(1)
        var scene = firstScene
        val textLayer = scene.layers.firstOrNull { it.kind == LayerKind.TEXT }
            ?: StudioLayer(name = "Karaoke Captions", kind = LayerKind.TEXT).also { scene = TimelineEditor.addLayer(scene, it) }
        val textTrack = scene.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
            ?: TimelineTrack(name = "Karaoke Captions", kind = TimelineTrackKind.TEXT).also { scene = TimelineEditor.addTrack(scene, it) }

        val segments = mutableListOf<NarrationSegment>()
        track.segments.forEachIndexed { idx, seg ->
            val startF = ((seg.startMs / 1000f) * fps).toInt().coerceAtLeast(0)
            val durF = (((seg.endMs - seg.startMs).coerceAtLeast(400L) / 1000f) * fps).toInt().coerceAtLeast(6)
            scene = TimelineEditor.addStyledTextClip(
                scene = scene,
                trackId = textTrack.id,
                layerId = textLayer.id,
                text = seg.text,
                startFrame = startF,
                durationFrames = durF,
                x = 0.5f,
                y = 0.80f,
                textSize = 0.046f,
                colorArgb = 0xFFFFFFFF.toInt(),
                style = TextStyleSettings(
                    bold = true,
                    alignment = TextAlignment.CENTER,
                    outlineColorArgb = 0xFF000000.toInt(),
                    outlineWidth = 0.004f,
                    shadowEnabled = true,
                    backgroundColorArgb = 0x99101624.toInt(),
                    animation = TextAnimationPreset.KARAOKE,
                    isCaption = true,
                ),
            )
            segments += NarrationSegment(
                sceneId = scene.id,
                orderIndex = idx,
                speakerId = "narrator_1",
                text = seg.text,
                audioDurationMs = (seg.endMs - seg.startMs).coerceAtLeast(400L),
            )
        }

        if (scene.characterRigs.isNotEmpty() && segments.isNotEmpty()) {
            val doc = NarrationScriptDocument(
                title = project.title,
                speakers = listOf(SpeakerProfile(id = "narrator_1", displayName = "Narrator", linkedCharacterRigId = scene.characterRigs.first().id)),
                segments = segments,
            )
            scene = DialogueLipSyncCoordinator.synchronizeDialogueTurns(scene, doc, fps)
        }

        return project.copy(scenes = project.scenes.map { if (it.id == firstScene.id) scene else it })
    }

    /** Captures one spoken phrase offline using Android's on-device SpeechRecognizer. */
    suspend fun dictateOfflineOnce(
        context: Context,
        languageTag: String = Locale.getDefault().toLanguageTag(),
    ): Result<String> = runCatching {
        val resultDeferred = CompletableDeferred<Result<String>>()
        withContext(Dispatchers.Main.immediate) {
            if (!SpeechRecognizer.isRecognitionAvailable(context.applicationContext)) {
                resultDeferred.complete(Result.failure(IllegalStateException("Offline speech recognition is not available on this device.")))
                return@withContext
            }
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    runCatching { recognizer.destroy() }
                    resultDeferred.complete(Result.failure(IllegalStateException("Speech recognizer error code $error")))
                }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    runCatching { recognizer.destroy() }
                    if (text.isNotBlank()) resultDeferred.complete(Result.success(text))
                    else resultDeferred.complete(Result.failure(IllegalStateException("No speech recognized.")))
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer.startListening(intent)
        }
        withTimeout(20_000L) { resultDeferred.await() }.getOrThrow()
    }
}
