package com.sarim.studio.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Optional OpenAI-chat-completions-compatible director adapter.
 *
 * Configuration and credentials are supplied by the caller and are never persisted here.
 * HTTPS is mandatory for remote endpoints; cleartext HTTP is allowed only for loopback servers.
 */
class OpenAiCompatibleDirectorProvider(
    private val endpoint: String,
    private val model: String,
    private val apiKey: String? = null,
    private val transport: DirectorHttpTransport = UrlConnectionDirectorTransport,
) : DirectorModelProvider {
    override val providerName: String = "OpenAI-compatible · $model"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        require(model.isNotBlank() && model.length <= 160) { "Enter a valid model name" }
        val uri = URI(endpoint)
        require(uri.scheme.equals("https", true) ||
            (uri.scheme.equals("http", true) && uri.host in setOf("localhost", "127.0.0.1", "::1"))
        ) { "Use HTTPS for remote directors; HTTP is allowed only for localhost" }
        require(uri.host != null && uri.userInfo == null && uri.fragment == null) {
            "Director endpoint must be an absolute URL without embedded credentials or fragments"
        }
    }

    override suspend fun createPlan(brief: ProductionBrief): DirectorPlan = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.25)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put(
                        "content",
                        "You are a documentary production director. Return ONLY one JSON object matching the " +
                            "Studio DirectorPlan schema. Include brief, optional script, storyboard and actions. " +
                            "Use evidence cautiously: never invent citations or claim verification. " +
                            "Every action is a proposal; never mark it approved or executed. " +
                            "Use only the supplied brief. Keep narration and shot timing within the requested duration. " +
                            "The application will validate the returned JSON and require human approval for every action.",
                    )
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", json.encodeToString(ProductionBrief.serializer(), brief))
                })
            })
        }
        val headers = buildMap {
            put("Content-Type", "application/json")
            put("Accept", "application/json")
            apiKey?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Authorization", "Bearer $it") }
        }
        val response = transport.post(endpoint, headers, payload.toString())
        val root = json.parseToJsonElement(response).jsonObject
        val content = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
            ?: error("Director provider returned no message content")
        val clean = content.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        json.decodeFromString<DirectorPlan>(clean)
    }
}

fun interface DirectorHttpTransport {
    suspend fun post(endpoint: String, headers: Map<String, String>, body: String): String
}

private object UrlConnectionDirectorTransport : DirectorHttpTransport {
    override suspend fun post(endpoint: String, headers: Map<String, String>, body: String): String {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 120_000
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
                val buffer = CharArray(8192)
                var total = 0
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 2_000_000) { "Director response exceeded the size limit" }
                    output.append(buffer, 0, count)
                }
                output.toString()
            }.orEmpty()
            check(status in 200..299) { "Director provider returned HTTP $status: ${response.take(500)}" }
            return response
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            connection.disconnect()
        }
    }
}
