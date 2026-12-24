package com.example.ffmusic

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.ViewConfiguration
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class FfEngagementRange(
    val id: String,
    val shortLabel: String,
    val displayLabel: String,
    val distanceMeters: Int,
    val distanceFactor: Float,
    val targetDurationMs: Long,
    val recommendedAngleMultiplier: Float
) {
    CLOSE_10M("close", "10m", "Close (8–15m)", 10, 1.16f, 108L, 1.25f),
    MID_35M("mid", "35m", "Mid (25–45m)", 35, 0.76f, 132L, 0.85f),
    LONG_80M("long", "80m", "Long (60–110m)", 80, 0.44f, 152L, 0.45f);

    companion object {
        fun fromId(id: String?): FfEngagementRange =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: MID_35M
    }
}

enum class FfPlayStyle(
    val id: String,
    val label: String,
    val shortTag: String,
    val subtitle: String,
    val generalDelta: Int,
    val redDotDelta: Int,
    val scopeDelta: Int,
    val sniperDelta: Int,
    val idealDragMm: Float,
    val dragSpeedMultiplier: Float
) {
    ALL_ROUNDER(
        id = "all",
        label = "Balanced Flex",
        shortTag = "Flex",
        subtitle = "Mixed BR & CS Play",
        generalDelta = 0,
        redDotDelta = 0,
        scopeDelta = 0,
        sniperDelta = 0,
        idealDragMm = 19.5f,
        dragSpeedMultiplier = 1.0f
    ),
    ONE_TAP(
        id = "one_tap",
        label = "1-Tap Headshot",
        shortTag = "1-Tap",
        subtitle = "Shotgun • Desert • Woodpecker",
        generalDelta = 9,
        redDotDelta = 11,
        scopeDelta = -4,
        sniperDelta = -4,
        idealDragMm = 21.5f,
        dragSpeedMultiplier = 1.18f
    ),
    SMG_RUSH(
        id = "smg_rush",
        label = "SMG Close Rusher",
        shortTag = "SMG",
        subtitle = "MP40 • UMP • Close Rush",
        generalDelta = 12,
        redDotDelta = 8,
        scopeDelta = 5,
        sniperDelta = -4,
        idealDragMm = 17.5f,
        dragSpeedMultiplier = 1.08f
    ),
    AR_SPRAY(
        id = "ar_spray",
        label = "AR Mid Controller",
        shortTag = "AR",
        subtitle = "SCAR • M4A1 • Mid/Long Burst",
        generalDelta = -3,
        redDotDelta = 4,
        scopeDelta = 8,
        sniperDelta = 0,
        idealDragMm = 18.5f,
        dragSpeedMultiplier = 0.88f
    ),
    SNIPER(
        id = "sniper",
        label = "Scope / AWM Marksman",
        shortTag = "AWM",
        subtitle = "AWM • M82B • Heavy ADS",
        generalDelta = -5,
        redDotDelta = -3,
        scopeDelta = -4,
        sniperDelta = 13,
        idealDragMm = 16.0f,
        dragSpeedMultiplier = 0.78f
    );

    companion object {
        fun fromId(id: String?): FfPlayStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ALL_ROUNDER
    }
}

enum class FfClawMode(
    val id: String,
    val label: String,
    val fireButtonBiasPct: Int,
    val generalBias: Int
) {
    TWO_THUMB("2_thumb", "2-Thumb", 4, 4),
    THREE_FINGER("3_finger", "3-Finger", 0, 0),
    FOUR_FINGER("4_claw", "4-Finger Claw", -4, -5);

    companion object {
        fun fromId(id: String?): FfClawMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: TWO_THUMB
    }
}

enum class FfHardwareTier(val label: String) {
    BUDGET_60HZ("60Hz Value Tier"),
    STANDARD_60HZ("60Hz Balanced"),
    SMOOTH_90HZ("90Hz High-Refresh"),
    PRO_120HZ("120Hz+ Pro Display")
}

data class FfHardwareMetrics(
    val refreshRateHz: Float,
    val densityDpi: Int,
    val xdpi: Float,
    val ydpi: Float,
    val widthPx: Int,
    val heightPx: Int,
    val diagonalInches: Float,
    val smallestWidthDp: Int,
    val totalRamGb: Float,
    val availRamGb: Float,
    val cpuCores: Int,
    val touchSlopPx: Int,
    val tier: FfHardwareTier
) {
    val effectiveXdpi: Float get() = if (xdpi in 100f..900f) xdpi else densityDpi.toFloat().coerceAtLeast(160f)
    val effectiveYdpi: Float get() = if (ydpi in 100f..900f) ydpi else densityDpi.toFloat().coerceAtLeast(160f)
}

data class FfSwipeSample(
    val dxPx: Float,
    val dyPx: Float,
    val durationMs: Long,
    val startX: Float = 0f,
    val startY: Float = 0f,
    val endX: Float = 0f,
    val endY: Float = 0f,
    val lateHalfAccelRatio: Float = 1.0f
)

enum class FfSwipeVerdict(val title: String) {
    HEADSHOT_LOCK("Clean Drag Pace"),
    TOO_SLOW("Slow Thumb Pull"),
    UNDERSHOOT_CHEST("Short Chest-Zone Pull"),
    OVERSHOOT_HIGH("Fast High-Power Whip"),
    TOO_CROOKED("Wide Curve Angle")
}

data class FfDragEvaluation(
    val distanceMm: Float,
    val upwardMm: Float,
    val velocityMmPerSec: Float,
    val angleFromUpDeg: Float,
    val durationMs: Long,
    val targetDragMm: Float,
    val verdict: FfSwipeVerdict,
    val coachingTip: String
)

data class FfRangeBallistics(
    val range: FfEngagementRange,
    val requiredDragMm: Float,
    val requiredDragPx: Float,
    val targetSpeedMmPerSec: Float,
    val recommendedTiltDeg: Int,
    val estimatedPitchDegPerMm: Float
)

data class FfSensitivityProfile(
    val general: Int,
    val redDot: Int,
    val scope2x: Int,
    val scope4x: Int,
    val sniperScope: Int,
    val freeLook: Int,
    val recommendedFireButtonPct: Int,
    val optimalDragDistanceMm: Float,
    val recommendedTiltDeg: Int,
    val closeDragMm: Float,
    val midDragMm: Float,
    val longDragMm: Float,
    val closeSpeedMmPerSec: Float,
    val midSpeedMmPerSec: Float,
    val longSpeedMmPerSec: Float,
    val pitchDegPerMm: Float,
    val confidencePct: Int,
    val calibratedSwipesCount: Int,
    val avgThumbSpeedMmPerSec: Float?,
    val avgThumbAngleDeg: Float?,
    val playStyle: FfPlayStyle,
    val clawMode: FfClawMode,
    val hardwareSummary: String,
    val diagnosticSummary: String
)

/**
 * Sequential 5-Mission Guided Cast Calibration sequence inside Free Fire Training Ground / Match.
 * Each mission isolates and measures one exact sensitivity axis so the final numbers are
 * verified directly from the user's real gameplay rather than guessed.
 */
enum class FfCalibrationMission(
    val stepNumber: Int,
    val shortTitle: String,
    val pillInstruction: String,
    val cardInstruction: String,
    val targetUnits: Int,
    val unitLabel: String
) {
    M1_CAMERA_PAN(
        stepNumber = 1,
        shortTitle = "Mission 1: Camera Spin & FPS Check",
        pillInstruction = "M1/5: Look Left/Right & Move normally",
        cardInstruction = "Training Ground me camera ko left-right 15 baar ghumayein (no firing needed) — General & Free Look lock hoga.",
        targetUnits = 15,
        unitLabel = "turns"
    ),
    M2_CLOSE_HIPFIRE(
        stepNumber = 2,
        shortTitle = "Mission 2: Close SMG / 1-Tap Shots",
        pillInstruction = "M2/5: No Scope — Fire 8 shots at Close Dummy",
        cardInstruction = "SMG (MP40/UMP) ya 1-Tap gun lekar bina scope ke close target par 8 drag shots maarein — zyaada sample se accurate General & Red Dot niklega.",
        targetUnits = 8,
        unitLabel = "shots"
    ),
    M3_SCOPE_2X(
        stepNumber = 3,
        shortTitle = "Mission 3: 2x Scope Mid-Range",
        pillInstruction = "M3/5: Open 2x Scope & Fire 6 Bursts",
        cardInstruction = "AR gun par 2x Scope lagakar scope kholein aur mid target par 6 controlled bursts maarein — 2x Scope lock hoga.",
        targetUnits = 6,
        unitLabel = "bursts"
    ),
    M4_SCOPE_4X(
        stepNumber = 4,
        shortTitle = "Mission 4: 4x Scope Long-Range",
        pillInstruction = "M4/5: Open 4x Scope & Fire 6 Bursts",
        cardInstruction = "4x Scope kholkar door wale target par 6 controlled bursts maarein — 4x Scope stability lock hoga.",
        targetUnits = 6,
        unitLabel = "bursts"
    ),
    M5_AWM_VERIFY(
        stepNumber = 5,
        shortTitle = "Mission 5: AWM Sniper & Final Lock",
        pillInstruction = "M5/5: Fire 5 AWM/Scoped Quick-Shots",
        cardInstruction = "AWM / Marksman (ya final scoped check) se 5 quick-shots maarein — aapka stronger verified result ready ho jaayega!",
        targetUnits = 5,
        unitLabel = "shots"
    ),
    COMPLETED(
        stepNumber = 6,
        shortTitle = "All 5 Missions Verified",
        pillInstruction = "5/5 Verified — Generating Final Result",
        cardInstruction = "Sabhi 5 missions pure ho chuke hain! Neeche aapki final sensitivity aur verify test status hai.",
        targetUnits = 1,
        unitLabel = "done"
    );

    fun next(): FfCalibrationMission = when (this) {
        M1_CAMERA_PAN -> M2_CLOSE_HIPFIRE
        M2_CLOSE_HIPFIRE -> M3_SCOPE_2X
        M3_SCOPE_2X -> M4_SCOPE_4X
        M4_SCOPE_4X -> M5_AWM_VERIFY
        M5_AWM_VERIFY -> COMPLETED
        COMPLETED -> COMPLETED
    }
}

