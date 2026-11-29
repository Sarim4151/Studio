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
