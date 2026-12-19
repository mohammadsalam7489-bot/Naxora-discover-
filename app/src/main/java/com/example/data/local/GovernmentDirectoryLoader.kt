package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.model.PricingTier
import com.example.model.TrustStatus
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "GovtDirectoryLoader"
private const val ASSET_FILE_NAME = "government_services.json"

private val BLOCKED_SHORTENER_HOSTS = setOf(
    "bit.ly", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "is.gd", "rb.gy", "cutt.ly", "shorturl.at"
)

object GovernmentDirectoryLoader {

    fun loadApprovedServices(context: Context): List<WebsiteEntry> {
        return try {
            val rawJson = context.assets.open(ASSET_FILE_NAME).bufferedReader().use { it.readText() }
            val parsed = parseApprovedJson(rawJson)
            parsed.ifEmpty { CatalogSeedData.approvedGovernmentServices }
        } catch (e: Exception) {
            Log.w(TAG, "Falling back to compiled approved government list: ${e.message}")
            CatalogSeedData.approvedGovernmentServices
        }
    }

    fun parseApprovedJson(rawJson: String): List<WebsiteEntry> {
        val array = JSONArray(rawJson)
        val result = mutableListOf<WebsiteEntry>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val entry = parseSingleEntry(obj) ?: continue
            result += entry
        }
        return result
    }

    private fun parseSingleEntry(obj: JSONObject): WebsiteEntry? {
        val id = obj.optString("id").trim()
        val name = obj.optString("name").trim()
        val officialUrl = obj.optString("officialUrl").trim()
        if (id.isBlank() || name.isBlank() || !isSafeOfficialHttpsUrl(officialUrl)) {
            return null
        }

        val domain = obj.optString("domain").trim().ifBlank {
            officialUrl.removePrefix("https://").substringBefore('/').removePrefix("www.")
        }

        return WebsiteEntry(
            id = id,
            name = name,
            officialUrl = officialUrl,
            domain = domain,
            category = WebsiteCategory.GOVERNMENT_SERVICES,
            subcategory = obj.optString("subcategory").ifBlank { "Central Gateway" },
            description = obj.optString("description").trim(),
            features = readStringArray(obj, "features"),
            pricing = PricingTier.OFFICIAL_FREE,
            pricingNote = obj.optString("pricingNote").ifBlank { "Official government portal" },
            languages = readStringArray(obj, "languages").ifEmpty { listOf("English", "Hindi") },
            trustStatus = TrustStatus.fromString(obj.optString("trustStatus").ifBlank { "OFFICIAL" }),
            lastVerifiedDate = obj.optString("lastVerifiedDate").ifBlank { "2026-12-08" },
            keywords = readStringArray(obj, "keywords"),
            accentHex = obj.optLong("accentHex", 0xFFFFC857),
            verificationSource = obj.optString("verificationSource").ifBlank { "Official Link Starter List PDF" },
            departmentOrAgency = obj.optString("departmentOrAgency").trim(),
            reviewer = obj.optString("reviewer").ifBlank { "WebNexus Directory Review" },
            iconKey = obj.optString("iconKey").trim(),
            isEnabled = obj.optBoolean("isEnabled", true)
        )
    }

    private fun readStringArray(obj: JSONObject, key: String): List<String> {
        val arr = obj.optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { idx ->
            arr.optString(idx).trim().takeIf { it.isNotBlank() }
        }
    }

    fun isSafeOfficialHttpsUrl(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val host = url.removePrefix("https://")
            .substringBefore('/')
            .substringBefore(':')
            .lowercase()
            .removePrefix("www.")
        if (host.isBlank() || host in BLOCKED_SHORTENER_HOSTS) return false
        return true
    }
}
