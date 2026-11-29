package com.sarim.studio.ai

/**
 * Splits narration beats into review candidates without deciding whether any sentence is true.
 * Questions and very short fragments are omitted; every retained sentence is classified as
 * factual, speculative, or interpretive and still requires human review.
 */
object NarrationClaimExtractor {
    private const val PERIOD_SENTINEL = '\u0000'
    private val abbreviations = listOf(
        "Dr.", "Prof.", "Mr.", "Mrs.", "Ms.", "St.", "vs.", "etc.",
        "e.g.", "i.e.", "Fig.", "Eq.", "No.", "approx.",
    )
    private val speculationPatterns = listOf(
        Regex("""\b(might|may|could|perhaps|possibly|probably|unlikely|likely|hypothesize|speculate|speculative|uncertain|presumably|supposedly|imagine)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwhat if\b""", RegexOption.IGNORE_CASE),
        Regex("""\bremains uncertain\b""", RegexOption.IGNORE_CASE),
    )
    private val interpretationPatterns = listOf(
        Regex("""^(today,\s*we are exploring|we will build|one idea to examine|consider how|to recap|to close|start by defining|next,\s*look at|finally,\s*consider)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(arguably|importantly|notably|in other words|this suggests|this means|these are the ideas to investigate)\b""", RegexOption.IGNORE_CASE),
    )

    fun classifyClaimCategory(text: String): ClaimCategory {
        val normalized = text.trim()
        if (speculationPatterns.any { it.containsMatchIn(normalized) }) {
            return ClaimCategory.SPECULATION
        }
        if (interpretationPatterns.any { it.containsMatchIn(normalized) }) {
            return ClaimCategory.INTERPRETATION
        }
        return ClaimCategory.FACTUAL
    }

    fun extract(beat: ScriptBeat): List<ResearchClaim> {
        val normalized = beat.narrationText.replace(Regex("\\s+"), " ").trim()
        val protected = protectNonTerminalPeriods(normalized)
        val sentences = protected
            .split(Regex("(?<=[.!?])\\s+"))
            .flatMap { sentence -> sentence.split(Regex("(?<=;)\\s+")) }
            .map { it.replace(PERIOD_SENTINEL, '.').trim().trim('"', '\'', '“', '”') }
            .filter { sentence ->
                sentence.endsWith("?").not() &&
                    sentence.split(Regex("[^\\p{L}\\p{N}]+")).count { it.length >= 2 } >= 3
            }
            .distinctBy(String::lowercase)
        return sentences.map { sentence ->
            ResearchClaim(
                text = sentence,
                narrationBeatId = beat.id,
                origin = ResearchClaimOrigin.NARRATION_BEAT,
                category = classifyClaimCategory(sentence),
            )
        }
    }

    private fun protectNonTerminalPeriods(text: String): String {
        var protected = text.replace(Regex("(?<=\\d)\\.(?=\\d)"), PERIOD_SENTINEL.toString())
        abbreviations.forEach { abbreviation ->
            val escaped = Regex.escape(abbreviation)
            protected = protected.replace(
                Regex("(?i)$escaped(?=\\s+[\\p{L}])"),
            ) { match -> match.value.replace(".", PERIOD_SENTINEL.toString()) }
        }
        return protected
    }
}
