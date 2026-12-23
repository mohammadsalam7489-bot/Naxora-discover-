package com.example.ffmusic

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * Exclusive categories for Naxora FF Music Mode (50-track candidate library).
 * Never mixed with Naxora's regular music library.
 */
enum class FfMusicCategory(
    val id: String,
    val code: String,
    val title: String,
    val accentHex: Long
) {
    BRAZILIAN_PHONK("cat_a", "A", "Brazilian Phonk / Funk", 0xFF2CE6FF),
    AGGRESSIVE_PHONK("cat_b", "B", "Aggressive / Hard Phonk", 0xFFFF4D5A),
    DJ_SLOWED_REMIX("cat_c", "C", "DJ / Slowed / Remix", 0xFFA77BFF),
    GAMING_MUSIC("cat_d", "D", "Gaming Music", 0xFF24E38B),
    MORE_GAMING_BEATS("cat_e", "E", "More Gaming Beats", 0xFFFFD166)
}

enum class FfTrackSourceStatus(val label: String) {
    PENDING_VERIFICATION("Auto Online"),
    LOCAL_AUDIO_LINKED("Local File"),
    LICENSED_STREAM_READY("Online Ready")
}

data class FfMusicTrack(
    val id: String,
    val number: Int,
    val title: String,
    val artist: String,
    val category: FfMusicCategory,
    val albumArtworkUrl: String? = null,
    val licensedStreamUrl: String? = null,
    val localAudioUri: String? = null,
    val isVerified: Boolean = false,
    val durationMillis: Long = 0L,
    val sourceLabel: String = "Online"
) {
    val playableUri: String?
        get() = localAudioUri?.takeIf { it.isNotBlank() }
            ?: licensedStreamUrl?.takeIf { FfAudioMatcher.isAllowedStreamUrl(it) }

    val isPlayable: Boolean
        get() = playableUri != null

    val sourceStatus: FfTrackSourceStatus
        get() = when {
            !localAudioUri.isNullOrBlank() -> FfTrackSourceStatus.LOCAL_AUDIO_LINKED
            !licensedStreamUrl.isNullOrBlank() && FfAudioMatcher.isAllowedStreamUrl(licensedStreamUrl) ->
                FfTrackSourceStatus.LICENSED_STREAM_READY
            else -> FfTrackSourceStatus.PENDING_VERIFICATION
        }

    val displayArtist: String
        get() = artist.ifBlank { "FF Gaming Phonk" }
}

enum class FfIconSize(val id: String, val label: String, val sizeDp: Int) {
    SMALL("small", "Compact", 44),
    MEDIUM("medium", "Standard", 52),
    LARGE("large", "Large", 60);

    companion object {
        fun fromId(id: String?): FfIconSize =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: MEDIUM
    }
}

enum class FfIconAccent(val id: String, val label: String, val colorHex: Long) {
    NEON_CYAN("cyan", "Neon Cyan", 0xFF2CE6FF),
    FIRE_ORANGE("orange", "Fire Gold", 0xFFFF9F1C),
    TOXIC_GREEN("green", "Booyah Green", 0xFF24E38B),
    CRIMSON_RED("red", "Crimson", 0xFFFF4D5A),
    VIOLET_PULSE("violet", "Violet", 0xFFA77BFF);

    companion object {
        fun fromId(id: String?): FfIconAccent =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: NEON_CYAN
    }
}

data class FfTrackOverride(
    val title: String? = null,
    val artist: String? = null,
    val artworkUrl: String? = null,
    val licensedStreamUrl: String? = null,
    val localAudioUri: String? = null,
    val isVerified: Boolean = false
)

