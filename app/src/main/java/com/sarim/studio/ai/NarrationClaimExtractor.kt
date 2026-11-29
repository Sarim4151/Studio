package com.sarim.studio.ai

/**
 * Splits narration beats into review candidates without deciding whether any sentence is true.
 * Uses transparent multi-signal heuristics (never claiming semantic NLI accuracy) to estimate
 * FACTUAL / SPECULATION / INTERPRETATION category, confidence, and uncertainty, while
 * preserving mandatory human review.
 */
object NarrationClaimExtractor {
    private const val PERIOD_SENTINEL = '\u0000'
    private val abbreviations = listOf(
        "Dr.", "Prof.", "Mr.", "Mrs.", "Ms.", "St.", "vs.", "etc.",
        "e.g.", "i.e.", "Fig.", "Eq.", "No.", "approx.",
    )

    data class ClaimClassification(
        val category: ClaimCategory,
        val confidence: Int,
        val uncertain: Boolean,
        val rationale: String,
    )

    private val speculationPatterns = listOf(
        Regex("""\b(might|may|could|perhaps|possibly|probably|unlikely|likely|hypothesize|speculate|speculative|uncertain|presumably|supposedly|imagine)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwhat if\b""", RegexOption.IGNORE_CASE),
        Regex("""\bremains uncertain\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(could potentially|may have|might be|open question)\b""", RegexOption.IGNORE_CASE),
    )
    private val interpretationPatterns = listOf(
        Regex("""^(today,\s*we are exploring|we will build|one idea to examine|consider how|to recap|to close|start by defining|next,\s*look at|finally,\s*consider)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(arguably|importantly|notably|in other words|this suggests|this means|these are the ideas to investigate|represents|reveals why|remarkable|fascinating)\b""", RegexOption.IGNORE_CASE),
    )
    private val factualQuantityPattern = Regex("""\b\d+([.,]\d+)?\s*(%|percent|km|m|cm|mm|kg|g|years?|months?|days?|hours?|seconds?|kelvin|celsius|degrees?|million|billion|light[- ]years?|units?)\b""", RegexOption.IGNORE_CASE)
    private val factualYearPattern = Regex("""\b(1[5-9]\d{2}|20[0-2]\d)\b""")
    private val factualVerbPattern = Regex("""\b(measured|observed|recorded|discovered|orbits?|contains?|consists?\s+of|fuses?|emits?|converts?|transports?|sinks?|causes?|produces?|forms?|rotates?|slows?|raises?|occupy|equals?|found\s+that|showed\s+that)\b""", RegexOption.IGNORE_CASE)
    private val attributionPattern = Regex("""\b(according\s+to|data\s+show|measurements?\s+indicate|studies?\s+found|observations?\s+confirm)\b""", RegexOption.IGNORE_CASE)

