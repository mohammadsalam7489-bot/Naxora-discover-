package com.example.ffmusic

import android.content.Context
import com.example.util.SimpleJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class FfOnlineCandidate(
    val title: String,
    val artist: String,
    val streamUrl: String,
    val artworkUrl: String?,
    val durationMs: Long,
    val sourceLabel: String
)

data class FfBulkSyncResult(
    val total: Int,
    val newlyResolved: Int,
    val alreadyReady: Int,
    val missing: Int
)

/**
 * Dedicated online streaming resolver strictly for FF Music Mode's 50-track database.
 * Uses open HTTPS streaming catalogs (Audius, Saavn community mirrors, Internet Archive)
 * without Naxora's vocal-only filter so Brazilian phonk, hard phonk, slowed remixes,
 * and gaming instrumentals resolve accurately.
 *
 * Results are cached permanently inside the isolated `naxora_ff_music_db` Room database.
 */
object FfOnlineMusicResolver {

    private const val STREAM_CACHE_TTL_MS = 12L * 60L * 60L * 1000L // 12 hours
    private const val FALLBACK_AUDIUS_HOST = "https://discoveryprovider.audius.co"
    private const val MIN_ACCEPT_SCORE = 42

    private val SAAVN_HOSTS = listOf(
        "https://saavn.sumit.co",
        "https://saavn.dev",
        "https://jiosaavn-api-privatecvc2.vercel.app"
    )

    @Volatile
    private var cachedAudiusHost: String? = null

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Pure JVM-testable relevance scorer for matching online phonk/gaming tracks
     * to the 50 exact FF Music titles.
     */
    fun scoreCandidate(
        targetTitle: String,
        targetArtist: String,
        candidateTitle: String,
        candidateArtist: String,
        durationMs: Long
    ): Int {
        val tTitle = FfAudioMatcher.normalizeForMatch(targetTitle)
        val cTitle = FfAudioMatcher.normalizeForMatch(candidateTitle)
        if (tTitle.isBlank() || cTitle.isBlank()) return -100

        // Reject noise / ringtones / podcasts / non-music clips
        val rejectWords = listOf("karaoke", "ringtone", "tutorial", "podcast", "interview", "reaction", "how to", "lyrics video")
        if (rejectWords.any { cTitle.contains(it) && !tTitle.contains(it) }) return -80
        if (durationMs in 1L..34_999L) return -60

        var score = 0
        when {
            cTitle == tTitle -> score += 80
            cTitle.contains(tTitle) -> score += 62
            tTitle.contains(cTitle) && cTitle.length >= 5 -> score += 45
            else -> {
                val targetTokens = tTitle.split(" ").filter { it.length >= 2 && it !in STOP_WORDS }.toSet()
                val candTokens = cTitle.split(" ").filter { it.length >= 2 && it !in STOP_WORDS }.toSet()
                if (targetTokens.isEmpty() || candTokens.isEmpty()) return -50
                val overlap = targetTokens.intersect(candTokens).size
                val ratio = overlap.toFloat() / targetTokens.size.toFloat()
                if (ratio < 0.6f) return -20
                score += (ratio * 58f).toInt()
            }
        }

        // Artist alignment bonus
        val tArtistTokens = FfAudioMatcher.normalizeForMatch(targetArtist)
            .split(" ")
            .filter { it.length >= 3 }
            .toSet()
        val cArtistNorm = FfAudioMatcher.normalizeForMatch(candidateArtist)
        val cCombined = "$cTitle $cArtistNorm"
        if (tArtistTokens.isNotEmpty()) {
            val artistHits = tArtistTokens.count { cCombined.contains(it) }
            score += when {
                artistHits == tArtistTokens.size -> 28
                artistHits >= 1 -> 18
                else -> 0
            }
        }

        // Variant alignment ("slowed", "remix", "funk")
        val targetWantsSlowed = tTitle.contains("slowed")
        val candIsSlowed = cTitle.contains("slowed")
        if (targetWantsSlowed && candIsSlowed) score += 12
        else if (!targetWantsSlowed && candIsSlowed) score -= 8

        val targetWantsRemix = tTitle.contains("remix")
        val candIsRemix = cTitle.contains("remix")
        if (targetWantsRemix && candIsRemix) score += 10

        // Reasonable full-track length bonus
        if (durationMs in 45_000L..420_000L) score += 10
        else if (durationMs > 600_000L) score -= 18 // avoid hour-long compilations

        return score
    }

