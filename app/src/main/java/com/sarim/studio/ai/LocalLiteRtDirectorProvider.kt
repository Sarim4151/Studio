package com.sarim.studio.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.SocketTimeoutException

/**
 * On-device AI Director backed by a user-selected LiteRT-LM model.
 * Model weights stay in app-private storage and are never bundled in the APK.
 * CPU is the conservative default for broad Android compatibility and thermal safety.
 *
 * Reliability safeguards for mobile devices (e.g. CMF Phone 1):
 * - Single-engine Mutex prevents concurrent 586 MB model loads.
 * - Pre-flight 3 GB available RAM gate and Android thermal-status gate (>= SEVERE blocked).
 * - Bounded inference timeout prevents runaway CPU loops and thermal drain.
 * - Robust JSON extraction strips <think> blocks, markdown fences, and surrounding prose.
 */
class LocalLiteRtDirectorProvider(
    private val modelFile: File,
    private val availableMemoryBytes: () -> Long = { Runtime.getRuntime().maxMemory() },
    private val cacheDirectory: File,
    private val thermalStatusProvider: () -> Int = { 0 },
    private val inferenceTimeoutMs: Long = DEFAULT_INFERENCE_TIMEOUT_MS,
) : DirectorModelProvider {
    private var testRunner: (suspend (prompt: String) -> String)? = null

    override val providerName: String = "On-device LiteRT-LM"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun createPlan(brief: ProductionBrief): DirectorPlan =
        createPlan(brief, ResearchContext())

    override suspend fun createPlan(
        brief: ProductionBrief,
        researchContext: ResearchContext,
    ): DirectorPlan = withContext(Dispatchers.IO) {
        require(inferenceTimeoutMs in 5_000L..300_000L) {
            "Local Director inference timeout must be between 5 and 300 seconds"
        }
        require(modelFile.isFile && modelFile.length() >= 16L * 1024L * 1024L) {
            "Choose a valid .litertlm model file before using the local AI Director"
        }
        require(modelFile.extension.equals("litertlm", ignoreCase = true)) {
            "The selected local model must use the .litertlm format"
        }
        require(cacheDirectory.exists() || cacheDirectory.mkdirs()) {
            "Unable to create the local model cache directory"
        }
        require(availableMemoryBytes() >= MIN_AVAILABLE_RAM_BYTES) {
            "Local Director needs about 3 GB of currently available RAM. Close other apps or use an online/localhost provider."
        }
        val thermalStatus = thermalStatusProvider()
        if (thermalStatus >= THERMAL_STATUS_SEVERE) {
            throw IllegalStateException(
                "Local Director temporarily unavailable due to high device temperature (thermal status $thermalStatus). Let the phone cool down and try again.",
            )
        }

        if (!inferenceMutex.tryLock()) {
            throw IllegalStateException(
                "Local Director is temporarily unavailable because another on-device generation is already running. Try again once it finishes.",
            )
        }
        try {
            val prompt = buildPrompt(brief, researchContext)
            val rawOutput = try {
                withTimeout(inferenceTimeoutMs) {
                    val customRunner = testRunner
                    if (customRunner != null) {
                        customRunner.invoke(prompt)
                    } else {
                        runLiteRtEngine(prompt)
                    }
                }
            } catch (timeout: TimeoutCancellationException) {
                throw SocketTimeoutException(
                    "Local Director timed out after ${inferenceTimeoutMs / 1000}s; try a shorter brief or an online provider",
                )
            }
            require(rawOutput.length <= MAX_OUTPUT_CHARS) {
                "Local Director response exceeded the size limit"
            }
            extractJsonPlan(rawOutput)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            inferenceMutex.unlock()
        }
    }

    internal fun buildPrompt(brief: ProductionBrief, researchContext: ResearchContext): String {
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
        return systemPrompt +
            "\n\nPRODUCTION BRIEF JSON:\n" +
            json.encodeToString(ProductionBrief.serializer(), brief) +
            "\n\n" + researchSummary
    }

    /**
     * Extracts a structured DirectorPlan from raw small-model output, tolerating
     * <think>...</think> blocks, markdown fences, and leading/trailing prose.
     */
    internal fun extractJsonPlan(rawOutput: String): DirectorPlan {
        val withoutThink = rawOutput
            .replace(Regex("(?is)<think>.*?</think>"), "")
            .trim()
        val unfenced = withoutThink
            .replace(Regex("(?is)^```(?:json)?\\s*"), "")
            .replace(Regex("(?is)\\s*```$"), "")
            .trim()
        val candidate = extractFirstJsonObject(unfenced) ?: unfenced
        require(candidate.isNotBlank()) { "Local model returned an empty response" }
        val root = json.parseToJsonElement(candidate).jsonObject
        val content = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
        return if (content != null) {
            val nested = extractFirstJsonObject(content) ?: content
            json.decodeFromString<DirectorPlan>(nested)
        } else {
            json.decodeFromString<DirectorPlan>(candidate)
        }
    }

    private suspend fun runLiteRtEngine(prompt: String): String {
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
            return engine.createConversation().use { conversation ->
                val output = StringBuilder()
                conversation.sendMessageAsync(
                    prompt,
                    extraContext = mapOf("enable_thinking" to false),
                ).collect { message ->
                    // LiteRT-LM emits content chunks followed by a content-free terminal message.
                    // The 0.18.0 Android artifact exposes chunk text through Message.toString().
                    val chunk = message.toString()
                    if (chunk.isNotEmpty()) output.append(chunk)
                    require(output.length <= MAX_OUTPUT_CHARS) {
                        "Local Director response exceeded the size limit"
                    }
                }
                output.toString()
            }
        } finally {
            if (initialized) engine.close()
        }
    }

    private fun extractFirstJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return text.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    companion object {
        const val MIN_AVAILABLE_RAM_BYTES: Long = 3L * 1024L * 1024L * 1024L
        const val DEFAULT_INFERENCE_TIMEOUT_MS: Long = 90_000L
        const val MAX_OUTPUT_CHARS: Int = 220_000
        /** Matches android.os.PowerManager.THERMAL_STATUS_SEVERE (API 29+). */
        const val THERMAL_STATUS_SEVERE: Int = 4
        private val inferenceMutex = Mutex()

        internal fun createForTesting(
            modelFile: File,
            cacheDirectory: File,
            availableMemoryBytes: () -> Long = { MIN_AVAILABLE_RAM_BYTES },
            thermalStatusProvider: () -> Int = { 0 },
            inferenceTimeoutMs: Long = DEFAULT_INFERENCE_TIMEOUT_MS,
            runner: suspend (prompt: String) -> String,
        ): LocalLiteRtDirectorProvider = LocalLiteRtDirectorProvider(
            modelFile = modelFile,
            availableMemoryBytes = availableMemoryBytes,
            cacheDirectory = cacheDirectory,
            thermalStatusProvider = thermalStatusProvider,
            inferenceTimeoutMs = inferenceTimeoutMs,
        ).apply { testRunner = runner }
    }
}
