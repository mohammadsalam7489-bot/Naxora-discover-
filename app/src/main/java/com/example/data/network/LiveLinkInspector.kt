package com.example.data.network

import com.example.util.LinkSafetyReport
import com.example.util.LinkSafetyVerdict
import com.example.util.ScamLinkAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.URI
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

data class LiveLinkInspectionReport(
    val inputUrl: String,
    val initialReport: LinkSafetyReport,
    val finalReport: LinkSafetyReport,
    val finalUrl: String,
    val finalHost: String,
    val redirectHops: List<String>,
    val resolvedIps: List<String>,
    val dnsLatencyMs: Long?,
    val httpStatusCode: Int?,
    val isReachable: Boolean,
    val tlsVersion: String?,
    val sslIssuer: String?,
    val sslExpiresOn: String?,
    val serverHeader: String?,
    val blockedBySecurityDns: Boolean,
    val securityDnsStatus: String
)

object LiveLinkInspector {

    private val noRedirectClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    suspend fun inspectLive(rawLinkOrMessage: String): LiveLinkInspectionReport = withContext(Dispatchers.IO) {
        val extracted = ScamLinkAnalyzer.extractLinksFromText(rawLinkOrMessage).firstOrNull()
            ?: rawLinkOrMessage.trim()
        val initialReport = ScamLinkAnalyzer.analyze(extracted)
        val initialUrl = initialReport.normalizedUrl
        val initialHost = initialReport.host

        if (initialHost.isBlank() || (!initialUrl.startsWith("https://") && !initialUrl.startsWith("http://"))) {
            return@withContext LiveLinkInspectionReport(
                inputUrl = extracted,
                initialReport = initialReport,
                finalReport = initialReport,
                finalUrl = initialUrl,
                finalHost = initialHost,
                redirectHops = emptyList(),
                resolvedIps = emptyList(),
                dnsLatencyMs = null,
                httpStatusCode = null,
                isReachable = false,
                tlsVersion = null,
                sslIssuer = null,
                sslExpiresOn = null,
                serverHeader = null,
                blockedBySecurityDns = false,
                securityDnsStatus = "Skipped (invalid domain)"
            )
        }

        coroutineScope {
            val dnsDeferred = async { resolveDns(initialHost) }
            val secDnsDeferred = async { queryCloudflareSecurityDns(initialHost) }
            val traceDeferred = async { traceRedirectsAndSsl(initialUrl) }

            val (ips, dnsMs) = dnsDeferred.await()
            val secDns = secDnsDeferred.await()
            val trace = traceDeferred.await()

            val resolvedFinalUrl = trace.finalUrl.ifBlank { initialUrl }
            val baseFinalReport = ScamLinkAnalyzer.analyze(resolvedFinalUrl)

            // Re-check Cloudflare Security DNS if unshortened final host differs from initial host
            val finalSecDns = if (trace.finalHost.isNotBlank() && trace.finalHost != initialHost) {
                queryCloudflareSecurityDns(trace.finalHost)
            } else {
                secDns
            }
            val blocked = secDns.first || finalSecDns.first

            val extraFindings = mutableListOf<String>()
            if (trace.redirectHops.size > 1) {
                extraFindings += "Live redirect chain: ${trace.redirectHops.joinToString(" -> ")}"
            }
            if (blocked) {
                extraFindings += "ALERT: Cloudflare Threat DNS (1.1.1.2) blocked ${trace.finalHost.ifBlank { initialHost }} as malicious/phishing!"
            } else if (ips.isEmpty() && trace.statusCode == null) {
                extraFindings += "DNS lookup failed — domain does not exist or could not be resolved."
            } else if (ips.isNotEmpty()) {
                extraFindings += "Live DNS resolved to ${ips.first()} (${dnsMs ?: 0} ms)."
            }
            if (trace.sslIssuer != null) {
                val exp = trace.sslExpiresOn?.let { " • Valid till $it" }.orEmpty()
                extraFindings += "SSL Certificate: ${trace.sslIssuer}$exp"
            }

            val upgradedVerdict = when {
                blocked -> LinkSafetyVerdict.HIGH_RISK
                baseFinalReport.verdict == LinkSafetyVerdict.HIGH_RISK -> LinkSafetyVerdict.HIGH_RISK
                trace.redirectHops.size > 1 && initialReport.host != trace.finalHost &&
                    baseFinalReport.verdict != LinkSafetyVerdict.OFFICIAL_SAFE -> LinkSafetyVerdict.CAUTION
                else -> baseFinalReport.verdict
            }

            val upgradedSummary = when {
                blocked -> "DANGER! Blocked by live phishing/malware threat intelligence."
                trace.redirectHops.size > 1 && baseFinalReport.verdict == LinkSafetyVerdict.HIGH_RISK ->
                    "Hidden Trap Detected! Redirects to ${trace.finalHost} — DO NOT open or enter OTP/details."
                trace.redirectHops.size > 1 && baseFinalReport.verdict == LinkSafetyVerdict.OFFICIAL_SAFE ->
                    "Unshortened to verified official portal: ${trace.finalHost}."
                else -> baseFinalReport.summary
            }

            val finalReport = baseFinalReport.copy(
                verdict = upgradedVerdict,
                summary = upgradedSummary,
                checks = (extraFindings + baseFinalReport.checks).distinct()
            )

            LiveLinkInspectionReport(
                inputUrl = initialUrl,
                initialReport = initialReport,
                finalReport = finalReport,
                finalUrl = resolvedFinalUrl,
                finalHost = trace.finalHost.ifBlank { initialHost },
                redirectHops = trace.redirectHops,
                resolvedIps = ips,
                dnsLatencyMs = dnsMs,
                httpStatusCode = trace.statusCode,
                isReachable = trace.statusCode != null && trace.statusCode in 200..499,
                tlsVersion = trace.tlsVersion,
                sslIssuer = trace.sslIssuer,
                sslExpiresOn = trace.sslExpiresOn,
                serverHeader = trace.serverHeader,
                blockedBySecurityDns = blocked,
                securityDnsStatus = if (blocked) finalSecDns.second else secDns.second
            )
        }
    }

