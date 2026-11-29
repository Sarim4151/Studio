package com.sarim.studio.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

class AssetHttpException(
    val httpStatus: Int?,
    val retryAfterMs: Long? = null,
    override val message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {
    val isRetryable: Boolean
        get() = httpStatus == null || httpStatus == 408 || httpStatus == 429 || httpStatus in 500..599
}

data class BoundedAssetRetryPolicy(
    val maxAttempts: Int = 3,
    val initialDelayMs: Long = 300L,
    val maxDelayMs: Long = 4_000L,
    val maxRetryAfterMs: Long = 10_000L,
    val jitterFraction: Double = 0.2,
) {
    init {
        require(maxAttempts in 1..5)
        require(initialDelayMs in 0L..10_000L)
        require(maxDelayMs in initialDelayMs..30_000L)
        require(maxRetryAfterMs in 0L..30_000L)
        require(jitterFraction in 0.0..0.5)
    }

    fun computeDelayMs(
        completedAttempt: Int,
        retryAfterMs: Long? = null,
        jitterSample: Double = Random.nextDouble(-1.0, 1.0),
    ): Long {
        if (retryAfterMs != null && retryAfterMs > 0L) {
            return retryAfterMs.coerceAtMost(maxRetryAfterMs)
        }
        if (initialDelayMs == 0L || completedAttempt <= 0) return 0L
        var base = initialDelayMs.toDouble()
        repeat((completedAttempt - 1).coerceAtMost(6)) { base *= 2.0 }
        val capped = base.coerceAtMost(maxDelayMs.toDouble())
        val jitter = capped * jitterFraction * jitterSample.coerceIn(-1.0, 1.0)
        return (capped + jitter).toLong().coerceIn(0L, maxDelayMs)
    }
}

/**
 * Shared HTTPS client for asset providers with compliant User-Agent, bounded response sizes,
 * Retry-After support, exponential backoff with jitter, and strict retry caps.
 */
object AssetHttpClient {
    const val DEFAULT_USER_AGENT =
        "StudioAndroid/0.1 (+https://github.com/Sarim4151/Studio; open-media asset discovery)"
    const val MAX_JSON_BYTES = 2_000_000
    private val secretQueryRegex = Regex("(?i)([?&;](?:key|api[_-]?key|apikey|token|access[_-]?token|secret|password)=)[^&;#\\s]+")

    /** Redacts sensitive query parameter values (e.g., Pixabay key or Freesound token) from diagnostics. */
    fun redactQuerySecrets(message: String): String =
        if (message.isBlank()) message else secretQueryRegex.replace(message, "$1[REDACTED]")

    private val json = Json { ignoreUnknownKeys = true }

    /** Parses integer seconds or IMF-fixdate Retry-After headers into bounded milliseconds. */
    fun parseRetryAfterMs(headerValue: String?, nowMs: Long = System.currentTimeMillis()): Long? {
        val trimmed = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        trimmed.toLongOrNull()?.let { seconds ->
            return (seconds.coerceAtLeast(0L) * 1_000L)
        }
        val parsedDate = runCatching {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }.parse(trimmed)?.time
        }.getOrNull() ?: return null
        return (parsedDate - nowMs).coerceAtLeast(0L)
    }

    suspend fun <T> executeWithBackoff(
        policy: BoundedAssetRetryPolicy = BoundedAssetRetryPolicy(),
        delayFn: suspend (Long) -> Unit = { delay(it) },
        jitterFn: () -> Double = { Random.nextDouble(-1.0, 1.0) },
        block: suspend (attempt: Int) -> T,
    ): T {
        var lastError: Throwable? = null
        for (attempt in 1..policy.maxAttempts) {
            try {
                return block(attempt)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AssetHttpException) {
                lastError = error
                if (!error.isRetryable || attempt >= policy.maxAttempts) throw error
                val waitMs = policy.computeDelayMs(attempt, error.retryAfterMs, jitterFn())
                if (waitMs > 0L) delayFn(waitMs)
            } catch (error: SocketTimeoutException) {
                lastError = error
                if (attempt >= policy.maxAttempts) throw error
                val waitMs = policy.computeDelayMs(attempt, null, jitterFn())
                if (waitMs > 0L) delayFn(waitMs)
            } catch (error: InterruptedIOException) {
                lastError = error
                if (attempt >= policy.maxAttempts) throw error
                val waitMs = policy.computeDelayMs(attempt, null, jitterFn())
                if (waitMs > 0L) delayFn(waitMs)
            } catch (error: IOException) {
                lastError = error
                if (attempt >= policy.maxAttempts) throw error
                val waitMs = policy.computeDelayMs(attempt, null, jitterFn())
                if (waitMs > 0L) delayFn(waitMs)
            }
        }
        throw lastError ?: IOException("Asset HTTP request failed")
    }

    suspend fun getJsonElement(
        url: String,
        userAgent: String = DEFAULT_USER_AGENT,
        headers: Map<String, String> = emptyMap(),
        retryPolicy: BoundedAssetRetryPolicy = BoundedAssetRetryPolicy(),
        delayFn: suspend (Long) -> Unit = { delay(it) },
    ): JsonElement = withContext(Dispatchers.IO) {
        executeWithBackoff(policy = retryPolicy, delayFn = delayFn) {
            val targetUrl = try {
                URL(url).also { AssetRemoteUrlPolicy.validate(it) }
            } catch (error: Exception) {
                throw IllegalArgumentException(redactQuerySecrets(error.message ?: "Invalid asset URL"))
            }
            val connection = targetUrl.openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 12_000
                connection.readTimeout = 20_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", userAgent)
                connection.setRequestProperty("Accept", "application/json")
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                val code = connection.responseCode
                if (code !in 200..299) {
                    val retryAfter = parseRetryAfterMs(connection.getHeaderField("Retry-After"))
                    throw AssetHttpException(
                        httpStatus = code,
                        retryAfterMs = retryAfter,
                        message = "Asset provider returned HTTP $code",
                    )
                }
                val body = connection.inputStream.bufferedReader().use { reader ->
                    val output = StringBuilder()
                    val buffer = CharArray(8192)
                    var total = 0
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_JSON_BYTES) { "Asset provider response exceeded size limit" }
                        output.append(buffer, 0, count)
                    }
                    output.toString()
                }
                json.parseToJsonElement(body)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (http: AssetHttpException) {
                throw AssetHttpException(http.httpStatus, http.retryAfterMs, redactQuerySecrets(http.message), http.cause)
            } catch (io: IOException) {
                throw IOException(redactQuerySecrets(io.message ?: io.javaClass.simpleName))
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun getJsonObject(
        url: String,
        userAgent: String = DEFAULT_USER_AGENT,
        headers: Map<String, String> = emptyMap(),
        retryPolicy: BoundedAssetRetryPolicy = BoundedAssetRetryPolicy(),
    ): JsonObject = (getJsonElement(url, userAgent, headers, retryPolicy) as? JsonObject)
        ?: throw AssetHttpException(null, null, "Asset provider did not return a JSON object")

    suspend fun getJsonArray(
        url: String,
        userAgent: String = DEFAULT_USER_AGENT,
        headers: Map<String, String> = emptyMap(),
        retryPolicy: BoundedAssetRetryPolicy = BoundedAssetRetryPolicy(),
    ): JsonArray = (getJsonElement(url, userAgent, headers, retryPolicy) as? JsonArray)
        ?: throw AssetHttpException(null, null, "Asset provider did not return a JSON array")
}
