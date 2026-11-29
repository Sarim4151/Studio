package com.sarim.studio.ai

/** Combines supplied key-point claims with sentence-level narration review candidates. */
object ProductionClaimComposer {
    fun compose(
        generatedClaims: List<ResearchClaim>,
        narration: List<ScriptBeat>,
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
                claim.copy(narrationBeatId = matchingBeat?.id)
            }
        val narrationClaims = narration.flatMap { beat -> NarrationClaimExtractor.extract(beat) }
        return (userClaims + narrationClaims).take(maxClaims)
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
