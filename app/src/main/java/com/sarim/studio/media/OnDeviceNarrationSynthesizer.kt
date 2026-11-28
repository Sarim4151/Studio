package com.sarim.studio.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.sarim.studio.ai.ScriptBeat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale
import java.util.UUID

data class NarrationAudioFile(
    val sceneId: String,
    val fileUri: String,
    val durationMs: Long,
    val text: String,
)

/**
 * Uses Android's installed speech engine. It deliberately selects a voice that does not
 * require network access; it never silently uploads narration text to a cloud service.
 */
class OnDeviceNarrationSynthesizer(private val context: Context) {
    suspend fun synthesize(
        beats: List<ScriptBeat>,
        outputDirectory: File,
    ): List<NarrationAudioFile> {
        val usableBeats = beats.filter { it.narrationText.isNotBlank() }
        require(usableBeats.isNotEmpty()) { "There is no narration text to synthesize" }
        outputDirectory.mkdirs()

        val initialized = CompletableDeferred<Int>()
        val engine = withContext(Dispatchers.Main.immediate) {
            TextToSpeech(context.applicationContext) { status ->
                initialized.complete(status)
            }
        }
        try {
            val initStatus = withTimeout(30_000L) { initialized.await() }
            check(initStatus == TextToSpeech.SUCCESS) { "Android speech engine could not initialize" }

            withContext(Dispatchers.Main.immediate) {
                val locale = Locale.getDefault()
                val languageStatus = engine.setLanguage(locale)
                check(languageStatus != TextToSpeech.LANG_MISSING_DATA &&
                    languageStatus != TextToSpeech.LANG_NOT_SUPPORTED) {
                    "No speech voice is installed for ${locale.displayName}"
                }
                val localVoice = engine.voices
                    ?.filter { !it.isNetworkConnectionRequired }
                    ?.firstOrNull { it.locale.language == locale.language }
                    ?: engine.voices?.firstOrNull { !it.isNetworkConnectionRequired }
                check(localVoice != null) {
                    "No offline text-to-speech voice is installed. Install an offline voice in Android settings."
                }
                engine.voice = localVoice
                engine.setSpeechRate(1.0f)
                engine.setPitch(1.0f)
            }

            val results = mutableListOf<NarrationAudioFile>()
            usableBeats.forEachIndexed { index, beat ->
                val id = UUID.randomUUID().toString()
                val target = File(outputDirectory, "narration_${index.toString().padStart(3, '0')}_$id.wav")
                val temporary = File(outputDirectory, ".$id.part.wav")
                val completion = CompletableDeferred<Unit>()
                withContext(Dispatchers.Main.immediate) {
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == id) completion.complete(Unit)
                        }
                        override fun onError(utteranceId: String?) {
                            if (utteranceId == id) completion.completeExceptionally(
                                IllegalStateException("Speech engine failed to synthesize a narration beat"),
                            )
                        }
                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId == id) completion.completeExceptionally(
                                IllegalStateException("Speech engine failed with code $errorCode"),
                            )
                        }
                    })
                    val result = engine.synthesizeToFile(beat.narrationText, Bundle(), temporary, id)
                    check(result == TextToSpeech.SUCCESS) { "Speech engine rejected a narration beat" }
                }
                try {
                    withTimeout(120_000L) { completion.await() }
                    check(temporary.isFile && temporary.length() > 44L) {
                        "Speech engine produced an empty audio file"
                    }
                    check(temporary.renameTo(target)) { "Could not save synthesized narration audio" }
                    results += NarrationAudioFile(
                        sceneId = beat.sceneId ?: error("Narration beat is not linked to a scene"),
                        fileUri = android.net.Uri.fromFile(target).toString(),
                        durationMs = readDurationMs(target, beat.narrationText).coerceAtLeast(1L),
                        text = beat.narrationText,
                    )
                } catch (error: Throwable) {
                    temporary.delete()
                    target.delete()
                    throw error
                }
            }
            return results
        } finally {
            withContext(Dispatchers.Main.immediate) {
                engine.stop()
                engine.shutdown()
            }
        }
    }

    private fun estimatedDurationMs(text: String): Long =
        (text.trim().split(Regex("\\s+")).size / 2.5 * 1000.0).toLong().coerceAtLeast(1_000L)

    private suspend fun readDurationMs(file: File, narrationText: String): Long = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.takeIf { it > 0L }
                ?: estimatedDurationMs(narrationText)
        } catch (_: Exception) {
            estimatedDurationMs(narrationText)
        } finally {
            runCatching { retriever.release() }
        }
    }
}