data class FfPreferencesState(
    val enabled: Boolean = false,
    val iconSize: FfIconSize = FfIconSize.MEDIUM,
    val iconAccent: FfIconAccent = FfIconAccent.NEON_CYAN,
    val iconOpacity: Float = 0.94f,
    val iconPosXFraction: Float = 0.84f,
    val iconPosYFraction: Float = 0.34f,
    val isIconHidden: Boolean = false,
    val musicVolume: Float = 0.72f,
    val shuffleEnabled: Boolean = false,
    val repeatEnabled: Boolean = true,
    val autoStartOnFfLaunch: Boolean = true,
    val authorizedManifestUrl: String = "",
    val trackOverrides: Map<String, FfTrackOverride> = emptyMap(),
    val crosshairEnabled: Boolean = true,
    val crosshairStyle: FfCrosshairStyle = FfCrosshairStyle.TACTICAL_DOT,
    val crosshairAccent: FfIconAccent = FfIconAccent.NEON_CYAN,
    val crosshairSizeDp: Int = 18,
    val telemetryHudEnabled: Boolean = true,
    val dragArcGuideEnabled: Boolean = true,
    val dragArcUnlocked: Boolean = false,
    val dragArcXFraction: Float = 0.84f,
    val dragArcYFraction: Float = 0.74f,
    val footstepFocusActive: Boolean = true,
    val savedPreDuckVolume: Float = 0.72f,
    val matchOnlyHud: Boolean = true,
    val autoVisionOnFfLaunch: Boolean = true,
    val selectedPlayStyle: FfPlayStyle = FfPlayStyle.ALL_ROUNDER,
    val selectedClawMode: FfClawMode = FfClawMode.TWO_THUMB,
    val activeRange: FfEngagementRange = FfEngagementRange.MID_35M,
    val targetMovement: FfTargetMovement = FfTargetMovement.CENTER_STILL,
    val matchTuningLevel: Int = 0,
    val customFireButtonPct: Int = 0,
    val cooldownHudEnabled: Boolean = true,
    val cooldownPresetSec: Int = 45,
    val combatCleanMode: Boolean = true,
    val hapticLockEnabled: Boolean = true,
    val autoAdaptiveTuning: Boolean = true,
    val sixthSenseFlankEnabled: Boolean = true,
    val autoFireAlignDone: Boolean = false,
    val savedSensitivityJson: String = "",
    val lastMatchReportJson: String = ""
)

data class FfPlaybackSnapshot(
    val sessionActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentTrack: FfMusicTrack? = null,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val musicVolume: Float = 0.72f,
    val isFloatingVisible: Boolean = false,
    val isExpanded: Boolean = false,
    val statusMessage: String? = null,
    val linkedTrackCount: Int = 0,
    val totalTrackCount: Int = 50,
    val freeFireDetected: Boolean = false,
    val detectedPackage: String? = null,
    val monitorServiceRunning: Boolean = false,
    val hasOverlayPermission: Boolean = true,
    val overlayAttachError: String? = null,
    val previewHudUntilMs: Long = 0L
)

sealed interface FfDetectionEvent {
    data object NoOp : FfDetectionEvent
    data class ShowDetectedNotification(val packageName: String) : FfDetectionEvent
    data object StopSessionAndPause : FfDetectionEvent
}

/**
 * Pure JVM-testable Free Fire foreground detection state machine.
 * Handles transient system UI packages (volume panel, notification shade, overlays)
 * and enforces a close grace window so quick glances do not kill gaming audio.
 */
class FfDetectionStateMachine(
    private val closeGraceMs: Long = 8_000L
) {
    private var inFreeFireSession = false
    private var activePackage: String? = null
    private var lastNonFfSeenAtMs: Long? = null

    val isCurrentlyInFreeFire: Boolean get() = inFreeFireSession
    val currentPackage: String? get() = activePackage

    fun reset() {
        inFreeFireSession = false
        activePackage = null
        lastNonFfSeenAtMs = null
    }

    fun onForegroundPackage(
        ffModeEnabled: Boolean,
        foregroundPackage: String?,
        nowMs: Long,
        ownPackageName: String = "com.aistudio.naxoraweb.znkmtp"
    ): FfDetectionEvent {
        if (!ffModeEnabled) {
            val wasActive = inFreeFireSession
            reset()
            return if (wasActive) FfDetectionEvent.StopSessionAndPause else FfDetectionEvent.NoOp
        }

        val pkg = foregroundPackage?.trim().orEmpty()
        if (pkg.isBlank()) return FfDetectionEvent.NoOp

        // Ignore transient OS UI overlays, permission dialogs, volume sliders, or Naxora's own overlay
        if (isIgnoredTransientPackage(pkg, ownPackageName)) {
            return FfDetectionEvent.NoOp
        }

        val isFreeFire = FfDetectionLogic.isFreeFirePackage(pkg)
        if (isFreeFire) {
            lastNonFfSeenAtMs = null
            if (!inFreeFireSession) {
                inFreeFireSession = true
                activePackage = pkg
                return FfDetectionEvent.ShowDetectedNotification(pkg)
            }
            activePackage = pkg
            return FfDetectionEvent.NoOp
        }

        // User switched to another non-Free-Fire app
        if (inFreeFireSession) {
            val firstMiss = lastNonFfSeenAtMs
            if (firstMiss == null) {
                lastNonFfSeenAtMs = nowMs
                return FfDetectionEvent.NoOp
            }
            if (nowMs - firstMiss >= closeGraceMs) {
                reset()
                return FfDetectionEvent.StopSessionAndPause
            }
        }
        return FfDetectionEvent.NoOp
    }

    private fun isIgnoredTransientPackage(pkg: String, ownPackageName: String): Boolean {
        val lower = pkg.lowercase(Locale.ROOT)
        if (lower == ownPackageName.lowercase(Locale.ROOT)) return true
        if (lower in TRANSIENT_SYSTEM_PACKAGES) return true
        return TRANSIENT_PACKAGE_PREFIXES.any { lower.startsWith(it) }
    }

    companion object {
        private val TRANSIENT_SYSTEM_PACKAGES = setOf(
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "android",
            "com.android.settings.intelligence",
            "com.google.android.gms",
            "com.android.vending",
            "com.android.captiveportallogin",
            "com.google.android.webview",
            "com.android.webview",
            "com.android.providers.media.module",
            "com.google.android.providers.media.module",
            "com.android.incallui",
            "com.google.android.dialer"
        )

        private val TRANSIENT_PACKAGE_PREFIXES = listOf(
            "com.google.android.inputmethod",
            "com.touchtype.swiftkey",
            "com.samsung.android.honeyboard",
            "com.oplus.games",
            "com.oplus.floatassistant",
            "com.oplus.smartsidebar",
            "com.coloros.gamespace",
            "com.coloros.floatassistant",
            "com.coloros.smartsidebar",
            "com.coloros.assistantscreen",
            "com.heytap.game",
            "com.miui.securitycenter",
            "com.xiaomi.joyose",
            "com.miui.freeform",
            "com.samsung.android.game.",
            "com.vivo.gamecube",
            "com.vivo.gamemode",
            "com.vivo.assistant",
            "com.iqoo.engineermode",
            "com.transsion.game",
            "com.oneplus.gamespace",
            "com.asus.game"
        )

        fun isIgnoredPackage(pkg: String?, ownPackageName: String): Boolean {
            if (pkg.isNullOrBlank()) return true
            val lower = pkg.trim().lowercase(Locale.ROOT)
            if (lower == ownPackageName.lowercase(Locale.ROOT)) return true
            if (lower in TRANSIENT_SYSTEM_PACKAGES) return true
            return TRANSIENT_PACKAGE_PREFIXES.any { lower.startsWith(it) }
        }
    }
}

