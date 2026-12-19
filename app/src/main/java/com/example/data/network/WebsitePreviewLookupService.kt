package com.example.data.network

import android.content.Context
import android.content.SharedPreferences
import com.example.model.WebsiteEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

class WebsitePreviewLookupService(
    context: Context? = null
) {
    private val prefs: SharedPreferences? = context?.getSharedPreferences(
        "webnexus_site_preview_cache",
        Context.MODE_PRIVATE
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun loadCachedPreviews(): Map<String, String> {
        val sp = prefs ?: return emptyMap()
        return sp.all.mapNotNull { (k, v) ->
            val url = v as? String
            if (!url.isNullOrBlank() && url.startsWith("https://")) k to url else null
        }.toMap()
    }

    suspend fun resolveMissingPreviews(
        sites: List<WebsiteEntry>,
        existingCache: Map<String, String>
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val result = existingCache.toMutableMap()
        val targets = sites.filter { site ->
            site.isEnabled && result[site.id].isNullOrBlank()
        }
        if (targets.isEmpty()) return@withContext result

        val semaphore = Semaphore(6)
        val discovered = coroutineScope {
            targets.map { site ->
                async {
                    semaphore.withPermit {
                        val url = resolveRealWebsiteImage(site)
                        site.id to url
                    }
                }
            }.awaitAll()
        }

        if (discovered.isNotEmpty()) {
            val editor = prefs?.edit()
            discovered.forEach { (id, url) ->
                result[id] = url
                editor?.putString(id, url)
            }
            editor?.apply()
        }
        result
    }

    private fun resolveRealWebsiteImage(site: WebsiteEntry): String {
        val html = fetchHtmlHead(site.officialUrl)
        if (!html.isNullOrBlank()) {
            extractPreviewImageUrl(html, site.officialUrl)?.let { ogUrl ->
                return ogUrl
            }
        }
        return liveScreenshotUrl(site.officialUrl)
    }

    private fun fetchHtmlHead(url: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Range", "bytes=0-90000")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return null
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.isNotBlank() && !contentType.contains("html")) return null
                val source = resp.body?.source() ?: return null
                val peek = source.peek()
                val limit = 90_000L
                peek.request(limit)
                peek.buffer.readUtf8(minOf(peek.buffer.size, limit))
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private val META_PROP_FIRST = Regex(
            """<meta[^>]+(?:property|name)\s*=\s*["'](?:og:image:secure_url|og:image|twitter:image:src|twitter:image)["'][^>]+content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        private val META_CONTENT_FIRST = Regex(
            """<meta[^>]+content\s*=\s*["']([^"']+)["'][^>]+(?:property|name)\s*=\s*["'](?:og:image:secure_url|og:image|twitter:image:src|twitter:image)["']""",
            RegexOption.IGNORE_CASE
        )

        fun liveScreenshotUrl(officialUrl: String): String =
            "https://image.thum.io/get/width/800/crop/480/noanimate/$officialUrl"

        fun highResFaviconUrl(domain: String): String =
            "https://www.google.com/s2/favicons?domain=$domain&sz=256"

        fun extractPreviewImageUrl(html: String, baseUrl: String): String? {
            val raw = (META_PROP_FIRST.find(html)?.groupValues?.getOrNull(1)
                ?: META_CONTENT_FIRST.find(html)?.groupValues?.getOrNull(1))
                ?.trim()
                ?.replace("&amp;", "&")
                ?: return null

            if (raw.isBlank() || raw.startsWith("data:", ignoreCase = true)) return null
            if (raw.endsWith(".ico", ignoreCase = true)) return null

            val resolved = when {
                raw.startsWith("https://", ignoreCase = true) -> raw
                raw.startsWith("http://", ignoreCase = true) -> "https://" + raw.removePrefix("http://")
                raw.startsWith("//") -> "https:$raw"
                else -> runCatching {
                    val abs = URI(baseUrl).resolve(raw).toString()
                    if (abs.startsWith("http://", ignoreCase = true)) {
                        "https://" + abs.removePrefix("http://")
                    } else {
                        abs
                    }
                }.getOrNull()
            } ?: return null

            return if (resolved.startsWith("https://")) resolved else null
        }
    }
}
