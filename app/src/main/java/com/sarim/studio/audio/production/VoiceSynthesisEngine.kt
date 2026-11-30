package com.sarim.studio.audio.production

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

enum class VoiceErrorKind {
    MISSING_KEY, QUOTA_EXHAUSTED, VOICE_UNAVAILABLE, CONSENT_REQUIRED, NETWORK_ERROR, TIMEOUT, PROVIDER_ERROR
}

data class VoiceSynthesisResult(
    val segmentId: String,
    val speakerId: String,
    val voiceId: String,
    val audioFile: File,
    val durationMs: Long,
    val sampleRate: Int,
    val fromCache: Boolean,
    val providerId: String,
)

class VoiceSynthesisException(
    val kind: VoiceErrorKind,
    override val message: String,
) : Exception(message)

interface VoiceSynthesisProvider {
    val providerId: String
    val supportedVoiceIds: Set<String>
    suspend fun synthesizeToWav(
        text: String,
        voiceId: String,
        languageCode: String,
        toneInstruction: String,
        outputFile: File,
    ): Pair<Int, Long> // sampleRate to durationMs
}

/**
 * Gemini API Native Text-to-Speech provider (`gemini-2.5-flash-preview-tts`, Free Tier eligible).
 * Uses user's encrypted Gemini API key without logging or hardcoding credentials.
 */
class GeminiNativeTtsProvider(
    private val apiKeyProvider: () -> String?,
    private val model: String = DEFAULT_MODEL,
) : VoiceSynthesisProvider {
    override val providerId: String = "gemini-tts"
    override val supportedVoiceIds: Set<String> = PREBUILT_GEMINI_VOICES

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun synthesizeToWav(
        text: String,
        voiceId: String,
        languageCode: String,
        toneInstruction: String,
        outputFile: File,
    ): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val apiKey = apiKeyProvider()?.trim().orEmpty()
        if (apiKey.isBlank()) {
            throw VoiceSynthesisException(VoiceErrorKind.MISSING_KEY, "Gemini API key is not configured.")
        }
        if (voiceId !in supportedVoiceIds) {
            throw VoiceSynthesisException(
                VoiceErrorKind.VOICE_UNAVAILABLE,
                "Selected voice '$voiceId' is not available on $providerId (never silently substituting).",
            )
        }

        val styledPrompt = if (toneInstruction.isNotBlank()) {
            "Speak in $languageCode with style ($toneInstruction): $text"
        } else text

        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", styledPrompt) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseModalities", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("AUDIO")) })
                put("speechConfig", buildJsonObject {
                    put("voiceConfig", buildJsonObject {
                        put("prebuiltVoiceConfig", buildJsonObject {
                            put("voiceName", voiceId)
                        })
                    })
                })
            })
        }.toString()

        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
        val conn = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 429) throw VoiceSynthesisException(VoiceErrorKind.QUOTA_EXHAUSTED, "Gemini TTS free-tier rate limit reached.")
            if (code == 401 || code == 403) throw VoiceSynthesisException(VoiceErrorKind.MISSING_KEY, "Gemini API key rejected (HTTP $code).")
            if (code !in 200..299) throw VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "Gemini TTS failed (HTTP $code).")

            val root = json.parseToJsonElement(body).jsonObject
            val inlineData = extractInlineAudioData(root)
                ?: throw VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "Gemini TTS returned no audio payload.")
            val pcmBytes = Base64.decode(inlineData, Base64.DEFAULT)
            val sampleRate = 24_000
            writePcm16MonoAsWav(outputFile, pcmBytes, sampleRate)
            val durationMs = ((pcmBytes.size / 2L) * 1000L) / sampleRate
            sampleRate to durationMs.coerceAtLeast(100L)
        } catch (vse: VoiceSynthesisException) {
            throw vse
        } catch (timeout: java.net.SocketTimeoutException) {
            throw VoiceSynthesisException(VoiceErrorKind.TIMEOUT, "Gemini TTS request timed out.")
        } catch (io: java.io.IOException) {
            throw VoiceSynthesisException(VoiceErrorKind.NETWORK_ERROR, "Network unavailable for Gemini TTS.")
        } finally {
            conn.disconnect()
        }
    }

    private fun extractInlineAudioData(root: JsonObject): String? {
        val candidates = root["candidates"]?.jsonArray ?: return null
        val first = candidates.firstOrNull()?.jsonObject ?: return null
        val parts = first["content"]?.jsonObject?.get("parts")?.jsonArray ?: return null
        for (part in parts) {
            val inline = part.jsonObject["inlineData"]?.jsonObject ?: continue
            val data = inline["data"]?.jsonPrimitive?.content
            if (!data.isNullOrBlank()) return data
        }
        return null
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash-preview-tts"
        val PREBUILT_GEMINI_VOICES: Set<String> = setOf(
            "Zephyr", "Puck", "Charon", "Kore", "Fenrir", "Leda", "Orus", "Aoede",
            "Callirrhoe", "Autonoe", "Enceladus", "Iapetus", "Umbriel", "Algieba",
            "Despina", "Erinome", "Algenib", "Rasalgethi", "Laomedeia", "Achernar",
            "Alnilam", "Schedar", "Gacrux", "Pulcherrima", "Achird", "Zubenelgenubi",
            "Vindemiatrix", "Sadachbia", "Sadaltager", "Sulafat",
        )

        fun writePcm16MonoAsWav(file: File, pcm16Bytes: ByteArray, sampleRate: Int) {
            file.parentFile?.mkdirs()
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(36 + pcm16Bytes.size)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1) // PCM
                putShort(1) // mono
                putInt(sampleRate)
                putInt(sampleRate * 2)
                putShort(2)
                putShort(16)
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(pcm16Bytes.size)
            }.array()
            FileOutputStream(file).use { out ->
                out.write(header)
                out.write(pcm16Bytes)
            }
        }
    }
}


