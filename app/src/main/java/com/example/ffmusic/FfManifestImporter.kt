package com.example.ffmusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Fetches an optional user/backend-supplied authorized HTTPS JSON catalog manifest
 * to link verified recordings, artwork, and metadata to the 50-track FF library.
 * Strictly blocks HTTP, YouTube, and unauthorized extraction URLs.
 */
object FfManifestImporter {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchAndParseManifest(
        manifestUrl: String,
        candidateTracks: List<FfMusicTrack> = FfMusicCatalog.candidateTracks
    ): Result<Map<String, FfTrackOverride>> = withContext(Dispatchers.IO) {
        val cleaned = manifestUrl.trim()
        if (!FfAudioMatcher.isAllowedStreamUrl(cleaned)) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter a valid HTTPS authorized manifest URL.")
            )
        }
        runCatching {
            val req = Request.Builder()
                .url(cleaned)
                .header("User-Agent", "NaxoraFfMusic/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Manifest server returned HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                val parsed = FfAudioMatcher.parseAuthorizedManifestJson(body, candidateTracks)
                if (parsed.isEmpty()) {
                    error("No valid authorized HTTPS tracks found in manifest.")
                }
                parsed
            }
        }
    }
}
