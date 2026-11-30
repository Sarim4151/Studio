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
 * Remote endpoints require HTTPS. Cleartext is permitted only for the literal localhost host,
 * allowing a user-run on-device inference server without enabling cleartext to the network.
 */
class OpenAiCompatibleDirectorProvider(
    private val endpoint: String,
    private val model: String,
    private val apiKey: String? = null,
    private val transport: DirectorHttpTransport = UrlConnectionDirectorTransport,
    private val knowledgeContextProvider: ((ProductionBrief) -> String)? = null,
) : DirectorModelProvider {
    private val localEndpoint: Boolean = runCatching {
        val candidate = URI(endpoint)
        candidate.scheme.equals("http", true) &&
            candidate.host.equals("localhost", true)
    }.getOrDefault(false)
    override val providerName: String = if (localEndpoint) "Local model · $model" else "Online model · $model"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        require(endpoint.length <= 2048) { "Director endpoint is too long" }
        require(model.isNotBlank() && model.length <= 160) { "Enter a valid model name" }
        require(apiKey == null || (apiKey.length <= 4096 && apiKey.none { Character.isISOControl(it) })) {
            "API key contains unsupported control characters or is too long"
        }
        val uri = URI(endpoint)
        val isHttps = uri.scheme.equals("https", true)
        val isLocalhostHttp = uri.scheme.equals("http", true) &&
            uri.host.equals("localhost", true) && uri.port in -1..65535
        require(isHttps || isLocalhostHttp) {
            "Remote director endpoints must use HTTPS; HTTP is allowed only for localhost on this device"
        }
        require(uri.host != null && uri.userInfo == null && uri.fragment == null &&
            uri.query.orEmpty().none { Character.isISOControl(it) } &&
            !uri.query.orEmpty().contains(Regex("(?i)(^|[&;])(key|api[_-]?key|token|access[_-]?token|secret|password)="))
        ) {
            "Director endpoint must not contain embedded credentials, secret query parameters or fragments"
        }
    }

    override suspend fun createPlan(brief: ProductionBrief): DirectorPlan =
        createPlan(brief, ResearchContext())

    override suspend fun createPlan(
        brief: ProductionBrief,
        researchContext: ResearchContext,
    ): DirectorPlan = withContext(Dispatchers.IO) {
        val trustedSources = researchContext.sources
            .filter(ResearchRepository::isTrustedSource)
            .distinctBy(ResearchSource::sourceUrl)
            .take(8)
        val refExcerpts = knowledgeContextProvider?.invoke(brief)?.trim().orEmpty()
        val userContent = if (trustedSources.isEmpty() && researchContext.warnings.isEmpty() && refExcerpts.isBlank()) {
            json.encodeToString(ProductionBrief.serializer(), brief)
        } else {
            buildJsonObject {
                put("brief", json.parseToJsonElement(json.encodeToString(ProductionBrief.serializer(), brief)))
                if (refExcerpts.isNotBlank()) put("referenceManualExcerpts", refExcerpts.take(1800))
                put("researchContext", buildJsonObject {
                    put("status", researchContext.status.name)
                    put("warnings", buildJsonArray {
                        researchContext.warnings.take(6).forEach { add(kotlinx.serialization.json.JsonPrimitive(it.take(240))) }
                    })
                    put("sources", buildJsonArray {
                        trustedSources.forEach { source ->
                            add(buildJsonObject {
                                put("title", source.title.take(200))
                                put("provider", source.provider.take(80))
                                put("sourceUrl", source.sourceUrl.take(512))
                                source.publishedYear?.let { put("publishedYear", it) }
                                if (source.snippet.isNotBlank()) put("snippet", source.snippet.take(320))
                                if (source.excerpt.isNotBlank()) put("excerpt", source.excerpt.take(600))
                            })
                        }
                    })
                })
            }.toString()
        }
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.25)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put(
                        "content",
                        """
                        You are a documentary production director for an editable 2D motion-graphics studio.
                        ${AnimationProductionPlaybook.compactPlaybookPrompt}
                        Return ONLY valid JSON matching this exact top-level structure:
                        {
                          "brief": {"topic":"", "audience":"", "targetDurationSeconds":60, "language":"English", "tone":"", "visualDirection":"", "factualResearchRequired":true, "keyPoints":[]},
                          "script": {"title":"", "logline":"", "narration":[{"id":"beat-1","narrationText":"","estimatedStartSeconds":0.0,"estimatedDurationSeconds":5.0,"sceneId":null,"sourceUrls":[]}], "estimatedDurationSeconds":60, "researchNotes":[], "factCheckStatus":"NOT_REVIEWED", "researchSources":[], "claims":[]},
                          "storyboard":[{"id":"scene-1","title":"","purpose":"","narrationBeatIds":["beat-1"],"shots":[{"id":"shot-1","description":"","visualElements":[],"cameraDirection":"", "durationSeconds":5.0,"transitionToNext":"Cut"}]}],
                          "actions":[]
                        }
                        Use the supplied brief exactly; do not change its topic, audience, duration, language, tone, visual direction or key points.
                        When researchContext.sources is provided, use those bounded source leads to inform script narration, scene structure, and storyboard visual choices, and reference only URLs from researchContext.sources in beat sourceUrls.
                        When researchContext is empty or partial, keep factual language conservative and note missing research in researchNotes rather than fabricating facts.
                        Create a coherent narration and a storyboard whose scene/shot timing fits the requested total duration and covers every narration beat.
                        Never invent sources, citations, quotations, statistics or claim verification. Keep factCheckStatus NOT_REVIEWED and leave claim citations empty.
                        Populate claims with distinct factual assertions from narration only. Split compound assertions when possible, preserve their meaning, and link each to the narration beat ID. Do not add claims that are not stated by the narration.
                        Treat factual assertions as unverified. Never output executable code, shell commands or arbitrary URLs.
                        Actions are optional typed proposals only; use only declared DirectorActionType enum values and JSON-object parameters.
                        Never mark actions approved, running or succeeded. The application resets all actions to proposed and requires user approval.
                        Do not add markdown fences or explanatory prose.
                        """.trimIndent(),
                    )
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userContent)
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
            check(status in 200..299) { "Director provider returned HTTP $status" }
            return response
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            connection.disconnect()
        }
    }
}
