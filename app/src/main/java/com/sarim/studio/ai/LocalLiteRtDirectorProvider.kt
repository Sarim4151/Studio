package com.sarim.studio.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * On-device AI Director backed by a user-selected LiteRT-LM model.
 * Model weights stay in app-private storage and are never bundled in the APK.
 * CPU is the conservative default for broad Android compatibility and thermal safety.
 */
class LocalLiteRtDirectorProvider(
    private val modelFile: File,
    private val availableMemoryBytes: () -> Long = { Runtime.getRuntime().maxMemory() },
    private val cacheDirectory: File,
) : DirectorModelProvider {
    override val providerName: String = "On-device LiteRT-LM"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun createPlan(brief: ProductionBrief): DirectorPlan =
        createPlan(brief, ResearchContext())

    override suspend fun createPlan(
        brief: ProductionBrief,
        researchContext: ResearchContext,
    ): DirectorPlan = withContext(Dispatchers.IO) {
        require(modelFile.isFile && modelFile.length() >= 16L * 1024L * 1024L) {
            "Choose a valid .litertlm model file before using the local AI Director"
        }
        require(modelFile.extension.equals("litertlm", ignoreCase = true)) {
            "The selected local model must use the .litertlm format"
        }
        require(cacheDirectory.exists() || cacheDirectory.mkdirs()) {
            "Unable to create the local model cache directory"
        }
        require(availableMemoryBytes() >= 3L * 1024L * 1024L * 1024L) {
            "Local Director needs about 3 GB of currently available RAM. Close other apps or use an online/localhost provider."
        }

        val trustedSources = researchContext.sources
            .filter(ResearchRepository::isTrustedSource)
            .distinctBy(ResearchSource::sourceUrl)
            .take(4)
        val researchSummary = if (trustedSources.isEmpty()) {
            "RESEARCH CONTEXT (${researchContext.status.name}): No source leads retrieved; avoid unverified specifics."
        } else {
            buildString {
                appendLine("RESEARCH CONTEXT (${researchContext.status.name}):")
                trustedSources.forEachIndexed { index, source ->
                    appendLine("${index + 1}. ${source.title.take(160)} [${source.provider.take(60)}] (${source.sourceUrl})")
                    val excerpt = source.excerpt.ifBlank { source.snippet }.take(300)
                    if (excerpt.isNotBlank()) appendLine("   $excerpt")
                }
            }.trimEnd()
        }

        val systemPrompt = """
            You are a documentary production director for an editable 2D motion-graphics studio.
            Return ONLY valid JSON matching this exact top-level structure:
            {
              "brief": {"topic":"","audience":"","targetDurationSeconds":60,"language":"English","tone":"","visualDirection":"","factualResearchRequired":true,"keyPoints":[]},
              "script": {"title":"","logline":"","narration":[{"id":"beat-1","narrationText":"","estimatedStartSeconds":0.0,"estimatedDurationSeconds":5.0,"sceneId":null,"sourceUrls":[]}],"estimatedDurationSeconds":60,"researchNotes":[],"factCheckStatus":"NOT_REVIEWED","researchSources":[],"claims":[]},
              "storyboard":[{"id":"scene-1","title":"","purpose":"","narrationBeatIds":["beat-1"],"shots":[{"id":"shot-1","description":"","visualElements":[],"cameraDirection":"","durationSeconds":5.0,"transitionToNext":"Cut"}]}],
              "actions":[]
            }
            Use the supplied brief exactly. Use the supplied RESEARCH CONTEXT leads to ground narration and storyboard decisions when available.
            Create coherent narration and a storyboard fitting its duration and covering every beat.
            Never invent sources, citations, quotations, statistics or claim verification.
            Keep factCheckStatus NOT_REVIEWED and leave claim citations empty.
            Populate claims with distinct factual assertions from narration only. Split compound assertions when possible, preserve their meaning, and link each to the narration beat ID. Do not add claims that are not stated by the narration.
            Treat factual assertions as unverified. Never output executable code or shell commands.
            Actions are optional typed proposals only. Never mark actions approved or executed.
            Do not use markdown fences or explanatory prose.
        """.trimIndent()
        val prompt = systemPrompt +
            "\n\nPRODUCTION BRIEF JSON:\n" +
            json.encodeToString(ProductionBrief.serializer(), brief) +
            "\n\n" + researchSummary

        val engine = Engine(
            EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(),
                cacheDir = cacheDirectory.absolutePath,
            ),
        )
        var initialized = false
        try {
            engine.initialize()
            initialized = true
            engine.createConversation().use { conversation ->
                val output = StringBuilder()
                conversation.sendMessageAsync(
                    prompt,
                    extraContext = mapOf("enable_thinking" to false),
                ).collect { message ->
                    // LiteRT-LM emits content chunks followed by a content-free terminal message.
                    // The 0.18.0 Android artifact exposes chunk text through Message.toString().
                    val chunk = message.toString()
                    if (chunk.isNotEmpty()) output.append(chunk)
                    require(output.length <= 220_000) {
                        "Local Director response exceeded the size limit"
                    }
                }
                val clean = output.toString().trim()
                    .removePrefix("```json").removePrefix("```")
                    .removeSuffix("```").trim()
                require(clean.isNotBlank()) { "Local model returned an empty response" }
                val root = json.parseToJsonElement(clean).jsonObject
                val content = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                if (content != null) json.decodeFromString<DirectorPlan>(content)
                else json.decodeFromString<DirectorPlan>(clean)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            if (initialized) engine.close()
        }
    }
}
