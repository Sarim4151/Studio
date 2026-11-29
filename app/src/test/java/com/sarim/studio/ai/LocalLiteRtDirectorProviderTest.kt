package com.sarim.studio.ai

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.SocketTimeoutException

class LocalLiteRtDirectorProviderTest {
    private suspend fun withDummyModel(block: suspend (File, File) -> Unit) {
        val model = File.createTempFile("director-model", ".litertlm")
        val cache = File(System.getProperty("java.io.tmpdir"), "studio-litert-cache")
        try {
            model.writeBytes(ByteArray(16 * 1024 * 1024))
            block(model, cache)
        } finally {
            model.delete()
        }
    }

    @Test
    fun rejectsMissingModelBeforeInitializingNativeEngine() = runBlocking {
        val missing = File(System.getProperty("java.io.tmpdir"), "missing-director-model.litertlm")
        val provider = LocalLiteRtDirectorProvider(
            modelFile = missing,
            cacheDirectory = File(System.getProperty("java.io.tmpdir"), "studio-litert-cache"),
        )
        try {
            provider.createPlan(ProductionBrief(topic = "Test topic"))
            throw AssertionError("Expected missing local model to be rejected")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("Choose a valid"))
        }
    }

    @Test
    fun rejectsLocalInferenceWhenAvailableMemoryIsBelowSafetyThreshold() = runBlocking {
        withDummyModel { model, cache ->
            val provider = LocalLiteRtDirectorProvider(
                modelFile = model,
                cacheDirectory = cache,
                availableMemoryBytes = { 2L * 1024L * 1024L * 1024L },
            )
            try {
                provider.createPlan(ProductionBrief(topic = "Test topic"))
                throw AssertionError("Expected low-memory inference to be rejected")
            } catch (error: IllegalArgumentException) {
                assertTrue(error.message.orEmpty().contains("3 GB"))
            }
        }
    }

    @Test
    fun rejectsWrongModelExtensionBeforeInitializingNativeEngine() = runBlocking {
        val wrong = File.createTempFile("director-model", ".bin")
        try {
            wrong.writeBytes(ByteArray(16 * 1024 * 1024))
            val provider = LocalLiteRtDirectorProvider(
                modelFile = wrong,
                cacheDirectory = File(System.getProperty("java.io.tmpdir"), "studio-litert-cache"),
            )
            try {
                provider.createPlan(ProductionBrief(topic = "Test topic"))
                throw AssertionError("Expected unsupported extension to be rejected")
            } catch (error: IllegalArgumentException) {
                assertTrue(error.message.orEmpty().contains(".litertlm"))
            }
        } finally {
            wrong.delete()
        }
    }

    @Test
    fun blocksLocalInferenceWhenDeviceThermalStatusIsSevereAndMarksRetryable() = runBlocking {
        withDummyModel { model, cache ->
            val provider = LocalLiteRtDirectorProvider.createForTesting(
                modelFile = model,
                cacheDirectory = cache,
                availableMemoryBytes = { 4L * 1024L * 1024L * 1024L },
                thermalStatusProvider = { LocalLiteRtDirectorProvider.THERMAL_STATUS_SEVERE },
                runner = { error("Should not run engine while thermally throttled") },
            )
            try {
                provider.createPlan(ProductionBrief(topic = "Test topic"))
                throw AssertionError("Expected severe thermal status to block inference")
            } catch (error: IllegalStateException) {
                assertTrue(error.message.orEmpty().contains("temperature", ignoreCase = true))
                assertEquals(FailureDisposition.RETRYABLE, Phase2FailureClassifier.classify(error).disposition)
            }
        }
    }

    @Test
    fun extractsDirectorPlanFromThinkBlockAndProseWrappedSmallModelOutput() = runBlocking {
        val brief = ProductionBrief(topic = "Quantum tunneling", targetDurationSeconds = 30)
        val expected = DirectorPlan(
            brief = brief,
            script = ProductionScript(
                title = "Quantum Tunneling",
                logline = "How particles cross barriers",
                narration = listOf(ScriptBeat(id = "b1", narrationText = "Particles behave like waves.", estimatedStartSeconds = 0f, estimatedDurationSeconds = 5f)),
                estimatedDurationSeconds = 30,
            ),
        )
        val planJson = Json { encodeDefaults = true }.encodeToString(DirectorPlan.serializer(), expected)
        val messyOutput = """
            <think>Let me plan the documentary carefully.</think>
            Here is the structured JSON plan you requested:
            ```json
            $planJson
            ```
            Hope this helps!
        """.trimIndent()

        var capturedPrompt = ""
        withDummyModel { model, cache ->
            val provider = LocalLiteRtDirectorProvider.createForTesting(
                modelFile = model,
                cacheDirectory = cache,
                availableMemoryBytes = { 4L * 1024L * 1024L * 1024L },
                runner = { prompt ->
                    capturedPrompt = prompt
                    messyOutput
                },
            )
            val context = ResearchContext(
                sources = listOf(
                    ResearchSource(
                        title = "Quantum tunnelling",
                        sourceUrl = "https://en.wikipedia.org/?curid=555",
                        provider = "Wikipedia",
                        excerpt = "Quantum tunnelling is the quantum mechanical phenomenon where a wavefunction can propagate through a potential barrier.",
                    ),
                ),
                status = ResearchRepository.DiscoveryStatus.SUCCESS,
            )
            val parsed = provider.createPlan(brief, context)
            assertEquals("Quantum Tunneling", parsed.script?.title)
            assertTrue(capturedPrompt.contains("RESEARCH CONTEXT (SUCCESS)"))
            assertTrue(capturedPrompt.contains("https://en.wikipedia.org/?curid=555"))
        }
    }

    @Test
    fun timesOutStalledLocalInferenceAsRetryableSocketTimeout() = runBlocking {
        withDummyModel { model, cache ->
            val provider = LocalLiteRtDirectorProvider.createForTesting(
                modelFile = model,
                cacheDirectory = cache,
                availableMemoryBytes = { 4L * 1024L * 1024L * 1024L },
                inferenceTimeoutMs = 5_000L,
                runner = {
                    delay(10_000L)
                    "{}"
                },
            )
            try {
                provider.createPlan(ProductionBrief(topic = "Timeout test"))
                throw AssertionError("Expected stalled inference to time out")
            } catch (timeout: SocketTimeoutException) {
                assertTrue(timeout.message.orEmpty().contains("timed out"))
                assertEquals(FailureDisposition.RETRYABLE, Phase2FailureClassifier.classify(timeout).disposition)
            }
        }
    }
}
