package com.sarim.studio.ai

/**
 * Splits narration beats into review candidates without deciding whether any sentence is true.
 * Questions and very short fragments are omitted; every retained sentence still requires review.
 */
object NarrationClaimExtractor {
    private const val PERIOD_SENTINEL = '\u0000'
    private val abbreviations = listOf(
        "Dr.", "Prof.", "Mr.", "Mrs.", "Ms.", "St.", "vs.", "etc.",
        "e.g.", "i.e.", "Fig.", "Eq.", "No.", "approx.",
    )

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
