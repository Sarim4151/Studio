package com.sarim.studio.ai

/**
 * Splits narration beats into review candidates without deciding whether any sentence is true.
 * Questions and very short fragments are omitted; every retained sentence still requires review.
 */
object NarrationClaimExtractor {
    fun extract(beat: ScriptBeat): List<ResearchClaim> {
        val sentences = beat.narrationText
            .replace(Regex("\\s+"), " ")
            .trim()
            .split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim().trim('"', '\'', '“', '”') }
            .filter { sentence ->
                sentence.endsWith("?").not() &&
                    sentence.split(Regex("[^\\p{L}\\p{N}]+")).count { it.length >= 2 } >= 3
            }
            .distinctBy { it.lowercase() }
        return sentences.map { sentence ->
            ResearchClaim(
                text = sentence,
                narrationBeatId = beat.id,
                origin = ResearchClaimOrigin.NARRATION_BEAT,
            )
        }
    }
}