/**
 * Pure JVM-testable tracker that processes Android UsageEvents transitions accurately.
 * Prevents background/system/helper packages from falsely ending an active Free Fire session
 * when Free Fire has been open longer than the polling lookback window.
 */
class FfForegroundTracker(
    private val ownPackageName: String = "com.aistudio.naxoraweb.znkmtp"
) {
    private var resumedPackage: String? = null
    private var lastResumedTimeMs: Long = 0L
    private var freeFireStoppedAtMs: Long? = null

    val currentPackage: String? get() = resumedPackage

    fun reset() {
        resumedPackage = null
        lastResumedTimeMs = 0L
        freeFireStoppedAtMs = null
    }

    fun onResumed(packageName: String?, timestampMs: Long) {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isBlank() || FfDetectionStateMachine.isIgnoredPackage(pkg, ownPackageName)) return
        if (timestampMs >= lastResumedTimeMs) {
            resumedPackage = pkg
            lastResumedTimeMs = timestampMs
            if (FfDetectionLogic.isFreeFirePackage(pkg)) {
                freeFireStoppedAtMs = null
            }
        }
    }

    fun onStopped(packageName: String?, timestampMs: Long) {
        val pkg = packageName?.trim().orEmpty()
        if (FfDetectionLogic.isFreeFirePackage(pkg) && timestampMs >= lastResumedTimeMs) {
            freeFireStoppedAtMs = timestampMs
            if (resumedPackage == pkg) {
                resumedPackage = null
            }
        }
    }

    /**
     * Returns the package considered currently in foreground.
     * If Free Fire was explicitly stopped and no replacement app resumed yet, returns `"__ff_stopped__"`
     * so the state machine can start its close grace countdown cleanly.
     */
    fun resolveActivePackage(): String? {
        return resumedPackage ?: if (freeFireStoppedAtMs != null) STOPPED_SENTINEL else null
    }

    companion object {
        const val STOPPED_SENTINEL = "__ff_stopped__"
    }
}

object FfDetectionLogic {
    val FREE_FIRE_PACKAGES: Set<String> = setOf(
        "com.dts.freefireth",
        "com.dts.freefiremax",
        "com.dts.freefireadv"
    )

    fun isFreeFirePackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val lower = packageName.trim().lowercase(Locale.ROOT)
        return lower in FREE_FIRE_PACKAGES || lower.startsWith("com.dts.freefire")
    }
}

/**
 * Pure JVM-testable URL validator, SAF audio filename matcher, and authorized JSON manifest parser.
 * Explicitly rejects YouTube / unauthorized extraction schemes.
 */
object FfAudioMatcher {