/**
 * The user's REAL current Free Fire sensitivity values so Cast adjusts directly from
 * what they currently use instead of guessing blindly from hardware defaults.
 */
data class FfCurrentFfBaseline(
    val general: Int = 150,
    val redDot: Int = 140,
    val scope2x: Int = 125,
    val scope4x: Int = 105,
    val sniperScope: Int = 80,
    val freeLook: Int = 130,
    val fireButtonPct: Int = 52
) {
    fun clamped(): FfCurrentFfBaseline = copy(
        general = general.coerceIn(0, 200),
        redDot = redDot.coerceIn(0, 200),
        scope2x = scope2x.coerceIn(0, 200),
        scope4x = scope4x.coerceIn(0, 200),
        sniperScope = sniperScope.coerceIn(0, 200),
        freeLook = freeLook.coerceIn(0, 200),
        fireButtonPct = fireButtonPct.coerceIn(30, 80)
    )
}

enum class FfVerifyVerdict(val label: String) {
    IMPROVED("IMPROVED ✓"),
    SIMILAR("NEUTRAL / SIMILAR"),
    REGRESSED("ROLLBACK RECOMMENDED")
}

/**
 * Real Before vs After comparison comparing the Baseline Cast round (on old FF sensitivity)
 * against the Verification Cast round (after applying suggested numbers in Free Fire).
 */
data class FfVerifyComparison(
    val timestampMs: Long,
    val baselineHeadshotPct: Int,
    val verifyHeadshotPct: Int,
    val baselineHits: Int,
    val verifyHits: Int,
    val baselineRecoilOverruns: Int,
    val verifyRecoilOverruns: Int,
    val baselineFps: Int,
    val verifyFps: Int,
    val baselineGeneral: Int,
    val verifyGeneral: Int,
    val verdict: FfVerifyVerdict,
    val summaryMessage: String
) {
    val headshotDeltaPct: Int get() = verifyHeadshotPct - baselineHeadshotPct
    val recoilDelta: Int get() = verifyRecoilOverruns - baselineRecoilOverruns
}

enum class FfAxisQuality(val label: String) {
    MEASURED("MEASURED ✓"),
    LOW_DATA("LOW DATA"),
    SKIPPED("SKIPPED — unchanged");

    companion object {
        fun fromName(raw: String?): FfAxisQuality =
            runCatching { valueOf(raw.orEmpty()) }.getOrDefault(LOW_DATA)
    }
}

/**
 * Full isolated measurements captured across the 5 Missions during Cast.
 */
data class FfMissionTelemetry(
    val durationSec: Int = 0,
    val sessionModeLabel: String = "Training",
    val completedMissions: Int = 0,
    val skippedMissions: Int = 0,
    val hudHealthNote: String = "HUD OK",
    // Mission 1: Camera turn pace & Capture Rate
    val m1AvgPanScore: Float = 0.35f,
    val m1TurnSamples: Int = 0,
    // Mission 2: Unscoped Close Drag (General / Red Dot / Fire Btn)
    val m2Shots: Int = 0,
    val m2HeadHits: Int = 0,
    val m2BodyHits: Int = 0,
    val m2ShortTaps: Int = 0,
    val m2LongSprays: Int = 0,
    val m2OneTapFrames: Int = 0,
    val m2SmgFrames: Int = 0,
    // Mission 3: 2x Scope Mid-Range
    val m3Bursts: Int = 0,
    val m3HeadHits: Int = 0,
    val m3BodyHits: Int = 0,
    val m3RecoilOverruns: Int = 0,
    // Mission 4: 4x Scope Long-Range
    val m4Bursts: Int = 0,
    val m4HeadHits: Int = 0,
    val m4BodyHits: Int = 0,
    val m4RecoilOverruns: Int = 0,
    // Mission 5: AWM Sniper Quick-Scope
    val m5Shots: Int = 0,
    val m5QuickScopes: Int = 0,
    val m5PanAvgScore: Float = 0.35f,
    // Overall session vitals
    val avgMatchFps: Int = 60,
    val fpsDropPct: Int = 0,
    val primaryWeaponLabel: String = "GUN"
) {
    val totalHeadHits: Int get() = (m2HeadHits + m3HeadHits + m4HeadHits).coerceAtLeast(0)
    val totalBodyHits: Int get() = (m2BodyHits + m3BodyHits + m4BodyHits).coerceAtLeast(0)
    val totalHits: Int get() = totalHeadHits + totalBodyHits
    val totalRecoilOverruns: Int get() = (m3RecoilOverruns + m4RecoilOverruns).coerceAtLeast(0)
}

/**
 * Legacy-compatible single summary shape also usable by unit tests / summary classifiers.
 */
data class FfPlaystyleSessionTelemetry(
    val durationSec: Int = 0,
    val sessionModeLabel: String = "Match",
    val fightsCount: Int = 0,
    val headHits: Int = 0,
    val bodyHits: Int = 0,
    val shortTapBursts: Int = 0,
    val longSprayBursts: Int = 0,
    val recoilOverruns: Int = 0,
    val oneTapSharePct: Int = 0,
    val smgSharePct: Int = 0,
    val arSharePct: Int = 0,
    val sniperSharePct: Int = 0,
    val scopedInPct: Int = 0,
    val closeRangePct: Int = 0,
    val midRangePct: Int = 0,
    val longRangePct: Int = 0,
    val avgCameraPanScore: Float = 0.35f,
    val avgMatchFps: Int = 60,
    val fpsDropPct: Int = 0,
    val primaryWeaponLabel: String = "GUN"
) {
    val totalHits: Int get() = (headHits + bodyHits).coerceAtLeast(0)
    val headshotRatePct: Int
        get() = if (totalHits > 0) ((headHits * 100f) / totalHits).roundToInt().coerceIn(0, 100) else 0
    val totalBursts: Int get() = (shortTapBursts + longSprayBursts).coerceAtLeast(0)
    val shortTapRatioPct: Int
        get() = if (totalBursts > 0) ((shortTapBursts * 100f) / totalBursts).roundToInt().coerceIn(0, 100) else 0
}

object FfSensitivityCalculator {

    fun computeGameVerticalSpanMm(metrics: FfHardwareMetrics): Float {
        val wMm = (metrics.widthPx / metrics.effectiveXdpi) * 25.4f
        val hMm = (metrics.heightPx / metrics.effectiveYdpi) * 25.4f
        val gameShortAxisMm = minOf(wMm, hMm)
        return gameShortAxisMm.coerceIn(58f, 160f)
    }

    fun computeRangeBallistics(
        generalSensitivity: Int,
        redDotSensitivity: Int,
        playStyle: FfPlayStyle,
        metrics: FfHardwareMetrics,
        range: FfEngagementRange
    ): FfRangeBallistics {
        val effectiveSens = when (range) {
            FfEngagementRange.CLOSE_10M -> generalSensitivity
            FfEngagementRange.MID_35M -> (generalSensitivity * 0.45f + redDotSensitivity * 0.55f).roundToInt()
            FfEngagementRange.LONG_80M -> redDotSensitivity
        }.coerceIn(50, 200)

        val gameSpanMm = computeGameVerticalSpanMm(metrics)
        val sensGain = effectiveSens / 150f
        val pitchDegPerMm = ((3.45f * sensGain) * (72f / gameSpanMm)).coerceIn(1.2f, 6.8f)

        val baseMm = playStyle.idealDragMm * range.distanceFactor * (155f / effectiveSens).coerceIn(0.76f, 1.28f)
        val requiredMm = baseMm.coerceIn(5.5f, 32.0f)
        val activeVerticalDpi = if (metrics.widthPx > metrics.heightPx) {
            metrics.effectiveXdpi
        } else {
            metrics.effectiveYdpi
        }
        val requiredPx = (requiredMm / 25.4f) * activeVerticalDpi
        val targetSpeed = ((requiredMm / (range.targetDurationMs / 1000f)) * playStyle.dragSpeedMultiplier).coerceIn(38f, 320f)
        val tilt = (14f * range.recommendedAngleMultiplier).roundToInt().coerceIn(4, 22)

        return FfRangeBallistics(
            range = range,
            requiredDragMm = requiredMm,
            requiredDragPx = requiredPx,
            targetSpeedMmPerSec = targetSpeed,
            recommendedTiltDeg = tilt,
            estimatedPitchDegPerMm = pitchDegPerMm
        )
    }

