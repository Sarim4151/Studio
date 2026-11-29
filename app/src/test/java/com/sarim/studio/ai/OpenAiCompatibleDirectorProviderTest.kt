package com.sarim.studio.ai

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class OpenAiCompatibleDirectorProviderTest {
    @Test
    fun sendsOnlyConfiguredBriefAndParsesStructuredDirectorPlan() = runBlocking {
        val expectedBrief = ProductionBrief(topic = "Ocean circulation", targetDurationSeconds = 90)
        val plan = DirectorPlan(
            brief = expectedBrief,
            script = ProductionScript(
                title = "Ocean circulation",
                logline = "A structured draft",
                narration = listOf(ScriptBeat(
                    narrationText = "Explore ocean circulation.",
                    estimatedStartSeconds = 0f,
                    estimatedDurationSeconds = 5f,
                )),
                estimatedDurationSeconds = 90,
            ),
        )
        var capturedHeaders = emptyMap<String, String>()
        var capturedBody = ""
        val transport = DirectorHttpTransport { endpoint, headers, body ->
            assertEquals("https://director.example/v1/chat/completions", endpoint)
            capturedHeaders = headers
            capturedBody = body
            val planJson = Json.encodeToString(DirectorPlan.serializer(), plan)
            buildJsonObject {
                put("choices", kotlinx.serialization.json.buildJsonArray {
                    add(buildJsonObject {
                        put("message", buildJsonObject { put("content", planJson) })
                    })
                })
            }.toString()
        }
        val provider = OpenAiCompatibleDirectorProvider(
            endpoint = "https://director.example/v1/chat/completions",
            model = "free-model",
            apiKey = "temporary-token",
            transport = transport,
        )
        val actual = provider.createPlan(expectedBrief)
        assertEquals(expectedBrief, actual.brief)
        assertEquals("Bearer temporary-token", capturedHeaders["Authorization"])
        assertTrue(capturedBody.contains("Ocean circulation"))
        assertTrue(capturedBody.contains("free-model"))
    }

    @Test
    fun rejectsRemoteCleartextAndEmbeddedCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            OpenAiCompatibleDirectorProvider("http://director.example/v1/chat/completions", "model")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OpenAiCompatibleDirectorProvider("https://user:secret@director.example/v1/chat/completions", "model")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OpenAiCompatibleDirectorProvider("https://director.example/v1/chat/completions?api_key=secret", "model")
        }
    }

    @Test
    fun allowsOnlyLocalhostHttpForOnDeviceModelServers() {
        val provider = OpenAiCompatibleDirectorProvider(
            "http://localhost:11434/v1/chat/completions",
            "local-model",
        )
        assertEquals("Local model · local-model", provider.providerName)
        assertThrows(IllegalArgumentException::class.java) {
            OpenAiCompatibleDirectorProvider("http://127.0.0.1:11434/v1/chat/completions", "local-model")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OpenAiCompatibleDirectorProvider("http://192.168.1.10:11434/v1/chat/completions", "local-model")
        }
    }
}
