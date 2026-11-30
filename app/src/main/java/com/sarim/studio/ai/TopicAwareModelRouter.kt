package com.sarim.studio.ai

import com.sarim.studio.phase6.ProductionFormatGenre

data class TopicModelRoutingDecision(
    val providerFamily: String,
    val selectedModel: String,
    val rationale: String,
)

/**
 * Strictly FREE-TIER topic-aware model router.
 * Automatically picks the strongest FREE model for the user's topic and active API gateway—
 * never selects paid-only models like GPT-4o or Gemini Pro Paid.
 */
object TopicAwareModelRouter {

    fun selectBestModel(
        endpointUrl: String,
        topic: String,
        genre: ProductionFormatGenre,
        scriptLengthChars: Int = 0,
    ): TopicModelRoutingDecision {
        val lower = "${topic.lowercase()} ${genre.label.lowercase()}"
        val needsDeepReasoning = genre in setOf(
            ProductionFormatGenre.DOCUMENTARY,
            ProductionFormatGenre.EDUCATIONAL,
            ProductionFormatGenre.EXPLAINER,
        ) || scriptLengthChars > 900 || listOf(
            "science", "physics", "quantum", "history", "mythology", "psychology",
            "biology", "astronomy", "math", "economics", "documentary",
        ).any { it in lower }

        val ep = endpointUrl.lowercase()
        return when {
            "openrouter.ai" in ep -> {
                TopicModelRoutingDecision(
                    providerFamily = "OpenRouter (Free)",
                    selectedModel = "openrouter/free",
                    rationale = if (needsDeepReasoning) {
                        "Deep topic -> OpenRouter Free Router (strictly $0 free models)"
                    } else {
                        "Fast creative topic -> OpenRouter Free Router (strictly $0 free models)"
                    },
                )
            }
            "api.groq.com" in ep -> {
                if (needsDeepReasoning) {
                    TopicModelRoutingDecision(
                        providerFamily = "Groq (Free Tier)",
                        selectedModel = "llama-3.3-70b-versatile",
                        rationale = "Deep explainer -> Groq Free Llama 3.3 70B Versatile",
                    )
                } else {
                    TopicModelRoutingDecision(
                        providerFamily = "Groq (Free Tier)",
                        selectedModel = "llama-3.1-8b-instant",
                        rationale = "Snappy Shorts/promo -> Groq Free Llama 3.1 8B Instant",
                    )
                }
            }
            "huggingface.co" in ep -> {
                TopicModelRoutingDecision(
                    providerFamily = "Hugging Face (Free)",
                    selectedModel = "meta-llama/Llama-3.3-70B-Instruct",
                    rationale = "Structured script & animation -> HF Free Llama 3.3 70B",
                )
            }
            "generativelanguage.googleapis.com" in ep || ep.isBlank() -> {
                if (needsDeepReasoning) {
                    TopicModelRoutingDecision(
                        providerFamily = "Google Gemini (Free Tier)",
                        selectedModel = "gemini-2.5-flash",
                        rationale = "Deep science/history topic -> Gemini 2.5 Flash (Free Tier)",
                    )
                } else {
                    TopicModelRoutingDecision(
                        providerFamily = "Google Gemini (Free Tier)",
                        selectedModel = "gemini-2.5-flash-lite",
                        rationale = "Fast Shorts/promo -> Gemini 2.5 Flash-Lite (Free Tier)",
                    )
                }
            }
            else -> {
                TopicModelRoutingDecision(
                    providerFamily = "Custom Free API",
                    selectedModel = "openrouter/free",
                    rationale = "Free-tier safe default -> openrouter/free (no paid model selected)",
                )
            }
        }
    }
}