    fun evaluateSingleSwipe(
        sample: FfSwipeSample,
        metrics: FfHardwareMetrics,
        targetDragMm: Float = 19.5f,
        range: FfEngagementRange = FfEngagementRange.MID_35M
    ): FfDragEvaluation {
        val xdpi = metrics.effectiveXdpi
        val ydpi = metrics.effectiveYdpi
        val dxMm = (sample.dxPx / xdpi) * 25.4f
        val upwardMm = ((-sample.dyPx) / ydpi) * 25.4f
        val totalMm = hypot(dxMm.toDouble(), upwardMm.coerceAtLeast(0f).toDouble()).toFloat()
        val durationSec = (sample.durationMs.coerceAtLeast(25L)) / 1000f
        val velocity = totalMm / durationSec

        val angleRad = atan2(dxMm.toDouble(), upwardMm.coerceAtLeast(0.5f).toDouble())
        val angleDeg = Math.toDegrees(angleRad).toFloat().coerceIn(-90f, 90f)
        val absAngle = abs(angleDeg)

        val minSpeed = when (range) {
            FfEngagementRange.CLOSE_10M -> 105f
            FfEngagementRange.MID_35M -> 78f
            FfEngagementRange.LONG_80M -> 38f
        }
        val maxSpeed = when (range) {
            FfEngagementRange.CLOSE_10M -> 310f
            FfEngagementRange.MID_35M -> 240f
            FfEngagementRange.LONG_80M -> 145f
        }
        val maxAngle = when (range) {
            FfEngagementRange.CLOSE_10M -> 36f
            FfEngagementRange.MID_35M -> 28f
            FfEngagementRange.LONG_80M -> 18f
        }

        val (verdict, tip) = when {
            upwardMm < targetDragMm * 0.56f -> {
                FfSwipeVerdict.UNDERSHOOT_CHEST to
                    "Short upward pull (${upwardMm.roundToInt()}mm) — sens boosted to lift past chest."
            }
            absAngle > maxAngle -> {
                FfSwipeVerdict.TOO_CROOKED to
                    "Curved swipe (${angleDeg.roundToInt()}°) — keep pull tighter."
            }
            velocity < minSpeed -> {
                FfSwipeVerdict.TOO_SLOW to
                    "Gentle thumb speed (${velocity.roundToInt()} mm/s) — sensitivity raised."
            }
            upwardMm > targetDragMm * 1.55f || velocity > maxSpeed -> {
                FfSwipeVerdict.OVERSHOOT_HIGH to
                    "Explosive whip (${velocity.roundToInt()} mm/s) — sensitivity damped to lock head."
            }
            else -> {
                FfSwipeVerdict.HEADSHOT_LOCK to
                    "Balanced pull recorded (${velocity.roundToInt()} mm/s • ${upwardMm.roundToInt()}mm)."
            }
        }

        return FfDragEvaluation(
            distanceMm = totalMm,
            upwardMm = upwardMm,
            velocityMmPerSec = velocity,
            angleFromUpDeg = angleDeg,
            durationMs = sample.durationMs.coerceAtLeast(1L),
            targetDragMm = targetDragMm,
            verdict = verdict,
            coachingTip = tip
        )
    }

    fun calculateProfile(
        metrics: FfHardwareMetrics,
        swipes: List<FfSwipeSample>,
        playStyle: FfPlayStyle,
        clawMode: FfClawMode,
        activeRange: FfEngagementRange = FfEngagementRange.MID_35M,
        customFireButtonPct: Int = 0
    ): FfSensitivityProfile {
        val hzAdjGeneral = when {
            metrics.refreshRateHz >= 118f -> -6
            metrics.refreshRateHz >= 88f -> -2
            else -> 6
        }
        val hzAdjRedDot = when {
            metrics.refreshRateHz >= 118f -> -4
            metrics.refreshRateHz >= 88f -> 0
            else -> 5
        }
        val ramAdj = when {
            metrics.totalRamGb < 3.6f -> 7
            metrics.totalRamGb < 5.5f -> 3
            else -> -2
        }
        val dpiNorm = ((metrics.densityDpi - 420) / 40f).roundToInt().coerceIn(-4, 5)
        val screenSizeAdj = when {
            metrics.diagonalInches >= 7.5f -> 9
            metrics.diagonalInches <= 6.1f -> -4
            else -> 0
        }
        val slopAdj = ((metrics.touchSlopPx - 24) / 4f).roundToInt().coerceIn(-3, 5)

        val evals = swipes.map { evaluateSingleSwipe(it, metrics, playStyle.idealDragMm, activeRange) }
        val validPairs = swipes.zip(evals).filter { (_, e) -> e.upwardMm >= 3.5f && e.durationMs in 25L..1200L }
        val validEvals = validPairs.map { it.second }

        val avgSpeed: Float? = if (validEvals.isNotEmpty()) {
            val sortedSpd = validEvals.map { it.velocityMmPerSec }.sorted()
            val medianSpd = sortedSpd[sortedSpd.size / 2]
            val filtered = validEvals.mapIndexedNotNull { idx, e ->
                if (abs(e.velocityMmPerSec - medianSpd) <= medianSpd * 0.55f || validEvals.size <= 2) {
                    val recencyWeight = 1.0 + (idx * 0.35)
                    e.velocityMmPerSec * recencyWeight to recencyWeight
                } else null
            }
            if (filtered.isNotEmpty()) {
                (filtered.sumOf { it.first } / filtered.sumOf { it.second }).toFloat()
            } else {
                validEvals.map { it.velocityMmPerSec }.average().toFloat()
            }
        } else null

        val avgDistMm: Float? = validEvals.takeIf { it.isNotEmpty() }?.map { it.upwardMm }?.average()?.toFloat()
        val avgAngle: Float? = validEvals.takeIf { it.isNotEmpty() }?.map { abs(it.angleFromUpDeg) }?.average()?.toFloat()
        val avgWhipRatio: Float? = validPairs.takeIf { it.isNotEmpty() }?.map { it.first.lateHalfAccelRatio }?.average()?.toFloat()

        val whipSensDelta = when {
            avgWhipRatio == null -> 0
            avgWhipRatio >= 1.32f -> -3
            avgWhipRatio <= 0.78f -> 4
            else -> 0
        }

        val speedGeneralDelta = if (avgSpeed != null) {
            ((145f - avgSpeed) * 0.16f).roundToInt().coerceIn(-18, 22)
        } else 0
        val speedRedDotDelta = if (avgSpeed != null) {
            ((145f - avgSpeed) * 0.14f).roundToInt().coerceIn(-16, 20)
        } else 0

        val general = (172 + hzAdjGeneral + ramAdj + screenSizeAdj - dpiNorm + slopAdj +
            playStyle.generalDelta + clawMode.generalBias + speedGeneralDelta + whipSensDelta).coerceIn(95, 200)
        val redDot = (160 + hzAdjRedDot + (ramAdj / 2) - dpiNorm + slopAdj +
            playStyle.redDotDelta + speedRedDotDelta + whipSensDelta).coerceIn(88, 200)
        val scope2x = (138 + (hzAdjRedDot / 2) + playStyle.scopeDelta + (speedRedDotDelta / 2)).coerceIn(70, 195)
        val scope4x = (114 + playStyle.scopeDelta + (speedRedDotDelta / 3)).coerceIn(60, 185)
        val sniperScope = (86 + playStyle.sniperDelta + (if (metrics.refreshRateHz >= 90f) 4 else 0)).coerceIn(45, 175)
        val freeLook = (140 + hzAdjGeneral / 2 + screenSizeAdj).coerceIn(85, 200)

        val swipeLenDelta = if (avgDistMm != null) {
            ((avgDistMm - playStyle.idealDragMm) * -0.45f).roundToInt().coerceIn(-5, 6)
        } else 0
        val ramFireBias = if (metrics.totalRamGb < 4.0f) 3 else 0
        val autoFireButtonPct = (50 + clawMode.fireButtonBiasPct + ramFireBias + swipeLenDelta).coerceIn(42, 64)
        val fireButtonPct = if (customFireButtonPct in 36..72) customFireButtonPct else autoFireButtonPct

        val closeBallistics = computeRangeBallistics(general, redDot, playStyle, metrics, FfEngagementRange.CLOSE_10M)
        val midBallistics = computeRangeBallistics(general, redDot, playStyle, metrics, FfEngagementRange.MID_35M)
        val longBallistics = computeRangeBallistics(general, redDot, playStyle, metrics, FfEngagementRange.LONG_80M)

        val activeBallistics = when (activeRange) {
            FfEngagementRange.CLOSE_10M -> closeBallistics
            FfEngagementRange.MID_35M -> midBallistics
            FfEngagementRange.LONG_80M -> longBallistics
        }

        val confidence = if (validEvals.isEmpty()) 58 else (60 + validEvals.size.coerceAtMost(5) * 4).coerceIn(64, 80)

        val hwSummary = "${metrics.refreshRateHz.roundToInt()}Hz • ${metrics.densityDpi} DPI • " +
            "${"%.1f".format(metrics.diagonalInches)}\" • ${"%.1f".format(metrics.totalRamGb)}GB RAM"

        val diag = buildString {
            append("${metrics.tier.label} (${"%.1f".format(activeBallistics.estimatedPitchDegPerMm)}°/mm). ")
            if (avgSpeed != null) {
                append("Thumb ${avgSpeed.roundToInt()} mm/s calibrated. ")
            }
            append("Complete the 5 Cast Missions in Training Ground to lock your verified numbers.")
        }

        return FfSensitivityProfile(
            general = general,
            redDot = redDot,
            scope2x = scope2x,
            scope4x = scope4x,
            sniperScope = sniperScope,
            freeLook = freeLook,
            recommendedFireButtonPct = fireButtonPct,
            optimalDragDistanceMm = activeBallistics.requiredDragMm,
            recommendedTiltDeg = ((avgAngle ?: activeBallistics.recommendedTiltDeg.toFloat()).roundToInt()).coerceIn(4, 22),
            closeDragMm = closeBallistics.requiredDragMm,
            midDragMm = midBallistics.requiredDragMm,
            longDragMm = longBallistics.requiredDragMm,
            closeSpeedMmPerSec = closeBallistics.targetSpeedMmPerSec,
            midSpeedMmPerSec = midBallistics.targetSpeedMmPerSec,
            longSpeedMmPerSec = longBallistics.targetSpeedMmPerSec,
            pitchDegPerMm = activeBallistics.estimatedPitchDegPerMm,
            confidencePct = confidence,
            calibratedSwipesCount = validEvals.size,
            avgThumbSpeedMmPerSec = avgSpeed,
            avgThumbAngleDeg = avgAngle,
            playStyle = playStyle,
            clawMode = clawMode,
            hardwareSummary = hwSummary,
            diagnosticSummary = diag
        )
    }

