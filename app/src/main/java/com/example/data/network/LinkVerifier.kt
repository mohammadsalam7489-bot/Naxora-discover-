package com.example.data.network

import android.net.Uri
import android.util.Log
import com.example.model.TrustStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private const val TAG = "LinkVerifier"

private val SHORTENER_DOMAINS = setOf(
    "bit.ly",
    "tinyurl.com",
    "t.co",
    "goo.gl",
    "ow.ly",
    "is.gd",
    "rb.gy",
    "cutt.ly",
    "shorturl.at",
    "tiny.cc"
)

data class LinkCheckResult(
    val sanitizedUrl: String?,
    val domain: String,
    val finalHost: String = "",
    val unexpectedRedirect: Boolean = false,
    val isReachable: Boolean,
    val httpCode: Int?,
    val status: TrustStatus
)

class LinkVerifier {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4000, TimeUnit.MILLISECONDS)
            .readTimeout(4000, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun sanitizeHttpsUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return null
        val withScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
            trimmed.contains("://") -> return null
            else -> "https://$trimmed"
        }
        val uri = runCatching { Uri.parse(withScheme) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()?.trim() ?: return null
        if (host.isBlank() || !host.contains('.')) return null
        if (host == "localhost" || host.startsWith("127.") || host.startsWith("10.") ||
            host.startsWith("192.168.") || host.endsWith(".local")
        ) {
            return null
        }
        if (host.removePrefix("www.") in SHORTENER_DOMAINS) {
            return null
        }
        // Reject obvious placeholder domains
        if (host == "example.com" || host == "example.org" || host.endsWith(".example")) {
            return null
        }
        return uri.toString()
    }

    fun extractDomain(url: String): String {
        val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty().lowercase()
        return host.removePrefix("www.")
    }

    suspend fun verifyLiveReachability(rawUrl: String): LinkCheckResult = withContext(Dispatchers.IO) {
        val cleanUrl = sanitizeHttpsUrl(rawUrl)
            ?: return@withContext LinkCheckResult(
                sanitizedUrl = null,
                domain = "",
                isReachable = false,
                httpCode = null,
                status = TrustStatus.UNVERIFIED
            )
        val expectedDomain = extractDomain(cleanUrl)
        val probe = performHeadOrGet(cleanUrl)
        val code = probe?.code
        val finalHost = probe?.finalHost?.lowercase()?.removePrefix("www.").orEmpty()

        val unexpectedRedirect = finalHost.isNotBlank() && !isSameOrganizationHost(expectedDomain, finalHost)
        // 2xx, 3xx, or 403/405 (many portals return 403/405 to automated HEAD bots)
        val codeReachable = code != null && (code in 200..399 || code == 403 || code == 405)
        val reachable = codeReachable && !unexpectedRedirect

        LinkCheckResult(
            sanitizedUrl = cleanUrl,
            domain = expectedDomain,
            finalHost = finalHost,
            unexpectedRedirect = unexpectedRedirect,
            isReachable = reachable,
            httpCode = code,
            status = if (reachable) TrustStatus.AI_DISCOVERED_REACHABLE else TrustStatus.UNVERIFIED
        )
    }

    fun isSameOrganizationHost(expectedDomain: String, finalHost: String): Boolean {
        val exp = expectedDomain.lowercase().removePrefix("www.")
        val act = finalHost.lowercase().removePrefix("www.")
        if (exp.isBlank() || act.isBlank()) return true
        if (exp == act || act.endsWith(".$exp") || exp.endsWith(".$act")) return true

        // Allow well-known official government root domain matches (e.g. uidai.gov.in <-> myaadhaar.uidai.gov.in)
        val expParts = exp.split('.')
        val actParts = act.split('.')
        if (expParts.size >= 3 && actParts.size >= 3 &&
            expParts.takeLast(2) == listOf("gov", "in") &&
            actParts.takeLast(2) == listOf("gov", "in") &&
            expParts[expParts.size - 3] == actParts[actParts.size - 3]
        ) {
            return true
        }
        return false
    }

    private data class ProbeResult(val code: Int, val finalHost: String)

    private fun performHeadOrGet(url: String): ProbeResult? {
        return try {
            val headRequest = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) WebNexusLinkChecker/1.0")
                .build()
            client.newCall(headRequest).execute().use { resp ->
                if (resp.code == 405 || resp.code == 501) {
                    val getRequest = Request.Builder()
                        .url(url)
                        .get()
                        .header("Range", "bytes=0-0")
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) WebNexusLinkChecker/1.0")
                        .build()
                    client.newCall(getRequest).execute().use { getResp ->
                        ProbeResult(getResp.code, getResp.request.url.host)
                    }
                } else {
                    ProbeResult(resp.code, resp.request.url.host)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Link check failed for $url: ${e.message}")
            null
        }
    }
}