    /**
     * Resolves a single FF track online (checking `naxora_ff_music_db` cache first)
     * and persists any resolved HTTPS stream URL + cover artwork into the DB.
     */
    suspend fun resolveAndCache(
        context: Context,
        trackId: String,
        forceRefresh: Boolean = false
    ): FfMusicTrack? = withContext(Dispatchers.IO) {
        val dao = FfMusicDatabase.ensureSeeded(context)
        val entity = dao.getById(trackId) ?: return@withContext null

        // Local audio always wins immediately
        if (!entity.localAudioUri.isNullOrBlank()) {
            return@withContext entity.toDomain()
        }

        val now = System.currentTimeMillis()
        val hasFreshCache = !forceRefresh &&
            !entity.streamUrl.isNullOrBlank() &&
            FfAudioMatcher.isAllowedStreamUrl(entity.streamUrl) &&
            (entity.lastResolvedAtMs == 0L || now - entity.lastResolvedAtMs < STREAM_CACHE_TTL_MS)
        if (hasFreshCache) {
            return@withContext entity.toDomain()
        }

        val domain = entity.toDomain()
        val winner = findBestOnlineCandidate(domain.title, domain.artist) ?: return@withContext domain

        dao.updateResolvedOnlineStream(
            trackId = domain.id,
            streamUrl = winner.streamUrl,
            artworkUrl = winner.artworkUrl,
            artist = winner.artist.takeIf { it.isNotBlank() && it != "Independent Artist" }.orEmpty(),
            durationMs = winner.durationMs,
            sourceLabel = winner.sourceLabel,
            resolvedAtMs = now
        )
        dao.getById(domain.id)?.toDomain() ?: domain
    }

    /**
     * Pre-resolves all unlinked (or expired) tracks out of the 50 FF songs into `naxora_ff_music_db`
     * in gentle parallel chunks of 4.
     */
    suspend fun syncAllOnline(
        context: Context,
        forceRefresh: Boolean = false,
        onProgress: (done: Int, total: Int, readyCount: Int, currentTitle: String) -> Unit = { _, _, _, _ -> }
    ): FfBulkSyncResult = withContext(Dispatchers.IO) {
        val dao = FfMusicDatabase.ensureSeeded(context)
        val allEntities = dao.getAll()
        val total = allEntities.size
        val now = System.currentTimeMillis()

        val doneCounter = AtomicInteger(0)
        val readyCounter = AtomicInteger(0)
        val newlyCounter = AtomicInteger(0)

        val chunks = allEntities.chunked(4)
        for (chunk in chunks) {
            coroutineScope {
                chunk.map { entity ->
                    async {
                        val isLocal = !entity.localAudioUri.isNullOrBlank()
                        val hasFreshOnline = !forceRefresh &&
                            !entity.streamUrl.isNullOrBlank() &&
                            FfAudioMatcher.isAllowedStreamUrl(entity.streamUrl) &&
                            (entity.lastResolvedAtMs == 0L || now - entity.lastResolvedAtMs < STREAM_CACHE_TTL_MS)

                        if (isLocal || hasFreshOnline) {
                            readyCounter.incrementAndGet()
                        } else {
                            val winner = findBestOnlineCandidate(entity.title, entity.artist)
                            if (winner != null) {
                                dao.updateResolvedOnlineStream(
                                    trackId = entity.id,
                                    streamUrl = winner.streamUrl,
                                    artworkUrl = winner.artworkUrl,
                                    artist = winner.artist.takeIf { it.isNotBlank() && it != "Independent Artist" }.orEmpty(),
                                    durationMs = winner.durationMs,
                                    sourceLabel = winner.sourceLabel,
                                    resolvedAtMs = System.currentTimeMillis()
                                )
                                readyCounter.incrementAndGet()
                                newlyCounter.incrementAndGet()
                            }
                        }
                        val done = doneCounter.incrementAndGet()
                        onProgress(done, total, readyCounter.get(), entity.title)
                    }
                }.awaitAll()
            }
        }

        val readyFinal = readyCounter.get()
        FfBulkSyncResult(
            total = total,
            newlyResolved = newlyCounter.get(),
            alreadyReady = (readyFinal - newlyCounter.get()).coerceAtLeast(0),
            missing = (total - readyFinal).coerceAtLeast(0)
        )
    }