    fun formatForClipboard(p: FfSensitivityProfile): String = buildString {
        appendLine("Naxora Cast Sensitivity (${p.playStyle.label} • ${p.clawMode.label})")
        appendLine("Device: ${p.hardwareSummary}")
        appendLine("General: ${p.general} | Red Dot: ${p.redDot} | 2x Scope: ${p.scope2x} | 4x Scope: ${p.scope4x} | Sniper(AWM): ${p.sniperScope} | Free Look: ${p.freeLook}")
        appendLine("Fire Button Size: ${p.recommendedFireButtonPct}%")
    }.trim()

    fun serializeSwipes(swipes: List<FfSwipeSample>): String = JSONArray().apply {
        swipes.takeLast(8).forEach { s ->
            put(
                JSONObject().apply {
                    put("dx", s.dxPx.toDouble())
                    put("dy", s.dyPx.toDouble())
                    put("dur", s.durationMs)
                    put("whip", s.lateHalfAccelRatio.toDouble())
                }
            )
        }
    }.toString()

    fun deserializeSwipes(raw: String?): List<FfSwipeSample> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        FfSwipeSample(
                            dxPx = o.optDouble("dx", 0.0).toFloat(),
                            dyPx = o.optDouble("dy", -120.0).toFloat(),
                            durationMs = o.optLong("dur", 140L).coerceIn(25L, 1200L),
                            lateHalfAccelRatio = o.optDouble("whip", 1.0).toFloat()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun serializeProfile(p: FfSensitivityProfile): String = JSONObject().apply {
        put("general", p.general)
        put("redDot", p.redDot)
        put("scope2x", p.scope2x)
        put("scope4x", p.scope4x)
        put("sniperScope", p.sniperScope)
        put("freeLook", p.freeLook)
        put("fireBtn", p.recommendedFireButtonPct)
        put("dragMm", p.optimalDragDistanceMm.toDouble())
        put("tiltDeg", p.recommendedTiltDeg)
        put("closeMm", p.closeDragMm.toDouble())
        put("midMm", p.midDragMm.toDouble())
        put("longMm", p.longDragMm.toDouble())
        put("closeSpd", p.closeSpeedMmPerSec.toDouble())
        put("midSpd", p.midSpeedMmPerSec.toDouble())
        put("longSpd", p.longSpeedMmPerSec.toDouble())
        put("pitchDegPerMm", p.pitchDegPerMm.toDouble())
        put("confidence", p.confidencePct)
        put("swipes", p.calibratedSwipesCount)
        p.avgThumbSpeedMmPerSec?.let { put("avgSpeed", it.toDouble()) }
        p.avgThumbAngleDeg?.let { put("avgAngle", it.toDouble()) }
        put("playStyle", p.playStyle.id)
        put("clawMode", p.clawMode.id)
        put("hwSummary", p.hardwareSummary)
        put("diag", p.diagnosticSummary)
    }.toString()

    fun deserializeProfile(raw: String?): FfSensitivityProfile? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val j = JSONObject(raw)
            FfSensitivityProfile(
                general = j.getInt("general"),
                redDot = j.getInt("redDot"),
                scope2x = j.getInt("scope2x"),
                scope4x = j.getInt("scope4x"),
                sniperScope = j.getInt("sniperScope"),
                freeLook = j.getInt("freeLook"),
                recommendedFireButtonPct = j.getInt("fireBtn"),
                optimalDragDistanceMm = j.optDouble("dragMm", 14.5).toFloat(),
                recommendedTiltDeg = j.optInt("tiltDeg", 12),
                closeDragMm = j.optDouble("closeMm", 21.5).toFloat(),
                midDragMm = j.optDouble("midMm", 14.0).toFloat(),
                longDragMm = j.optDouble("longMm", 8.2).toFloat(),
                closeSpeedMmPerSec = j.optDouble("closeSpd", 195.0).toFloat(),
                midSpeedMmPerSec = j.optDouble("midSpd", 110.0).toFloat(),
                longSpeedMmPerSec = j.optDouble("longSpd", 55.0).toFloat(),
                pitchDegPerMm = j.optDouble("pitchDegPerMm", 3.4).toFloat(),
                confidencePct = j.optInt("confidence", 58),
                calibratedSwipesCount = j.optInt("swipes", 0),
                avgThumbSpeedMmPerSec = if (j.has("avgSpeed")) j.getDouble("avgSpeed").toFloat() else null,
                avgThumbAngleDeg = if (j.has("avgAngle")) j.getDouble("avgAngle").toFloat() else null,
                playStyle = FfPlayStyle.fromId(j.optString("playStyle")),
                clawMode = FfClawMode.fromId(j.optString("clawMode")),
                hardwareSummary = j.optString("hwSummary"),
                diagnosticSummary = j.optString("diag")
            )
        }.getOrNull()
    }
}

object FfHardwareInspector {

    fun readHardwareMetrics(context: Context): FfHardwareMetrics {
        val appCtx = context.applicationContext
        val dm = appCtx.resources.displayMetrics
        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

        var widthPx = dm.widthPixels.coerceAtLeast(320)
        var heightPx = dm.heightPixels.coerceAtLeast(480)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            runCatching {
                val bounds = wm.currentWindowMetrics.bounds
                if (bounds.width() > 0 && bounds.height() > 0) {
                    widthPx = bounds.width()
                    heightPx = bounds.height()
                }
            }
        }

        val displayManager = appCtx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        @Suppress("DEPRECATION")
        val display: Display? = displayManager?.getDisplay(Display.DEFAULT_DISPLAY) ?: wm?.defaultDisplay
        val refreshRateHz = runCatching {
            val modeRate = display?.mode?.refreshRate ?: 0f
            val rate = if (modeRate > 10f) modeRate else (display?.refreshRate ?: 60f)
            rate.coerceIn(30f, 240f)
        }.getOrDefault(60f)

        val xdpi = if (dm.xdpi in 100f..900f) dm.xdpi else dm.densityDpi.toFloat().coerceAtLeast(160f)
        val ydpi = if (dm.ydpi in 100f..900f) dm.ydpi else dm.densityDpi.toFloat().coerceAtLeast(160f)
        val widthIn = widthPx / xdpi
        val heightIn = heightPx / ydpi
        val diagonalInches = sqrt((widthIn * widthIn + heightIn * heightIn).toDouble()).toFloat()
            .coerceIn(4.0f, 15.0f)

        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }
        val totalRamGb = (memInfo.totalMem.toDouble() / 1024.0.pow(3.0)).toFloat()
            .let { if (it <= 0.1f) 4.0f else it }
        val availRamGb = (memInfo.availMem.toDouble() / 1024.0.pow(3.0)).toFloat()
            .coerceAtLeast(0.5f)

        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val touchSlopPx = ViewConfiguration.get(appCtx).scaledTouchSlop.coerceAtLeast(8)
        val smallestWidthDp = appCtx.resources.configuration.smallestScreenWidthDp.coerceAtLeast(320)

        val tier = when {
            refreshRateHz >= 115f -> FfHardwareTier.PRO_120HZ
            refreshRateHz >= 85f -> FfHardwareTier.SMOOTH_90HZ
            totalRamGb < 4.2f -> FfHardwareTier.BUDGET_60HZ
            else -> FfHardwareTier.STANDARD_60HZ
        }

        return FfHardwareMetrics(
            refreshRateHz = refreshRateHz,
            densityDpi = dm.densityDpi.coerceAtLeast(160),
            xdpi = xdpi,
            ydpi = ydpi,
            widthPx = widthPx,
            heightPx = heightPx,
            diagonalInches = diagonalInches,
            smallestWidthDp = smallestWidthDp,
            totalRamGb = totalRamGb,
            availRamGb = availRamGb,
            cpuCores = cpuCores,
            touchSlopPx = touchSlopPx,
            tier = tier
        )
    }
}

object FfCastPlaystyleClassifier {

    data class ClassificationResult(
        val detectedStyle: FfPlayStyle,
        val archetypeLabel: String,
        val cameraPaceLabel: String,
        val burstStyleLabel: String
    )

    fun classify(t: FfPlaystyleSessionTelemetry): ClassificationResult {
        val panLabel = when {
            t.avgCameraPanScore >= 0.56f -> "Fast Aggressive Whip"
            t.avgCameraPanScore <= 0.24f -> "Slow & Steady"
            else -> "Balanced Control"
        }

        val burstLabel = when {
            t.totalBursts == 0 -> "Mixed Fire"
            t.shortTapRatioPct >= 62 -> "Quick 1-Tap / Micro-Burst (${t.shortTapRatioPct}%)"
            t.recoilOverruns >= 3 || t.shortTapRatioPct <= 30 -> "Sustained Spray (${100 - t.shortTapRatioPct}%)"
            else -> "Controlled 3–4 Bullet Burst"
        }

        val detectedStyle = when {
            t.sniperSharePct >= 34 || (t.scopedInPct >= 38 && t.longRangePct >= 35) -> FfPlayStyle.SNIPER
            t.oneTapSharePct >= 38 || (t.shortTapRatioPct >= 66 && t.scopedInPct < 25) -> FfPlayStyle.ONE_TAP
            t.smgSharePct >= 38 || (t.closeRangePct >= 48 && t.avgCameraPanScore >= 0.48f) -> FfPlayStyle.SMG_RUSH
            t.arSharePct >= 42 || t.midRangePct >= 45 -> FfPlayStyle.AR_SPRAY
            else -> FfPlayStyle.ALL_ROUNDER
        }

        val archetype = when (detectedStyle) {
            FfPlayStyle.ONE_TAP -> if (t.avgCameraPanScore >= 0.52f) "Fast 1-Tap Flicker" else "Precision 1-Tap Player"
            FfPlayStyle.SMG_RUSH -> if (t.avgCameraPanScore >= 0.52f) "Hyper Close SMG Rusher" else "Close-Range SMG Tracker"
            FfPlayStyle.AR_SPRAY -> if (t.scopedInPct >= 26) "Scoped Mid-Range AR Controller" else "Red-Dot AR Laser"
            FfPlayStyle.SNIPER -> "Quick-Scope & Long Marksman"
            FfPlayStyle.ALL_ROUNDER -> "Balanced Hybrid Player"
        }

        return ClassificationResult(
            detectedStyle = detectedStyle,
            archetypeLabel = archetype,
            cameraPaceLabel = panLabel,
            burstStyleLabel = burstLabel
        )
    }
}