    fun classifyClaim(
        text: String,
        modelHintCategory: ClaimCategory? = null,
    ): ClaimClassification {
        val normalized = text.trim()
        val specHits = speculationPatterns.count { it.containsMatchIn(normalized) }
        val interpHits = interpretationPatterns.count { it.containsMatchIn(normalized) }
        var factualHits = 0
        val signals = mutableListOf<String>()

        if (factualQuantityPattern.containsMatchIn(normalized)) {
            factualHits += 2
            signals += "quantitative measurement"
        }
        if (factualYearPattern.containsMatchIn(normalized)) {
            factualHits += 1
            signals += "historical/date reference"
        }
        if (factualVerbPattern.containsMatchIn(normalized)) {
            factualHits += 2
            signals += "empirical/declarative verb"
        }
        if (attributionPattern.containsMatchIn(normalized)) {
            factualHits += 1
            signals += "source-attribution phrasing"
        }
        if (specHits > 0) signals += "hedged/speculative language"
        if (interpHits > 0) signals += "interpretive/framing phrasing"

        // Mixed signals: e.g. quantitative claim wrapped in modal hedge ("may contain 20%")
        if (specHits > 0 && factualHits >= 2) {
            return ClaimClassification(
                category = ClaimCategory.SPECULATION,
                confidence = 55,
                uncertain = true,
                rationale = "Mixed cues (${signals.joinToString(", ")}); verify whether hedged factual claim.",
            )
        }
        if (specHits > 0) {
            val conf = (72 + (specHits - 1) * 10).coerceAtMost(90)
            return ClaimClassification(
                category = ClaimCategory.SPECULATION,
                confidence = conf,
                uncertain = conf < 65,
                rationale = "Speculative cues (${signals.joinToString(", ")}).",
            )
        }
        if (interpHits > 0 && factualHits >= 2) {
            return ClaimClassification(
                category = ClaimCategory.INTERPRETATION,
                confidence = 55,
                uncertain = true,
                rationale = "Mixed framing and factual cues (${signals.joinToString(", ")}); human category check recommended.",
            )
        }
        if (interpHits > 0) {
            val conf = (74 + (interpHits - 1) * 10).coerceAtMost(90)
            return ClaimClassification(
                category = ClaimCategory.INTERPRETATION,
                confidence = conf,
                uncertain = false,
                rationale = "Editorial/interpretive framing (${signals.joinToString(", ")}).",
            )
        }
        if (factualHits >= 2) {
            val conf = (70 + (factualHits - 2) * 8).coerceAtMost(90)
            return ClaimClassification(
                category = ClaimCategory.FACTUAL,
                confidence = conf,
                uncertain = false,
                rationale = "Factual indicators (${signals.joinToString(", ")}); requires source verification.",
            )
        }
        if (factualHits == 1) {
            return ClaimClassification(
                category = ClaimCategory.FACTUAL,
                confidence = 60,
                uncertain = true,
                rationale = "Weak factual cue (${signals.joinToString(", ")}); verify context.",
            )
        }
        // No strong lexical cues: optionally respect a model hint at low confidence, always marking uncertain
        if (modelHintCategory != null && modelHintCategory != ClaimCategory.FACTUAL) {
            return ClaimClassification(
                category = modelHintCategory,
                confidence = 45,
                uncertain = true,
                rationale = "No strong lexical cues; using low-confidence model category hint (${modelHintCategory.name}). Human review required.",
            )
        }
        return ClaimClassification(
            category = ClaimCategory.FACTUAL,
            confidence = 45,
            uncertain = true,
            rationale = "No strong classification cues; defaulted conservatively to FACTUAL for human review.",
        )
    }

    fun classifyClaimCategory(text: String): ClaimCategory = classifyClaim(text).category

    /**
     * Appends transparent evidence-lead availability notes after lexical evidence matching.
     * Never changes ClaimReviewStatus or implies semantic entailment/truth.
     */
    fun refineWithEvidence(claims: List<ResearchClaim>): List<ResearchClaim> =
        claims.map { claim ->
            val topCoverage = claim.evidenceMatches.maxOfOrNull { it.coveragePercent } ?: 0
            val evidenceSuffix = when {
                claim.evidenceMatches.isEmpty() && claim.category == ClaimCategory.FACTUAL ->
                    "No lexical source lead matched yet; verify independently."
                claim.evidenceMatches.isEmpty() ->
                    "No lexical source lead matched."
                topCoverage >= 50 ->
                    "Lexical lead found (${topCoverage}% term overlap); overlap is not proof—inspect original source."
                else ->
                    "Weak lexical lead (${topCoverage}% term overlap); inspect original source carefully."
            }
            val baseRationale = claim.classificationRationale
                .substringBefore(" | Evidence: ")
                .ifBlank { "Category ${claim.category.name}." }
            val updatedUncertain = claim.classificationUncertain ||
                (claim.category == ClaimCategory.FACTUAL && claim.evidenceMatches.isEmpty() && claim.classificationConfidence < 70)
            claim.copy(
                classificationUncertain = updatedUncertain,
                classificationRationale = "$baseRationale | Evidence: $evidenceSuffix".take(400),
            )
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
            val assessment = classifyClaim(sentence)
            ResearchClaim(
                text = sentence,
                narrationBeatId = beat.id,
                origin = ResearchClaimOrigin.NARRATION_BEAT,
                category = assessment.category,
                classificationConfidence = assessment.confidence,
                classificationUncertain = assessment.uncertain,
                classificationRationale = assessment.rationale,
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
