package com.example.util

import com.example.data.local.CatalogSeedData
import java.net.URI

enum class LinkSafetyVerdict(val label: String) {
    OFFICIAL_SAFE("Official & Verified"),
    LIKELY_SAFE("Clean HTTPS Link"),
    CAUTION("Caution — Verify Before Tapping"),
    HIGH_RISK("High Risk — Possible Scam / Trap")
}

data class LinkSafetyReport(
    val normalizedUrl: String,
    val host: String,
    val verdict: LinkSafetyVerdict,
    val matchedOfficialName: String? = null,
    val summary: String,
    val checks: List<String>
)

object ScamLinkAnalyzer {

    private val shorteners = setOf(
        "bit.ly", "tinyurl.com", "t.co", "goo.gl", "ow.ly",
        "is.gd", "rb.gy", "cutt.ly", "shorturl.at", "tiny.cc"
    )

    private val riskyTlds = setOf(
        ".tk", ".ml", ".ga", ".cf", ".gq", ".top", ".xyz", ".buzz", ".click", ".loan"
    )

    private val impersonatedKeywords = listOf(
        "aadhaar", "aadhar", "uidai", "pan-card", "pancard", "incometax",
        "pmkisan", "yojana", "eshram", "passport", "epfo", "parivahan",
        "challan", "irctc", "sbi", "hdfc", "icici", "paytm", "phonepe", "gpay", "rbi"
    )

    private val allowedNonGovBrands = mapOf(
        "sbi" to setOf("onlinesbi.sbi", "sbi.co.in"),
        "hdfc" to setOf("hdfcbank.com"),
        "icici" to setOf("icicibank.com"),
        "paytm" to setOf("paytm.com"),
        "phonepe" to setOf("phonepe.com"),
        "gpay" to setOf("pay.google.com"),
        "irctc" to setOf("irctc.co.in")
    )

    private val scamBaitPhrases = listOf(
        "free-recharge", "freerecharge", "free-gift", "lottery", "claim-prize",
        "winner", "kyc-update", "kycupdate", "update-kyc", "block-account",
        "mod-apk", "free-money", "bonus-claim", "verify-pan-now"
    )

    private val urlInMessageRegex = Regex(
        """(?i)\b(?:https?://|www\.)[^\s<>"{}|\\^`\[\]]+|\b(?:[a-z0-9-]+\.)+(?:gov\.in|nic\.in|ac\.in|edu\.in|co\.in|org\.in|com|org|net|in|io|ly|gl|gd|gy|tk|ml|ga|cf|gq|top|xyz|buzz|click|loan|info|biz|me|cc|tv|app|dev)(?:/[^\s<>"{}|\\^`\[\]]*)?"""
    )

    fun extractLinksFromText(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()
        return urlInMessageRegex.findAll(rawText)
            .map { match ->
                match.value.trim().trimEnd('.', ',', ';', ')', ']', '!', '?')
            }
            .filter { it.contains('.') }
            .distinct()
            .toList()
    }

    fun analyze(rawInput: String): LinkSafetyReport {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            return LinkSafetyReport(
                normalizedUrl = "",
                host = "",
                verdict = LinkSafetyVerdict.CAUTION,
                summary = "Paste any SMS, WhatsApp message, or website link above to check if it is safe.",
                checks = emptyList()
            )
        }

        val targetLink = if (trimmed.contains(' ') || trimmed.contains('\n')) {
            extractLinksFromText(trimmed).firstOrNull() ?: trimmed
        } else {
            trimmed
        }

        val hadHttpScheme = targetLink.startsWith("http://", ignoreCase = true)
        val candidateUrl = when {
            targetLink.startsWith("https://", ignoreCase = true) ||
                targetLink.startsWith("http://", ignoreCase = true) -> targetLink
            else -> "https://$targetLink"
        }

        val uri = runCatching { URI(candidateUrl) }.getOrNull()
        val rawHost = uri?.host?.lowercase()?.trim().orEmpty()
        val cleanHost = rawHost.removePrefix("www.")
        val pathAndQuery = ((uri?.rawPath.orEmpty()) + " " + (uri?.rawQuery.orEmpty())).lowercase()

        if (cleanHost.isBlank() || !cleanHost.contains('.')) {
            return LinkSafetyReport(
                normalizedUrl = candidateUrl,
                host = cleanHost,
                verdict = LinkSafetyVerdict.CAUTION,
                summary = "Could not extract a valid domain name from this text.",
                checks = listOf("Make sure you pasted a complete website link (e.g. https://uidai.gov.in).")
            )
        }

        val warnings = mutableListOf<String>()
        val positives = mutableListOf<String>()
        var highRiskScore = 0
        var cautionScore = 0

        // 1. Check userinfo '@' trick (e.g., https://uidai.gov.in@fake.com)
        if (!uri?.userInfo.isNullOrBlank()) {
            highRiskScore += 3
            warnings.add("Contains '@' redirect trick to disguise the real destination host ($cleanHost).")
        }

