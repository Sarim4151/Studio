package com.sarim.studio.editor

import com.sarim.studio.ai.FactCheckStatus
import com.sarim.studio.ai.ProductionScript
import com.sarim.studio.ai.ScriptBeat
import com.sarim.studio.ai.ResearchClaim
import com.sarim.studio.ai.ResearchClaimOrigin
import com.sarim.studio.model.StudioScene

/**
 * Builds a narration-ready structural draft only from user-provided information.
 * It deliberately makes no factual claims and leaves fact-check status unreviewed.
 */
object AutoMotionScriptComposer {
    fun compose(
        brief: AutoMotionBrief,
        scenes: List<StudioScene>,
        framesPerSecond: Int,
    ): ProductionScript {
        require(scenes.isNotEmpty())
        require(framesPerSecond in 1..60)

        var timelineStart = 0f
        val beats = scenes.mapIndexed { index, scene ->
            val sceneDuration = scene.durationFrames.toFloat() / framesPerSecond
            val text = when {
                index == 0 ->
                    "Today, we are exploring ${brief.topic.trim()}. We will build the picture one idea at a time."
                index == scenes.lastIndex -> {
                    val recap = brief.keyPoints.take(3).joinToString("; ")
                    if (recap.isBlank()) {
                        "To close, return to the central question: what should we take away from ${brief.topic.trim()}?"
                    } else {
                        "To recap, we have considered: $recap. These are the ideas to investigate and verify."
                    }
                }
                brief.keyPoints.isNotEmpty() -> {
                    val point = brief.keyPoints[(index - 1) % brief.keyPoints.size].trim()
                    "One idea to examine is: $point. Consider how it connects to ${brief.topic.trim()}."
                }
                else -> when ((index - 1).mod(3)) {
                    0 -> "Start by defining the central question around ${brief.topic.trim()}."
                    1 -> "Next, look at the ideas and evidence that could help explain ${brief.topic.trim()}."
                    else -> "Finally, consider what remains uncertain about ${brief.topic.trim()}."
                }
            }
            val estimatedSpeechSeconds = (text.split(Regex("\\s+")).size / 2.4f)
                .coerceAtLeast(1f)
            val beat = ScriptBeat(
                narrationText = text,
                estimatedStartSeconds = timelineStart,
                estimatedDurationSeconds = minOf(sceneDuration, estimatedSpeechSeconds),
                sceneId = scene.id,
            )
            timelineStart += sceneDuration
            beat
        }
        return ProductionScript(
            title = brief.topic.trim().take(80),
            logline = "A visual-first narration draft built from the supplied topic and key points.",
            narration = beats,
            estimatedDurationSeconds = brief.durationSeconds,
            researchNotes = listOf(
                "Draft generated only from the user's topic and key points; no external research was performed.",
                "Verify every factual statement and add citations before publication.",
            ),
            factCheckStatus = FactCheckStatus.NOT_REVIEWED,
            claims = brief.keyPoints.map(String::trim).filter(String::isNotEmpty).map { point ->
                val pointTerms = tokens(point)
                val matchingBeat = beats.maxByOrNull { beat ->
                    pointTerms.intersect(tokens(beat.narrationText)).size
                }
                ResearchClaim(
                    text = point,
                    narrationBeatId = matchingBeat?.sceneId?.let { sceneId ->
                        beats.firstOrNull { it.sceneId == sceneId }?.id
                    },
                    origin = ResearchClaimOrigin.USER_KEY_POINT,
                )
            } + beats.map { beat ->
                ResearchClaim(
                    text = beat.narrationText,
                    narrationBeatId = beat.id,
                    origin = ResearchClaimOrigin.NARRATION_BEAT,
                )
            },
        )
    }

    private fun tokens(value: String): Set<String> =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .map { token ->
                when {
                    token.length > 5 && token.endsWith("ies") -> token.dropLast(3) + "y"
                    token.length > 4 && token.endsWith("s") -> token.dropLast(1)
                    else -> token
                }
            }.toSet()
}
