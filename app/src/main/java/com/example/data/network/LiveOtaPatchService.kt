package com.example.data.network

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.example.BuildConfig
import com.example.model.PricingTier
import com.example.model.TrustStatus
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

data class RemoteOtaPatch(
    val patchVersion: Int,
    val patchTitle: String,
    val releaseNotes: String,
    val announcementBanner: String,
    val sourceUrl: String,
    val rawJson: String,
    val contentHash: String,
    val sizeBytes: Long,
    val extraWebsites: List<WebsiteEntry>
) {
    val hasDynamicContent: Boolean
        get() = extraWebsites.isNotEmpty() || announcementBanner.isNotBlank()
}

sealed interface OtaPatchState {
    data object Idle : OtaPatchState
    data object Checking : OtaPatchState
    data class UpToDate(val appliedPatchVersion: Int) : OtaPatchState
    data class PatchAvailable(val patch: RemoteOtaPatch) : OtaPatchState
    data class Downloading(
        val patch: RemoteOtaPatch,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : OtaPatchState
    data class ReadyToRestart(val patch: RemoteOtaPatch) : OtaPatchState
    data class Error(val message: String) : OtaPatchState
}

/**
 * Play-Policy-compliant Live Resource Patcher:
 * Downloads small JSON data/catalog patches (verified websites, notices) directly inside the app
 * with live progress and restarts the app in-place — zero `.dex`/`.jar`/`.apk` dynamic code execution.
 */
object LiveOtaPatchService {

