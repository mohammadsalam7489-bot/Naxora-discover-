package com.example.data

import android.content.Context
import android.util.Log
import com.example.data.ai.AiWebsiteSearchService
import com.example.data.local.CatalogSeedData
import com.example.data.local.GovernmentDirectoryLoader
import com.example.data.local.WebNexusDao
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.network.LinkCheckResult
import com.example.data.network.LinkVerifier
import com.example.data.network.LiveOtaPatchService
import com.example.data.network.LiveWebDiscoveryService
import com.example.model.DiscoverySearchResult
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "WebsiteRepo"
private const val MAX_SESSION_CACHE_ENTRIES = 30

private val GOVT_INTENT_KEYWORDS = setOf(
    "aadhaar", "aadhar", "uidai", "pan card", "pan", "incometax", "income tax", "itr",
    "passport", "voter", "epic", "eci", "digilocker", "driving licence", "driving license",
    "parivahan", "challan", "vahan", "sarathi", "epfo", "provident fund", "uan", "eshram",
    "e-shram", "pm kisan", "pmkisan", "scholarship", "cpgrams", "grievance", "consumer helpline",
    "cybercrime", "cyber crime", "rti", "gst", "india post", "speed post", "irctc", "umang",
    "myscheme", "sarkari", "government", "govt", "ration card", "pension", "yojana"
)

private val QUERY_STOPWORDS = setOf(
    "i", "want", "to", "for", "a", "an", "the", "my", "me", "where", "can", "how",
    "do", "need", "apply", "check", "update", "get", "find", "online", "is", "in",
    "of", "on", "with", "from", "please", "website", "site", "portal", "link", "app",
    "and", "or", "but", "not", "are", "was", "were", "will", "have", "has", "had",
    "this", "that", "these", "those", "here", "there", "what", "which", "who", "when",
    "why", "service", "services", "info", "information", "details", "about",
    "kare", "karna", "hai", "chahiye", "kaise", "kaha", "ka", "ki", "ko", "se", "aur"
)

sealed interface SearchOutcome {
    data class Success(val data: DiscoverySearchResult) : SearchOutcome
    data class ErrorWithLocalFallback(
        val errorMessage: String,
        val localMatches: DiscoverySearchResult?
    ) : SearchOutcome
}

data class GovtSearchOutcome(
    val query: String,
    val understoodIntent: String,
    val matches: List<WebsiteEntry>,
    val usedAiMatcher: Boolean
)

