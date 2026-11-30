package com.sarim.studio.audio.production

import com.sarim.studio.ai.ReferenceKnowledgeStore
import com.sarim.studio.media.GpuExportRequest
import com.sarim.studio.media.Media3GpuExporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NextLevelUpgradeTest {

    @Test
    fun offlineFirstCascadeSavesCloudCreditsWhenOfflineSucceedsAndFallsBackOnFailure() = runBlocking {
        val tempDir = File.createTempFile("cascade_tts", "").apply { delete(); mkdirs() }
        try {
            var offlineCalls = 0
            var geminiCalls = 0

            val healthyOffline = object : VoiceSynthesisProvider {
                override val providerId = "offline-neural-tts"
                override val supportedVoiceIds = emptySet<String>()
                override suspend fun synthesizeToWav(text: String, voiceId: String, languageCode: String, toneInstruction: String, outputFile: File): Pair<Int, Long> {
                    offlineCalls++
                    GeminiNativeTtsProvider.writePcm16MonoAsWav(outputFile, ByteArray(2400), 22_050)
                    return 22_050 to 800L
                }
            }
            val geminiFallback = object : VoiceSynthesisProvider {
                override val providerId = "gemini-tts"
                override val supportedVoiceIds = setOf("Kore")
                override suspend fun synthesizeToWav(text: String, voiceId: String, languageCode: String, toneInstruction: String, outputFile: File): Pair<Int, Long> {
                    geminiCalls++
                    if (geminiCalls == 1) throw VoiceSynthesisException(VoiceErrorKind.QUOTA_EXHAUSTED, "429 burst")
                    GeminiNativeTtsProvider.writePcm16MonoAsWav(outputFile, ByteArray(4800), 24_000)
                    return 24_000 to 1000L
                }
            }

            // 1. Offline healthy -> 0 Gemini calls (credits preserved!)
            val cascade1 = CascadingVoiceProvider(healthyOffline, geminiFallback, retryDelayMs = 10L)
            val (sr1, _) = cascade1.synthesizeToWav("Hello", "Kore", "en-US", "", File(tempDir, "a.wav"))
            assertEquals(22_050, sr1)
            assertEquals(1, offlineCalls)
            assertEquals(0, geminiCalls)

            // 2. Offline fails -> automatic Gemini fallback with 429 retry succeeds
            val failingOffline = object : VoiceSynthesisProvider {
                override val providerId = "offline-neural-tts"
                override val supportedVoiceIds = emptySet<String>()
                override suspend fun synthesizeToWav(text: String, voiceId: String, languageCode: String, toneInstruction: String, outputFile: File): Pair<Int, Long> {
                    throw VoiceSynthesisException(VoiceErrorKind.PROVIDER_ERROR, "Offline voice missing")
                }
            }
            val cascade2 = CascadingVoiceProvider(failingOffline, geminiFallback, retryDelayMs = 10L)
            val (sr2, _) = cascade2.synthesizeToWav("Fallback test", "Kore", "en-US", "", File(tempDir, "b.wav"))
            assertEquals(24_000, sr2)
            assertEquals(2, geminiCalls)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun all24PrebundledKnowledgeGuidesAreValidAndRetrievable() {
        val candidates = listOf(File("src/main/assets/knowledge"), File("app/src/main/assets/knowledge"))
        val dir = candidates.firstOrNull { it.isDirectory } ?: error("Knowledge assets dir not found")
        val mdFiles = dir.listFiles { f -> f.isFile && f.extension.equals("md", ignoreCase = true) }.orEmpty()
        assertTrue("Expected >= 24 guides, found ${mdFiles.size}", mdFiles.size >= 24)
        val store = ReferenceKnowledgeStore(dir)
        assertTrue(store.retrieveRelevantExcerpts("transparent PNG cutout parallax compositing").contains("21_transparent_png_and_compositing.md"))
        assertTrue(store.retrieveRelevantExcerpts("J-cuts L-cuts documentary pacing").contains("23_documentary_and_cinematic_editing.md"))
    }
}
