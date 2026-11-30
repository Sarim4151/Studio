package com.sarim.studio.ai

import android.content.Context
import com.sarim.studio.data.AssetApiKeyStore

data class FreeAiProviderPreset(
    val id: String,
    val label: String,
    val endpointUrl: String,
    val defaultModel: String,
)

data class SavedCustomAiConfig(
    val useCustomLlm: Boolean = false,
    val llmEndpoint: String = "https://openrouter.ai/api/v1/chat/completions",
    val llmModel: String = "openrouter/free",
    val useCustomTts: Boolean = false,
    val ttsEndpoint: String = "https://api.openai.com/v1/audio/speech",
    val ttsModel: String = "tts-1",
    val voiceId: String = "Kore",
)

/**
 * One-tap presets for multi-model free OpenAI-compatible AI gateways + persistent config storage.
 * Endpoints/models live in SharedPreferences; API keys are AES-256-GCM encrypted in AssetApiKeyStore.
 */
object AiProviderPresets {
    const val KEY_CUSTOM_LLM = "CustomLLM"
    const val KEY_CUSTOM_TTS = "CustomTTS"

    val freeLlmPresets: List<FreeAiProviderPreset> = listOf(
        FreeAiProviderPreset(
            id = "openrouter_free",
            label = "OpenRouter Free",
            endpointUrl = "https://openrouter.ai/api/v1/chat/completions",
            defaultModel = "openrouter/free",
        ),
        FreeAiProviderPreset(
            id = "groq_free",
            label = "Groq Free",
            endpointUrl = "https://api.groq.com/openai/v1/chat/completions",
            defaultModel = "llama-3.3-70b-versatile",
        ),
        FreeAiProviderPreset(
            id = "google_ai_studio",
            label = "Google AI Studio",
            endpointUrl = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            defaultModel = "gemini-2.5-flash",
        ),
        FreeAiProviderPreset(
            id = "huggingface_router",
            label = "Hugging Face",
            endpointUrl = "https://router.huggingface.co/v1/chat/completions",
            defaultModel = "meta-llama/Llama-3.3-70B-Instruct",
        ),
    )
}

class CustomAiConfigStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("studio_custom_ai_config", Context.MODE_PRIVATE)
    private val keyStore = AssetApiKeyStore(context.applicationContext)

    fun load(): SavedCustomAiConfig = SavedCustomAiConfig(
        useCustomLlm = prefs.getBoolean("use_custom_llm", false),
        llmEndpoint = prefs.getString("llm_endpoint", "https://openrouter.ai/api/v1/chat/completions").orEmpty(),
        llmModel = prefs.getString("llm_model", "openrouter/free").orEmpty(),
        useCustomTts = prefs.getBoolean("use_custom_tts", false),
        ttsEndpoint = prefs.getString("tts_endpoint", "https://api.openai.com/v1/audio/speech").orEmpty(),
        ttsModel = prefs.getString("tts_model", "tts-1").orEmpty(),
        voiceId = prefs.getString("voice_id", "Kore").orEmpty().ifBlank { "Kore" },
    )

    fun save(config: SavedCustomAiConfig) {
        prefs.edit()
            .putBoolean("use_custom_llm", config.useCustomLlm)
            .putString("llm_endpoint", config.llmEndpoint.trim())
            .putString("llm_model", config.llmModel.trim())
            .putBoolean("use_custom_tts", config.useCustomTts)
            .putString("tts_endpoint", config.ttsEndpoint.trim())
            .putString("tts_model", config.ttsModel.trim())
            .putString("voice_id", config.voiceId.trim().ifBlank { "Kore" })
            .apply()
    }

    fun getCustomLlmKey(): String = runCatching { keyStore.get(AiProviderPresets.KEY_CUSTOM_LLM).orEmpty() }.getOrDefault("")
    fun saveCustomLlmKey(key: String) {
        runCatching { keyStore.put(AiProviderPresets.KEY_CUSTOM_LLM, key.trim()) }
    }

    fun getCustomTtsKey(): String = runCatching { keyStore.get(AiProviderPresets.KEY_CUSTOM_TTS).orEmpty() }.getOrDefault("")
    fun saveCustomTtsKey(key: String) {
        runCatching { keyStore.put(AiProviderPresets.KEY_CUSTOM_TTS, key.trim()) }
    }
}