class WebsiteDiscoveryRepository(
    private val dao: WebNexusDao,
    private val appContext: Context? = null,
    private val aiService: AiWebsiteSearchService = AiWebsiteSearchService(),
    private val linkVerifier: LinkVerifier = LinkVerifier(),
    private val liveWebDiscovery: LiveWebDiscoveryService = LiveWebDiscoveryService(linkVerifier)
) {
    // Ephemeral in-memory session cache only (no user search history or data stored on disk/cloud)
    private val sessionCache = ConcurrentHashMap<String, DiscoverySearchResult>()

    suspend fun ensureCatalogSeeded() {
        val approvedGovt = if (appContext != null) {
            GovernmentDirectoryLoader.loadApprovedServices(appContext)
        } else {
            CatalogSeedData.approvedGovernmentServices
        }
        val nonGovt = CatalogSeedData.curatedWebsites.filter {
            it.category != WebsiteCategory.GOVERNMENT_SERVICES
        }
        val baseCatalog = approvedGovt + nonGovt
        val expectedCatalog = LiveOtaPatchService.mergeWebsites(
            baseWebsites = baseCatalog,
            extraWebsites = LiveOtaPatchService.getStoredExtraWebsites(appContext)
        )

        val existing = dao.getAllWebsitesOnce()
        val expectedSignature = expectedCatalog.associate { it.id to it.officialUrl }
        val existingSignature = existing.associate { it.id to it.officialUrl }

        if (existing.size != expectedCatalog.size || existingSignature != expectedSignature) {
            dao.clearAllWebsites()
            dao.insertWebsites(expectedCatalog.map { it.toEntity() })
        }
    }

    fun observeCatalog(): Flow<List<WebsiteEntry>> =
        dao.observeAllWebsites().map { sites -> sites.map { it.toDomain() } }

    suspend fun verifySingleLink(website: WebsiteEntry): LinkCheckResult {
        val result = linkVerifier.verifyLiveReachability(website.officialUrl)
        if (website.category == WebsiteCategory.GOVERNMENT_SERVICES) {
            val definitiveBroken = result.httpCode == 404 || result.httpCode == 410
            if (result.unexpectedRedirect || definitiveBroken) {
                dao.updateWebsiteStatus(
                    id = website.id,
                    enabled = false,
                    checkedDate = "Disabled (verify failed)"
                )
            }
        }
        return result
    }

    suspend fun searchApprovedGovtDirectory(rawQuery: String): GovtSearchOutcome {
        val query = rawQuery.trim()
        ensureCatalogSeeded()

        val approvedGovt = dao.getAllWebsitesOnce()
            .map { it.toDomain() }
            .filter { it.category == WebsiteCategory.GOVERNMENT_SERVICES && it.isEnabled }

        if (query.isBlank()) {
            return GovtSearchOutcome(
                query = "",
                understoodIntent = "",
                matches = approvedGovt,
                usedAiMatcher = false
            )
        }

        return try {
            val aiMatch = aiService.matchApprovedGovtServices(query, approvedGovt)
            val byId = approvedGovt.associateBy { it.id }
            val matchedEntries = aiMatch.matchedRecords.mapNotNull { pick ->
                val entry = byId[pick.id] ?: return@mapNotNull null
                entry.copy(
                    matchReason = pick.matchReason.ifBlank { entry.description },
                    relevanceScore = pick.relevanceScore
                )
            }.sortedByDescending { it.relevanceScore }

            GovtSearchOutcome(
                query = query,
                understoodIntent = aiMatch.understoodIntent,
                matches = matchedEntries,
                usedAiMatcher = true
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException
            ) {
                throw e
            }
            Log.w(TAG, "Govt AI matcher unavailable; using verified local matcher: ${e.message}")
            val localMatches = matchApprovedGovtLocally(query, approvedGovt)
            GovtSearchOutcome(
                query = query,
                understoodIntent = if (localMatches.isNotEmpty()) {
                    "Matched in approved official government directory"
                } else {
                    "No matching service in approved government directory"
                },
                matches = localMatches,
                usedAiMatcher = false
            )
        }
    }

    suspend fun search(
        rawQuery: String,
        forceRefresh: Boolean = false
    ): SearchOutcome {
        val query = rawQuery.trim()
        val normalized = normalizeQuery(query)
        ensureCatalogSeeded()

        val catalog = dao.getAllWebsitesOnce()
            .map { it.toDomain() }
            .filter { it.isEnabled }

        // 1. Check ephemeral in-memory session cache for repeat queries in the current session
        if (!forceRefresh) {
            sessionCache[normalized]?.let { cached ->
                return SearchOutcome.Success(cached.copy(query = query, fromCache = true))
            }
        }

        val queryHasGovtIntent = isGovernmentIntentQuery(query)

        // 2. Run AI Search (searching structured catalog first; NEVER generating govt URLs)
        return try {
            val aiPayload = aiService.searchWebsites(query, catalog)
            val catalogById = catalog.associateBy { it.id }

            val curatedHits = aiPayload.catalogMatches.mapNotNull { pick ->
                val base = catalogById[pick.id] ?: return@mapNotNull null
                base.copy(
                    matchReason = pick.matchReason.ifBlank { base.description },
                    relevanceScore = pick.relevanceScore
                )
            }

            // HARD SAFETY RULE: Never allow AI to generate or inject government URLs
            val allowDiscoveredSites = !queryHasGovtIntent &&
                aiPayload.primaryCategory != WebsiteCategory.GOVERNMENT_SERVICES

            val seenDomains = curatedHits.map { it.domain.lowercase() }.toMutableSet()
            val discoveredHits = if (allowDiscoveredSites) {
                coroutineScope {
                    aiPayload.discoveredSites
                        .filterNot { isPotentialGovtSite(it.categoryId, it.officialUrl, it.name) }
                        .take(4)
                        .map { raw ->
                            async {
                                val check = linkVerifier.verifyLiveReachability(raw.officialUrl)
                                val cleanUrl = check.sanitizedUrl ?: return@async null
                                val domain = check.domain
                                if (domain.isBlank() || domain in seenDomains) return@async null
                                if (isGovOrNicDomain(domain)) return@async null
                                AiWebsiteSearchService.mapDiscoveredToEntry(
                                    raw = raw,
                                    cleanUrl = cleanUrl,
                                    domain = domain,
                                    trustStatus = check.status
                                )
                            }
                        }
                        .awaitAll()
                        .filterNotNull()
                        .filter { seenDomains.add(it.domain.lowercase()) }
                }
            } else {
                emptyList()
            }

            val liveSupplementHits = if (allowDiscoveredSites && (discoveredHits.isEmpty() || (curatedHits.size + discoveredHits.size) < 4)) {
                liveWebDiscovery.discoverWebsites(
                    rawQuery = query,
                    detectedCategory = aiPayload.primaryCategory,
                    excludeDomains = seenDomains,
                    limit = 3
                ).filter { seenDomains.add(it.domain.lowercase()) }
            } else {
                emptyList()
            }

            val combined = (curatedHits + discoveredHits + liveSupplementHits)
                .distinctBy { resultDedupeKey(it) }
                .sortedByDescending { it.relevanceScore }

            val finalResults = when {
                combined.isNotEmpty() -> combined
                queryHasGovtIntent -> matchApprovedGovtLocally(
                    query,
                    catalog.filter { it.category == WebsiteCategory.GOVERNMENT_SERVICES }
                )
                else -> matchLocalCatalog(query, catalog)
            }

            val result = DiscoverySearchResult(
                query = query,
                understoodIntent = aiPayload.understoodIntent,
                detectedLanguage = aiPayload.detectedLanguage,
                primaryCategory = if (queryHasGovtIntent) WebsiteCategory.GOVERNMENT_SERVICES else aiPayload.primaryCategory,
                results = finalResults,
                relatedSearches = if (queryHasGovtIntent) emptyList() else aiPayload.relatedSearches,
                usedAiSearch = true,
                fromCache = false
            )

            if (finalResults.isNotEmpty()) {
                if (sessionCache.size >= MAX_SESSION_CACHE_ENTRIES) {
                    sessionCache.clear()
                }
                sessionCache[normalized] = result
            }
            SearchOutcome.Success(result)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException
            ) {
                throw e
            }
            Log.w(
                TAG,
                "AI website search unavailable for '$query' (${e.javaClass.simpleName}: ${e.message}); switching to 24/7 Live Web Discovery"
            )
            val localMatches = if (queryHasGovtIntent) {
                matchApprovedGovtLocally(
                    query,
                    catalog.filter { it.category == WebsiteCategory.GOVERNMENT_SERVICES }
                )
            } else {
                matchLocalCatalog(query, catalog)
            }

            val queryIntents = LiveWebDiscoveryService.detectSearchIntents(query)
            val intentCategory = detectCategoryIntent(query)
            val liveWebMatches = if (!queryHasGovtIntent) {
                liveWebDiscovery.discoverWebsites(
                    rawQuery = query,
                    detectedCategory = intentCategory ?: WebsiteCategory.OTHER_SERVICES,
                    excludeDomains = localMatches.map { it.domain.lowercase() }.toSet(),
                    limit = 6
                )
            } else {
                emptyList()
            }

            val mergedMatches = (localMatches + liveWebMatches)
                .distinctBy { resultDedupeKey(it) }
                .sortedByDescending { it.relevanceScore }

            val finalMatches = when {
                mergedMatches.isNotEmpty() -> mergedMatches
                else -> {
                    val catMatches = if (intentCategory != null) {
                        catalog.filter { it.category == intentCategory }.take(6)
                    } else emptyList()
                    catMatches.ifEmpty { catalog.take(6) }
                }
            }

            val topCat = intentCategory
                ?: finalMatches.firstOrNull()?.category
                ?: WebsiteCategory.OTHER_SERVICES
            val intentSummary = when {
                liveWebMatches.isNotEmpty() && queryIntents.wantsPlayStoreApp ->
                    "Live Play Store & Web discovery for \"$query\""
                liveWebMatches.isNotEmpty() && queryIntents.wantsFree ->
                    "Free verified websites & tools for \"$query\""
                liveWebMatches.isNotEmpty() ->
                    "Live 24/7 web discovery for \"$query\""
                else ->
                    "Verified catalog matches for \"$query\""
            }
            val fallbackResult = DiscoverySearchResult(
                query = query,
                understoodIntent = intentSummary,
                detectedLanguage = if (liveWebMatches.isNotEmpty()) "Live 24/7 • No API Key" else "Verified Catalog",
                primaryCategory = topCat,
                results = finalMatches,
                relatedSearches = emptyList(),
                usedAiSearch = false,
                fromCache = false
            )
            if (liveWebMatches.isNotEmpty()) {
                if (sessionCache.size >= MAX_SESSION_CACHE_ENTRIES) {
                    sessionCache.clear()
                }
                sessionCache[normalized] = fallbackResult
            }
            SearchOutcome.Success(fallbackResult)
        }
    }

    fun matchApprovedGovtLocally(query: String, approvedGovtCatalog: List<WebsiteEntry>): List<WebsiteEntry> {
        val normalizedQuery = query.lowercase().trim()
        if (normalizedQuery.isBlank()) return approvedGovtCatalog

        val tokens = normalizedQuery
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in QUERY_STOPWORDS }

        if (tokens.isEmpty()) return emptyList()

        return approvedGovtCatalog.filter { it.isEnabled }.mapNotNull { site ->
            var score = 0
            val nameLower = site.name.lowercase()
            val descLower = site.description.lowercase()
            val subLower = site.subcategory.lowercase()
            val deptLower = site.departmentOrAgency.lowercase()
            val keywordsLower = site.keywords.map { it.lowercase() }

            if (keywordsLower.any { kw ->
                    kw.split(Regex("\\s+")).any { word -> word.length >= 3 && word !in QUERY_STOPWORDS } &&
                        Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(normalizedQuery)
                }
            ) {
                score += 65
            }
            tokens.forEach { token ->
                val wordPrefixRegex = Regex("\\b${Regex.escape(token)}")
                if (wordPrefixRegex.containsMatchIn(nameLower)) score += 38
                if (keywordsLower.any { wordPrefixRegex.containsMatchIn(it) }) score += 30
                if (wordPrefixRegex.containsMatchIn(deptLower)) score += 16
                if (wordPrefixRegex.containsMatchIn(subLower)) score += 12
                if (wordPrefixRegex.containsMatchIn(descLower)) score += 10
                if (site.features.any { wordPrefixRegex.containsMatchIn(it.lowercase()) }) score += 8
            }

            if (score >= 28) {
                site.copy(
                    relevanceScore = score.coerceAtMost(100),
                    matchReason = "Matched in approved Government directory (${site.departmentOrAgency.ifBlank { site.subcategory }})"
                )
            } else {
                null
            }
        }.sortedByDescending { it.relevanceScore }
    }

    fun detectCategoryIntent(query: String): WebsiteCategory? {
        val q = query.lowercase().trim()
        val shoppingWords = listOf(
            "shop", "buy", "store", "deal", "kharid", "saman", "kapde", "shoes", "cloth",
            "flipkart", "amazon", "myntra", "ajio", "meesho", "zepto", "blinkit", "grocery", "mall", "market"
        )
        if (shoppingWords.any { q.contains(it) }) return WebsiteCategory.SHOPPING

        val govtWords = listOf(
            "sarkari", "govt", "government", "pan", "aadhaar", "passport", "voter",
            "licence", "parivahan", "epfo", "pf", "pension", "ration", "yojana", "scheme"
        )
        if (govtWords.any { q.contains(it) }) return WebsiteCategory.GOVERNMENT_SERVICES

        val entertainWords = listOf(
            "movie", "film", "cinema", "video", "song", "music", "gaana", "gaane", "dekh", "sunna",
            "youtube", "spotify", "netflix", "prime"
        )
        if (entertainWords.any { q.contains(it) }) return WebsiteCategory.ENTERTAINMENT

        val gameWords = listOf("game", "play", "khel", "chess", "poki", "gaming")
        if (gameWords.any { q.contains(it) }) return WebsiteCategory.GAMING

        val eduWords = listOf("study", "learn", "padh", "class", "course", "college", "school", "math", "exam", "coding")
        if (eduWords.any { q.contains(it) }) return WebsiteCategory.EDUCATION

        val docWords = listOf("pdf", "doc", "document", "convert", "merge", "resume", "cv")
        if (docWords.any { q.contains(it) }) return WebsiteCategory.DOCUMENTS_PDF

        val imgWords = listOf("photo", "image", "background", "bg remover", "remove bg", "logo", "design", "edit photo")
        if (imgWords.any { q.contains(it) }) return WebsiteCategory.IMAGE_DESIGN

        val audioWords = listOf("vocal", "stem", "audio", "voice", "karaoke")
        if (audioWords.any { q.contains(it) }) return WebsiteCategory.AUDIO_MUSIC

        val devWords = listOf("code", "dev", "github", "hosting", "builder")
        if (devWords.any { q.contains(it) }) return WebsiteCategory.WEB_APP_DEV

        val aiWords = listOf("ai", "chat", "gpt", "assistant", "bot")
        if (aiWords.any { q.contains(it) }) return WebsiteCategory.AI_TOOLS

        return null
    }

    fun matchLocalCatalog(query: String, catalog: List<WebsiteEntry>): List<WebsiteEntry> {
        val detectedCat = detectCategoryIntent(query)
        val tokens = query.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in QUERY_STOPWORDS }

        return catalog.filter { it.isEnabled }.mapNotNull { site ->
            var matchScore = 0
            val nameLower = site.name.lowercase()
            val descLower = site.description.lowercase()
            val subLower = site.subcategory.lowercase()
            val catLower = site.category.displayName.lowercase()
            val keywordsLower = site.keywords.map { it.lowercase() }

            if (query.lowercase() in keywordsLower || keywordsLower.any { query.lowercase().contains(it) }) {
                matchScore += 60
            }
            tokens.forEach { token ->
                if (nameLower.contains(token)) matchScore += 30
                if (keywordsLower.any { it.contains(token) }) matchScore += 22
                if (subLower.contains(token) || catLower.contains(token)) matchScore += 15
                if (descLower.contains(token)) matchScore += 10
                if (site.features.any { it.lowercase().contains(token) }) matchScore += 8
            }

            if (matchScore >= 18) {
                val categoryBoost = if (detectedCat != null && site.category == detectedCat) 15 else 0
                site.copy(
                    relevanceScore = (matchScore + categoryBoost).coerceAtMost(100),
                    matchReason = "Matched in curated catalog (${site.subcategory})"
                )
            } else null
        }.sortedByDescending { it.relevanceScore }.take(6)
    }

    private fun isGovernmentIntentQuery(query: String): Boolean {
        val q = query.lowercase()
        return GOVT_INTENT_KEYWORDS.any { keyword ->
            Regex("\\b${Regex.escape(keyword)}\\b").containsMatchIn(q)
        }
    }

    private fun isPotentialGovtSite(categoryId: String, url: String, name: String): Boolean {
        if (categoryId.equals(WebsiteCategory.GOVERNMENT_SERVICES.id, ignoreCase = true)) return true
        if (isGovOrNicDomain(url)) return true
        val lowerName = name.lowercase()
        return lowerName.contains("aadhaar") || lowerName.contains("pan card") ||
            lowerName.contains("passport seva") || lowerName.contains("parivahan") ||
            lowerName.contains("digilocker") || lowerName.contains("epfo")
    }

    private fun isGovOrNicDomain(urlOrHost: String): Boolean {
        val lower = urlOrHost.lowercase()
        return lower.contains(".gov") || lower.contains(".nic.")
    }

    private fun resultDedupeKey(entry: WebsiteEntry): String {
        val dom = entry.domain.lowercase()
        return if (dom == "play.google.com") entry.officialUrl.lowercase() else dom
    }

    private fun normalizeQuery(query: String): String =
        query.trim().lowercase().replace(Regex("\\s+"), " ")
}