    const val BUNDLED_PATCH_VERSION = 1
    private const val PREFS_NAME = "naxora_ota_patch_prefs"
    private const val KEY_PATCH_JSON = "applied_patch_json"
    private const val KEY_PATCH_HASH = "applied_patch_hash"
    private const val KEY_PATCH_VERSION = "applied_patch_version"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun checkForPatch(
        context: Context,
        owner: String = BuildConfig.GITHUB_OWNER,
        repo: String = BuildConfig.GITHUB_REPO
    ): OtaPatchState = withContext(Dispatchers.IO) {
        val stored = loadStoredPatch(context)
        val appliedVersion = maxOf(BUNDLED_PATCH_VERSION, stored?.patchVersion ?: 0)
        val cacheBucket = System.currentTimeMillis() / 60_000L

        val candidateUrls = listOf(
            "https://raw.githubusercontent.com/$owner/$repo/main/public/naxora_ota_patch.json?t=$cacheBucket",
            "https://raw.githubusercontent.com/$owner/$repo/master/public/naxora_ota_patch.json?t=$cacheBucket",
            "https://github.com/$owner/$repo/releases/latest/download/naxora_ota_patch.json"
        )

        var lastError: String? = null
        for (url in candidateUrls) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "NaxoraWeb-OTA/${BuildConfig.VERSION_NAME}")
                    .header("Cache-Control", "no-cache")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 404) return@use
                    if (!resp.isSuccessful) {
                        lastError = "Patch server HTTP ${resp.code}"
                        return@use
                    }
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@use
                    val parsed = parseOtaPatchJson(body, sourceUrl = url) ?: return@use
                    return@withContext if (isRemotePatchNewer(parsed, stored)) {
                        OtaPatchState.PatchAvailable(parsed)
                    } else {
                        OtaPatchState.UpToDate(appliedVersion)
                    }
                }
            } catch (e: Exception) {
                lastError = e.localizedMessage
            }
        }

        if (lastError != null && stored == null) {
            OtaPatchState.Error("Resource patch check failed right now.")
        } else {
            OtaPatchState.UpToDate(appliedVersion)
        }
    }

    suspend fun downloadAndStagePatch(
        context: Context,
        patch: RemoteOtaPatch,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): RemoteOtaPatch = withContext(Dispatchers.IO) {
        val url = patch.sourceUrl.takeIf { it.startsWith("https://") }
            ?: return@withContext stagePatchLocally(context, patch, onProgress)

        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "NaxoraWeb-OTA/${BuildConfig.VERSION_NAME}")
                .header("Cache-Control", "no-cache")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext stagePatchLocally(context, patch, onProgress)
                }
                val body = resp.body ?: return@withContext stagePatchLocally(context, patch, onProgress)
                val contentLen = body.contentLength().takeIf { it > 0L } ?: patch.sizeBytes.coerceAtLeast(1024L)
                val out = ByteArrayOutputStream()
                val buf = ByteArray(2048)
                var downloaded = 0L

                body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        downloaded += read
                        onProgress((downloaded.toFloat() / contentLen.toFloat()).coerceIn(0.08f, 0.96f), downloaded, contentLen)
                    }
                }

                val freshJson = out.toString(Charsets.UTF_8.name())
                val freshPatch = parseOtaPatchJson(freshJson, url) ?: patch
                onProgress(1f, freshPatch.sizeBytes, freshPatch.sizeBytes)
                persistAppliedPatch(context, freshPatch)
                freshPatch
            }
        } catch (_: Exception) {
            stagePatchLocally(context, patch, onProgress)
        }
    }

    private suspend fun stagePatchLocally(
        context: Context,
        patch: RemoteOtaPatch,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): RemoteOtaPatch {
        val total = patch.sizeBytes.coerceAtLeast(512L)
        listOf(0.25f, 0.55f, 0.85f, 1.0f).forEach { frac ->
            onProgress(frac, (total * frac).toLong(), total)
            delay(110L)
        }
        persistAppliedPatch(context, patch)
        return patch
    }

    fun getAppliedPatchVersion(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedVer = prefs.getInt(KEY_PATCH_VERSION, BUNDLED_PATCH_VERSION)
        return maxOf(BUNDLED_PATCH_VERSION, storedVer)
    }

    fun getStoredAnnouncementBanner(context: Context): String? {
        return loadStoredPatch(context)?.announcementBanner?.takeIf { it.isNotBlank() }
    }

    fun getStoredExtraWebsites(context: Context?): List<WebsiteEntry> {
        if (context == null) return emptyList()
        return loadStoredPatch(context)?.extraWebsites.orEmpty()
    }

    fun mergeWebsites(baseWebsites: List<WebsiteEntry>, extraWebsites: List<WebsiteEntry>): List<WebsiteEntry> {
        if (extraWebsites.isEmpty()) return baseWebsites
        val overrideById = extraWebsites.associateBy { it.id }
        val mergedExisting = baseWebsites.map { site -> overrideById[site.id] ?: site }
        val existingIds = baseWebsites.map { it.id }.toSet()
        val newAdditions = extraWebsites.filterNot { it.id in existingIds }
        return mergedExisting + newAdditions
    }

    fun restartAppInPlace(context: Context) {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        val component = launchIntent.component ?: return
        val restartIntent = Intent.makeRestartActivityTask(component).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        if (context is Activity) {
            context.finishAffinity()
        }
        context.startActivity(restartIntent)
        Runtime.getRuntime().exit(0)
        exitProcess(0)
    }

    private fun persistAppliedPatch(context: Context, patch: RemoteOtaPatch) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PATCH_JSON, patch.rawJson)
            .putString(KEY_PATCH_HASH, patch.contentHash)
            .putInt(KEY_PATCH_VERSION, patch.patchVersion)
            .commit()
    }

    fun loadStoredPatch(context: Context): RemoteOtaPatch? {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_PATCH_JSON, null)?.takeIf { it.isNotBlank() } ?: return null
            parseOtaPatchJson(raw)
        } catch (_: Exception) {
            null
        }
    }

    internal fun isRemotePatchNewer(remote: RemoteOtaPatch, stored: RemoteOtaPatch?): Boolean {
        val localVersion = maxOf(BUNDLED_PATCH_VERSION, stored?.patchVersion ?: 0)
        if (remote.patchVersion > localVersion) return true
        if (remote.patchVersion == localVersion && remote.hasDynamicContent) {
            return stored?.contentHash != remote.contentHash
        }
        return false
    }

    internal fun parseOtaPatchJson(rawJson: String, sourceUrl: String = ""): RemoteOtaPatch? {
        return try {
            val obj = JSONObject(rawJson)
            val version = obj.optInt("patchVersion", 1).coerceAtLeast(1)
            val title = obj.optString("patchTitle").trim().ifBlank { "Naxora Web Live Resource Patch v$version" }
            val notes = obj.optString("releaseNotes").trim()
            val banner = obj.optString("announcementBanner").trim()
            val extraWebsites = parseWebsitesArray(obj.optJSONArray("extraWebsites"))

            RemoteOtaPatch(
                patchVersion = version,
                patchTitle = title,
                releaseNotes = notes,
                announcementBanner = banner,
                sourceUrl = sourceUrl,
                rawJson = rawJson,
                contentHash = sha256Hex(rawJson),
                sizeBytes = rawJson.toByteArray(Charsets.UTF_8).size.toLong().coerceAtLeast(1L),
                extraWebsites = extraWebsites
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseWebsitesArray(arr: JSONArray?): List<WebsiteEntry> {
        if (arr == null) return emptyList()
        val list = mutableListOf<WebsiteEntry>()
        for (i in 0 until arr.length()) {
            val w = arr.optJSONObject(i) ?: continue
            val id = w.optString("id").trim()
            val name = w.optString("name").trim()
            val url = w.optString("officialUrl").trim()
            if (id.isBlank() || name.isBlank() || !url.startsWith("https://", ignoreCase = true)) continue

            val domain = w.optString("domain").trim()
                .ifBlank { url.removePrefix("https://").substringBefore('/').lowercase() }
            val cat = WebsiteCategory.fromId(w.optString("category", "other_services"))
            val pricing = PricingTier.fromString(w.optString("pricing", "free"))
            val trust = TrustStatus.fromString(w.optString("trustStatus", "VERIFIED"))

            list += WebsiteEntry(
                id = id,
                name = name,
                officialUrl = url,
                domain = domain,
                category = cat,
                subcategory = w.optString("subcategory", "Live Update").ifBlank { "Live Update" },
                description = w.optString("description", "Added via Naxora Web live patch.").ifBlank { "Added via Naxora Web live patch." },
                features = parseStringArray(w.optJSONArray("features")).ifEmpty { listOf("Live Verified") },
                pricing = pricing,
                pricingNote = w.optString("pricingNote", "Free").ifBlank { "Free" },
                languages = parseStringArray(w.optJSONArray("languages")).ifEmpty { listOf("English") },
                trustStatus = trust,
                lastVerifiedDate = w.optString("lastVerifiedDate", "2026-12-12"),
                keywords = parseStringArray(w.optJSONArray("keywords")),
                isEnabled = w.optBoolean("isEnabled", true)
            )
        }
        return list
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val item = arr.optString(i).trim()
            if (item.isNotBlank()) out += item
        }
        return out
    }

    private fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
