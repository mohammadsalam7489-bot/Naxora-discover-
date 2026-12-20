package com.example.data.network

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val tagName: String,
    val latestVersion: String,
    val releaseName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String?,
    val releasePageUrl: String,
    val apkSizeBytes: Long?,
    val publishedAt: String
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersion: String) : AppUpdateState
    data class UpdateAvailable(
        val currentVersion: String,
        val update: AppUpdateInfo
    ) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

class AppUpdateChecker(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {

    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME,
        owner: String = BuildConfig.GITHUB_OWNER,
        primaryRepo: String = BuildConfig.GITHUB_REPO
    ): AppUpdateState = withContext(Dispatchers.IO) {
        try {
            val primaryRelease = fetchLatestRelease(owner, primaryRepo)
            val release = primaryRelease ?: discoverNaxoraRepoRelease(owner, primaryRepo)
            if (release == null) {
                return@withContext AppUpdateState.UpToDate(currentVersion)
            }

            if (isNewerVersion(release.latestVersion, currentVersion)) {
                AppUpdateState.UpdateAvailable(
                    currentVersion = currentVersion,
                    update = release
                )
            } else {
                AppUpdateState.UpToDate(currentVersion)
            }
        } catch (e: Exception) {
            AppUpdateState.Error(
                e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Unable to check GitHub for updates right now."
            )
        }
    }

    private fun fetchLatestRelease(owner: String, repo: String): AppUpdateInfo? {
        val url = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val body = executeGet(url) ?: return null
        return parseReleaseJson(body)
    }

    private fun discoverNaxoraRepoRelease(owner: String, alreadyCheckedRepo: String): AppUpdateInfo? {
        val reposUrl = "https://api.github.com/users/$owner/repos?sort=updated&per_page=15"
        val body = executeGet(reposUrl) ?: return null
        val repos = JSONArray(body)

        val candidates = mutableListOf<String>()
        for (i in 0 until repos.length()) {
            val repoObj = repos.optJSONObject(i) ?: continue
            val name = repoObj.optString("name")
            if (name.isBlank() || name.equals(alreadyCheckedRepo, ignoreCase = true)) continue
            val lowerName = name.lowercase()
            // Strictly exclude any original or sibling WebNexus repositories
            if (lowerName.contains("webnexus") || (lowerName.contains("nexus") && !lowerName.contains("naxora"))) {
                continue
            }
            candidates += name
        }

        val prioritized = candidates.sortedByDescending { it.contains("naxora", ignoreCase = true) }
        for (repoName in prioritized) {
            val release = fetchLatestRelease(owner, repoName) ?: continue
            val apkUrl = release.apkDownloadUrl.orEmpty()
            val releaseTitle = release.releaseName
            if (apkUrl.contains("WebNexus", ignoreCase = true) || releaseTitle.contains("WebNexus", ignoreCase = true)) {
                continue
            }
            val isNaxoraRelease = repoName.contains("naxora", ignoreCase = true) ||
                apkUrl.contains("Naxora", ignoreCase = true) ||
                releaseTitle.contains("Naxora", ignoreCase = true)
            if (isNaxoraRelease && release.apkDownloadUrl != null) {
                return release
            }
        }
        return null
    }

    private fun executeGet(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .header("User-Agent", "NaxoraWeb-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) {
                throw IllegalStateException("GitHub returned HTTP ${response.code}")
            }
            return response.body?.string()
        }
    }

    companion object {
        fun parseReleaseJson(jsonString: String): AppUpdateInfo? {
            val json = JSONObject(jsonString)
            if (json.optBoolean("draft", false)) return null

            val tagName = json.optString("tag_name").trim()
            if (tagName.isBlank()) return null

            val releaseName = json.optString("name").ifBlank { tagName }
            val releaseNotes = json.optString("body").trim()
            val releasePageUrl = json.optString("html_url").trim()
            val publishedAt = json.optString("published_at").trim()

            var apkDownloadUrl: String? = null
            var apkSizeBytes: Long? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val assetName = asset.optString("name")
                    if (assetName.endsWith(".apk", ignoreCase = true)) {
                        apkDownloadUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                        val size = asset.optLong("size", -1L)
                        if (size > 0L) apkSizeBytes = size
                        break
                    }
                }
            }

            if (releasePageUrl.isBlank() && apkDownloadUrl == null) return null

            return AppUpdateInfo(
                tagName = tagName,
                latestVersion = normalizeVersion(tagName),
                releaseName = releaseName,
                releaseNotes = releaseNotes,
                apkDownloadUrl = apkDownloadUrl,
                releasePageUrl = releasePageUrl,
                apkSizeBytes = apkSizeBytes,
                publishedAt = publishedAt
            )
        }

        fun normalizeVersion(raw: String): String {
            return raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore("-")
                .substringBefore("+")
                .trim()
        }

        fun isNewerVersion(latestRaw: String, currentRaw: String): Boolean {
            val latestParts = normalizeVersion(latestRaw)
                .split(".")
                .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
            val currentParts = normalizeVersion(currentRaw)
                .split(".")
                .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }

            if (latestParts.isEmpty() || currentParts.isEmpty()) return false

            val maxLen = maxOf(latestParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val l = latestParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (l > c) return true
                if (l < c) return false
            }
            return false
        }
    }
}