        // 2. Check raw IP address URL
        if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(cleanHost)) {
            highRiskScore += 3
            warnings.add("Uses a raw IP address instead of a verified organization domain.")
        }

        // 3. Check Punycode lookalike domain
        if (cleanHost.contains("xn--")) {
            highRiskScore += 2
            warnings.add("Uses punycode characters (xn--) often used in lookalike domain spoofing.")
        }

        // 4. Check dangerous executable download links
        if (pathAndQuery.contains(".apk") || pathAndQuery.contains(".exe") ||
            pathAndQuery.contains(".bat") || pathAndQuery.contains(".msi")
        ) {
            highRiskScore += 3
            warnings.add("Direct executable / APK installer link — never install APKs sent over WhatsApp or SMS.")
        }

        // 5. Check URL shorteners
        if (cleanHost in shorteners) {
            cautionScore += 2
            warnings.add("Shortened link ($cleanHost) hides the real destination website.")
        }

        // 6. Check unencrypted HTTP
        if (hadHttpScheme) {
            cautionScore += 1
            warnings.add("Uses unencrypted HTTP instead of HTTPS.")
        } else {
            positives.add("Uses encrypted HTTPS scheme.")
        }

        // 7. Match against WebNexus curated & government official portals
        val allOfficialSites = CatalogSeedData.approvedGovernmentServices + CatalogSeedData.curatedWebsites
        val matchedSite = allOfficialSites.firstOrNull { site ->
            val siteDomain = site.domain.lowercase().removePrefix("www.")
            cleanHost == siteDomain || cleanHost.endsWith(".$siteDomain")
        }

        val isGovOrEduTld = cleanHost.endsWith(".gov.in") ||
            cleanHost.endsWith(".nic.in") ||
            cleanHost.endsWith(".gov") ||
            cleanHost.endsWith(".ac.in") ||
            cleanHost.endsWith(".edu.in")

        if (matchedSite != null && warnings.none { it.contains("'@' redirect trick") }) {
            positives.add("Matches verified WebNexus directory portal: ${matchedSite.name} ($cleanHost).")
            if (isGovOrEduTld) {
                positives.add("Authentic Indian government / institutional domain suffix.")
            }
            val verdict = if (highRiskScore > 0) LinkSafetyVerdict.CAUTION else LinkSafetyVerdict.OFFICIAL_SAFE
            return LinkSafetyReport(
                normalizedUrl = candidateUrl,
                host = cleanHost,
                verdict = verdict,
                matchedOfficialName = matchedSite.name,
                summary = if (verdict == LinkSafetyVerdict.OFFICIAL_SAFE) {
                    "Verified safe! This link belongs to ${matchedSite.name}."
                } else {
                    "Domain matches ${matchedSite.name}, but check the warnings below."
                },
                checks = warnings + positives
            )
        }

        if (isGovOrEduTld && highRiskScore == 0) {
            positives.add("Official government or academic TLD ($cleanHost).")
            return LinkSafetyReport(
                normalizedUrl = candidateUrl,
                host = cleanHost,
                verdict = if (cautionScore > 0) LinkSafetyVerdict.CAUTION else LinkSafetyVerdict.OFFICIAL_SAFE,
                summary = "Official government or institutional domain detected ($cleanHost).",
                checks = warnings + positives
            )
        }

        // 8. Check impersonation of government / banking keywords on non-official domains
        val impersonatedHit = impersonatedKeywords.firstOrNull { kw ->
            val allowedHosts = allowedNonGovBrands[kw].orEmpty()
            val isAllowedBrand = allowedHosts.any { cleanHost == it || cleanHost.endsWith(".$it") }
            !isAllowedBrand && (cleanHost.contains(kw) || pathAndQuery.contains(kw))
        }
        if (impersonatedHit != null) {
            highRiskScore += 3
            warnings.add("Mentions '$impersonatedHit' without an official .gov.in or verified bank domain — classic phishing pattern.")
        }

        // 9. Check scam bait words
        val baitHit = scamBaitPhrases.firstOrNull { phrase ->
            cleanHost.contains(phrase) || pathAndQuery.contains(phrase)
        }
        if (baitHit != null) {
            highRiskScore += 3
            warnings.add("Contains scam/bait pattern ('$baitHit') commonly spread via fake SMS or WhatsApp forwards.")
        }

        // 10. Check high-abuse TLD + excessive subdomains
        if (riskyTlds.any { cleanHost.endsWith(it) }) {
            cautionScore += 2
            warnings.add("Uses a high-abuse domain extension (${cleanHost.substringAfterLast('.')}).")
        }
        if (cleanHost.count { it == '.' } >= 4) {
            cautionScore += 1
            warnings.add("Unusually deep subdomain chain — double-check the root domain.")
        }

        val finalVerdict = when {
            highRiskScore >= 2 -> LinkSafetyVerdict.HIGH_RISK
            cautionScore >= 1 || warnings.isNotEmpty() -> LinkSafetyVerdict.CAUTION
            else -> LinkSafetyVerdict.LIKELY_SAFE
        }

        val summary = when (finalVerdict) {
            LinkSafetyVerdict.HIGH_RISK -> "Danger! Do NOT enter Aadhaar, PAN, OTP, or bank details on this link."
            LinkSafetyVerdict.CAUTION -> "Be careful — inspect the warnings and verify the official domain first."
            LinkSafetyVerdict.LIKELY_SAFE -> "No common phishing tricks detected on $cleanHost, though it is not in the govt directory."
            LinkSafetyVerdict.OFFICIAL_SAFE -> "Verified official domain."
        }

        return LinkSafetyReport(
            normalizedUrl = candidateUrl,
            host = cleanHost,
            verdict = finalVerdict,
            summary = summary,
            checks = warnings + positives
        )
    }
}
