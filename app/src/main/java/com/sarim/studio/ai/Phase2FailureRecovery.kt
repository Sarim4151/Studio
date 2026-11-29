package com.sarim.studio.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class FailureDisposition {
    RETRYABLE,
    PERMANENT,
}

data class ClassifiedFailure(
    val disposition: FailureDisposition,
    val reason: String,
    val httpStatus: Int? = null,
) {
    val isRetryable: Boolean get() = disposition == FailureDisposition.RETRYABLE
}

/**
 * Distinguishes transient, retryable failures (timeouts, temporary network errors, HTTP 429/5xx)
 * from permanent contract, auth, validation, or device-constraint failures.
 */
object Phase2FailureClassifier {
    private val httpStatusRegex = Regex("""HTTP\s+(\d{3})""", RegexOption.IGNORE_CASE)
    private val permanentHints = listOf(
        "must use https",
        "untrusted",
        "exceeded the size limit",
        "failed validation",
        "choose a valid",
        ".litertlm",
        "3 gb",
        "not found",
        "must be approved",
        "no app tool is registered",
        "already executed",
        "already succeeded",
        "embedded credentials",
        "secret query",
        "outside supported limits",
        "cannot be marked",
    )
    private val retryableHints = listOf(
        "timeout",
        "timed out",
        "temporarily unavailable",
        "rate limit",
        "try again",
        "connection reset",
        "broken pipe",
        "service unavailable",
        "gateway timeout",
    )

    fun classify(error: Throwable): ClassifiedFailure {
        val message = error.message?.trim().orEmpty()
        val lower = message.lowercase()
        val httpStatus = httpStatusRegex.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (httpStatus != null) {
            return when (httpStatus) {
                408, 429, in 500..599 -> ClassifiedFailure(
                    disposition = FailureDisposition.RETRYABLE,
                    reason = "Transient HTTP $httpStatus response",
                    httpStatus = httpStatus,
                )
                else -> ClassifiedFailure(
                    disposition = FailureDisposition.PERMANENT,
                    reason = "Non-retryable HTTP $httpStatus response",
                    httpStatus = httpStatus,
                )
            }
        }
        if (error is IllegalArgumentException || error is SerializationException || error is SecurityException) {
            return ClassifiedFailure(
                disposition = FailureDisposition.PERMANENT,
                reason = message.ifBlank { error.javaClass.simpleName },
            )
        }
        if (permanentHints.any { lower.contains(it) }) {
            return ClassifiedFailure(
                disposition = FailureDisposition.PERMANENT,
                reason = message.ifBlank { error.javaClass.simpleName },
            )
        }
        if (error is SocketTimeoutException ||
            error is InterruptedIOException ||
            error is ConnectException ||
            error is UnknownHostException ||
            error is IOException
        ) {
            return ClassifiedFailure(
                disposition = FailureDisposition.RETRYABLE,
                reason = message.ifBlank { error.javaClass.simpleName },
            )
        }
        if (retryableHints.any { lower.contains(it) }) {
            return ClassifiedFailure(
                disposition = FailureDisposition.RETRYABLE,
                reason = message.ifBlank { error.javaClass.simpleName },
            )
        }
        return ClassifiedFailure(
            disposition = FailureDisposition.PERMANENT,
            reason = message.ifBlank { error.javaClass.simpleName },
        )
    }
}

/** Bounded retry policy with hard caps to prevent infinite retry loops. */
data class BoundedRetryPolicy(
    val maxAttempts: Int = 3,
    val initialDelayMs: Long = 200L,
    val maxDelayMs: Long = 2_000L,
    val backoffMultiplier: Double = 2.0,
) {
    init {
        require(maxAttempts in 1..5) { "maxAttempts must be between 1 and 5" }
        require(initialDelayMs in 0L..10_000L) { "initialDelayMs must be between 0 and 10,000 ms" }
        require(maxDelayMs in initialDelayMs..30_000L) { "maxDelayMs must be >= initialDelayMs and <= 30,000 ms" }
        require(backoffMultiplier.isFinite() && backoffMultiplier >= 1.0 && backoffMultiplier <= 4.0) {
            "backoffMultiplier must be between 1.0 and 4.0"
        }
    }

    fun delayForRetry(completedAttempt: Int): Long {
        if (initialDelayMs == 0L || completedAttempt <= 0) return 0L
        var current = initialDelayMs.toDouble()
        repeat((completedAttempt - 1).coerceAtMost(8)) {
            current *= backoffMultiplier
        }
        return current.toLong().coerceIn(0L, maxDelayMs)
    }
}

data class RetryOutcome<T>(
    val value: T?,
    val attempts: Int,
    val lastError: Throwable?,
    val classification: ClassifiedFailure?,
) {
    val succeeded: Boolean get() = lastError == null && value != null
}

/** Executes a suspendable Phase 2 operation with bounded retries on retryable failures only. */
object Phase2RetryExecutor {
    suspend fun <T> execute(
        policy: BoundedRetryPolicy = BoundedRetryPolicy(),
        delayFn: suspend (Long) -> Unit = { delay(it) },
        block: suspend (attempt: Int) -> T,
    ): RetryOutcome<T> {
        var lastError: Throwable? = null
        var lastClassification: ClassifiedFailure? = null
        for (attempt in 1..policy.maxAttempts) {
            try {
                val result = block(attempt)
                return RetryOutcome(
                    value = result,
                    attempts = attempt,
                    lastError = null,
                    classification = null,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (error is Error) throw error
                val classification = Phase2FailureClassifier.classify(error)
                lastError = error
                lastClassification = classification
                if (!classification.isRetryable || attempt >= policy.maxAttempts) {
                    return RetryOutcome(
                        value = null,
                        attempts = attempt,
                        lastError = error,
                        classification = classification,
                    )
                }
                val waitMs = policy.delayForRetry(attempt)
                if (waitMs > 0L) delayFn(waitMs)
            }
        }
        return RetryOutcome(
            value = null,
            attempts = policy.maxAttempts,
            lastError = lastError,
            classification = lastClassification,
        )
    }
}