/**
 * Final Post-Mission Sensitivity Result produced automatically once the user finishes
 * the guided Cast Missions (or ends an active Cast round).
 */
data class FfMatchReport(
    val timestampMs: Long,
    val matchDurationSec: Int,
    val sessionModeLabel: String = "Training",
    val missionsCompleted: Int = 5,
    val isMissionConfirmed: Boolean = false,
    val detectedArchetype: String = "Balanced Hybrid Player",
    val resolvedPlayStyleId: String = FfPlayStyle.ALL_ROUNDER.id,
    val headHits: Int,
    val bodyHits: Int,
    val fightsCount: Int,
    val primaryWeaponLabel: String,
    val scopedInPct: Int = 0,
    val shortTapRatioPct: Int = 0,
    val cameraPanScore: Float = 0.35f,
    val cameraPaceLabel: String = "Balanced Control",
    val burstStyleLabel: String = "Controlled Burst",
    val closeRangePct: Int = 34,
    val midRangePct: Int = 46,
    val longRangePct: Int = 20,
    val currentGeneral: Int,
    val currentRedDot: Int,
    val currentScope2x: Int,
    val currentScope4x: Int,
    val currentSniperScope: Int,
    val currentFreeLook: Int,
    val recommendedDelta: Int,
    val suggestedGeneral: Int,
    val suggestedRedDot: Int,
    val suggestedScope2x: Int,
    val suggestedScope4x: Int,
    val suggestedSniperScope: Int,
    val suggestedFreeLook: Int,
    val suggestedFireButtonPct: Int = 52,
    val generalReason: String = "",
    val redDotReason: String = "",
    val scope2xReason: String = "",
    val scope4xReason: String = "",
    val sniperReason: String = "",
    val freeLookReason: String = "",
    val fireButtonReason: String = "",
    val verdictTitle: String,
    val verdictTip: String,
    val applied: Boolean = false,
    val recoilOvershoots: Int = 0,
    val avgMatchFps: Int = 60,
    val fpsDropPct: Int = 0,
    val confidencePct: Int = 0,
    val skippedMissionsCount: Int = 0,
    val dataQualityLabel: String = "LOW",
    val rawEvidenceSummary: String = "",
    val generalStatus: FfAxisQuality = FfAxisQuality.LOW_DATA,
    val redDotStatus: FfAxisQuality = FfAxisQuality.LOW_DATA,
    val scope2xStatus: FfAxisQuality = FfAxisQuality.LOW_DATA,
    val scope4xStatus: FfAxisQuality = FfAxisQuality.LOW_DATA,
    val sniperStatus: FfAxisQuality = FfAxisQuality.LOW_DATA,
    val freeLookStatus: FfAxisQuality = FfAxisQuality.LOW_DATA
) {
    val totalHits: Int get() = (headHits + bodyHits).coerceAtLeast(0)
    val headshotRatePct: Int
        get() = if (totalHits > 0) ((headHits * 100f) / totalHits).roundToInt().coerceIn(0, 100) else 0
}

/**
 * Deterministic Solver combining 5 isolated Mission measurements + hardware physics + swipe speed
 * into exact, mission-verified 6-slider numbers without manual +/- tweaking.
 */
object FfMissionSensitivitySolver {