/**
 * Universal OpenAI-compatible TTS provider (`/v1/audio/speech`).
 * Works with OpenAI, Groq, OpenRouter, Kokoro/self-hosted, or any custom TTS API endpoint.
 */
class OpenAiCompatibleTtsProvider(
    private val endpointUrl: String,
    private val model: String,
    private val apiKeyProvider: () -> String?,
    override val providerId: String = "custom-tts",
) : VoiceSynthesisProvider {
    // Empty set signals that any voice ID supported by the custom API endpoint is accepted.
    override val supportedVoiceIds: Set<String> = emptySet()

    override suspend fun synthesizeToWav(
        text: String,
        voiceId: String,
        languageCode: String,
        toneInstruction: String,
        outputFile: File,
    ): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val cleanUrl = endpointUrl.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true) && !cleanUrl.startsWith("http://localhost", ignoreCase = true) && !cleanUrl.startsWith("http://127.0.0.1", ignoreCase = true)) {
            throw VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "Custom TTS endpoint must use HTTPS (or localhost).")
        }
        val apiKey = apiKeyProvider()?.trim().orEmpty()
        val isLocal = cleanUrl.startsWith("http://localhost", ignoreCase = true) || cleanUrl.startsWith("http://127.0.0.1", ignoreCase = true)
        if (!isLocal && apiKey.isBlank()) {
            throw VoiceSynthesisException(VoiceErrorKind.MISSING_KEY, "API key is required for custom TTS endpoint.")
        }

        val payload = buildJsonObject {
            put("model", model.trim().ifBlank { "tts-1" })
            put("input", text)
            put("voice", voiceId.trim().ifBlank { "alloy" })
            put("response_format", "wav")
            if (toneInstruction.isNotBlank()) put("instructions", toneInstruction)
        }.toString()

        val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code == 429) throw VoiceSynthesisException(VoiceErrorKind.QUOTA_EXHAUSTED, "Custom TTS rate limit reached (HTTP 429).")
            if (code == 401 || code == 403) throw VoiceSynthesisException(VoiceErrorKind.MISSING_KEY, "Custom TTS API key rejected (HTTP $code).")
            if (code !in 200..299) throw VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "Custom TTS failed (HTTP $code).")

            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size <= 44) throw VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "Custom TTS returned empty audio.")
            outputFile.parentFile?.mkdirs()
            outputFile.writeBytes(bytes)
            // Estimate duration from WAV byte rate when RIFF header is present, otherwise default 24kHz mono
            val sampleRate = if (bytes.size >= 28 && bytes.copyOfRange(0, 4).decodeToString() == "RIFF") {
                ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int.coerceIn(8_000, 96_000)
            } else 24_000
            val byteRate = if (bytes.size >= 32 && bytes.copyOfRange(0, 4).decodeToString() == "RIFF") {
                ByteBuffer.wrap(bytes, 28, 4).order(ByteOrder.LITTLE_ENDIAN).int.coerceAtLeast(16_000)
            } else sampleRate * 2
            val durationMs = (((bytes.size - 44).coerceAtLeast(1).toLong()) * 1000L) / byteRate
            sampleRate to durationMs.coerceAtLeast(150L)
        } catch (vse: VoiceSynthesisException) {
            throw vse
        } catch (_: java.net.SocketTimeoutException) {
            throw VoiceSynthesisException(VoiceErrorKind.TIMEOUT, "Custom TTS request timed out.")
        } catch (_: java.io.IOException) {
            throw VoiceSynthesisException(VoiceErrorKind.NETWORK_ERROR, "Network unavailable for custom TTS.")
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Stage 3 — Voice Production Manager.
 * Enforces SHA-256 caching, cloning consent checks, strict no-silent-speaker-substitution,
 * and segment-level retakes.
 */
class VoiceProductionManager(
    private val cacheDir: File,
    private val providers: Map<String, VoiceSynthesisProvider>,
) {
    init {
        cacheDir.mkdirs()
    }

    suspend fun generateSegmentAudio(
        document: NarrationScriptDocument,
        segment: NarrationSegment,
        forceRegenerate: Boolean = false,
    ): Result<VoiceSynthesisResult> = runCatching {
        val speaker = document.speakers.firstOrNull { it.id == segment.speakerId }
            ?: throw VoiceSynthesisException(VoiceErrorKind.VOICE_UNAVAILABLE, "Speaker '${segment.speakerId}' not found.")
        if (speaker.isClonedVoice && !speaker.consentVerifiedForCloning) {
            throw VoiceSynthesisException(
                VoiceErrorKind.CONSENT_REQUIRED,
                "Voice cloning for '${speaker.displayName}' requires explicit verified speaker consent.",
            )
        }
        val provider = providers[speaker.providerId]
            ?: throw VoiceSynthesisException(
                VoiceErrorKind.VOICE_UNAVAILABLE,
                "Provider '${speaker.providerId}' for speaker '${speaker.displayName}' is unavailable (no silent fallback).",
            )
        if (provider.supportedVoiceIds.isNotEmpty() && speaker.voiceId !in provider.supportedVoiceIds) {
            throw VoiceSynthesisException(
                VoiceErrorKind.VOICE_UNAVAILABLE,
                "Voice '${speaker.voiceId}' is unavailable on '${provider.providerId}'.",
            )
        }

        val resolvedText = document.pronunciationDictionary.applyTo(segment.text)
        val cacheKey = sha256Hex("${speaker.providerId}|${speaker.voiceId}|${segment.languageCode}|${segment.toneInstruction}|$resolvedText")
        val cachedFile = File(cacheDir, "${segment.id}_${cacheKey.take(12)}.wav")
        if (!forceRegenerate && cachedFile.isFile && cachedFile.length() > 44L) {
            val estMs = segment.audioDurationMs.coerceAtLeast(250L)
            return@runCatching VoiceSynthesisResult(
                segmentId = segment.id,
                speakerId = speaker.id,
                voiceId = speaker.voiceId,
                audioFile = cachedFile,
                durationMs = estMs,
                sampleRate = 24_000,
                fromCache = true,
                providerId = provider.providerId,
            )
        }

        val (sr, durMs) = provider.synthesizeToWav(
            text = resolvedText,
            voiceId = speaker.voiceId,
            languageCode = segment.languageCode,
            toneInstruction = segment.toneInstruction,
            outputFile = cachedFile,
        )
        VoiceSynthesisResult(
            segmentId = segment.id,
            speakerId = speaker.id,
            voiceId = speaker.voiceId,
            audioFile = cachedFile,
            durationMs = durMs,
            sampleRate = sr,
            fromCache = false,
            providerId = provider.providerId,
        )
    }

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
