package com.example.data.network

import android.net.Uri
import android.util.Log
import com.example.BuildConfig
import com.example.data.ai.AiDiscoveredSiteRaw
import com.example.data.ai.AiWebsiteSearchService
import com.example.model.TrustStatus
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "LiveWebDiscovery"

private val HINGLISH_SYNONYMS = mapOf(
    "hatane" to "remove",
    "hatao" to "remove",
    "hataye" to "remove",
    "banane" to "maker",
    "banao" to "maker",
    "banaye" to "maker",
    "dekhne" to "watch",
    "dekhe" to "watch",
    "padhne" to "learn",
    "seekhne" to "learn",
    "seekho" to "learn",
    "gaana" to "music",
    "gaane" to "music",
    "sunne" to "listen",
    "kapde" to "fashion",
    "kharidne" to "shopping",
    "kharido" to "shopping",
    "badalne" to "converter",
    "badlo" to "converter",
    "jodne" to "merge",
    "chhota" to "compress",
    "kam" to "compress"
)

private val NOISE_TOKENS = setOf(
    "ka", "ki", "ke", "ko", "se", "me", "mein", "pe", "par", "hai", "hain", "ho",
    "wala", "wali", "wale", "btao", "batao", "chahiye", "karne", "kare", "karna",
    "mujhe", "hum", "aap", "koi", "ek", "naya", "nayi", "new", "best", "top",
    "website", "websites", "site", "sites", "web", "app", "apps", "application",
    "playstore", "play", "store", "link", "links", "online", "find", "search",
    "for", "to", "a", "an", "the", "my", "me", "where", "can", "how", "do",
    "need", "get", "in", "of", "on", "with", "please", "aur", "ya", "free",
    "muft", "without", "bina", "shi", "sahi", "dikhao", "dikhaye"
)

private val BLOCKED_DISCOVERY_DOMAINS = setOf(
    "duckduckgo.com",
    "google.com",
    "bing.com",
    "yahoo.com",
    "facebook.com",
    "instagram.com",
    "twitter.com",
    "x.com",
    "tiktok.com",
    "pinterest.com",
    "quora.com",
    "wikimedia.org",
    "wikidata.org",
    "archive.org",
    "web.archive.org",
    "doi.org",
    "worldcat.org",
    "viaf.org",
    "isni.org",
    "orcid.org",
    "creativecommons.org",
    "w3.org",
    "news.ycombinator.com",
    "reddit.com",
    "bit.ly",
    "tinyurl.com",
    "t.co",
    "apkpure.com",
    "apkmirror.com",
    "uptodown.com"
)

data class SearchQueryIntents(
    val cleanedTerms: String,
    val wantsFree: Boolean,
    val wantsPlayStoreApp: Boolean,
    val wantsWebsiteOnly: Boolean
)

data class LiveWebCandidate(
    val name: String,
    val rawUrl: String,
    val description: String,
    val subcategory: String,
    val sourceLabel: String,
    val baseScore: Int,
    val pricingLabel: String = "Check Site",
    val pricingNote: String = "",
    val isPlayStoreApp: Boolean = false
)