    private fun resolveDns(host: String): Pair<List<String>, Long?> {
        return try {
            val start = System.currentTimeMillis()
            val addresses = InetAddress.getAllByName(host)
                .mapNotNull { it.hostAddress }
                .distinct()
                .take(4)
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            addresses to elapsed
        } catch (_: Exception) {
            emptyList<String>() to null
        }
    }

    private fun queryCloudflareSecurityDns(host: String): Pair<Boolean, String> {
        return try {
            val encoded = java.net.URLEncoder.encode(host, "UTF-8")
            val req = Request.Builder()
                .url("https://security.cloudflare-dns.com/dns-query?name=$encoded&type=A")
                .header("Accept", "application/dns-json")
                .header("User-Agent", "WebNexus-SecurityInspector/1.0")
                .get()
                .build()
            dohClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false to "Threat DNS unavailable (HTTP ${resp.code})"
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val comment = json.optJSONArray("Comment")?.toString().orEmpty().lowercase()
                val answers = json.optJSONArray("Answer")
                var blockedIp = false
                if (answers != null) {
                    for (i in 0 until answers.length()) {
                        val ans = answers.optJSONObject(i) ?: continue
                        val data = ans.optString("data").trim()
                        if (data == "0.0.0.0" || data == "::") {
                            blockedIp = true
                            break
                        }
                    }
                }
                val isBlocked = blockedIp || comment.contains("malware") || comment.contains("phishing") || comment.contains("blocked")
                if (isBlocked) {
                    true to "Blocked by Cloudflare Security DNS (Phishing/Malware)"
                } else {
                    false to "Clear on Cloudflare Security DNS (1.1.1.2)"
                }
            }
        } catch (_: Exception) {
            false to "Security DNS check offline"
        }
    }

    private data class TraceResult(
        val finalUrl: String,
        val finalHost: String,
        val redirectHops: List<String>,
        val statusCode: Int?,
        val tlsVersion: String?,
        val sslIssuer: String?,
        val sslExpiresOn: String?,
        val serverHeader: String?
    )

    private fun traceRedirectsAndSsl(startUrl: String): TraceResult {
        var currentUrl = startUrl
        val hops = mutableListOf<String>()
        var lastCode: Int? = null
        var tlsVer: String? = null
        var issuerName: String? = null
        var expiresStr: String? = null
        var serverHdr: String? = null

        val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)

        for (step in 0 until 6) {
            val host = runCatching { URI(currentUrl).host?.lowercase()?.removePrefix("www.").orEmpty() }.getOrDefault("")
            if (host.isNotBlank() && (hops.isEmpty() || hops.last() != host)) {
                hops += host
            }
            val resp = try {
                val headReq = Request.Builder()
                    .url(currentUrl)
                    .head()
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) WebNexusInspector/1.0")
                    .build()
                val headResp = noRedirectClient.newCall(headReq).execute()
                if (headResp.code == 405 || headResp.code == 501) {
                    headResp.close()
                    val getReq = Request.Builder()
                        .url(currentUrl)
                        .get()
                        .header("Range", "bytes=0-0")
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) WebNexusInspector/1.0")
                        .build()
                    noRedirectClient.newCall(getReq).execute()
                } else {
                    headResp
                }
            } catch (_: Exception) {
                break
            }

            resp.use { r ->
                lastCode = r.code
                serverHdr = r.header("Server")?.take(40) ?: serverHdr
                r.handshake?.let { hs ->
                    tlsVer = hs.tlsVersion.javaName
                    val leaf = hs.peerCertificates.firstOrNull() as? X509Certificate
                    if (leaf != null) {
                        val rawIssuer = leaf.issuerX500Principal.name
                        val cn = Regex("CN=([^,]+)").find(rawIssuer)?.groupValues?.getOrNull(1)
                        val org = Regex("O=([^,]+)").find(rawIssuer)?.groupValues?.getOrNull(1)
                        issuerName = (org ?: cn ?: rawIssuer).take(48)
                        expiresStr = dateFmt.format(leaf.notAfter)
                    }
                }

                if (r.code in listOf(301, 302, 303, 307, 308)) {
                    val loc = r.header("Location")?.trim().orEmpty()
                    if (loc.isBlank()) break
                    val nextUrl = runCatching { URI(currentUrl).resolve(loc).toString() }.getOrDefault("")
                    if (nextUrl.isBlank() || (!nextUrl.startsWith("https://") && !nextUrl.startsWith("http://"))) break
                    currentUrl = nextUrl
                } else {
                    val finalHost = runCatching { URI(currentUrl).host?.lowercase()?.removePrefix("www.").orEmpty() }.getOrDefault(host)
                    return TraceResult(
                        finalUrl = currentUrl,
                        finalHost = finalHost,
                        redirectHops = hops,
                        statusCode = lastCode,
                        tlsVersion = tlsVer,
                        sslIssuer = issuerName,
                        sslExpiresOn = expiresStr,
                        serverHeader = serverHdr
                    )
                }
            }
        }

        val finalHost = runCatching { URI(currentUrl).host?.lowercase()?.removePrefix("www.").orEmpty() }.getOrDefault("")
        if (finalHost.isNotBlank() && (hops.isEmpty() || hops.last() != finalHost)) {
            hops += finalHost
        }
        return TraceResult(
            finalUrl = currentUrl,
            finalHost = finalHost,
            redirectHops = hops,
            statusCode = lastCode,
            tlsVersion = tlsVer,
            sslIssuer = issuerName,
            sslExpiresOn = expiresStr,
            serverHeader = serverHdr
        )
    }
}
