package com.example.util

/**
 * Family-safe content verification engine for WebNexus Free Cinema.
 * Strictly blocks vulgar, NSFW, 18+, adult, and non-movie junk from appearing
 * in search results, catalog listings, or video playback.
 */
object SafeCinemaFilter {

    private val BLOCKED_KEYWORDS = setOf(
        "18+", "adult", "erotic", "erotica", "porn", "porno", "xxx", "nude", "nudity",
        "sensual", "sex", "sexy", "boobs", "cleavage", "lingerie", "bikini", "bhabhi",
        "b-grade", "unrated", "softcore", "hardcore", "kamini", "lust", "seduction",
        "bold scene", "hot scene", "intercourse", "dirty", "sleaze", "playboy", "penthouse",
        "escort", "stripper", "masturbat", "orgasm", "fetish", "voyeur", "threesome",
        "taboo", "incest", "sensuous", "horny", "slut", "whore", "panty", "naughty",
        "kamavasana", "hawas", "chudai", "mms leak", "leaked scene", "uncesored", "uncensored nude"
    )

    private val JUNK_MEDIA_MARKERS = setOf(
        "trailer", "teaser", "promo", "sample", "preview", "snippet", "short clip",
        "scene clip", "song only", "video song", "deleted scene", "status video", "whatsapp status"
    )

    private val BLOCKED_IMAGE_DOMAINS = setOf(
        "adult", "porn", "xxx", "erotic", "sexy", "hotgirl", "nude", "bhabhi",
        "shutterstock.com", "istockphoto.com", "alamy.com", "123rf.com"
    )

    /**
     * Verifies that the title and metadata contain zero adult/vulgar terms.
     */
    fun isFamilySafeMetadata(
        title: String,
        description: String = "",
        subjects: String = "",
        creator: String = "",
        identifier: String = ""
    ): Boolean {
        val combined = "$title $description $subjects $creator $identifier".lowercase()
        for (kw in BLOCKED_KEYWORDS) {
            if (combined.contains(kw)) {
                return false
            }
        }
        return true
    }

    /**
     * Checks if the movie title is family safe.
     */
    fun isFamilySafeTitle(title: String): Boolean {
        val lower = title.lowercase()
        return BLOCKED_KEYWORDS.none { lower.contains(it) }
    }

    /**
     * Checks if an image URL is safe and clean.
     */
    fun isFamilySafeImageUrl(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val lower = url.lowercase()
        if (BLOCKED_IMAGE_DOMAINS.any { lower.contains(it) }) return false
        if (BLOCKED_KEYWORDS.any { lower.contains(it) }) return false
        return true
    }

    /**
     * Ensures the video file represents a legitimate full-length movie,
     * not a 2-minute trailer, clip, teaser, or song snippet.
     * Minimum 25 minutes (1500s) or at least 90MB for feature films.
     */
    fun isFullLengthMovie(durationSec: Long, sizeBytes: Long, fileNameOrTitle: String): Boolean {
        val lower = fileNameOrTitle.lowercase()

        // Discard explicit trailers/samples unless marked as full movie
        val isFullMarked = lower.contains("full movie") || lower.contains("full length") || lower.contains("feature film")
        if (JUNK_MEDIA_MARKERS.any { lower.contains(it) } && !isFullMarked) {
            return false
        }

        // If duration is known, must be at least 25 minutes (1500 seconds)
        if (durationSec > 0) {
            return durationSec >= 1500L
        }

        // If duration unknown, full movies on archive.org are almost always > 90 MB
        if (sizeBytes > 0) {
            return sizeBytes >= 90_000_000L || isFullMarked
        }

        return isFullMarked
    }

    /**
     * Checks whether a candidate title is truly relevant to the user query
     * so that irrelevant "faaltu" films are not shown.
     */
    fun isRelevantTitleMatch(query: String, candidateTitle: String): Boolean {
        val cleanQuery = query.trim().lowercase()
        val cleanCandidate = candidateTitle.trim().lowercase()

        if (cleanCandidate.contains(cleanQuery)) return true

        // Check significant tokens (exclude short common filler words like "the", "movie", "film", "full", "in", "hindi")
        val ignoredTokens = setOf("the", "a", "an", "movie", "film", "full", "hd", "in", "on", "and", "of", "to", "official")
        val queryTokens = cleanQuery
            .split(Regex("[\\s_\\-\\.]+"))
            .filter { it.length >= 2 && !ignoredTokens.contains(it) }

        if (queryTokens.isEmpty()) {
            return cleanCandidate.contains(cleanQuery)
        }

        // Must match at least one significant token in the title
        return queryTokens.any { token -> cleanCandidate.contains(token) }
    }
}