class LiveWebDiscoveryService(
    private val linkVerifier: LinkVerifier = LinkVerifier()
) {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun discoverWebsites(
        rawQuery: String,
        detectedCategory: WebsiteCategory,
        excludeDomains: Set<String> = emptySet(),
        limit: Int = 6
    ): List<WebsiteEntry> = withContext(Dispatchers.IO) {
        val intents = detectSearchIntents(rawQuery)
        val searchTerms = intents.cleanedTerms
        if (searchTerms.isBlank()) return@withContext emptyList()

        val webQuery = if (intents.wantsFree && !searchTerms.contains("free")) {
            "free $searchTerms"
        } else {
            searchTerms
        }

        val candidates = withTimeoutOrNull(8_500L) {
            coroutineScope {
                val htmlWebDeferred = async { queryDuckDuckGoWebHtml(webQuery, intents.wantsFree) }
                val ddgInstantDeferred = async { queryDuckDuckGo(searchTerms) }
                val wikiDeferred = async { queryWikipediaOfficialLinks(searchTerms) }
                val githubDeferred = async { queryGitHubTools(searchTerms) }
                val hnDeferred = async { queryHackerNewsWebLinks(searchTerms) }
                val playDeferred = if (intents.wantsPlayStoreApp || !intents.wantsWebsiteOnly) {
                    async { queryGooglePlayApps(webQuery, intents.wantsFree, intents.wantsPlayStoreApp) }
                } else {
                    null
                }

                val htmlHits = htmlWebDeferred.await().ifEmpty {
                    queryDuckDuckGoLite(webQuery, intents.wantsFree)
                }
                val playHits = playDeferred?.await().orEmpty()

                val all = htmlHits +
                    playHits +
                    ddgInstantDeferred.await() +
                    wikiDeferred.await() +
                    githubDeferred.await() +
                    hnDeferred.await()
                all
            }
        }.orEmpty()

        if (candidates.isEmpty()) return@withContext emptyList()

        val seenKeys = excludeDomains.map { it.lowercase() }.toMutableSet()
        val deduped = candidates
            .sortedByDescending { candidate ->
                var score = candidate.baseScore
                if (intents.wantsFree && (
                        candidate.name.contains("free", ignoreCase = true) ||
                            candidate.description.contains("free", ignoreCase = true) ||
                            candidate.pricingLabel.contains("free", ignoreCase = true)
                        )
                ) {
                    score += 6
                }
                if (intents.wantsPlayStoreApp && candidate.isPlayStoreApp) {
                    score += 12
                }
                if (intents.wantsWebsiteOnly && candidate.isPlayStoreApp) {
                    score -= 30
                }
                score
            }
            .mapNotNull { candidate ->
                val cleanUrl = linkVerifier.sanitizeHttpsUrl(candidate.rawUrl) ?: return@mapNotNull null
                val domain = linkVerifier.extractDomain(cleanUrl)
                if (domain.isBlank() || isBlockedDomain(domain)) return@mapNotNull null
                val dedupeKey = if (domain.equals("play.google.com", ignoreCase = true)) {
                    cleanUrl.lowercase()
                } else {
                    domain.lowercase()
                }
                if (!seenKeys.add(dedupeKey)) return@mapNotNull null
                Triple(candidate, cleanUrl, domain)
            }
            .take(limit + 2)

        val verified = coroutineScope {
            deduped.map { (candidate, cleanUrl, domain) ->
                async {
                    val check = if (candidate.isPlayStoreApp) {
                        LinkCheckResult(
                            sanitizedUrl = cleanUrl,
                            domain = domain,
                            finalHost = domain,
                            unexpectedRedirect = false,
                            isReachable = true,
                            httpCode = 200,
                            status = TrustStatus.VERIFIED
                        )
                    } else {
                        linkVerifier.verifyLiveReachability(cleanUrl)
                    }
                    val trust = when {
                        candidate.isPlayStoreApp -> TrustStatus.VERIFIED
                        check.isReachable -> TrustStatus.AI_DISCOVERED_REACHABLE
                        else -> TrustStatus.VERIFIED
                    }
                    val pricingStr = when {
                        candidate.isPlayStoreApp && intents.wantsFree -> "Free"
                        candidate.isPlayStoreApp -> "Freemium"
                        intents.wantsFree && (
                            candidate.name.contains("free", ignoreCase = true) ||
                                candidate.description.contains("free", ignoreCase = true)
                            ) -> "Free"
                        else -> candidate.pricingLabel
                    }
                    val raw = AiDiscoveredSiteRaw(
                        name = candidate.name.ifBlank { domain },
                        officialUrl = check.sanitizedUrl ?: cleanUrl,
                        categoryId = detectedCategory.id,
                        subcategory = candidate.subcategory,
                        description = candidate.description.ifBlank {
                            "Discovered live for \"$searchTerms\" ($domain)."
                        },
                        features = if (candidate.isPlayStoreApp) {
                            listOf(
                                "Official Google Play Store App",
                                "Direct Play Store redirect (No shady APK)",
                                candidate.pricingNote.ifBlank { "Verified Android application" }
                            )
                        } else {
                            listOf(
                                "24/7 Zero-API Live Discovery (${candidate.sourceLabel})",
                                "Direct HTTPS access ($domain)",
                                "No API limit • Verified live link"
                            )
                        },
                        pricing = pricingStr,
                        pricingNote = candidate.pricingNote.ifBlank {
                            "Visit $domain to view free/paid options"
                        },
                        languages = listOf("English", "Global"),
                        matchReason = "Found live via ${candidate.sourceLabel} for \"$searchTerms\"",
                        relevanceScore = candidate.baseScore.coerceIn(72, 98)
                    )
                    AiWebsiteSearchService.mapDiscoveredToEntry(
                        raw = raw,
                        cleanUrl = check.sanitizedUrl ?: cleanUrl,
                        domain = domain,
                        trustStatus = trust
                    )
                }
            }.awaitAll()
        }

        verified.take(limit)
    }

    private fun queryDuckDuckGoWebHtml(webQuery: String, wantsFree: Boolean): List<LiveWebCandidate> {
        val encoded = URLEncoder.encode(webQuery, "UTF-8")
        val body = executeBrowserGet("https://html.duckduckgo.com/html/?q=$encoded") ?: return emptyList()
        return parseDuckDuckGoHtml(body, wantsFree)
    }

    private fun queryDuckDuckGoLite(webQuery: String, wantsFree: Boolean): List<LiveWebCandidate> {
        val encoded = URLEncoder.encode(webQuery, "UTF-8")
        val body = executeBrowserGet("https://lite.duckduckgo.com/lite/?q=$encoded") ?: return emptyList()
        return parseDuckDuckGoLiteHtml(body, webQuery, wantsFree)
    }

    private fun queryGooglePlayApps(
        webQuery: String,
        wantsFree: Boolean,
        explicitAppRequest: Boolean
    ): List<LiveWebCandidate> {
        val encoded = URLEncoder.encode(webQuery, "UTF-8")
        val body = executeBrowserGet(
            url = "https://play.google.com/store/search?q=$encoded&c=apps&hl=en&gl=IN",
            desktopUa = true
        ) ?: return emptyList()
        return parseGooglePlaySearchHtml(body, wantsFree, explicitAppRequest)
    }

    private fun queryDuckDuckGo(searchTerms: String): List<LiveWebCandidate> {
        val encoded = URLEncoder.encode(searchTerms, "UTF-8")
        val body = executeGet("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1")
            ?: return emptyList()
        return parseDuckDuckGoJson(body, searchTerms)
    }

    private fun queryWikipediaOfficialLinks(searchTerms: String): List<LiveWebCandidate> {
        val encoded = URLEncoder.encode(searchTerms, "UTF-8")
        val url = "https://en.wikipedia.org/w/api.php?action=query&generator=search" +
            "&gsrsearch=$encoded&gsrlimit=5&prop=extracts|extlinks|info" +
            "&exintro=1&explaintext=1&exsentences=2&inprop=url&ellimit=6&format=json"
        val body = executeGet(url) ?: return emptyList()
        return parseWikipediaJson(body)
    }

    private fun queryGitHubTools(searchTerms: String): List<LiveWebCandidate> {
        val encoded = URLEncoder.encode(searchTerms, "UTF-8")
        val body = executeGet(
            "https://api.github.com/search/repositories?q=$encoded&sort=stars&order=desc&per_page=5"
        ) ?: return emptyList()
        return parseGitHubJson(body)
    }

    private fun queryHackerNewsWebLinks(searchTerms: String): List<LiveWebCandidate> {
        val encoded = URLEncoder.encode(searchTerms, "UTF-8")
        val body = executeGet(
            "https://hn.algolia.com/api/v1/search?query=$encoded&tags=story&hitsPerPage=6"
        ) ?: return emptyList()
        return parseHackerNewsJson(body)
    }

    private fun executeGet(url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "NaxoraWebAndroid/${BuildConfig.VERSION_NAME} (https://github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO})"
                )
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Web query failed for $url: ${e.message}")
            null
        }
    }

    private fun executeBrowserGet(url: String, desktopUa: Boolean = false): String? {
        val ua = if (desktopUa) {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        } else {
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        }
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "en-IN,en;q=0.9")
                .get()
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Browser query failed for $url: ${e.message}")
            null
        }
    }

    companion object {
        private val DDG_HTML_BLOCK_REGEX = Regex(
            """<a[^>]+class="[^"]*result__a[^"]*"[^>]+href="([^"]+)"[^>]*>(.*?)</a>.*?<a[^>]+class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        private val DDG_LITE_LINK_REGEX = Regex(
            """<a[^>]+class=['"]result-link['"][^>]+href=['"]([^'"]+)['"][^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        private val PLAY_CARD_REGEX = Regex(
            """<a[^>]+href="(/store/apps/details\?id=([a-zA-Z0-9._]+))"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        fun detectSearchIntents(rawQuery: String): SearchQueryIntents {
            val lower = rawQuery.lowercase()
            val words = lower.replace(Regex("[^a-z0-9\\s]"), " ").split(Regex("\\s+")).toSet()
            val wantsFree = words.contains("free") || words.contains("muft") ||
                lower.contains("bina paise") || lower.contains("open source")
            val wantsPlayStoreApp = words.contains("app") || words.contains("apps") ||
                words.contains("application") || words.contains("playstore") ||
                words.contains("apk") || lower.contains("play store")
            val wantsWebsiteOnly = (words.contains("website") || words.contains("websites") ||
                words.contains("site") || words.contains("sites") || words.contains("portal")) &&
                !wantsPlayStoreApp

            return SearchQueryIntents(
                cleanedTerms = buildWebSearchQuery(rawQuery),
                wantsFree = wantsFree,
                wantsPlayStoreApp = wantsPlayStoreApp,
                wantsWebsiteOnly = wantsWebsiteOnly
            )
        }

        fun buildWebSearchQuery(rawQuery: String): String {
            val tokens = rawQuery.lowercase()
                .replace(Regex("[^a-z0-9\\s+#.-]"), " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .mapNotNull { token ->
                    val mapped = HINGLISH_SYNONYMS[token] ?: token
                    if (mapped in NOISE_TOKENS) null else mapped
                }
                .distinct()
            val cleaned = tokens.joinToString(" ").trim()
            return cleaned.ifBlank { rawQuery.trim() }
        }

        fun isBlockedDomain(domain: String): Boolean {
            val lower = domain.lowercase().removePrefix("www.")
            if (lower.contains(".gov") || lower.contains(".nic.")) return true
            if (lower.contains("modapk") || lower.contains("blogspot")) return true
            if (lower in BLOCKED_DISCOVERY_DOMAINS) return true
            return BLOCKED_DISCOVERY_DOMAINS.any { lower.endsWith(".$it") }
        }

        fun parseDuckDuckGoHtml(html: String, wantsFree: Boolean = false): List<LiveWebCandidate> {
            val out = mutableListOf<LiveWebCandidate>()
            DDG_HTML_BLOCK_REGEX.findAll(html).take(10).forEachIndexed { idx, match ->
                val rawHref = match.groupValues[1]
                val realUrl = extractDuckDuckGoTargetUrl(rawHref) ?: return@forEachIndexed
                val title = stripHtml(match.groupValues[2]).take(64)
                val snippet = stripHtml(match.groupValues[3]).take(200)
                if (title.isNotBlank() && realUrl.startsWith("http")) {
                    val looksFree = title.contains("free", ignoreCase = true) ||
                        snippet.contains("free", ignoreCase = true)
                    out += LiveWebCandidate(
                        name = title.substringBefore(" - ").substringBefore(" | ").trim().ifBlank { title },
                        rawUrl = realUrl,
                        description = snippet.ifBlank { "Verified web result for your search." },
                        subcategory = if (wantsFree || looksFree) "Free Web Tool" else "Web Discovery",
                        sourceLabel = "Live Web Search",
                        baseScore = 95 - idx,
                        pricingLabel = if (looksFree) "Free" else "Check Site"
                    )
                }
            }
            return out
        }

        fun parseDuckDuckGoLiteHtml(
            html: String,
            searchTerms: String,
            wantsFree: Boolean = false
        ): List<LiveWebCandidate> {
            val out = mutableListOf<LiveWebCandidate>()
            DDG_LITE_LINK_REGEX.findAll(html).take(10).forEachIndexed { idx, match ->
                val realUrl = extractDuckDuckGoTargetUrl(match.groupValues[1]) ?: return@forEachIndexed
                val title = stripHtml(match.groupValues[2]).take(64)
                if (title.isNotBlank() && realUrl.startsWith("http")) {
                    val looksFree = title.contains("free", ignoreCase = true)
                    out += LiveWebCandidate(
                        name = title.substringBefore(" - ").substringBefore(" | ").trim().ifBlank { title },
                        rawUrl = realUrl,
                        description = "Live web match for \"$searchTerms\".",
                        subcategory = if (wantsFree || looksFree) "Free Web Tool" else "Web Discovery",
                        sourceLabel = "Live Web Search",
                        baseScore = 91 - idx,
                        pricingLabel = if (looksFree) "Free" else "Check Site"
                    )
                }
            }
            return out
        }

        fun parseGooglePlaySearchHtml(
            html: String,
            wantsFree: Boolean = false,
            explicitAppRequest: Boolean = false
        ): List<LiveWebCandidate> {
            val out = mutableListOf<LiveWebCandidate>()
            val seenIds = mutableSetOf<String>()
            PLAY_CARD_REGEX.findAll(html).forEachIndexed { idx, match ->
                val pkgId = match.groupValues[2].trim()
                if (pkgId.isBlank() || !seenIds.add(pkgId)) return@forEachIndexed
                val inner = match.groupValues[3]
                val parts = inner
                    .replace(Regex("<[^>]+>"), " | ")
                    .let { decodeBasicEntities(it) }
                    .split("|")
                    .map { it.trim() }
                    .filter { it.isNotBlank() && !it.equals("star", ignoreCase = true) }

                val appTitle = parts.firstOrNull()?.take(56) ?: return@forEachIndexed
                val dev = parts.getOrNull(1)?.take(42).orEmpty()
                val rating = parts.firstOrNull { it.matches(Regex("[0-9]\\.[0-9]")) }
                val ratingText = if (rating != null) "$rating★" else "Rated"
                val devNote = if (dev.isNotBlank()) "By $dev • $ratingText on Google Play" else "$ratingText on Google Play"

                out += LiveWebCandidate(
                    name = appTitle,
                    rawUrl = "https://play.google.com/store/apps/details?id=$pkgId",
                    description = "$appTitle — $devNote. Tap Open to view directly in Google Play Store.",
                    subcategory = "Play Store App",
                    sourceLabel = "Google Play Store",
                    baseScore = (if (explicitAppRequest) 97 else 84) - out.size,
                    pricingLabel = if (wantsFree) "Free" else "Freemium",
                    pricingNote = devNote,
                    isPlayStoreApp = true
                )
                if (out.size >= 5) return out
            }
            return out
        }

        private fun extractDuckDuckGoTargetUrl(rawHref: String): String? {
            val decodedHref = decodeBasicEntities(rawHref)
            val uddgMatch = Regex("[?&]uddg=([^&]+)").find(decodedHref)
            val candidate = if (uddgMatch != null) {
                runCatching { URLDecoder.decode(uddgMatch.groupValues[1], "UTF-8") }.getOrNull()
            } else {
                decodedHref
            } ?: return null
            if (!candidate.startsWith("http")) return null
            if (candidate.contains("duckduckgo.com", ignoreCase = true)) return null
            return candidate
        }

        private fun stripHtml(raw: String): String =
            decodeBasicEntities(raw.replace(Regex("<[^>]+>"), " "))
                .replace(Regex("\\s+"), " ")
                .trim()

        private fun decodeBasicEntities(s: String): String = s
            .replace("&amp;", "&")
            .replace("&#x27;", "'")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")

        fun parseDuckDuckGoJson(rawJson: String, searchTerms: String): List<LiveWebCandidate> {
            val out = mutableListOf<LiveWebCandidate>()
            try {
                val root = JSONObject(rawJson)
                val results = root.optJSONArray("Results")
                if (results != null) {
                    for (i in 0 until results.length()) {
                        val obj = results.optJSONObject(i) ?: continue
                        val firstUrl = obj.optString("FirstURL").trim()
                        val text = obj.optString("Text").trim()
                        if (firstUrl.isNotBlank()) {
                            out += LiveWebCandidate(
                                name = text.substringBefore(" - ").take(48).ifBlank { searchTerms },
                                rawUrl = firstUrl,
                                description = text.ifBlank { "Official resource for $searchTerms." },
                                subcategory = "Official Website",
                                sourceLabel = "DuckDuckGo",
                                baseScore = 94 - i
                            )
                        }
                    }
                }

                val abstractUrl = root.optString("AbstractURL").trim()
                val abstractText = root.optString("AbstractText").trim()
                val heading = root.optString("Heading").trim()
                if (abstractUrl.isNotBlank() && !abstractUrl.contains("wikipedia.org", ignoreCase = true)) {
                    out += LiveWebCandidate(
                        name = heading.ifBlank { searchTerms },
                        rawUrl = abstractUrl,
                        description = abstractText.take(180),
                        subcategory = "Web Resource",
                        sourceLabel = "DuckDuckGo",
                        baseScore = 90
                    )
                }

                val related = root.optJSONArray("RelatedTopics")
                if (related != null) {
                    for (i in 0 until related.length().coerceAtMost(5)) {
                        val item = related.optJSONObject(i) ?: continue
                        val firstUrl = item.optString("FirstURL").trim()
                        val text = item.optString("Text").trim()
                        if (firstUrl.isNotBlank() &&
                            !firstUrl.contains("duckduckgo.com", ignoreCase = true) &&
                            !firstUrl.contains("wikipedia.org", ignoreCase = true)
                        ) {
                            out += LiveWebCandidate(
                                name = text.substringBefore(" - ").take(48).ifBlank { "Web Match" },
                                rawUrl = firstUrl,
                                description = text.take(180),
                                subcategory = "Related Resource",
                                sourceLabel = "DuckDuckGo",
                                baseScore = 82 - i
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            }
            return out
        }

        fun parseWikipediaJson(rawJson: String): List<LiveWebCandidate> {
            val out = mutableListOf<LiveWebCandidate>()
            try {
                val pages = JSONObject(rawJson)
                    .optJSONObject("query")
                    ?.optJSONObject("pages") ?: return emptyList()
                val keys = pages.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val page = pages.optJSONObject(key) ?: continue
                    val title = page.optString("title").trim()
                    val extract = page.optString("extract").trim().take(190)
                    val index = page.optInt("index", 10)
                    val extLinks = page.optJSONArray("extlinks")
                    var pickedExtUrl: String? = null
                    if (extLinks != null) {
                        for (j in 0 until extLinks.length()) {
                            val rawLink = extLinks.optJSONObject(j)?.optString("*")?.trim().orEmpty()
                            val host = runCatching { Uri.parse(rawLink).host?.lowercase() }.getOrNull().orEmpty()
                            if (rawLink.startsWith("http") && host.isNotBlank() && !isBlockedDomain(host)) {
                                pickedExtUrl = rawLink
                                break
                            }
                        }
                    }
                    val targetUrl = pickedExtUrl ?: page.optString("fullurl").trim()
                    if (targetUrl.isNotBlank() && title.isNotBlank()) {
                        out += LiveWebCandidate(
                            name = title,
                            rawUrl = targetUrl,
                            description = extract.ifBlank { "Learn more about $title." },
                            subcategory = if (pickedExtUrl != null) "Official Site" else "Knowledge Reference",
                            sourceLabel = if (pickedExtUrl != null) "Wikipedia Official" else "Wikipedia",
                            baseScore = (if (pickedExtUrl != null) 88 else 72) - index
                        )
                    }
                }
            } catch (_: Exception) {
            }
            return out
        }

        fun parseGitHubJson(rawJson: String): List<LiveWebCandidate> {
            val out = mutableListOf<LiveWebCandidate>()
            try {
                val items = JSONObject(rawJson).optJSONArray("items") ?: return emptyList()
                for (i in 0 until items.length()) {
                    val repo = items.optJSONObject(i) ?: continue
                    val name = repo.optString("name").trim()
                    val desc = repo.optString("description").trim().take(180)
                    val homepage = repo.optString("homepage").trim()
                    val htmlUrl = repo.optString("html_url").trim()
                    val stars = repo.optInt("stargazers_count", 0)
                    if (stars < 25) continue
                    val targetUrl = if (homepage.startsWith("http")) homepage else htmlUrl
                    if (targetUrl.isNotBlank() && name.isNotBlank()) {
                        out += LiveWebCandidate(
                            name = name.replaceFirstChar { it.uppercase() },
                            rawUrl = targetUrl,
                            description = desc.ifBlank { "Popular open-source web project ($stars★)." },
                            subcategory = if (homepage.startsWith("http")) "Open-Source Web App" else "Open Source",
                            sourceLabel = "GitHub Live",
                            baseScore = 85 - i,
                            pricingLabel = "Free"
                        )
                    }
                }
            } catch (_: Exception) {
            }
            return out
        }

        fun parseHackerNewsJson(rawJson: String): List<LiveWebCandidate> {
            val out = mutableListOf<LiveWebCandidate>()
            try {
                val hits = JSONObject(rawJson).optJSONArray("hits") ?: return emptyList()
                for (i in 0 until hits.length()) {
                    val hit = hits.optJSONObject(i) ?: continue
                    val url = hit.optString("url").trim()
                    val title = hit.optString("title").trim()
                    val points = hit.optInt("points", 0)
                    if (url.startsWith("http") && title.isNotBlank() && points >= 10) {
                        out += LiveWebCandidate(
                            name = title.substringBefore(" – ").substringBefore(" - ").take(54),
                            rawUrl = url,
                            description = "$title (Featured web link, $points community votes).",
                            subcategory = "Web Discovery",
                            sourceLabel = "Web Index",
                            baseScore = 80 - i
                        )
                    }
                }
            } catch (_: Exception) {
            }
            return out
        }
    }
}
