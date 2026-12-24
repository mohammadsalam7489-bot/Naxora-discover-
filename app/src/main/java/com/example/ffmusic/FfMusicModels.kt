package com.example.ffmusic

import java.util.Locale

data class FfPreferencesState(
    val autoPromptOnFfLaunch: Boolean = false,
    val selectedPlayStyle: FfPlayStyle = FfPlayStyle.ALL_ROUNDER,
    val selectedClawMode: FfClawMode = FfClawMode.TWO_THUMB,
    val activeRange: FfEngagementRange = FfEngagementRange.MID_35M,
    val customFireButtonPct: Int = 0,
    val showFloatingPill: Boolean = true,
    val pillPosXFraction: Float = 0.50f,
    val pillPosYFraction: Float = 0.06f,
    val savedSwipesJson: String = "",
    val savedSensitivityJson: String = "",
    val lastMatchReportJson: String = "",
    val currentFfSensJson: String = "",
    val useCurrentFfBaseline: Boolean = false,
    val nextCastIsVerifyRound: Boolean = false,
    val baselineReportJson: String = "",
    val verifyComparisonJson: String = ""
)

data class FfPlaybackSnapshot(
    val freeFireDetected: Boolean = false,
    val detectedPackage: String? = null,
    val monitorServiceRunning: Boolean = false,
    val hasOverlayPermission: Boolean = true,
    val overlayAttachError: String? = null,
    val statusMessage: String? = null
)

sealed interface FfDetectionEvent {
    data object NoOp : FfDetectionEvent
    data class ShowDetectedNotification(val packageName: String) : FfDetectionEvent
    data object StopSessionAndPause : FfDetectionEvent
}

/**
 * Pure JVM-testable Free Fire foreground detection state machine.
 * Handles transient system UI packages (volume panel, notification shade, overlays)
 * and enforces a close grace window so quick glances do not reset active state.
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