    fun solveFromMissionTelemetry(
        nowMs: Long,
        m: FfMissionTelemetry,
        baseProfile: FfSensitivityProfile,
        metrics: FfHardwareMetrics? = null,
        swipes: List<FfSwipeSample> = emptyList(),
        clawMode: FfClawMode = baseProfile.clawMode,
        customFireButtonPct: Int = 0,
        userCurrentBaseline: FfCurrentFfBaseline? = null
    ): FfMatchReport {
        val m2TotalBursts = (m.m2ShortTaps + m.m2LongSprays).coerceAtLeast(0)
        val oneTapDominant = m.m2OneTapFrames > m.m2SmgFrames || (m2TotalBursts > 0 && m.m2ShortTaps > m.m2LongSprays * 2)
        val m2Style = when {
            oneTapDominant -> FfPlayStyle.ONE_TAP
            m.m2SmgFrames >= 3 -> FfPlayStyle.SMG_RUSH
            m.m3Bursts + m.m4Bursts > m.m2Shots + 2 -> FfPlayStyle.AR_SPRAY
            m.m5QuickScopes >= 2 && m.m2Shots <= 2 -> FfPlayStyle.SNIPER
            else -> FfPlayStyle.ALL_ROUNDER
        }

        val anchorProfile = if (metrics != null) {
            FfSensitivityCalculator.calculateProfile(
                metrics = metrics,
                swipes = swipes,
                playStyle = m2Style,
                clawMode = clawMode,
                customFireButtonPct = customFireButtonPct
            )
        } else {
            baseProfile
        }

        val hasRealBaseline = userCurrentBaseline != null
        val start = userCurrentBaseline?.clamped()
        val startGen = start?.general ?: anchorProfile.general
        val startRd = start?.redDot ?: anchorProfile.redDot
        val start2x = start?.scope2x ?: anchorProfile.scope2x
        val start4x = start?.scope4x ?: anchorProfile.scope4x
        val startAwm = start?.sniperScope ?: anchorProfile.sniperScope
        val startLook = start?.freeLook ?: anchorProfile.freeLook
        val startFire = start?.fireButtonPct ?: anchorProfile.recommendedFireButtonPct

        // Only apply a subtle lag boost on genuine sustained low capture cadence (< 26 fps),
        // NOT normal Android screen-encoder throttling around 30–50 fps.
        val fpsLagBoost = when {
            m.avgMatchFps in 12..25 -> +3
            else -> 0
        }

        // Axis 1: Mission 1 (Camera Spin Speed) -> strictly freeze if no turns were observed
        val m1Status = when {
            m.m1TurnSamples >= 6 -> FfAxisQuality.MEASURED
            m.m1TurnSamples >= 1 -> FfAxisQuality.LOW_DATA
            else -> FfAxisQuality.SKIPPED
        }
        val m1PanDelta = if (m1Status == FfAxisQuality.SKIPPED) 0 else when {
            m.m1AvgPanScore >= 0.60f -> -6
            m.m1AvgPanScore >= 0.50f -> -2
            m.m1AvgPanScore <= 0.22f -> +7
            m.m1AvgPanScore <= 0.30f -> +3
            else -> 0
        }

        // Axis 2: Mission 2 (Close Red-Dot / Hipfire) -> strictly freeze if 0 shots & 0 hits seen
        val m2HitsTotal = m.m2HeadHits + m.m2BodyHits
        val m2Status = when {
            m.m2Shots >= 3 || m2HitsTotal >= 2 -> FfAxisQuality.MEASURED
            m.m2Shots >= 1 || m2HitsTotal >= 1 -> FfAxisQuality.LOW_DATA
            else -> FfAxisQuality.SKIPPED
        }
        val m2HsPct = if (m2HitsTotal > 0) ((m.m2HeadHits * 100f) / m2HitsTotal).roundToInt() else 50
        val m2HitDelta = if (m2Status == FfAxisQuality.SKIPPED || m2HitsTotal == 0) 0 else when {
            m2HsPct <= 25 && m.m2BodyHits >= 2 -> +10
            m2HsPct <= 45 && m.m2BodyHits > m.m2HeadHits -> +6
            m2HsPct in 46..62 -> +2
            m2HsPct >= 70 -> 0
            else -> 0
        }

        val genStatus = when {
            m1Status == FfAxisQuality.MEASURED && m2Status == FfAxisQuality.MEASURED -> FfAxisQuality.MEASURED
            m1Status == FfAxisQuality.SKIPPED && m2Status == FfAxisQuality.SKIPPED -> FfAxisQuality.SKIPPED
            m1Status == FfAxisQuality.MEASURED || m2Status == FfAxisQuality.MEASURED -> FfAxisQuality.MEASURED
            else -> FfAxisQuality.LOW_DATA
        }
        val genFinal = if (genStatus == FfAxisQuality.SKIPPED) startGen else (startGen + m1PanDelta + m2HitDelta + fpsLagBoost).coerceIn(40, 200)
        val rdFinal = if (m2Status == FfAxisQuality.SKIPPED) startRd else (startRd + (m1PanDelta * 0.65f).roundToInt() + m2HitDelta + fpsLagBoost).coerceIn(40, 200)
        val lookFinal = if (m1Status == FfAxisQuality.SKIPPED) startLook else (startLook + (m1PanDelta * -0.5f).roundToInt() + (if (m.m1TurnSamples >= 12) 3 else 0)).coerceIn(40, 200)

        // Axis 3: Mission 3 (2x Scope Mid-Range) -> ONLY modifies if scoped bursts/hits occurred
        val m3HitsTotal = m.m3HeadHits + m.m3BodyHits
        val m3Status = when {
            m.m3Bursts >= 2 || m3HitsTotal >= 2 -> FfAxisQuality.MEASURED
            m.m3Bursts >= 1 || m3HitsTotal >= 1 -> FfAxisQuality.LOW_DATA
            else -> FfAxisQuality.SKIPPED
        }
        val m3HitShift = if (m3Status == FfAxisQuality.SKIPPED) 0 else when {
            m.m3RecoilOverruns >= 3 -> -7
            m.m3RecoilOverruns >= 2 -> -5
            m3HitsTotal >= 3 && m.m3BodyHits > m.m3HeadHits -> +6
            m.m3RecoilOverruns == 1 -> -3
            else -> 0
        }
        val s2xFinal = if (m3Status == FfAxisQuality.SKIPPED) start2x else (start2x + m3HitShift + (fpsLagBoost / 2)).coerceIn(30, 200)

        // Axis 4: Mission 4 (4x Scope Long-Range) -> ONLY modifies if scoped bursts/hits occurred
        val m4HitsTotal = m.m4HeadHits + m.m4BodyHits
        val m4Status = when {
            m.m4Bursts >= 2 || m4HitsTotal >= 2 -> FfAxisQuality.MEASURED
            m.m4Bursts >= 1 || m4HitsTotal >= 1 -> FfAxisQuality.LOW_DATA
            else -> FfAxisQuality.SKIPPED
        }
        val m4HitShift = if (m4Status == FfAxisQuality.SKIPPED) 0 else when {
            m.m4RecoilOverruns >= 3 -> -7
            m.m4RecoilOverruns >= 2 -> -5
            m4HitsTotal >= 3 && m.m4BodyHits > m.m4HeadHits -> +5
            m.m4RecoilOverruns == 1 -> -3
            else -> 0
        }
        val s4xFinal = if (m4Status == FfAxisQuality.SKIPPED) start4x else (start4x + m4HitShift).coerceIn(25, 200)

        // Axis 5: Mission 5 (AWM / Sniper Flick) -> ONLY modifies if shots occurred
        val m5Status = when {
            m.m5Shots >= 2 -> FfAxisQuality.MEASURED
            m.m5Shots >= 1 -> FfAxisQuality.LOW_DATA
            else -> FfAxisQuality.SKIPPED
        }
        val m5AwmShift = if (m5Status == FfAxisQuality.SKIPPED) 0 else when {
            m.m5PanAvgScore >= 0.58f -> -5
            m.m5PanAvgScore <= 0.24f -> +6
            m.m5QuickScopes >= 3 -> +3
            else -> 0
        }
        val awmFinal = if (m5Status == FfAxisQuality.SKIPPED) startAwm else (startAwm + m5AwmShift).coerceIn(20, 200)

        val fireBtnFinal = if (customFireButtonPct in 36..72) {
            customFireButtonPct
        } else if (m2Status == FfAxisQuality.SKIPPED) {
            startFire
        } else {
            val tapBias = if (oneTapDominant) -4 else if (m2Style == FfPlayStyle.AR_SPRAY) +2 else 0
            (startFire + tapBias).coerceIn(38, 70)
        }

        // Honest measurement score: NEVER counts skipped steps, NEVER claims 95-100% magic!
        val actuallyMeasuredAxes = listOf(m1Status, m2Status, m3Status, m4Status, m5Status).count { it == FfAxisQuality.MEASURED }
        val isMissionConfirmed = actuallyMeasuredAxes == 5 && m.skippedMissions == 0
        val panPaceLabel = when {
            m.m1TurnSamples == 0 -> "No turns seen"
            m.m1AvgPanScore >= 0.56f -> "Fast Whip"
            m.m1AvgPanScore <= 0.24f -> "Steady Smooth"
            else -> "Balanced Pace"
        }
        val shortPct = if (m2TotalBursts > 0) ((m.m2ShortTaps * 100f) / m2TotalBursts).roundToInt() else 50
        val burstLabel = if (m2TotalBursts == 0) "No fire bursts seen" else if (shortPct >= 60) "1-Tap / Quick Burst ($shortPct%)" else "Spray Control (${100 - shortPct}%)"

        val hitBonus = (m.totalHits.coerceAtMost(12))
        val confidencePct = when {
            actuallyMeasuredAxes == 0 && m.totalHits == 0 && m.m1TurnSamples == 0 -> 0
            else -> (
                (actuallyMeasuredAxes * 13) +
                    (if (hasRealBaseline) 8 else 0) +
                    hitBonus +
                    (if (swipes.size >= 3) 4 else 0)
                ).coerceIn(10, 86) // Hard honest cap: never fake 95-100%
        }
        val dataQualityLabel = when {
            confidencePct == 0 -> "NO REAL DATA"
            confidencePct < 35 -> "LOW DATA"
            confidencePct < 65 -> "PARTIAL"
            else -> "GOOD SAMPLE"
        }
        val rawEvidenceSummary =
            "Turns: ${m.m1TurnSamples} • M2: ${m.m2Shots} shots (${m.m2HeadHits}H/${m.m2BodyHits}B) • " +
                "M3: ${m.m3Bursts} (${m.m3RecoilOverruns}R) • M4: ${m.m4Bursts} (${m.m4RecoilOverruns}R) • " +
                "M5: ${m.m5Shots} • Skipped: ${m.skippedMissions}"

        val archetype = when (m2Style) {
            FfPlayStyle.ONE_TAP -> if (m.m1AvgPanScore >= 0.52f) "Fast 1-Tap Specialist" else "Precision 1-Tap Player"
            FfPlayStyle.SMG_RUSH -> "Close-Range SMG Rusher"
            FfPlayStyle.AR_SPRAY -> "Mid-Range AR Controller"
            FfPlayStyle.SNIPER -> "Quick-Scope Marksman"
            FfPlayStyle.ALL_ROUNDER -> "Balanced Flex Player"
        }

        val verdictTitle = when {
            confidencePct == 0 -> "No Real Gameplay Detected (${m.skippedMissions} Skipped)"
            isMissionConfirmed -> "5/5 Missions Measured ($dataQualityLabel • $confidencePct%)"
            else -> "Measured $actuallyMeasuredAxes/5 • Skipped ${m.skippedMissions} ($dataQualityLabel)"
        }
        val verdictTip = when {
            confidencePct == 0 -> "Cast ko koi real turns/shots nahi mile (sab skip hua ya HUD alag tha). Jin sliders par data nahi mila unhe badla NAHI gaya."
            m.skippedMissions > 0 -> "$actuallyMeasuredAxes missions se real data mila; baaki ${m.skippedMissions} skipped axes aapke current numbers par hi rakhe gaye hain (no guesswork)."
            hasRealBaseline -> "Aapke current FF numbers (Gen $startGen → $genFinal) se directly adjust hua (${m.hudHealthNote}). Note: Android screen cast GPU FPS ya exact touch mm nahi padh sakta — Before vs After Verify Round se final confirm karein."
            else -> "$actuallyMeasuredAxes/5 missions se real samples mile. Best accuracy ke liye 'Your Current FF Sensitivity' bhar ke dobara Verify Round chalayein."
        }

        return FfMatchReport(
            timestampMs = nowMs,
            matchDurationSec = m.durationSec.coerceAtLeast(1),
            sessionModeLabel = m.sessionModeLabel,
            missionsCompleted = actuallyMeasuredAxes.coerceIn(0, 5),
            isMissionConfirmed = isMissionConfirmed,
            detectedArchetype = archetype,
            resolvedPlayStyleId = m2Style.id,
            headHits = m.totalHeadHits,
            bodyHits = m.totalBodyHits,
            fightsCount = (m.m2Shots + m.m3Bursts + m.m4Bursts + m.m5Shots).coerceAtLeast(0),
            primaryWeaponLabel = m.primaryWeaponLabel.ifBlank { m2Style.shortTag },
            scopedInPct = if ((m.m2Shots + m.m3Bursts + m.m4Bursts + m.m5Shots) > 0) {
                (((m.m3Bursts + m.m4Bursts + m.m5Shots) * 100f) / (m.m2Shots + m.m3Bursts + m.m4Bursts + m.m5Shots)).roundToInt()
            } else 0,
            shortTapRatioPct = shortPct,
            cameraPanScore = m.m1AvgPanScore,
            cameraPaceLabel = panPaceLabel,
            burstStyleLabel = burstLabel,
            closeRangePct = 34,
            midRangePct = 40,
            longRangePct = 26,
            currentGeneral = startGen,
            currentRedDot = startRd,
            currentScope2x = start2x,
            currentScope4x = start4x,
            currentSniperScope = startAwm,
            currentFreeLook = startLook,
            recommendedDelta = genFinal - startGen,
            suggestedGeneral = genFinal,
            suggestedRedDot = rdFinal,
            suggestedScope2x = s2xFinal,
            suggestedScope4x = s4xFinal,
            suggestedSniperScope = awmFinal,
            suggestedFreeLook = lookFinal,
            suggestedFireButtonPct = fireBtnFinal,
            generalReason = if (genStatus == FfAxisQuality.SKIPPED) "No M1/M2 data — kept current ($startGen)" else if (hasRealBaseline) "From $startGen → $genFinal (M1 $panPaceLabel, M2 ${m.m2HeadHits}H/${m.m2BodyHits}B)" else "M1 ($panPaceLabel) + M2 (${m.m2HeadHits}H/${m.m2BodyHits}B)",
            redDotReason = if (m2Status == FfAxisQuality.SKIPPED) "No M2 shots/hits — kept current ($startRd)" else if (hasRealBaseline) "From $startRd → $rdFinal (M2 ${m.m2Shots} shots)" else "M2 close drag (${m.m2Shots} shots)",
            scope2xReason = if (m3Status == FfAxisQuality.SKIPPED) "No scoped M3 bursts — kept current ($start2x)" else "Scope-open M3 (${m.m3Bursts} bursts, ${m.m3RecoilOverruns} recoil)",
            scope4xReason = if (m4Status == FfAxisQuality.SKIPPED) "No scoped M4 bursts — kept current ($start4x)" else "Scope-open M4 (${m.m4Bursts} bursts, ${m.m4RecoilOverruns} recoil)",
            sniperReason = if (m5Status == FfAxisQuality.SKIPPED) "No M5 shots — kept current ($startAwm)" else "M5 quick-shots (${m.m5Shots} shots)",
            freeLookReason = if (m1Status == FfAxisQuality.SKIPPED) "No M1 turns — kept current ($startLook)" else "M1 camera turns (${m.m1TurnSamples} turns, $panPaceLabel)",
            fireButtonReason = if (m2Status == FfAxisQuality.SKIPPED) "No M2 data — kept current ($startFire%)" else "Drag room for ${clawMode.label} & ${m2Style.shortTag}",
            verdictTitle = verdictTitle,
            verdictTip = verdictTip,
            applied = true,
            recoilOvershoots = m.totalRecoilOverruns,
            avgMatchFps = m.avgMatchFps.coerceIn(15, 144),
            fpsDropPct = m.fpsDropPct.coerceIn(0, 100),
            confidencePct = confidencePct,
            skippedMissionsCount = m.skippedMissions.coerceIn(0, 5),
            dataQualityLabel = dataQualityLabel,
            rawEvidenceSummary = rawEvidenceSummary,
            generalStatus = genStatus,
            redDotStatus = m2Status,
            scope2xStatus = m3Status,
            scope4xStatus = m4Status,
            sniperStatus = m5Status,
            freeLookStatus = m1Status
        )
    }
}