    /**
     * Live internet search strictly for FF Music Mode (works both inside the floating
     * Free Fire overlay and in the FF Music settings page).
     * Searches Audius + Saavn community mirrors + Internet Archive without vocal-only filtering.
     */
    suspend fun searchOnlinePhonks(
        query: String,
        limit: Int = 10
    ): List<FfOnlineCandidate> = withContext(Dispatchers.IO) {
        val cleaned = query.replace(Regex("\\s+"), " ").trim()
        if (cleaned.length < 2) return@withContext emptyList()

        coroutineScope {
            val audiusDeferred = async {
                withTimeoutOrNull(5_500L) { searchAudius(cleaned, cleaned) }.orEmpty()
            }
            val saavnDeferred = async {
                withTimeoutOrNull(5_500L) { searchSaavn(cleaned, cleaned) }.orEmpty()
            }
            val archiveDeferred = async {
                withTimeoutOrNull(4_500L) { searchArchive(cleaned) }.orEmpty()
            }

            val combined = audiusDeferred.await() + saavnDeferred.await() + archiveDeferred.await()
            rankSearchResults(cleaned, combined, limit = limit)
        }
    }

    /**
     * Pure JVM-testable deduplicator & ranker for live phonk search results.
     * Drops invalid/non-HTTPS/YouTube URLs and boosts exact/partial title matches.
     */
    fun rankSearchResults(
        query: String,
        candidates: List<FfOnlineCandidate>,
        limit: Int = 10
    ): List<FfOnlineCandidate> {
        val normQuery = FfAudioMatcher.normalizeForMatch(query)
        val queryTokens = normQuery.split(" ").filter { it.length >= 2 && it !in STOP_WORDS }.toSet()
        if (candidates.isEmpty()) return emptyList()

        val seenKeys = mutableSetOf<String>()
        return candidates
            .asSequence()
            .filter { FfAudioMatcher.isAllowedStreamUrl(it.streamUrl) && it.title.isNotBlank() }
            .filter { cand ->
                val key = "${FfAudioMatcher.normalizeForMatch(cand.title)}|${FfAudioMatcher.normalizeForMatch(cand.artist)}"
                seenKeys.add(key)
            }
            .map { cand ->
                val normTitle = FfAudioMatcher.normalizeForMatch(cand.title)
                val normArtist = FfAudioMatcher.normalizeForMatch(cand.artist)
                val combined = "$normTitle $normArtist"
                var score = 0
                when {
                    normQuery.isNotBlank() && normTitle == normQuery -> score += 100
                    normQuery.isNotBlank() && normTitle.contains(normQuery) -> score += 75
                    normQuery.isNotBlank() && combined.contains(normQuery) -> score += 55
                    queryTokens.isNotEmpty() -> {
                        val hits = queryTokens.count { combined.contains(it) }
                        score += ((hits.toFloat() / queryTokens.size.toFloat()) * 50f).toInt()
                    }
                }
                if (cand.sourceLabel == "Audius") score += 12
                if (cand.durationMs in 45_000L..420_000L) score += 10
                else if (cand.durationMs in 1L..29_999L) score -= 35
                if (!cand.artworkUrl.isNullOrBlank()) score += 5
                cand to score
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(limit)
            .toList()
    }

    fun buildCustomTrackId(candidate: FfOnlineCandidate): String {
        val key = "${FfAudioMatcher.normalizeForMatch(candidate.title)}_${FfAudioMatcher.normalizeForMatch(candidate.artist)}"
        val hash = key.hashCode().toUInt().toString(16)
        return "ff_custom_$hash"
    }

    private suspend fun findBestOnlineCandidate(title: String, artist: String): FfOnlineCandidate? = coroutineScope {
        val cleanTitle = title.replace("–", " ").replace("-", " ").replace(Regex("\\s+"), " ").trim()
        val fullQuery = if (artist.isNotBlank()) "$cleanTitle ${artist.substringBefore(",")}" else cleanTitle

        val audiusDeferred = async {
            withTimeoutOrNull(5_500L) { searchAudius(fullQuery, cleanTitle) }.orEmpty()
        }
        val saavnDeferred = async {
            withTimeoutOrNull(5_500L) { searchSaavn(fullQuery, cleanTitle) }.orEmpty()
        }

        val primaryPool = audiusDeferred.await() + saavnDeferred.await()
        val bestPrimary = primaryPool
            .filter { FfAudioMatcher.isAllowedStreamUrl(it.streamUrl) }
            .maxByOrNull { scoreCandidate(title, artist, it.title, it.artist, it.durationMs) }

        val bestPrimaryScore = bestPrimary?.let {
            scoreCandidate(title, artist, it.title, it.artist, it.durationMs)
        } ?: -100

        if (bestPrimary != null && bestPrimaryScore >= MIN_ACCEPT_SCORE) {
            return@coroutineScope bestPrimary
        }

        // Fallback: Internet Archive open audio recordings
        val archivePool = withTimeoutOrNull(5_500L) { searchArchive(cleanTitle) }.orEmpty()
        val bestCombined = (primaryPool + archivePool)
            .filter { FfAudioMatcher.isAllowedStreamUrl(it.streamUrl) }
            .maxByOrNull { scoreCandidate(title, artist, it.title, it.artist, it.durationMs) }
        val finalScore = bestCombined?.let {
            scoreCandidate(title, artist, it.title, it.artist, it.durationMs)
        } ?: -100

        if (bestCombined != null && finalScore >= MIN_ACCEPT_SCORE) bestCombined else null
    }

    private fun resolveAudiusHost(): String {
        cachedAudiusHost?.let { return it }
        return try {
            val req = Request.Builder()
                .url("https://api.audius.co")
                .header("User-Agent", "NaxoraFFMusic/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return FALLBACK_AUDIUS_HOST
                @Suppress("UNCHECKED_CAST")
                val root = SimpleJson.parse(resp.body?.string().orEmpty()) as? Map<String, Any?>
                val hosts = (root?.get("data") as? List<Any?>)
                    ?.mapNotNull { (it as? String)?.trim()?.removeSuffix("/") }
                    ?.filter { it.startsWith("https://") }
                    .orEmpty()
                val chosen = hosts.firstOrNull() ?: FALLBACK_AUDIUS_HOST
                cachedAudiusHost = chosen
                chosen
            }
        } catch (_: Exception) {
            FALLBACK_AUDIUS_HOST
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun searchAudius(fullQuery: String, fallbackTitle: String): List<FfOnlineCandidate> {
        val host = resolveAudiusHost()
        val queries = listOf(fullQuery, fallbackTitle).distinct()
        for (q in queries) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val url = "$host/v1/tracks/search?query=$encoded&limit=8&app_name=NaxoraFF"
            val hits = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "NaxoraFFMusic/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val root = SimpleJson.parse(resp.body?.string().orEmpty()) as? Map<String, Any?>
                        ?: return@use emptyList()
                    val data = root["data"] as? List<Any?> ?: return@use emptyList()
                    data.mapNotNull { entry ->
                        val obj = entry as? Map<String, Any?> ?: return@mapNotNull null
                        val id = (obj["id"] as? String)?.trim().orEmpty()
                        val title = (obj["title"] as? String)?.trim().orEmpty()
                        if (id.isBlank() || title.isBlank()) return@mapNotNull null
                        if ((obj["is_streamable"] as? Boolean) == false) return@mapNotNull null
                        val user = obj["user"] as? Map<String, Any?>
                        val artist = (user?.get("name") as? String)?.trim()
                            ?.ifBlank { (user["handle"] as? String)?.trim().orEmpty() }
                            .orEmpty()
                        val durationMs = ((obj["duration"] as? Number)?.toLong() ?: 0L) * 1000L
                        val artMap = obj["artwork"] as? Map<String, Any?>
                        val artUrl = listOf("480x480", "150x150", "1000x1000")
                            .firstNotNullOfOrNull { k ->
                                (artMap?.get(k) as? String)?.trim()?.takeIf { it.startsWith("https://") }
                            }
                        FfOnlineCandidate(
                            title = title,
                            artist = artist,
                            streamUrl = "$host/v1/tracks/$id/stream?app_name=NaxoraFF",
                            artworkUrl = artUrl,
                            durationMs = durationMs,
                            sourceLabel = "Audius"
                        )
                    }
                }
            }.getOrDefault(emptyList())
            if (hits.isNotEmpty()) return hits
        }
        return emptyList()
    }

