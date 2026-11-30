package com.sarim.studio.ai

import com.sarim.studio.phase6.ProductionFormatGenre

data class TopicModelRoutingDecision(
    val providerFamily: String,
    val selectedModel: String,
    val rationale: String,
)

/**
 * Automatically selects the strongest model for the user's topic, genre, and active API gateway
 * so documentaries/science/mythology get deep reasoning models while Shorts/promos get snappy
 * high-creativity models.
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
                if (needsDeepReasoning) {
                    TopicModelRoutingDecision(
                        providerFamily = "OpenRouter",
                        selectedModel = "openrouter/free",
                        rationale = "Deep science/documentary topic -> OpenRouter Free Router (high-reasoning free tier)",
                    )
                } else {
                    TopicModelRoutingDecision(
                        providerFamily = "OpenRouter",
                        selectedModel = "openrouter/free",
                        rationale = "Fast creative/short-form topic -> OpenRouter Free Router",
                    )
                }
            }
            "api.groq.com" in ep -> {
                if (needsDeepReasoning) {
                    TopicModelRoutingDecision(
                        providerFamily = "Groq",
                        selectedModel = "llama-3.3-70b-versatile",
                        rationale = "Complex narrative/explainer -> Groq Llama 3.3 70B Versatile",
                    )
                } else {
                    TopicModelRoutingDecision(
                        providerFamily = "Groq",
                        selectedModel = "llama-3.1-8b-instant",
                        rationale = "Snappy Shorts/promo -> Groq Llama 3.1 8B Instant",
                    )
                }
            }
            "huggingface.co" in ep -> {
                TopicModelRoutingDecision(
                    providerFamily = "Hugging Face",
                    selectedModel = "meta-llama/Llama-3.3-70B-Instruct",
                    rationale = "Structured script & choreography -> Llama 3.3 70B Instruct",
                )
            }
            "generativelanguage.googleapis.com" in ep || ep.isBlank() -> {
                if (needsDeepReasoning) {
                    TopicModelRoutingDecision(
                        providerFamily = "Google Gemini",
                        selectedModel = "gemini-2.5-pro",
                        rationale = "Deep reasoning/factual topic -> Gemini 2.5 Pro",
                    )
                } else {
                    TopicModelRoutingDecision(
                        providerFamily = "Google Gemini",
                        selectedModel = "gemini-2.5-flash",
                        rationale = "Fast creative/Shorts topic -> Gemini 2.5 Flash",
                    )
                }
            }
            else -> {
                TopicModelRoutingDecision(
                    providerFamily = "Custom API",
                    selectedModel = if (needsDeepReasoning) "gpt-4o" else "gpt-4o-mini",
                    rationale = if (needsDeepReasoning) "Deep topic -> flagship model" else "Fast creative topic -> lightweight model",
                )
            }
        }
    }
}
