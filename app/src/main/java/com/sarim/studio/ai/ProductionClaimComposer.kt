package com.sarim.studio.ai

/** Combines supplied key-point claims with sentence-level narration review candidates. */
object ProductionClaimComposer {
    fun compose(
        generatedClaims: List<ResearchClaim>,
        narration: List<ScriptBeat>,
        modelExtractedClaims: List<ResearchClaim> = emptyList(),
        maxClaims: Int = 224,
    ): List<ResearchClaim> {
        require(maxClaims in 1..224)
        val userClaims = generatedClaims
            .filter { it.origin == ResearchClaimOrigin.USER_KEY_POINT }
            .map { claim ->
                val claimTerms = tokens(claim.text)
                val matchingBeat = narration.map { beat ->
                    beat to claimTerms.intersect(tokens(beat.narrationText)).size
                }.filter { it.second > 0 }
                    .maxByOrNull { it.second }?.first
                val assessment = NarrationClaimExtractor.classifyClaim(claim.text)
                claim.copy(
                    narrationBeatId = matchingBeat?.id,
                    citations = emptyList(),
                    reviewStatus = ClaimReviewStatus.NOT_REVIEWED,
                    category = assessment.category,
                    classificationConfidence = assessment.confidence,
                    classificationUncertain = assessment.uncertain,
                    classificationRationale = assessment.rationale,
                )
            }
        val modelClaims = modelExtractedClaims
            .filter { it.text.isNotBlank() && it.text.length <= 1000 }
            .mapNotNull { candidate ->
                val candidateTerms = tokens(candidate.text)
                if (candidateTerms.isEmpty()) return@mapNotNull null
                val rankedBeats = narration.map { beat ->
                    beat to candidateTerms.intersect(tokens(beat.narrationText)).size
                }.sortedByDescending { it.second }
                val matchingBeat = narration.firstOrNull { it.id == candidate.narrationBeatId }
                    ?: rankedBeats.firstOrNull()?.first
                val overlap = matchingBeat?.let { beat ->
                    candidateTerms.intersect(tokens(beat.narrationText)).size
                } ?: 0
                if (matchingBeat == null || overlap < minOf(2, candidateTerms.size)) {
                    return@mapNotNull null
                }
                val cleanText = candidate.text.trim()
                val assessment = NarrationClaimExtractor.classifyClaim(
                    text = cleanText,
                    modelHintCategory = candidate.category,
                )
                ResearchClaim(
                    text = cleanText,
                    narrationBeatId = matchingBeat.id,
                    origin = ResearchClaimOrigin.NARRATION_BEAT,
                    category = assessment.category,
                    classificationConfidence = assessment.confidence,
                    classificationUncertain = assessment.uncertain,
                    classificationRationale = assessment.rationale,
                )
            }
        val narrationClaims = narration.flatMap { beat -> NarrationClaimExtractor.extract(beat) }
        return (userClaims + modelClaims + narrationClaims)
            .distinctBy { it.text.trim().lowercase() }
            .take(maxClaims)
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
