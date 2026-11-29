package com.sarim.studio.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.net.URL

/**
 * Free, keyless research discovery from Wikimedia, OpenAlex and Europe PMC.
 * Results are source leads, not proof that a narration claim is correct.
 */
object ResearchRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private const val USER_AGENT =
        "StudioAndroid/0.1 (https://github.com/Sarim4151/Studio; free open-access documentary research)"

    enum class DiscoveryStatus {
        SUCCESS,
        PARTIAL,
        EMPTY,
        FAILED,
    }

    data class DiscoveryResult(
        val sources: List<ResearchSource>,
        val warnings: List<String>,
        val status: DiscoveryStatus = if (sources.isNotEmpty()) DiscoveryStatus.SUCCESS else DiscoveryStatus.EMPTY,
        val providerAttempts: Int = 0,
        val failedProviders: List<String> = emptyList(),
    )

    data class ClaimEvidenceSummary(
        val totalClaims: Int,
        val factualClaims: Int,
        val speculativeOrInterpretiveClaims: Int,
        val claimsWithEvidenceLeads: Int,
        val unsupportedOrUnlinkedFactualClaims: Int,
        val citedClaims: Int,
        val supportedClaims: Int,
        val contradictedClaims: Int,
        val conflictingClaims: Int,
        val insufficientEvidenceClaims: Int,
    )

    suspend fun search(topic: String, keyPoints: List<String> = emptyList()): List<ResearchSource> =
        searchWithDiagnostics(topic, keyPoints).sources

    suspend fun searchWithDiagnostics(
        topic: String,
        keyPoints: List<String> = emptyList(),
    ): DiscoveryResult = searchWithDiagnostics(
        topic = topic,
        keyPoints = keyPoints,
        retryPolicy = BoundedRetryPolicy(maxAttempts = 2, initialDelayMs = 200L, maxDelayMs = 800L),
    )

    internal suspend fun searchWithDiagnostics(
        topic: String,
        keyPoints: List<String> = emptyList(),
        retryPolicy: BoundedRetryPolicy = BoundedRetryPolicy(maxAttempts = 2, initialDelayMs = 200L, maxDelayMs = 800L),
        delayFn: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
        providers: List<Pair<String, suspend (String) -> List<ResearchSource>>> = listOf(
            "Wikipedia" to { query -> wikipedia(query) },
            "OpenAlex" to { query -> openAlex(query) },
            "Europe PMC" to { query -> europePmc(query) },
        ),
    ): DiscoveryResult = withContext(Dispatchers.IO) {
        require(topic.isNotBlank() && topic.length <= 240) {
            "Research topic must be 1–240 characters"
        }
        require(keyPoints.size <= 24 && keyPoints.all { it.length <= 180 }) {
            "Research key points exceed the supported limits"
        }
        val queries = (listOf(topic) + keyPoints.take(2))
            .map(String::trim).filter(String::isNotBlank).distinct().take(3)
        val collected = linkedMapOf<String, ResearchSource>()
        val warnings = mutableListOf<String>()
        val failedProviders = linkedSetOf<String>()
        var totalProviderCalls = 0
        var failedProviderCalls = 0
        var totalAttempts = 0

        queries.forEach { query ->
            providers.forEach { (providerName, fetcher) ->
                totalProviderCalls++
                val outcome = Phase2RetryExecutor.execute(
                    policy = retryPolicy,
                    delayFn = delayFn,
                ) {
                    fetcher(query)
                }
                totalAttempts += outcome.attempts
                if (outcome.succeeded) {
                    outcome.value.orEmpty().forEach { collected.putIfAbsent(it.sourceUrl, it) }
                } else {
                    failedProviderCalls++
                    failedProviders += providerName
                    val errorName = outcome.lastError?.javaClass?.simpleName ?: "UnknownError"
                    val disposition = outcome.classification?.disposition?.name?.lowercase() ?: "failed"
                    warnings += "$providerName discovery for '$query' failed after ${outcome.attempts} attempt(s) ($errorName, $disposition)."
                }
            }
        }

        val trusted = collected.values.filter(::isTrustedSource).take(12)
        val status = when {
            totalProviderCalls > 0 && failedProviderCalls == totalProviderCalls && trusted.isEmpty() ->
                DiscoveryStatus.FAILED
            trusted.isNotEmpty() && failedProviderCalls > 0 ->
                DiscoveryStatus.PARTIAL
            trusted.isNotEmpty() ->
                DiscoveryStatus.SUCCESS
            else ->
                DiscoveryStatus.EMPTY
        }
        if (trusted.isEmpty() && warnings.isEmpty()) {
            warnings += "Research providers returned no usable source leads for the requested topic."
        }
        DiscoveryResult(
            sources = trusted,
            warnings = warnings.distinct().take(12).map { it.take(240) },
            status = status,
            providerAttempts = totalAttempts,
            failedProviders = failedProviders.toList(),
        )
    }

    data class EvidenceComparison(
        val matchedTerms: List<String>,
        val missingTerms: List<String>,
    ) {
        val coveragePercent: Int
            get() = if (matchedTerms.size + missingTerms.size == 0) 0
            else (matchedTerms.size * 100 / (matchedTerms.size + missingTerms.size))
    }

    /**
     * Compares claim vocabulary with a source's bounded text. This is a navigation aid only:
     * lexical overlap cannot establish entailment, contradiction, causality, or truth.
     */
    fun compareClaimToSource(claimText: String, source: ResearchSource): EvidenceComparison {
        val claimTerms = tokens(claimText).toSet()
        val sourceTerms = tokens("${source.title} ${source.snippet} ${source.excerpt}").toSet()
        return EvidenceComparison(
            matchedTerms = claimTerms.intersect(sourceTerms).sorted(),
            missingTerms = claimTerms.subtract(sourceTerms).sorted(),
        )
    }

    /** Ranked lexical evidence candidates per claim; matching is not verification. */
    fun attachEvidenceMatches(claims: List<ResearchClaim>, sources: List<ResearchSource>, maxMatchesPerClaim: Int = 3): List<ResearchClaim> {
        require(maxMatchesPerClaim in 1..5)
        val trustedSources = sources.filter(::isTrustedSource).distinctBy(ResearchSource::sourceUrl).take(12)
        return claims.map { claim ->
            val ranked = trustedSources.map { source -> source to compareClaimToSource(claim.text, source) }
                .filter { (_, comparison) -> comparison.matchedTerms.size >= 2 && comparison.coveragePercent >= 20 }
                .sortedWith(compareByDescending<Pair<ResearchSource, EvidenceComparison>> { it.second.coveragePercent }
                    .thenByDescending { it.second.matchedTerms.size }.thenBy { it.first.title.lowercase() })
                .take(maxMatchesPerClaim)
            claim.copy(evidenceMatches = ranked.map { (source, comparison) ->
                ClaimEvidenceMatch(source.sourceUrl, source.title.take(300), comparison.matchedTerms.take(100), comparison.missingTerms.take(100), comparison.coveragePercent.coerceIn(0, 100))
            })
        }
    }

    /** Summarizes claim-to-evidence readiness for downstream director/workflow decisions. */
    fun summarizeClaimEvidence(claims: List<ResearchClaim>): ClaimEvidenceSummary {
        val factual = claims.filter { it.category == ClaimCategory.FACTUAL }
        return ClaimEvidenceSummary(
            totalClaims = claims.size,
            factualClaims = factual.size,
            speculativeOrInterpretiveClaims = claims.size - factual.size,
            claimsWithEvidenceLeads = claims.count { it.evidenceMatches.isNotEmpty() },
            unsupportedOrUnlinkedFactualClaims = factual.count { it.evidenceMatches.isEmpty() && it.citations.isEmpty() },
            citedClaims = claims.count { it.citations.isNotEmpty() },
            supportedClaims = claims.count { it.reviewStatus == ClaimReviewStatus.SUPPORTED },
            contradictedClaims = claims.count { it.reviewStatus == ClaimReviewStatus.CONTRADICTED },
            conflictingClaims = claims.count { it.reviewStatus == ClaimReviewStatus.CONFLICTING_EVIDENCE },
            insufficientEvidenceClaims = claims.count { it.reviewStatus == ClaimReviewStatus.INSUFFICIENT_EVIDENCE },
        )
    }

    /** Attach source leads to individual beats using title/snippet overlap, without claiming verification. */
    fun linkSourcesToBeats(script: ProductionScript, sources: List<ResearchSource>): ProductionScript {
        val trustedSources = sources.filter(::isTrustedSource)
            .distinctBy(ResearchSource::sourceUrl)
            .take(12)
        if (trustedSources.isEmpty()) return script
        val linked = script.narration.map { beat ->
            val terms = tokens(beat.narrationText).toSet()
            val matches = trustedSources.map { source ->
                val sourceTerms = tokens("${source.title} ${source.snippet} ${source.excerpt}").toSet()
                source to terms.intersect(sourceTerms)
            }.filter { (_, overlap) ->
                overlap.size >= 2 || overlap.any { it.length >= 7 }
            }.sortedByDescending { it.second.size }
                .take(3)
                .map { it.first.sourceUrl }
            beat.copy(sourceUrls = matches)
        }
        return script.copy(narration = linked)
    }

    internal fun isTrustedSource(source: ResearchSource): Boolean {
        if (source.sourceUrl.length !in 1..2048) return false
        val uri = runCatching { URI(source.sourceUrl) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", true) && !uri.isOpaque &&
            uri.userInfo == null && uri.fragment == null &&
            (uri.port == -1 || uri.port == 443) &&
            !uri.query.orEmpty().contains(Regex("(?i)(^|[&;])(key|api[_-]?key|token|access[_-]?token|secret|password)=")) &&
            host in setOf("en.wikipedia.org", "doi.org", "api.openalex.org", "openalex.org", "europepmc.org", "www.ebi.ac.uk")
    }

    internal fun buildWikipediaSearchUrl(query: String): String {
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        return "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&format=json&utf8=1&srlimit=4"
    }

    internal fun buildWikipediaExtractsUrl(pageIds: List<String>): String {
        val encoded = URLEncoder.encode(pageIds.joinToString("|"), Charsets.UTF_8.name())
        return "https://en.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&exintro=1&exchars=4000&pageids=$encoded&format=json"
    }

    internal fun buildOpenAlexSearchUrl(query: String): String {
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        return "https://api.openalex.org/works?search=$encoded&per-page=4&select=id,doi,title,publication_year,authorships,abstract_inverted_index"
    }

    internal fun buildEuropePmcSearchUrl(query: String): String {
        val sanitized = query.replace(Regex("[()\"]"), " ").replace(Regex("\\s+"), " ").trim()
        val encoded = URLEncoder.encode("($sanitized) AND OPEN_ACCESS:Y", Charsets.UTF_8.name())
        return "https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=$encoded&format=json&pageSize=4&resultType=core"
    }

    internal fun parseWikipediaSearch(
        searchRoot: JsonElement,
        extractsRoot: JsonElement? = null,
        retrievedAt: Long = System.currentTimeMillis(),
    ): List<ResearchSource> {
        val results = searchRoot.jsonObject["query"]?.jsonObject?.get("search")?.jsonArray ?: return emptyList()
        val candidates = results.mapNotNull { element ->
            val item = element.jsonObject
            val title = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val pageId = item["pageid"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isBlank() || pageId.isBlank()) return@mapNotNull null
            val snippet = item["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty()
                .replace(Regex("<[^>]+>"), " ")
                .replace("&quot;", "\"").replace("&#039;", "'")
                .replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
            ResearchSource(
                title = title,
                sourceUrl = "https://en.wikipedia.org/?curid=$pageId",
                provider = "Wikipedia",
                snippet = snippet.take(600),
            ) to pageId
        }
        if (candidates.isEmpty()) return emptyList()
        val extracts = extractsRoot?.let { root ->
            runCatching {
                val pages = root.jsonObject["query"]?.jsonObject?.get("pages")?.jsonObject ?: return@runCatching emptyMap()
                pages.values.mapNotNull { page ->
                    val item = page.jsonObject
                    val id = item["pageid"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val excerpt = item["extract"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    id to excerpt
                }.toMap()
            }.getOrDefault(emptyMap())
        }.orEmpty()
        return candidates.map { (source, id) ->
            source.copy(excerpt = extracts[id].orEmpty().take(1800), retrievedAtEpochMs = retrievedAt)
        }
    }

    internal fun parseOpenAlexResponse(
        root: JsonElement,
        retrievedAt: Long = System.currentTimeMillis(),
    ): List<ResearchSource> {
        val results = root.jsonObject["results"]?.jsonArray ?: return emptyList()
        return results.mapNotNull { element ->
            val item = element.jsonObject
            val title = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val id = item["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isBlank() || id.isBlank()) return@mapNotNull null
            val doi = item["doi"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val year = item["publication_year"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            val authors = item["authorships"]?.jsonArray.orEmpty().take(3).mapNotNull { author ->
                author.jsonObject["author"]?.jsonObject?.get("display_name")?.jsonPrimitive?.contentOrNull
            }
            val abstractIndex = runCatching { item["abstract_inverted_index"]?.jsonObject }.getOrNull()
            val abstractWords = mutableMapOf<Int, String>()
            abstractIndex?.forEach { (word, positions) ->
                runCatching {
                    positions.jsonArray.forEach { position ->
                        position.jsonPrimitive.contentOrNull?.toIntOrNull()?.let { abstractWords[it] = word }
                    }
                }
            }
            ResearchSource(
                title = title,
                sourceUrl = doi ?: id,
                provider = "OpenAlex",
                snippet = buildString {
                    if (year != null) append("Published $year")
                    if (authors.isNotEmpty()) append(if (isEmpty()) "Authors: " else " · Authors: ").append(authors.joinToString(", "))
                },
                publishedYear = year,
                doi = doi,
                excerpt = abstractWords.toSortedMap().values.joinToString(" ").take(1800),
                retrievedAtEpochMs = retrievedAt,
            )
        }
    }

    internal fun parseEuropePmcResponse(
        root: JsonElement,
        fullTextXmlFetcher: (pmcid: String) -> String = { "" },
        retrievedAt: Long = System.currentTimeMillis(),
    ): List<ResearchSource> {
        val results = root.jsonObject["resultList"]?.jsonObject?.get("result")?.jsonArray ?: return emptyList()
        return results.take(3).mapIndexedNotNull { index, element ->
            val item = element.jsonObject
            val title = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val pmcid = item["pmcid"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val openAccess = item["isOpenAccess"]?.jsonPrimitive?.contentOrNull
                ?.equals("Y", true) == true
            if (title.isBlank() || !openAccess || !pmcid.matches(Regex("(?i)PMC[0-9]+"))) {
                return@mapIndexedNotNull null
            }
            val doi = item["doi"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val year = item["firstPublicationDate"]?.jsonPrimitive?.contentOrNull
                ?.take(4)?.toIntOrNull()
            val authors = item["authorString"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val xml = if (index < 2) {
                try {
                    fullTextXmlFetcher(pmcid)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ""
                }
            } else ""
            val fullText = extractArticleText(xml).take(12_000)
            ResearchSource(
                title = title,
                sourceUrl = "https://europepmc.org/articles/$pmcid",
                provider = if (fullText.isNotBlank()) "Europe PMC · Open Access full text" else "Europe PMC · OA abstract only",
                snippet = buildString {
                    if (year != null) append("Published $year")
                    if (authors.isNotBlank()) append(if (isEmpty()) "Authors: " else " · Authors: ").append(authors.take(240))
                },
                publishedYear = year,
                doi = doi,
                excerpt = fullText.ifBlank { item["abstractText"]?.jsonPrimitive?.contentOrNull.orEmpty() }.take(10_000),
                retrievedAtEpochMs = retrievedAt,
            )
        }
    }

    private fun wikipedia(query: String): List<ResearchSource> {
        val searchRoot = getJson(buildWikipediaSearchUrl(query))
        val pageIds = searchRoot.jsonObject["query"]?.jsonObject?.get("search")?.jsonArray.orEmpty()
            .mapNotNull { it.jsonObject["pageid"]?.jsonPrimitive?.contentOrNull }
        val extractsRoot = if (pageIds.isNotEmpty()) {
            runCatching { getJson(buildWikipediaExtractsUrl(pageIds)) }.getOrNull()
        } else null
        return parseWikipediaSearch(searchRoot, extractsRoot)
    }

    private fun openAlex(query: String): List<ResearchSource> =
        parseOpenAlexResponse(getJson(buildOpenAlexSearchUrl(query)))

    /**
     * Europe PMC provides full-text XML for open-access PMC articles. Only records explicitly
     * marked open access with a PMCID are fetched; other records remain metadata-only leads.
     * Extracted text is bounded and still requires human claim review.
     */
    private fun europePmc(query: String): List<ResearchSource> =
        parseEuropePmcResponse(
            root = getJson(buildEuropePmcSearchUrl(query)),
            fullTextXmlFetcher = { pmcid ->
                getText(
                    "https://www.ebi.ac.uk/europepmc/webservices/rest/$pmcid/fullTextXML",
                    setOf("www.ebi.ac.uk"),
                )
            },
        )

    internal fun extractArticleText(xml: String): String {
        if (xml.isBlank() || xml.length > 2_000_000) return ""
        val body = Regex("(?is)<body[^>]*>(.*?)</body>").find(xml)?.groupValues?.get(1).orEmpty()
        if (body.isBlank()) return ""
        return body
            .replace(Regex("(?is)<(script|style|fig|table-wrap|ref-list|ack|supplementary-material)\\b[^>]*>.*?</\\1\\s*>"), " ")
            .replace(Regex("(?is)<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&#160;", " ")
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'")
            .replace(Regex("&#(\\d+);")) { match ->
                match.groupValues[1].toIntOrNull()?.takeIf { it in 1..0x10FFFF }
                    ?.let { String(Character.toChars(it)) }.orEmpty()
            }
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun getText(address: String, allowedHosts: Set<String>): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept", "application/xml,text/xml")
        try {
            val code = connection.responseCode
            check(code in 200..299) {
                val retryAfter = connection.getHeaderField("Retry-After")?.let { " (Retry-After: $it)" }.orEmpty()
                "Research provider returned HTTP $code$retryAfter"
            }
            val finalUri = URI(connection.url.toString())
            require(finalUri.scheme.equals("https", true) && finalUri.host?.lowercase() in allowedHosts) {
                "Research provider redirected outside the trusted HTTPS endpoints"
            }
            return connection.inputStream.bufferedReader().use { reader ->
                val output = StringBuilder()
                val buffer = CharArray(8192)
                var total = 0
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 2_000_000) { "Research XML exceeded the size limit" }
                    output.append(buffer, 0, count)
                }
                output.toString()
            }
        } finally {
            connection.disconnect()
        }
    }

    private val stopWords = setOf(
        "the", "and", "for", "with", "from", "that", "this", "what", "when",
        "where", "which", "about", "into", "does", "have", "will", "could",
        "would", "should", "their", "there", "these", "those", "your", "they",
        "them", "then", "than", "also", "how", "why", "one", "two",
    )

    private fun tokens(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 2 && it !in stopWords }
            .map { token ->
                when {
                    token.length > 5 && token.endsWith("ies") -> token.dropLast(3) + "y"
                    token.length > 4 && token.endsWith("s") -> token.dropLast(1)
                    else -> token
                }
            }

    private fun getJson(address: String): JsonElement {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 12_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept", "application/json")
        try {
            val code = connection.responseCode
            check(code in 200..299) {
                val retryAfter = connection.getHeaderField("Retry-After")?.let { " (Retry-After: $it)" }.orEmpty()
                "Research provider returned HTTP $code$retryAfter"
            }
            val finalUri = URI(connection.url.toString())
            require(finalUri.scheme.equals("https", true) && finalUri.host?.lowercase() in
                setOf("en.wikipedia.org", "api.openalex.org", "www.ebi.ac.uk")
            ) { "Research provider redirected outside the trusted HTTPS endpoints" }
            val body = connection.inputStream.use { input ->
                val output = StringBuilder()
                val reader = input.bufferedReader()
                val buffer = CharArray(8192)
                var total = 0
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 1_500_000) { "Research response exceeded the size limit" }
                    output.append(buffer, 0, count)
                }
                output.toString()
            }
            return json.parseToJsonElement(body)
        } finally {
            connection.disconnect()
        }
    }
}