object FfMatchReportAdvisor {

    fun buildCastPlaystyleReport(
        nowMs: Long,
        telemetry: FfPlaystyleSessionTelemetry,
        currentProfile: FfSensitivityProfile,
        metrics: FfHardwareMetrics? = null,
        swipes: List<FfSwipeSample> = emptyList(),
        clawMode: FfClawMode = currentProfile.clawMode,
        customFireButtonPct: Int = 0
    ): FfMatchReport {
        val classification = FfCastPlaystyleClassifier.classify(telemetry)
        val synthMission = FfMissionTelemetry(
            durationSec = telemetry.durationSec,
            sessionModeLabel = telemetry.sessionModeLabel,
            completedMissions = if (telemetry.fightsCount >= 4 && telemetry.durationSec >= 55) 5 else 2,
            m1AvgPanScore = telemetry.avgCameraPanScore,
            m1TurnSamples = telemetry.fightsCount * 3,
            m2Shots = (telemetry.totalBursts + telemetry.totalHits).coerceAtLeast(1),
            m2HeadHits = telemetry.headHits,
            m2BodyHits = telemetry.bodyHits,
            m2ShortTaps = telemetry.shortTapBursts,
            m2LongSprays = telemetry.longSprayBursts,
            m2OneTapFrames = telemetry.oneTapSharePct,
            m2SmgFrames = telemetry.smgSharePct,
            m3Bursts = (telemetry.scopedInPct / 15).coerceAtLeast(1),
            m3RecoilOverruns = telemetry.recoilOverruns,
            m4Bursts = (telemetry.longRangePct / 15).coerceAtLeast(1),
            m4RecoilOverruns = if (telemetry.longRangePct >= 30) telemetry.recoilOverruns else 0,
            m5Shots = (telemetry.sniperSharePct / 20).coerceAtLeast(1),
            m5PanAvgScore = telemetry.avgCameraPanScore,
            avgMatchFps = telemetry.avgMatchFps,
            fpsDropPct = telemetry.fpsDropPct,
            primaryWeaponLabel = telemetry.primaryWeaponLabel
        )
        val base = FfMissionSensitivitySolver.solveFromMissionTelemetry(
            nowMs = nowMs,
            m = synthMission,
            baseProfile = currentProfile,
            metrics = metrics,
            swipes = swipes,
            clawMode = clawMode,
            customFireButtonPct = customFireButtonPct
        )
        return base.copy(
            detectedArchetype = classification.archetypeLabel,
            resolvedPlayStyleId = classification.detectedStyle.id
        )
    }

    fun applySuggestedReportToProfile(
        profile: FfSensitivityProfile,
        report: FfMatchReport,
        metrics: FfHardwareMetrics? = null,
        activeRange: FfEngagementRange = FfEngagementRange.MID_35M
    ): FfSensitivityProfile {
        val style = FfPlayStyle.fromId(report.resolvedPlayStyleId)
        val gen = report.suggestedGeneral.coerceIn(90, 200)
        val rd = report.suggestedRedDot.coerceIn(85, 200)
        val s2x = report.suggestedScope2x.coerceIn(68, 195)
        val s4x = report.suggestedScope4x.coerceIn(58, 185)
        val awm = report.suggestedSniperScope.coerceIn(45, 178)
        val look = report.suggestedFreeLook.coerceIn(85, 200)
        val firePct = report.suggestedFireButtonPct.coerceIn(38, 68)

        if (metrics == null) {
            return profile.copy(
                general = gen,
                redDot = rd,
                scope2x = s2x,
                scope4x = s4x,
                sniperScope = awm,
                freeLook = look,
                recommendedFireButtonPct = firePct,
                playStyle = style,
                confidencePct = report.confidencePct
            )
        }

        val closeBallistics = FfSensitivityCalculator.computeRangeBallistics(gen, rd, style, metrics, FfEngagementRange.CLOSE_10M)
        val midBallistics = FfSensitivityCalculator.computeRangeBallistics(gen, rd, style, metrics, FfEngagementRange.MID_35M)
        val longBallistics = FfSensitivityCalculator.computeRangeBallistics(gen, rd, style, metrics, FfEngagementRange.LONG_80M)
        val activeBallistics = when (activeRange) {
            FfEngagementRange.CLOSE_10M -> closeBallistics
            FfEngagementRange.MID_35M -> midBallistics
            FfEngagementRange.LONG_80M -> longBallistics
        }
        return profile.copy(
            general = gen,
            redDot = rd,
            scope2x = s2x,
            scope4x = s4x,
            sniperScope = awm,
            freeLook = look,
            recommendedFireButtonPct = firePct,
            playStyle = style,
            confidencePct = report.confidencePct,
            optimalDragDistanceMm = activeBallistics.requiredDragMm,
            closeDragMm = closeBallistics.requiredDragMm,
            midDragMm = midBallistics.requiredDragMm,
            longDragMm = longBallistics.requiredDragMm,
            closeSpeedMmPerSec = closeBallistics.targetSpeedMmPerSec,
            midSpeedMmPerSec = midBallistics.targetSpeedMmPerSec,
            longSpeedMmPerSec = longBallistics.targetSpeedMmPerSec,
            pitchDegPerMm = activeBallistics.estimatedPitchDegPerMm
        )
    }

    fun formatReportForClipboard(r: FfMatchReport): String = buildString {
        appendLine("Free Fire Cast Sensitivity (${r.missionsCompleted}/5 Measured • Skipped ${r.skippedMissionsCount} • ${r.dataQualityLabel} ${r.confidencePct}%)")
        appendLine("General=${r.suggestedGeneral} | Red Dot=${r.suggestedRedDot} | 2x=${r.suggestedScope2x} | 4x=${r.suggestedScope4x} | Sniper(AWM)=${r.suggestedSniperScope} | Free Look=${r.suggestedFreeLook} | FireBtn=${r.suggestedFireButtonPct}%")
        if (r.rawEvidenceSummary.isNotBlank()) appendLine(r.rawEvidenceSummary)
    }.trim()

    fun serializeReport(r: FfMatchReport): String = JSONObject().apply {
        put("ts", r.timestampMs)
        put("dur", r.matchDurationSec)
        put("mode", r.sessionModeLabel)
        put("missions", r.missionsCompleted)
        put("confirmed", r.isMissionConfirmed)
        put("arch", r.detectedArchetype)
        put("styleId", r.resolvedPlayStyleId)
        put("head", r.headHits)
        put("body", r.bodyHits)
        put("fights", r.fightsCount)
        put("weapon", r.primaryWeaponLabel)
        put("scopedPct", r.scopedInPct)
        put("tapPct", r.shortTapRatioPct)
        put("panScore", r.cameraPanScore.toDouble())
        put("panLabel", r.cameraPaceLabel)
        put("burstLabel", r.burstStyleLabel)
        put("cRange", r.closeRangePct)
        put("mRange", r.midRangePct)
        put("lRange", r.longRangePct)
        put("cGen", r.currentGeneral)
        put("cRd", r.currentRedDot)
        put("c2x", r.currentScope2x)
        put("c4x", r.currentScope4x)
        put("cAwm", r.currentSniperScope)
        put("cLook", r.currentFreeLook)
        put("delta", r.recommendedDelta)
        put("sGen", r.suggestedGeneral)
        put("sRd", r.suggestedRedDot)
        put("s2x", r.suggestedScope2x)
        put("s4x", r.suggestedScope4x)
        put("sAwm", r.suggestedSniperScope)
        put("sLook", r.suggestedFreeLook)
        put("firePct", r.suggestedFireButtonPct)
        put("rGen", r.generalReason)
        put("rRd", r.redDotReason)
        put("r2x", r.scope2xReason)
        put("r4x", r.scope4xReason)
        put("rAwm", r.sniperReason)
        put("rLook", r.freeLookReason)
        put("rFire", r.fireButtonReason)
        put("title", r.verdictTitle)
        put("tip", r.verdictTip)
        put("applied", r.applied)
        put("overshoot", r.recoilOvershoots)
        put("fps", r.avgMatchFps)
        put("fpsDrop", r.fpsDropPct)
        put("conf", r.confidencePct)
        put("skipped", r.skippedMissionsCount)
        put("qual", r.dataQualityLabel)
        put("evid", r.rawEvidenceSummary)
        put("qGen", r.generalStatus.name)
        put("qRd", r.redDotStatus.name)
        put("q2x", r.scope2xStatus.name)
        put("q4x", r.scope4xStatus.name)
        put("qAwm", r.sniperStatus.name)
        put("qLook", r.freeLookStatus.name)
    }.toString()

