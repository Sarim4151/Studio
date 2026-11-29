package com.sarim.studio.ai

import com.sarim.studio.data.AssetApiKeyStore
import com.sarim.studio.data.SecureKeyVault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL

enum class GeminiKeyTestStatus {
    VALID,
    MISSING_KEY,
    INVALID_KEY,
    QUOTA_EXHAUSTED,
    NETWORK_ERROR,
    TIMEOUT,
    PROVIDER_ERROR,
}

data class GeminiKeyTestResult(
    val status: GeminiKeyTestStatus,
    val message: String,
    val httpStatus: Int? = null,
) {
    val isSuccess: Boolean get() = status == GeminiKeyTestStatus.VALID
}

/**
 * Primary Gemini API configuration and credential manager.
 *
 * Keys are stored encrypted on-device via [SecureKeyVault] (Android Keystore AES-256-GCM in production),
 * masked in UI, never logged or exported in project files, and sanitized out of all error messages.
 */
class GeminiKeyManager(
    private val vault: SecureKeyVault,
    private val transport: DirectorHttpTransport = GeminiTestHttpTransport,
) {
    fun saveKey(rawKey: String) {
        val trimmed = rawKey.trim()
        require(trimmed.length in 8..512) { "API key must be between 8 and 512 characters" }
        require(trimmed.none { Character.isISOControl(it) || Character.isWhitespace(it) }) {
            "API key must not contain spaces or control characters"
        }
        vault.put(PROVIDER_KEY_NAME, trimmed)
    }

    fun replaceKey(newKey: String) = saveKey(newKey)

    fun removeKey() = vault.remove(PROVIDER_KEY_NAME)

    fun getKey(): String? = vault.get(PROVIDER_KEY_NAME)?.trim()?.takeIf { it.isNotEmpty() }

    fun isConfigured(): Boolean = vault.hasKey(PROVIDER_KEY_NAME)

    fun maskedKey(): String = AssetApiKeyStore.maskKey(getKey())

    /**
     * Builds a configurable director provider using the stored Gemini key (or an explicit session override).
     * Returns null when the remote provider requires a key that is missing.
     */
    fun createDirectorProvider(
        endpoint: String = DEFAULT_GEMINI_ENDPOINT,
        model: String = DEFAULT_GEMINI_MODEL,
        overrideApiKey: String? = null,
    ): OpenAiCompatibleDirectorProvider? {
        val effectiveKey = overrideApiKey?.trim()?.takeIf { it.isNotEmpty() } ?: getKey()
        val isLocalhost = runCatching {
            val uri = URI(endpoint)
            uri.scheme.equals("http", true) && uri.host.equals("localhost", true)
        }.getOrDefault(false)
        if (!isLocalhost && effectiveKey.isNullOrBlank()) return null
        return OpenAiCompatibleDirectorProvider(
            endpoint = endpoint.trim(),
            model = model.trim(),
            apiKey = effectiveKey,
            transport = transport,
        )
    }

    /** Verifies whether the stored (or candidate) Gemini API key works against the configured endpoint. */
    suspend fun testKey(
        candidateKey: String? = null,
        endpoint: String = DEFAULT_GEMINI_ENDPOINT,
        model: String = DEFAULT_GEMINI_MODEL,
    ): GeminiKeyTestResult = withContext(Dispatchers.IO) {
        val key = candidateKey?.trim()?.takeIf { it.isNotEmpty() } ?: getKey()
        if (key.isNullOrBlank()) {
            return@withContext GeminiKeyTestResult(
                status = GeminiKeyTestStatus.MISSING_KEY,
                message = "No Gemini API key is configured. Enter your Google AI Studio API key first.",
            )
        }
        val uri = runCatching { URI(endpoint.trim()) }.getOrNull()
        val validEndpoint = uri != null &&
            uri.scheme.equals("https", true) &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo == null &&
            uri.fragment == null
        if (!validEndpoint) {
            return@withContext GeminiKeyTestResult(
                status = GeminiKeyTestStatus.PROVIDER_ERROR,
                message = "Endpoint must be a valid HTTPS URL without embedded credentials.",
            )
        }
        val cleanModel = model.trim().ifBlank { DEFAULT_GEMINI_MODEL }
        val payload = buildJsonObject {
            put("model", cleanModel)
            put("max_tokens", 8)
            put("temperature", 0.0)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "Reply with OK.")
                })
            })
        }.toString()
        val headers = mapOf(
            "Content-Type" to "application/json",
            "Accept" to "application/json",
            "Authorization" to "Bearer $key",
        )
        try {
            val response = transport.post(endpoint.trim(), headers, payload)
            if (response.isBlank()) {
                GeminiKeyTestResult(
                    status = GeminiKeyTestStatus.PROVIDER_ERROR,
                    message = "Gemini endpoint returned an empty response.",
                )
            } else {
                GeminiKeyTestResult(
                    status = GeminiKeyTestStatus.VALID,
                    message = "Gemini API key verified with $cleanModel.",
                    httpStatus = 200,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (timeout: SocketTimeoutException) {
            GeminiKeyTestResult(
                status = GeminiKeyTestStatus.TIMEOUT,
                message = "Connection to Gemini timed out. Check your network and try again.",
            )
        } catch (timeout: InterruptedIOException) {
            GeminiKeyTestResult(
                status = GeminiKeyTestStatus.TIMEOUT,
                message = "Connection to Gemini timed out. Check your network and try again.",
            )
        } catch (network: IOException) {
            GeminiKeyTestResult(
                status = GeminiKeyTestStatus.NETWORK_ERROR,
                message = "Could not reach Gemini API. Check your internet connection.",
            )
        } catch (error: Exception) {
            val rawMessage = redactKey(error.message.orEmpty(), key)
            val httpCode = Regex("""HTTP\s+(\d{3})""", RegexOption.IGNORE_CASE)
                .find(rawMessage)?.groupValues?.getOrNull(1)?.toIntOrNull()
            when (httpCode) {
                401, 403 -> GeminiKeyTestResult(
                    status = GeminiKeyTestStatus.INVALID_KEY,
                    message = "Gemini API key was rejected (HTTP $httpCode). Check or replace your key.",
                    httpStatus = httpCode,
                )
                429 -> GeminiKeyTestResult(
                    status = GeminiKeyTestStatus.QUOTA_EXHAUSTED,
                    message = "Gemini API quota or rate limit reached (HTTP 429). Wait a moment or check your Google AI Studio quota.",
                    httpStatus = httpCode,
                )
                else -> GeminiKeyTestResult(
                    status = GeminiKeyTestStatus.PROVIDER_ERROR,
                    message = rawMessage.ifBlank { "Gemini API test failed (${error.javaClass.simpleName})." }.take(240),
                    httpStatus = httpCode,
                )
            }
        }
    }

    companion object {
        const val PROVIDER_KEY_NAME = "Gemini"
        const val DEFAULT_GEMINI_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"

        internal fun redactKey(message: String, secret: String): String {
            if (secret.isBlank() || message.isBlank()) return message
            return message.replace(secret, "[REDACTED]")
        }
    }
}

private object GeminiTestHttpTransport : DirectorHttpTransport {
    override suspend fun post(endpoint: String, headers: Map<String, String>, body: String): String {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.instanceFollowRedirects = false
        connection.requestMethod = "POST"
        connection.doOutput = true
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        try {
            connection.outputStream.use { output ->
                output.write(body.toByteArray(Charsets.UTF_8))
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { input ->
                val output = StringBuilder()
                val reader = input.bufferedReader()
                val buffer = CharArray(4096)
                var total = 0
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 256_000) { "Provider test response exceeded the size limit" }
                    output.append(buffer, 0, count)
                }
                output.toString()
            }.orEmpty()
            check(status in 200..299) { "Gemini provider returned HTTP $status" }
            return response
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            connection.disconnect()
        }
    }
}
