package com.sarim.studio.audio.production

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import java.io.File
import java.util.Locale
import java.util.UUID

@Serializable
enum class VoiceRoutingMode(val label: String) {
    OFFLINE_FIRST_GEMINI_FALLBACK("Offline Neural → Gemini Fallback"),
    GEMINI_FREE_FIRST("Gemini Free TTS First"),
    CUSTOM_API("Custom TTS API"),
}

/**
 * Offline neural TTS provider using Android's downloadable high-quality offline voices
 * (Google Speech Services neural voice packs on CMF Phone 1) — zero API credits used.
 */
class AndroidOfflineNeuralTtsProvider(
    private val context: Context,
) : VoiceSynthesisProvider {
    override val providerId: String = "offline-neural-tts"
    override val supportedVoiceIds: Set<String> = emptySet()

    override suspend fun synthesizeToWav(
        text: String,
        voiceId: String,
        languageCode: String,
        toneInstruction: String,
        outputFile: File,
    ): Pair<Int, Long> {
        val initResult = CompletableDeferred<Int>()
        val tts = withContext(Dispatchers.Main.immediate) {
            TextToSpeech(context.applicationContext) { status -> initResult.complete(status) }
        }
        try {
            val status = withTimeout(15_000L) { initResult.await() }
            if (status != TextToSpeech.SUCCESS) {
                throw VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "Offline Android TTS unavailable.")
            }
            val locale = Locale.forLanguageTag(languageCode.ifBlank { "en-US" })
            tts.language = locale
            // Prefer highest-quality offline neural voice installed on device
            val bestOffline = runCatching {
                tts.voices.orEmpty()
                    .filter { !it.isNetworkConnectionRequired && it.locale.language.equals(locale.language, ignoreCase = true) }
                    .maxByOrNull { it.quality }
            }.getOrNull()
            if (bestOffline != null) {
                tts.voice = bestOffline
            }
            // Subtle pacing adjustment from tone instruction
            val lowerTone = toneInstruction.lowercase()
            val rate = when {
                "slow" in lowerTone || "myth" in lowerTone || "cinematic" in lowerTone -> 0.90f
                "fast" in lowerTone || "energetic" in lowerTone || "short" in lowerTone -> 1.08f
                else -> 0.98f
            }
            tts.setSpeechRate(rate)

            outputFile.parentFile?.mkdirs()
            val utteranceId = "studio_tts_${UUID.randomUUID()}"
            val done = CompletableDeferred<Boolean>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { if (id == utteranceId) done.complete(true) }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { if (id == utteranceId) done.complete(false) }
                override fun onError(id: String?, errorCode: Int) { if (id == utteranceId) done.complete(false) }
            })

            val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId) }
            val queued = tts.synthesizeToFile(text, params, outputFile, utteranceId)
            if (queued != TextToSpeech.SUCCESS) {
                throw VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "Offline TTS synthesizeToFile failed.")
            }
            val ok = withTimeout(30_000L) { done.await() }
            if (!ok || !outputFile.isFile || outputFile.length() <= 44L) {
                throw VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "Offline TTS produced empty audio.")
            }
            val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }.size
            val estMs = ((words / 2.5f) * 1000f).toLong().coerceAtLeast(600L)
            return 22_050 to estMs
        } finally {
            runCatching { tts.stop() }
            runCatching { tts.shutdown() }
        }
    }
}

/**
 * Offline-First Neural Speech Cascade with automatic Gemini Fallback & HTTP 429 burst backoff.
 * Tries [primaryProvider] first (0 cloud credits when offline neural succeeds); only if it fails,
 * falls back cleanly to [fallbackProvider] with rate-limit retry protection.
 */
class CascadingVoiceProvider(
    private val primaryProvider: VoiceSynthesisProvider,
    private val fallbackProvider: VoiceSynthesisProvider?,
    override val providerId: String = "cascade-tts",
    private val retryDelayMs: Long = 1_200L,
) : VoiceSynthesisProvider {
    override val supportedVoiceIds: Set<String> = emptySet()

    override suspend fun synthesizeToWav(
        text: String,
        voiceId: String,
        languageCode: String,
        toneInstruction: String,
        outputFile: File,
    ): Pair<Int, Long> {
        val primaryAttempt = runCatching {
            primaryProvider.synthesizeToWav(text, voiceId, languageCode, toneInstruction, outputFile)
        }
        if (primaryAttempt.isSuccess) return primaryAttempt.getOrThrow()

        val fb = fallbackProvider ?: throw primaryAttempt.exceptionOrNull()!!
        // Bounded retry on HTTP 429 quota/burst limits to protect free-tier credits
        var lastError: Throwable? = null
        for (attempt in 0 until 2) {
            try {
                return fb.synthesizeToWav(text, voiceId, languageCode, toneInstruction, outputFile)
            } catch (vse: VoiceSynthesisException) {
                lastError = vse
                if (vse.kind == VoiceErrorKind.QUOTA_EXHAUSTED && attempt == 0) {
                    delay(retryDelayMs)
                    continue
                }
                throw vse
            } catch (err: Throwable) {
                lastError = err
                throw err
            }
        }
        throw lastError ?: VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "All voice providers failed.")
    }
}