    @Suppress("UNCHECKED_CAST")
    private fun searchSaavn(fullQuery: String, fallbackTitle: String): List<FfOnlineCandidate> {
        val queries = listOf(fullQuery, fallbackTitle).distinct()
        for (q in queries) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            for (host in SAAVN_HOSTS) {
                val urls = listOf(
                    "$host/api/search/songs?query=$encoded&limit=8",
                    "$host/search/songs?query=$encoded&limit=8"
                )
                for (url in urls) {
                    val hits = runCatching {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", "NaxoraFFMusic/1.0")
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use emptyList()
                            val root = SimpleJson.parse(resp.body?.string().orEmpty()) as? Map<String, Any?>
                                ?: return@use emptyList()
                            val dataObj = root["data"] as? Map<String, Any?>
                            val results = (dataObj?.get("results") as? List<Any?>)
                                ?: (root["results"] as? List<Any?>)
                                ?: return@use emptyList()
                            results.mapNotNull { entry ->
                                val obj = entry as? Map<String, Any?> ?: return@mapNotNull null
                                val title = cleanHtml((obj["name"] as? String) ?: (obj["title"] as? String).orEmpty())
                                if (title.isBlank()) return@mapNotNull null
                                val streamUrl = pickBestDownloadUrl(obj["downloadUrl"] as? List<Any?>)
                                    ?: return@mapNotNull null
                                val artistsMap = obj["artists"] as? Map<String, Any?>
                                val primaryList = artistsMap?.get("primary") as? List<Any?>
                                val artist = primaryList.orEmpty().mapNotNull { item ->
                                    val m = item as? Map<String, Any?>
                                    cleanHtml((m?.get("name") as? String).orEmpty()).takeIf { it.isNotBlank() }
                                }.joinToString(", ").ifBlank {
                                    cleanHtml((obj["primaryArtists"] as? String).orEmpty())
                                }
                                val artwork = pickBestImageUrl(obj["image"] as? List<Any?>)
                                val durationSec = obj["duration"]?.toString()?.toLongOrNull() ?: 0L
                                FfOnlineCandidate(
                                    title = title,
                                    artist = artist,
                                    streamUrl = streamUrl,
                                    artworkUrl = artwork,
                                    durationMs = durationSec * 1000L,
                                    sourceLabel = "Saavn"
                                )
                            }
                        }
                    }.getOrDefault(emptyList())
                    if (hits.isNotEmpty()) return hits
                }
            }
        }
        return emptyList()
    }

    @Suppress("UNCHECKED_CAST")
    private fun searchArchive(cleanTitle: String): List<FfOnlineCandidate> {
        val safe = cleanTitle.replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").trim()
        if (safe.length < 3) return emptyList()
        val lucene = "title:($safe) AND mediatype:(audio)"
        val encoded = URLEncoder.encode(lucene, "UTF-8")
        val searchUrl = "https://archive.org/advancedsearch.php?q=$encoded" +
            "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&rows=4&output=json"
        return runCatching {
            val req = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "NaxoraFFMusic/1.0")
                .build()
            val docs = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = SimpleJson.parse(resp.body?.string().orEmpty()) as? Map<String, Any?>
                val response = root?.get("response") as? Map<String, Any?>
                (response?.get("docs") as? List<Any?>).orEmpty().mapNotNull { it as? Map<String, Any?> }
            }
            docs.take(3).mapNotNull { doc ->
                val identifier = (doc["identifier"] as? String)?.trim().orEmpty()
                val title = (doc["title"] as? String)?.trim().orEmpty()
                if (identifier.isBlank() || title.isBlank()) return@mapNotNull null
                val creator = (doc["creator"] as? String)?.trim().orEmpty()
                val fileReq = Request.Builder()
                    .url("https://archive.org/metadata/$identifier/files")
                    .header("User-Agent", "NaxoraFFMusic/1.0")
                    .build()
                client.newCall(fileReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val root = SimpleJson.parse(resp.body?.string().orEmpty()) as? Map<String, Any?>
                    val files = (root?.get("result") as? List<Any?>).orEmpty()
                        .mapNotNull { it as? Map<String, Any?> }
                    val audioFile = files.firstOrNull { f ->
                        val name = (f["name"] as? String)?.lowercase(Locale.ROOT).orEmpty()
                        name.endsWith(".mp3") || name.endsWith(".m4a") || name.endsWith(".ogg")
                    } ?: return@use null
                    val name = (audioFile["name"] as? String)?.trim() ?: return@use null
                    val encodedName = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                    val lenSec = (audioFile["length"]?.toString())?.toDoubleOrNull()?.toLong() ?: 0L
                    FfOnlineCandidate(
                        title = title,
                        artist = creator,
                        streamUrl = "https://archive.org/download/$identifier/$encodedName",
                        artworkUrl = "https://archive.org/services/img/$identifier",
                        durationMs = lenSec * 1000L,
                        sourceLabel = "Archive"
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Suppress("UNCHECKED_CAST")
    private fun pickBestDownloadUrl(items: List<Any?>?): String? {
        if (items.isNullOrEmpty()) return null
        val scored = items.mapNotNull { entry ->
            val obj = entry as? Map<String, Any?> ?: return@mapNotNull null
            val quality = (obj["quality"] as? String)?.lowercase(Locale.ROOT).orEmpty()
            val url = ((obj["url"] as? String) ?: (obj["link"] as? String))?.trim()
                ?.replace("http://", "https://")
                ?.takeIf { FfAudioMatcher.isAllowedStreamUrl(it) }
                ?: return@mapNotNull null
            val rank = when {
                "320" in quality -> 4
                "160" in quality -> 3
                "96" in quality -> 2
                else -> 1
            }
            url to rank
        }
        return scored.maxByOrNull { it.second }?.first
    }

    @Suppress("UNCHECKED_CAST")
    private fun pickBestImageUrl(items: List<Any?>?): String? {
        if (items.isNullOrEmpty()) return null
        val scored = items.mapNotNull { entry ->
            val obj = entry as? Map<String, Any?> ?: return@mapNotNull null
            val quality = (obj["quality"] as? String)?.lowercase(Locale.ROOT).orEmpty()
            val url = ((obj["url"] as? String) ?: (obj["link"] as? String))?.trim()
                ?.replace("http://", "https://")
                ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: return@mapNotNull null
            val rank = when {
                "500" in quality -> 3
                "150" in quality -> 2
                else -> 1
            }
            url to rank
        }
        return scored.maxByOrNull { it.second }?.first
    }

    private fun cleanHtml(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .trim()

    private val STOP_WORDS = setOf("the", "and", "feat", "ft", "by", "of", "official", "audio", "song")
}
