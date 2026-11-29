package com.sarim.studio.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class Phase2FailureRecoveryTest {
    @Test
    fun classifiesTransientNetworkAndRateLimitFailuresAsRetryable() {
        assertEquals(FailureDisposition.RETRYABLE, Phase2FailureClassifier.classify(SocketTimeoutException("Read timed out")).disposition)
        assertEquals(FailureDisposition.RETRYABLE, Phase2FailureClassifier.classify(IOException("Connection reset")).disposition)
        assertEquals(FailureDisposition.RETRYABLE, Phase2FailureClassifier.classify(IllegalStateException("Director provider returned HTTP 429")).disposition)
        assertEquals(FailureDisposition.RETRYABLE, Phase2FailureClassifier.classify(IllegalStateException("Research provider returned HTTP 503")).disposition)
    }

    @Test
    fun classifiesAuthValidationAndContractFailuresAsPermanent() {
        assertEquals(FailureDisposition.PERMANENT, Phase2FailureClassifier.classify(IllegalStateException("Director provider returned HTTP 401")).disposition)
        assertEquals(FailureDisposition.PERMANENT, Phase2FailureClassifier.classify(IllegalStateException("Director provider returned HTTP 400")).disposition)
        assertEquals(FailureDisposition.PERMANENT, Phase2FailureClassifier.classify(IllegalArgumentException("Director draft failed validation")).disposition)
        assertEquals(FailureDisposition.PERMANENT, Phase2FailureClassifier.classify(SerializationException("Malformed JSON")).disposition)
        assertEquals(FailureDisposition.PERMANENT, Phase2FailureClassifier.classify(IllegalArgumentException("Local Director needs about 3 GB")).disposition)
    }

    @Test
    fun retriesTransientFailuresUpToBoundedLimitAndSucceeds() = runBlocking {
        var calls = 0
        val delays = mutableListOf<Long>()
        val outcome = Phase2RetryExecutor.execute(
            policy = BoundedRetryPolicy(maxAttempts = 3, initialDelayMs = 100L, maxDelayMs = 500L),
            delayFn = { delays += it },
        ) {
            calls++
            if (calls < 3) throw SocketTimeoutException("Temporary timeout")
            "ok"
        }
        assertTrue(outcome.succeeded)
        assertEquals("ok", outcome.value)
        assertEquals(3, outcome.attempts)
        assertEquals(listOf(100L, 200L), delays)
    }

    @Test
    fun stopsImmediatelyOnPermanentFailureWithoutRetrying() = runBlocking {
        var calls = 0
        val delays = mutableListOf<Long>()
        val outcome = Phase2RetryExecutor.execute(
            policy = BoundedRetryPolicy(maxAttempts = 4, initialDelayMs = 100L),
            delayFn = { delays += it },
        ) {
            calls++
            throw IllegalStateException("Director provider returned HTTP 401")
        }
        assertFalse(outcome.succeeded)
        assertNull(outcome.value)
        assertEquals(1, calls)
        assertEquals(1, outcome.attempts)
        assertTrue(delays.isEmpty())
        assertEquals(FailureDisposition.PERMANENT, outcome.classification?.disposition)
    }

    @Test
    fun boundsRetryableFailuresToPreventInfiniteLoops() = runBlocking {
        var calls = 0
        val outcome = Phase2RetryExecutor.execute(
            policy = BoundedRetryPolicy(maxAttempts = 3, initialDelayMs = 50L),
            delayFn = {},
        ) {
            calls++
            throw SocketTimeoutException("Persistent outage")
        }
        assertFalse(outcome.succeeded)
        assertEquals(3, calls)
        assertEquals(3, outcome.attempts)
        assertNotNull(outcome.lastError)
        assertEquals(FailureDisposition.RETRYABLE, outcome.classification?.disposition)
    }

    @Test
    fun rethrowsCancellationExceptionImmediately() = runBlocking {
        var calls = 0
        try {
            Phase2RetryExecutor.execute(
                policy = BoundedRetryPolicy(maxAttempts = 3, initialDelayMs = 10L),
                delayFn = {},
            ) {
                calls++
                throw CancellationException("Cancelled by user")
            }
            throw AssertionError("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            assertEquals(1, calls)
        }
    }

    @Test
    fun researchDiscoveryDistinguishesPartialEmptyAndFailedProviderOutcomes() = runBlocking {
        val validSource = ResearchSource(
            title = "Quantum decoherence",
            sourceUrl = "https://en.wikipedia.org/?curid=42",
            provider = "Wikipedia",
            snippet = "Decoherence explains loss of quantum coherence.",
        )

        var flakyCalls = 0
        val partial = ResearchRepository.searchWithDiagnostics(
            topic = "Quantum decoherence",
            retryPolicy = BoundedRetryPolicy(maxAttempts = 2, initialDelayMs = 0L),
            delayFn = {},
            providers = listOf(
                "Wikipedia" to {
                    flakyCalls++
                    if (flakyCalls == 1) throw SocketTimeoutException("Transient timeout")
                    listOf(validSource)
                },
                "OpenAlex" to { throw IllegalStateException("Research provider returned HTTP 503") },
            ),
        )
        assertEquals(ResearchRepository.DiscoveryStatus.PARTIAL, partial.status)
        assertEquals(1, partial.sources.size)
        assertEquals(2, flakyCalls)
        assertTrue(partial.failedProviders.contains("OpenAlex"))

        val failed = ResearchRepository.searchWithDiagnostics(
            topic = "Quantum decoherence",
            retryPolicy = BoundedRetryPolicy(maxAttempts = 2, initialDelayMs = 0L),
            delayFn = {},
            providers = listOf(
                "Wikipedia" to { throw SocketTimeoutException("Offline") },
                "OpenAlex" to { throw IllegalStateException("Research provider returned HTTP 503") },
            ),
        )
        assertEquals(ResearchRepository.DiscoveryStatus.FAILED, failed.status)
        assertTrue(failed.sources.isEmpty())
        assertEquals(2, failed.failedProviders.size)

        val empty = ResearchRepository.searchWithDiagnostics(
            topic = "Quantum decoherence",
            retryPolicy = BoundedRetryPolicy(maxAttempts = 2, initialDelayMs = 0L),
            delayFn = {},
            providers = listOf(
                "Wikipedia" to { emptyList() },
            ),
        )
        assertEquals(ResearchRepository.DiscoveryStatus.EMPTY, empty.status)
        assertTrue(empty.sources.isEmpty())
        assertTrue(empty.warnings.any { it.contains("no usable source leads", ignoreCase = true) })
    }
}