    fun deserializeReport(raw: String?): FfMatchReport? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val j = JSONObject(raw)
            FfMatchReport(
                timestampMs = j.getLong("ts"),
                matchDurationSec = j.optInt("dur", 0),
                sessionModeLabel = j.optString("mode", "Training"),
                missionsCompleted = j.optInt("missions", 0),
                isMissionConfirmed = j.optBoolean("confirmed", false),
                detectedArchetype = j.optString("arch", "Balanced Hybrid Player"),
                resolvedPlayStyleId = j.optString("styleId", FfPlayStyle.ALL_ROUNDER.id),
                headHits = j.optInt("head", 0),
                bodyHits = j.optInt("body", 0),
                fightsCount = j.optInt("fights", 0),
                primaryWeaponLabel = j.optString("weapon", "GUN"),
                scopedInPct = j.optInt("scopedPct", 0),
                shortTapRatioPct = j.optInt("tapPct", 0),
                cameraPanScore = j.optDouble("panScore", 0.35).toFloat(),
                cameraPaceLabel = j.optString("panLabel", "Balanced Control"),
                burstStyleLabel = j.optString("burstLabel", "Controlled Burst"),
                closeRangePct = j.optInt("cRange", 34),
                midRangePct = j.optInt("mRange", 46),
                longRangePct = j.optInt("lRange", 20),
                currentGeneral = j.optInt("cGen", 172),
                currentRedDot = j.optInt("cRd", 160),
                currentScope2x = j.optInt("c2x", 138),
                currentScope4x = j.optInt("c4x", 114),
                currentSniperScope = j.optInt("cAwm", 86),
                currentFreeLook = j.optInt("cLook", 140),
                recommendedDelta = j.optInt("delta", 0),
                suggestedGeneral = j.optInt("sGen", 172),
                suggestedRedDot = j.optInt("sRd", 160),
                suggestedScope2x = j.optInt("s2x", 138),
                suggestedScope4x = j.optInt("s4x", 114),
                suggestedSniperScope = j.optInt("sAwm", 86),
                suggestedFreeLook = j.optInt("sLook", 140),
                suggestedFireButtonPct = j.optInt("firePct", 52),
                generalReason = j.optString("rGen"),
                redDotReason = j.optString("rRd"),
                scope2xReason = j.optString("r2x"),
                scope4xReason = j.optString("r4x"),
                sniperReason = j.optString("rAwm"),
                freeLookReason = j.optString("rLook"),
                fireButtonReason = j.optString("rFire"),
                verdictTitle = j.optString("title", "Cast Playstyle Analyzed"),
                verdictTip = j.optString("tip", ""),
                applied = j.optBoolean("applied", false),
                recoilOvershoots = j.optInt("overshoot", 0),
                avgMatchFps = j.optInt("fps", 60),
                fpsDropPct = j.optInt("fpsDrop", 0),
                confidencePct = j.optInt("conf", 0),
                skippedMissionsCount = j.optInt("skipped", 0),
                dataQualityLabel = j.optString("qual", "LOW DATA"),
                rawEvidenceSummary = j.optString("evid"),
                generalStatus = FfAxisQuality.fromName(j.optString("qGen")),
                redDotStatus = FfAxisQuality.fromName(j.optString("qRd")),
                scope2xStatus = FfAxisQuality.fromName(j.optString("q2x")),
                scope4xStatus = FfAxisQuality.fromName(j.optString("q4x")),
                sniperStatus = FfAxisQuality.fromName(j.optString("qAwm")),
                freeLookStatus = FfAxisQuality.fromName(j.optString("qLook"))
            )
        }.getOrNull()
    }
}

object FfVerifyEngine {

    fun compareBaselineVsVerify(
        nowMs: Long,
        baseline: FfMatchReport,
        verify: FfMatchReport
    ): FfVerifyComparison {
        val hsDelta = verify.headshotRatePct - baseline.headshotRatePct
        val recoilDelta = verify.recoilOvershoots - baseline.recoilOvershoots
        val score = (hsDelta * 2) - (recoilDelta * 8)

        val (verdict, message) = when {
            score >= 8 || (hsDelta >= 5 && recoilDelta <= 0) || (recoilDelta <= -2 && hsDelta >= -2) -> {
                FfVerifyVerdict.IMPROVED to
                    "Nayi sensitivity pehle se BEHTAR hai! Headshot ${baseline.headshotRatePct}% → ${verify.headshotRatePct}% (${if (hsDelta >= 0) "+$hsDelta" else "$hsDelta"}%), Recoil ${baseline.recoilOvershoots} → ${verify.recoilOvershoots}."
            }
            score <= -10 || (hsDelta <= -8 && recoilDelta >= 0) || (recoilDelta >= 3) -> {
                FfVerifyVerdict.REGRESSED to
                    "Verify round purani setting se thoda kamzor tha (HS ${baseline.headshotRatePct}% → ${verify.headshotRatePct}%, Recoil ${baseline.recoilOvershoots} → ${verify.recoilOvershoots}). Purani sensitivity wapas rakhna ya ek aur clean Training round lena better hoga."
            }
            else -> {
                FfVerifyVerdict.SIMILAR to
                    "Performance lagbhag same rahi (HS ${baseline.headshotRatePct}% → ${verify.headshotRatePct}%, Recoil ${baseline.recoilOvershoots} → ${verify.recoilOvershoots}). Ek match aur practice karke decide karein."
            }
        }

        return FfVerifyComparison(
            timestampMs = nowMs,
            baselineHeadshotPct = baseline.headshotRatePct,
            verifyHeadshotPct = verify.headshotRatePct,
            baselineHits = baseline.totalHits,
            verifyHits = verify.totalHits,
            baselineRecoilOverruns = baseline.recoilOvershoots,
            verifyRecoilOverruns = verify.recoilOvershoots,
            baselineFps = baseline.avgMatchFps,
            verifyFps = verify.avgMatchFps,
            baselineGeneral = baseline.suggestedGeneral,
            verifyGeneral = verify.suggestedGeneral,
            verdict = verdict,
            summaryMessage = message
        )
    }

    fun serializeCurrentBaseline(b: FfCurrentFfBaseline): String = JSONObject().apply {
        val c = b.clamped()
        put("gen", c.general)
        put("rd", c.redDot)
        put("s2x", c.scope2x)
        put("s4x", c.scope4x)
        put("awm", c.sniperScope)
        put("look", c.freeLook)
        put("fire", c.fireButtonPct)
    }.toString()

    fun deserializeCurrentBaseline(raw: String?): FfCurrentFfBaseline? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val j = JSONObject(raw)
            FfCurrentFfBaseline(
                general = j.optInt("gen", 150),
                redDot = j.optInt("rd", 140),
                scope2x = j.optInt("s2x", 125),
                scope4x = j.optInt("s4x", 105),
                sniperScope = j.optInt("awm", 80),
                freeLook = j.optInt("look", 130),
                fireButtonPct = j.optInt("fire", 52)
            ).clamped()
        }.getOrNull()
    }

    fun serializeComparison(c: FfVerifyComparison): String = JSONObject().apply {
        put("ts", c.timestampMs)
        put("bHs", c.baselineHeadshotPct)
        put("vHs", c.verifyHeadshotPct)
        put("bHits", c.baselineHits)
        put("vHits", c.verifyHits)
        put("bRec", c.baselineRecoilOverruns)
        put("vRec", c.verifyRecoilOverruns)
        put("bFps", c.baselineFps)
        put("vFps", c.verifyFps)
        put("bGen", c.baselineGeneral)
        put("vGen", c.verifyGeneral)
        put("verdict", c.verdict.name)
        put("msg", c.summaryMessage)
    }.toString()

    fun deserializeComparison(raw: String?): FfVerifyComparison? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val j = JSONObject(raw)
            val vName = j.optString("verdict", FfVerifyVerdict.SIMILAR.name)
            val verdict = runCatching { FfVerifyVerdict.valueOf(vName) }.getOrDefault(FfVerifyVerdict.SIMILAR)
            FfVerifyComparison(
                timestampMs = j.optLong("ts", 0L),
                baselineHeadshotPct = j.optInt("bHs", 0),
                verifyHeadshotPct = j.optInt("vHs", 0),
                baselineHits = j.optInt("bHits", 0),
                verifyHits = j.optInt("vHits", 0),
                baselineRecoilOverruns = j.optInt("bRec", 0),
                verifyRecoilOverruns = j.optInt("vRec", 0),
                baselineFps = j.optInt("bFps", 60),
                verifyFps = j.optInt("vFps", 60),
                baselineGeneral = j.optInt("bGen", 150),
                verifyGeneral = j.optInt("vGen", 150),
                verdict = verdict,
                summaryMessage = j.optString("msg")
            )
        }.getOrNull()
    }
}