    fun normalizeForMatch(raw: String): String {
        val ascii = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return ascii.lowercase(Locale.ROOT)
            .replace(Regex("\\.(mp3|m4a|wav|ogg|flac|aac)$"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun isAllowedStreamUrl(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isBlank()) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("https://")) return false
        if (lower.startsWith("webyt://")) return false
        val blockedHosts = listOf("youtube.com", "youtu.be", "googlevideo.com", "music.youtube.com")
        if (blockedHosts.any { lower.contains(it) }) return false
        return true
    }

    /**
     * Attempts to match a user-selected local audio filename to one of the 50 FF candidate tracks.
     */
    fun findBestMatchingTrackId(fileName: String, tracks: List<FfMusicTrack>): String? {
        val normFile = normalizeForMatch(fileName)
        if (normFile.length < 3) return null

        // 1) Exact title match
        tracks.firstOrNull { normalizeForMatch(it.title) == normFile }?.let { return it.id }

        // 2) File contains full normalized title (prefer longest match)
        val containing = tracks
            .filter {
                val nt = normalizeForMatch(it.title)
                nt.length >= 4 && normFile.contains(nt)
            }
            .maxByOrNull { normalizeForMatch(it.title).length }
        if (containing != null) return containing.id

        // 3) Token overlap fallback
        val fileTokens = normFile.split(" ").filter { it.length >= 3 }.toSet()
        if (fileTokens.isEmpty()) return null
        val bestOverlap = tracks.mapNotNull { track ->
            val titleTokens = normalizeForMatch(track.title).split(" ").filter { it.length >= 3 }.toSet()
            if (titleTokens.isEmpty()) return@mapNotNull null
            val shared = fileTokens.intersect(titleTokens).size
            val ratio = shared.toFloat() / titleTokens.size.toFloat()
            if (shared >= 2 && ratio >= 0.7f) track.id to ratio else null
        }.maxByOrNull { it.second }
        return bestOverlap?.first
    }

    /**
     * Parses an authorized streaming backend manifest JSON:
     * { "tracks": [ { "id": "ff_01", "title": "...", "artist": "...", "streamUrl": "https://...", "artworkUrl": "https://...", "verified": true } ] }
     */
    fun parseAuthorizedManifestJson(
        rawJson: String,
        candidateTracks: List<FfMusicTrack>
    ): Map<String, FfTrackOverride> {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) return emptyMap()
        val array = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> JSONObject(trimmed).optJSONArray("tracks") ?: return emptyMap()
            else -> return emptyMap()
        }
        val validIds = candidateTracks.map { it.id }.toSet()
        val result = mutableMapOf<String, FfTrackOverride>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val rawId = obj.optString("id").trim()
            val streamUrl = obj.optString("streamUrl").trim().takeIf { isAllowedStreamUrl(it) }
            val title = obj.optString("title").trim().takeIf { it.isNotBlank() }
            val artist = obj.optString("artist").trim().takeIf { it.isNotBlank() }
            val artwork = obj.optString("artworkUrl").trim().takeIf { it.startsWith("https://", ignoreCase = true) }
            val verified = obj.optBoolean("verified", streamUrl != null)

            val resolvedId = when {
                rawId in validIds -> rawId
                title != null -> findBestMatchingTrackId(title, candidateTracks)
                else -> null
            } ?: continue

            result[resolvedId] = FfTrackOverride(
                title = title,
                artist = artist,
                artworkUrl = artwork,
                licensedStreamUrl = streamUrl,
                isVerified = verified
            )
        }
        return result
    }

    fun serializeOverrides(overrides: Map<String, FfTrackOverride>): String {
        val root = JSONObject()
        overrides.forEach { (id, ov) ->
            val obj = JSONObject().apply {
                ov.title?.let { put("title", it) }
                ov.artist?.let { put("artist", it) }
                ov.artworkUrl?.let { put("artworkUrl", it) }
                ov.licensedStreamUrl?.let { put("licensedStreamUrl", it) }
                ov.localAudioUri?.let { put("localAudioUri", it) }
                put("isVerified", ov.isVerified)
            }
            root.put(id, obj)
        }
        return root.toString()
    }

    fun deserializeOverrides(rawJson: String?): Map<String, FfTrackOverride> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(rawJson)
            val map = mutableMapOf<String, FfTrackOverride>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val obj = root.optJSONObject(id) ?: continue
                map[id] = FfTrackOverride(
                    title = obj.optString("title").takeIf { it.isNotBlank() },
                    artist = obj.optString("artist").takeIf { it.isNotBlank() },
                    artworkUrl = obj.optString("artworkUrl").takeIf { it.isNotBlank() },
                    licensedStreamUrl = obj.optString("licensedStreamUrl").takeIf { it.isNotBlank() },
                    localAudioUri = obj.optString("localAudioUri").takeIf { it.isNotBlank() },
                    isVerified = obj.optBoolean("isVerified", false)
                )
            }
            map
        }.getOrDefault(emptyMap())
    }
}
