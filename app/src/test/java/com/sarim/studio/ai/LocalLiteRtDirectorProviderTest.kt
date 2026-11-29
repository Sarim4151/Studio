package com.sarim.studio.ai

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLiteRtDirectorProviderTest {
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
        val model = File.createTempFile("director-model", ".litertlm")
        try {
            model.writeBytes(ByteArray(16 * 1024 * 1024))
            val provider = LocalLiteRtDirectorProvider(
                modelFile = model,
                cacheDirectory = File(System.getProperty("java.io.tmpdir"), "studio-litert-cache"),
                availableMemoryBytes = { 2L * 1024L * 1024L * 1024L },
            )
            try {
                provider.createPlan(ProductionBrief(topic = "Test topic"))
                throw AssertionError("Expected low-memory inference to be rejected")
            } catch (error: IllegalArgumentException) {
                assertTrue(error.message.orEmpty().contains("3 GB"))
            }
        } finally {
            model.delete()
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
}
