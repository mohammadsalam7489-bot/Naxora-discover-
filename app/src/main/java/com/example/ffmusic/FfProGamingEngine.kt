package com.example.ffmusic

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.ViewConfiguration
import android.view.WindowManager
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class FfCrosshairStyle(val id: String, val label: String) {
    TACTICAL_DOT("dot", "Aim Dot"),
    PRECISION_PLUS("plus", "Pro Plus"),
    CIRCLE_DOT("circle_dot", "Scope Ring"),
    CYBER_X("cyber_x", "Cyber X"),
    RANGEFINDER_MIL("mil_range", "MIL Range");

    companion object {
        fun fromId(id: String?): FfCrosshairStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: TACTICAL_DOT
    }
}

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

    fun next(): FfEngagementRange = when (this) {
        CLOSE_10M -> MID_35M
        MID_35M -> LONG_80M
        LONG_80M -> CLOSE_10M
    }

    companion object {
        fun fromId(id: String?): FfEngagementRange =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: MID_35M
    }
}

enum class FfTargetMovement(
    val id: String,
    val arrow: String,
    val shortLabel: String,
    val displayLabel: String
) {
    LEFT_RUN("left", "↖", "Left ↖", "Enemy Left ↖"),
    CENTER_STILL("center", "↑", "Straight ↑", "Straight ↑"),
    RIGHT_RUN("right", "↗", "Right ↗", "Enemy Right ↗");

    fun next(): FfTargetMovement = when (this) {
        LEFT_RUN -> CENTER_STILL
        CENTER_STILL -> RIGHT_RUN
        RIGHT_RUN -> LEFT_RUN
    }

    companion object {
        fun fromId(id: String?): FfTargetMovement =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: CENTER_STILL
    }
}

enum class FfMatchShotOutcome(
    val id: String,
    val label: String,
    val tuningStepDelta: Int,
    val summaryTip: String
) {
    CHEST_LOCK(
        id = "chest",
        label = "Hit Chest",
        tuningStepDelta = +1,
        summaryTip = "Boosted Sens & Drag-Arc power so aim breaks chest lock onto head."
    ),
    OVER_HEAD(
        id = "over",
        label = "Over Head",
        tuningStepDelta = -1,
        summaryTip = "Softened Sens & shortened Drag-Arc stop zone to keep bullets on head."
    ),
    LOCKED_HEAD(
        id = "head",
        label = "Head Locked",
        tuningStepDelta = 0,
        summaryTip = "Locked! Current Sensitivity & Drag-Arc match your finger speed."
    );
}

enum class FfPlayStyle(
    val id: String,
    val label: String,
    val shortHudTag: String,
    val cadenceCue: String,
    val subtitle: String,
    val weaponMovementTip: String,
    val generalDelta: Int,
    val redDotDelta: Int,
    val scopeDelta: Int,
    val sniperDelta: Int,
    val idealDragMm: Float,
    val dragSpeedMultiplier: Float
) {
    ALL_ROUNDER(
        id = "all",
        label = "All-Rounder",
        shortHudTag = "All",
        cadenceCue = "BALANCED",
        subtitle = "Balanced BR & CS Rank",
        weaponMovementTip = "Medium-fast flick up; 3-bullet burst at mid/long range to avoid spread.",
        generalDelta = 0,
        redDotDelta = 0,
        scopeDelta = 0,
        sniperDelta = 0,
        idealDragMm = 19.5f,
        dragSpeedMultiplier = 1.0f
    ),
    ONE_TAP(
        id = "one_tap",
        label = "1-Tap Head",
        shortHudTag = "1-Tap",
        cadenceCue = "1-TAP WHIP",
        subtitle = "M1887 • Desert • Woodpecker",
        weaponMovementTip = "Single explosive J-whip + crouch/gloo immediately; never hold spray.",
        generalDelta = 10,
        redDotDelta = 12,
        scopeDelta = -4,
        sniperDelta = -6,
        idealDragMm = 21.5f,
        dragSpeedMultiplier = 1.18f
    ),
    SMG_RUSH(
        id = "smg_rush",
        label = "SMG Rush",
        shortHudTag = "SMG",
        cadenceCue = "SMG TRACK",
        subtitle = "MP40 • UMP • Close Range",
        weaponMovementTip = "Fast initial lift through chest, track moving target in 2–4 bullet bursts.",
        generalDelta = 12,
        redDotDelta = 8,
        scopeDelta = 6,
        sniperDelta = -4,
        idealDragMm = 17.5f,
        dragSpeedMultiplier = 1.08f
    ),
    AR_SPRAY(
        id = "ar_spray",
        label = "AR Control",
        shortHudTag = "AR",
        cadenceCue = "3-BURST",
        subtitle = "SCAR • M4A1 • Mid-Range",
        weaponMovementTip = "Controlled slower pull; pause 0.2s after 4 bullets so AR recoil resets.",
        generalDelta = -4,
        redDotDelta = 4,
        scopeDelta = 8,
        sniperDelta = 0,
        idealDragMm = 18.5f,
        dragSpeedMultiplier = 0.88f
    ),
    SNIPER(
        id = "sniper",
        label = "AWM Sniper",
        shortHudTag = "AWM",
        cadenceCue = "QUICK-SCOPE",
        subtitle = "AWM • M82B Quick-Switch",
        weaponMovementTip = "Micro-flick to head using center dot; fire + switch weapon immediately.",
        generalDelta = -6,
        redDotDelta = -4,
        scopeDelta = -6,
        sniperDelta = 14,
        idealDragMm = 16.0f,
        dragSpeedMultiplier = 0.78f
    );

    fun next(): FfPlayStyle = when (this) {
        ALL_ROUNDER -> ONE_TAP
        ONE_TAP -> SMG_RUSH
        SMG_RUSH -> AR_SPRAY
        AR_SPRAY -> SNIPER
        SNIPER -> ALL_ROUNDER
    }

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
    HEADSHOT_LOCK("HEADSHOT ZONE!"),
    TOO_SLOW("Drag Too Slow"),
    UNDERSHOOT_CHEST("Stopped at Chest"),
    OVERSHOOT_HIGH("Overshot Above Head"),
    TOO_CROOKED("Tighten Drag Angle")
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

object FfSensitivityCalculator {

    /**
     * Orientation-invariant physical game-field height in millimeters.
     * Free Fire rotates to landscape (width > height), whereas calibration happens in portrait;
     * using the shorter physical axis as game vertical span keeps °/mm identical in both orientations.
     */
    fun computeGameVerticalSpanMm(metrics: FfHardwareMetrics): Float {
        val wMm = (metrics.widthPx / metrics.effectiveXdpi) * 25.4f
        val hMm = (metrics.heightPx / metrics.effectiveYdpi) * 25.4f
        val gameShortAxisMm = minOf(wMm, hMm)
        return gameShortAxisMm.coerceIn(58f, 160f)
    }

    /**
     * Returns real-time EMA-smoothed drag multiplier (>1.0 during FPS drops or thermal throttling)
     * so thumb swipe length compensates cleanly when frame pacing dips in final zones.
     */
    fun computeRealtimeCompensation(
        liveFps: Int,
        targetRefreshHz: Float,
        batteryTempTenthsC: Int,
        previousEma: Float = 1.0f
    ): Float {
        val safeTarget = targetRefreshHz.coerceIn(58f, 240f)
        val safeLive = liveFps.coerceIn(20, 240).toFloat()
        val fpsFactor = if (safeLive < safeTarget * 0.94f) {
            1f + ((safeTarget - safeLive) / safeTarget) * 0.34f
        } else {
            1f
        }.coerceIn(1.0f, 1.22f)

        val thermalBoost = if (batteryTempTenthsC >= 395) {
            ((batteryTempTenthsC - 395) / 10f * 0.014f).coerceIn(0f, 0.08f)
        } else {
            0f
        }
        val raw = (fpsFactor + thermalBoost).coerceIn(1.0f, 1.26f)
        return (0.35f * raw + 0.65f * previousEma.coerceIn(1.0f, 1.26f)).coerceIn(1.0f, 1.26f)
    }

    /**
     * Converts raw accelerometer/gravity axes into a smooth wrist-tilt bias angle (degrees)
     * clamped to ±10° so the Drag-Arc curves naturally with how the user holds their phone.
     */
    fun computeGravityTiltBiasDeg(
        gx: Float,
        gy: Float,
        isLandscape: Boolean,
        previousTiltDeg: Float = 0f
    ): Float {
        val rawAngleRad = if (isLandscape) {
            atan2(gx.toDouble(), abs(gy).toDouble().coerceAtLeast(1.5))
        } else {
            atan2((-gx).toDouble(), abs(gy).toDouble().coerceAtLeast(1.5))
        }
        val rawDeg = Math.toDegrees(rawAngleRad).toFloat().coerceIn(-10f, 10f)
        val deadzoneDeg = if (abs(rawDeg) < 1.8f) 0f else rawDeg
        return (0.22f * deadzoneDeg + 0.78f * previousTiltDeg.coerceIn(-10f, 10f)).coerceIn(-10f, 10f)
    }

    fun computeMatchDragScale(matchTuningLevel: Int): Float =
        (1.0f + matchTuningLevel.coerceIn(-5, 6) * 0.045f).coerceIn(0.78f, 1.28f)

    fun computeMatchSensDelta(matchTuningLevel: Int): Int =
        (matchTuningLevel.coerceIn(-5, 6) * 4).coerceIn(-20, 24)

    fun computeFireRingRadiusDp(fireButtonPct: Int): Float {
        val safePct = fireButtonPct.coerceIn(36, 72)
        return (22f * (safePct / 50f)).coerceIn(16f, 32f)
    }

    /**
     * Computes exact chest-to-head drag length (mm & px) and angular pitch rate (°/mm)
     * for Close (10m), Mid (35m), and Long (80m) ranges given sensitivity + display physics + live match tuning.
     */
    fun computeRangeBallistics(
        generalSensitivity: Int,
        redDotSensitivity: Int,
        playStyle: FfPlayStyle,
        metrics: FfHardwareMetrics,
        range: FfEngagementRange,
        realtimeCompensation: Float = 1.0f,
        matchDragMultiplier: Float = 1.0f
    ): FfRangeBallistics {
        val effectiveSens = when (range) {
            FfEngagementRange.CLOSE_10M -> generalSensitivity
            FfEngagementRange.MID_35M -> (generalSensitivity * 0.45f + redDotSensitivity * 0.55f).roundToInt()
            FfEngagementRange.LONG_80M -> redDotSensitivity
        }.coerceIn(50, 200)

        // Orientation-invariant game height in mm ensures Portrait calibrator & Landscape Free Fire agree
        val gameSpanMm = computeGameVerticalSpanMm(metrics)
        val sensGain = effectiveSens / 150f
        val pitchDegPerMm = ((3.45f * sensGain) * (72f / gameSpanMm)).coerceIn(1.2f, 6.8f)

        val baseMm = playStyle.idealDragMm * range.distanceFactor * (155f / effectiveSens).coerceIn(0.76f, 1.28f)
        val requiredMm = (
            baseMm *
                realtimeCompensation.coerceIn(1.0f, 1.26f) *
                matchDragMultiplier.coerceIn(0.78f, 1.28f)
            ).coerceIn(5.5f, 32.0f)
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

    /**
     * Exact rotation J-Drag lead angle (degrees from vertical up) for Left-running (-),
     * Straight (0), or Right-running (+) enemies scaled by distance and weapon style.
     */
    fun computeDirectionalDragLeadDeg(
        range: FfEngagementRange,
        movement: FfTargetMovement,
        playStyle: FfPlayStyle = FfPlayStyle.ALL_ROUNDER
    ): Float {
        if (movement == FfTargetMovement.CENTER_STILL) return 0f
        val baseLead = when (range) {
            FfEngagementRange.CLOSE_10M -> 20f
            FfEngagementRange.MID_35M -> 14f
            FfEngagementRange.LONG_80M -> 9f
        }
        val styleMul = when (playStyle) {
            FfPlayStyle.ONE_TAP -> 1.12f
            FfPlayStyle.SMG_RUSH -> 1.05f
            FfPlayStyle.SNIPER -> 0.80f
            else -> 1.0f
        }
        val mag = (baseLead * styleMul).coerceIn(6f, 26f)
        return if (movement == FfTargetMovement.LEFT_RUN) -mag else mag
    }

    /**
     * Evaluates a single touch swipe physically in millimeters and degrees relative to straight upward.
     * Supports Close (10m), Mid (35m), Long (80m) ranges AND Left/Center/Right enemy movement direction.
     */
    fun evaluateSingleSwipe(
        sample: FfSwipeSample,
        metrics: FfHardwareMetrics,
        targetDragMm: Float = 19.5f,
        range: FfEngagementRange = FfEngagementRange.MID_35M,
        movement: FfTargetMovement = FfTargetMovement.CENTER_STILL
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
        val idealLeadDeg = computeDirectionalDragLeadDeg(range, movement)
        val wrongLeftSide = movement == FfTargetMovement.LEFT_RUN && angleDeg > -3.5f
        val wrongRightSide = movement == FfTargetMovement.RIGHT_RUN && angleDeg < 3.5f

        val (verdict, tip) = when {
            upwardMm < targetDragMm * 0.56f -> {
                FfSwipeVerdict.UNDERSHOOT_CHEST to
                    "Drag ${(targetDragMm - upwardMm).roundToInt().coerceAtLeast(1)}mm higher for ${range.shortLabel} — stopped near chest."
            }
            wrongLeftSide -> {
                FfSwipeVerdict.TOO_CROOKED to
                    "Enemy running LEFT (↖): drag ${angleDeg.roundToInt()}° went straight/right (hits body). Hook ↙ then whip to ~${idealLeadDeg.roundToInt()}°!"
            }
            wrongRightSide -> {
                FfSwipeVerdict.TOO_CROOKED to
                    "Enemy running RIGHT (↗): drag ${angleDeg.roundToInt()}° went straight/left (hits body). Hook ↘ then whip to +${idealLeadDeg.roundToInt()}°!"
            }
            absAngle > maxAngle -> {
                FfSwipeVerdict.TOO_CROOKED to
                    "Angle ${angleDeg.roundToInt()}° is too wide for ${range.shortLabel} — keep inside ±${maxAngle.roundToInt()}°."
            }
            velocity < minSpeed -> {
                FfSwipeVerdict.TOO_SLOW to
                    "Speed ${velocity.roundToInt()} mm/s is slow for ${range.shortLabel} — flick faster (${minSpeed.roundToInt()}+ mm/s)."
            }
            upwardMm > targetDragMm * 1.55f || velocity > maxSpeed -> {
                FfSwipeVerdict.OVERSHOOT_HIGH to
                    "Swiped ${upwardMm.roundToInt()}mm (${velocity.roundToInt()} mm/s) — shorten/soften drag so aim stays on head."
            }
            else -> {
                val dirLabel = when {
                    angleDeg < -5f -> "Left J-Drag"
                    angleDeg > 5f -> "Right J-Drag"
                    else -> "Laser Vertical"
                }
                val whipNote = when {
                    sample.lateHalfAccelRatio >= 1.32f -> " • Clean Whip-Flick"
                    sample.lateHalfAccelRatio <= 0.78f -> " • Finish Faster"
                    else -> ""
                }
                FfSwipeVerdict.HEADSHOT_LOCK to
                    "${range.shortLabel} $dirLabel (${angleDeg.roundToInt()}° • ${velocity.roundToInt()} mm/s • ${upwardMm.roundToInt()}mm)$whipNote locked in headshot zone!"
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

    /**
     * Combines real Android display/touch/RAM hardware telemetry + optional real thumb-drag samples
     * + live in-match shot outcome tuning into a personalized 0–200 scale Free Fire sensitivity + 3-range profile.
     */
    fun calculateProfile(
        metrics: FfHardwareMetrics,
        swipes: List<FfSwipeSample>,
        playStyle: FfPlayStyle,
        clawMode: FfClawMode,
        activeRange: FfEngagementRange = FfEngagementRange.MID_35M,
        matchTuningLevel: Int = 0,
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
            metrics.totalRamGb < 3.6f -> 8
            metrics.totalRamGb < 5.5f -> 3
            else -> -2
        }
        val dpiNorm = ((metrics.densityDpi - 420) / 40f).roundToInt().coerceIn(-4, 5)
        val screenSizeAdj = when {
            metrics.diagonalInches >= 7.5f -> 10
            metrics.diagonalInches <= 6.1f -> -4
            else -> 0
        }
        val slopAdj = ((metrics.touchSlopPx - 24) / 4f).roundToInt().coerceIn(-3, 5)

        val evals = swipes.map { evaluateSingleSwipe(it, metrics, playStyle.idealDragMm, activeRange) }
        val validPairs = swipes.zip(evals).filter { (_, e) -> e.upwardMm >= 3.5f && e.durationMs in 25L..1200L }
        val validEvals = validPairs.map { it.second }

        // Recency-weighted & outlier-trimmed means so 1 mis-swipe never skews your profile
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

        val avgDistMm: Float? = validEvals.takeIf { it.isNotEmpty() }
            ?.map { it.upwardMm }?.average()?.toFloat()
        val avgAngle: Float? = validEvals.takeIf { it.isNotEmpty() }
            ?.map { abs(it.angleFromUpDeg) }?.average()?.toFloat()
        val avgWhipRatio: Float? = validPairs.takeIf { it.isNotEmpty() }
            ?.map { it.first.lateHalfAccelRatio }?.average()?.toFloat()

        val whipSensDelta = when {
            avgWhipRatio == null -> 0
            avgWhipRatio >= 1.32f -> -3 // Fast late whip breaks chest lock cleanly; lower sens prevents overshoot
            avgWhipRatio <= 0.78f -> 4  // Early fade risks chest lock; boost sens slightly
            else -> 0
        }

        val speedGeneralDelta = if (avgSpeed != null) {
            ((145f - avgSpeed) * 0.16f).roundToInt().coerceIn(-18, 22)
        } else 0
        val speedRedDotDelta = if (avgSpeed != null) {
            ((145f - avgSpeed) * 0.14f).roundToInt().coerceIn(-16, 20)
        } else 0

        val clampedTuning = matchTuningLevel.coerceIn(-5, 6)
        val matchSensDelta = computeMatchSensDelta(clampedTuning)
        val matchDragScale = computeMatchDragScale(clampedTuning)

        val general = (174 + hzAdjGeneral + ramAdj + screenSizeAdj - dpiNorm + slopAdj +
            playStyle.generalDelta + clawMode.generalBias + speedGeneralDelta + whipSensDelta + matchSensDelta).coerceIn(110, 200)
        val redDot = (162 + hzAdjRedDot + (ramAdj / 2) - dpiNorm + slopAdj +
            playStyle.redDotDelta + speedRedDotDelta + whipSensDelta + (matchSensDelta * 0.85f).roundToInt()).coerceIn(95, 200)
        val scope2x = (138 + (hzAdjRedDot / 2) + playStyle.scopeDelta + (speedRedDotDelta / 2) + (matchSensDelta / 2)).coerceIn(75, 195)
        val scope4x = (114 + playStyle.scopeDelta + (speedRedDotDelta / 3) + (matchSensDelta / 3)).coerceIn(65, 185)
        val sniperScope = (88 + playStyle.sniperDelta + (if (metrics.refreshRateHz >= 90f) 4 else 0)).coerceIn(45, 165)
        val freeLook = (140 + hzAdjGeneral / 2 + screenSizeAdj).coerceIn(90, 200)

        val swipeLenDelta = if (avgDistMm != null) {
            ((avgDistMm - playStyle.idealDragMm) * -0.45f).roundToInt().coerceIn(-5, 6)
        } else 0
        val ramFireBias = if (metrics.totalRamGb < 4.0f) 3 else 0
        val autoFireButtonPct = (50 + clawMode.fireButtonBiasPct + ramFireBias + swipeLenDelta).coerceIn(42, 64)
        val fireButtonPct = if (customFireButtonPct in 36..72) customFireButtonPct else autoFireButtonPct

        val closeBallistics = computeRangeBallistics(general, redDot, playStyle, metrics, FfEngagementRange.CLOSE_10M, 1.0f, matchDragScale)
        val midBallistics = computeRangeBallistics(general, redDot, playStyle, metrics, FfEngagementRange.MID_35M, 1.0f, matchDragScale)
        val longBallistics = computeRangeBallistics(general, redDot, playStyle, metrics, FfEngagementRange.LONG_80M, 1.0f, matchDragScale)

        val activeBallistics = when (activeRange) {
            FfEngagementRange.CLOSE_10M -> closeBallistics
            FfEngagementRange.MID_35M -> midBallistics
            FfEngagementRange.LONG_80M -> longBallistics
        }

        val confidence = if (validEvals.isEmpty()) {
            87
        } else {
            val countBonus = (validEvals.size.coerceAtMost(5)) * 2
            val speedValues = validEvals.map { it.velocityMmPerSec }
            val spread = if (speedValues.size >= 2) {
                (speedValues.max() - speedValues.min()).coerceAtLeast(0f)
            } else 25f
            val consistencyBonus = when {
                spread < 35f -> 4
                spread < 70f -> 2
                else -> 0
            }
            (85 + countBonus + consistencyBonus).coerceIn(86, 99)
        }

        val hwSummary = "${metrics.refreshRateHz.roundToInt()}Hz • ${metrics.densityDpi} DPI • " +
            "${"%.1f".format(metrics.diagonalInches)}\" • ${"%.1f".format(metrics.totalRamGb)}GB RAM"

        val diag = buildString {
            append("${metrics.tier.label} (${"%.1f".format(activeBallistics.estimatedPitchDegPerMm)}°/mm pitch). ")
            if (avgSpeed != null && avgDistMm != null) {
                append("Thumb ${avgSpeed.roundToInt()} mm/s calibrated for ${playStyle.label}. ")
            } else {
                append("Do 3 drag swipes below to lock 99% thumb calibration. ")
            }
            append(
                "Drag lengths: Close ${closeBallistics.requiredDragMm.roundToInt()}mm • " +
                    "Mid ${midBallistics.requiredDragMm.roundToInt()}mm • " +
                    "Long ${longBallistics.requiredDragMm.roundToInt()}mm."
            )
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
        appendLine("Naxora FF Pro Ballistics (${p.playStyle.label} • ${p.clawMode.label})")
        appendLine("Hardware: ${p.hardwareSummary} (${p.confidencePct}% Calibrated)")
        appendLine("General: ${p.general} | Red Dot: ${p.redDot} | 2x: ${p.scope2x} | 4x: ${p.scope4x} | AWM: ${p.sniperScope} | FreeLook: ${p.freeLook}")
        appendLine("Fire Button Size: ${p.recommendedFireButtonPct}% (${"%.1f".format(p.pitchDegPerMm)}°/mm)")
        appendLine("Range Drag Math -> Close(10m): ${p.closeDragMm.roundToInt()}mm@${p.closeSpeedMmPerSec.roundToInt()}mm/s | Mid(35m): ${p.midDragMm.roundToInt()}mm@${p.midSpeedMmPerSec.roundToInt()}mm/s | Long(80m): ${p.longDragMm.roundToInt()}mm@${p.longSpeedMmPerSec.roundToInt()}mm/s")
    }.trim()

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
                confidencePct = j.optInt("confidence", 87),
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

/**
 * End-of-match performance summary & recommended sensitivity adjustment generated
 * from real observed Head vs Body hit flashes, fight count, and radar threats.
 */
data class FfMatchReport(
    val timestampMs: Long,
    val matchDurationSec: Int,
    val headHits: Int,
    val bodyHits: Int,
    val fightsCount: Int,
    val radarAlertsCount: Int,
    val primaryWeaponLabel: String,
    val currentGeneral: Int,
    val currentRedDot: Int,
    val currentScope2x: Int,
    val currentScope4x: Int,
    val recommendedDelta: Int,
    val suggestedGeneral: Int,
    val suggestedRedDot: Int,
    val suggestedScope2x: Int,
    val suggestedScope4x: Int,
    val verdictTitle: String,
    val verdictTip: String,
    val applied: Boolean = false,
    val currentSniperScope: Int = 88,
    val currentFreeLook: Int = 140,
    val suggestedSniperScope: Int = 88,
    val suggestedFreeLook: Int = 140,
    val recoilOvershoots: Int = 0,
    val avgMatchFps: Int = 60,
    val confidencePct: Int = 78
) {
    val totalHits: Int get() = (headHits + bodyHits).coerceAtLeast(0)
    val headshotRatePct: Int
        get() = if (totalHits > 0) ((headHits * 100f) / totalHits).roundToInt().coerceIn(0, 100) else 0
}

object FfMatchReportAdvisor {

    fun buildReport(
        nowMs: Long,
        matchDurationSec: Int,
        headHits: Int,
        bodyHits: Int,
        fightsCount: Int,
        radarAlertsCount: Int,
        primaryWeaponLabel: String,
        currentProfile: FfSensitivityProfile,
        avgMatchFps: Int = 60,
        recoilOvershoots: Int = 0
    ): FfMatchReport {
        val safeHead = headHits.coerceAtLeast(0)
        val safeBody = bodyHits.coerceAtLeast(0)
        val safeOvershoot = recoilOvershoots.coerceAtLeast(0)
        val total = safeHead + safeBody
        val hsRate = if (total > 0) ((safeHead * 100f) / total).roundToInt().coerceIn(0, 100) else 0

        // Calculate clean fair-play adjustment delta based on observed Body vs Head hits & Recoil Overshoots
        val rawDelta = when {
            total < 2 && safeOvershoot >= 2 -> if (safeOvershoot >= 4) -5 else -3
            total < 2 -> 0
            hsRate <= 25 && safeBody >= 3 -> +8
            hsRate <= 42 && safeBody > safeHead -> +5
            hsRate in 43..58 -> +2
            safeOvershoot >= 3 && safeHead < safeOvershoot && safeBody <= safeHead -> -3
            hsRate >= 72 -> 0
            else -> 0
        }
        val fpsLagNudge = if (avgMatchFps in 20..44 && rawDelta >= 0 && total >= 2) +2 else 0
        val recommendedDelta = (rawDelta + fpsLagNudge).coerceIn(-12, 12)

        val suggestedGen = (currentProfile.general + recommendedDelta).coerceIn(90, 200)
        val suggestedRd = (currentProfile.redDot + (recommendedDelta * 0.85f).roundToInt()).coerceIn(85, 200)
        val suggested2x = (currentProfile.scope2x + (recommendedDelta * 0.60f).roundToInt()).coerceIn(70, 200)
        val suggested4x = (currentProfile.scope4x + (recommendedDelta * 0.45f).roundToInt()).coerceIn(60, 200)
        val suggestedAwm = (currentProfile.sniperScope + (recommendedDelta * 0.35f).roundToInt()).coerceIn(45, 180)
        val suggestedLook = (currentProfile.freeLook + (recommendedDelta * 0.50f).roundToInt()).coerceIn(85, 200)

        val confidencePct = (
            62 +
                (total * 4).coerceAtMost(24) +
                (fightsCount.coerceAtLeast(0) * 3).coerceAtMost(10) +
                (if (matchDurationSec >= 45) 3 else 0)
            ).coerceIn(64, 99)

        val (title, tip) = when {
            recommendedDelta <= -3 -> {
                "Aim Overshoot ($safeOvershoot bursts)" to
                    "Shots upar/recoil se bhatak rahe the: General $recommendedDelta kam karne se head pe stable chipkega."
            }
            total < 2 -> {
                "Match Logged (${matchDurationSec}s)" to
                    "Hits kam record hue — current hardware profile ${currentProfile.general}/${currentProfile.redDot} ready hai, ya +/- se fine-tune karein."
            }
            recommendedDelta >= 6 -> {
                "Chest-Lock Zyada ($hsRate% HS)" to
                    "$safeBody body vs $safeHead head hits: General +$recommendedDelta badhane se drag chest se turant head niklega."
            }
            recommendedDelta >= 2 -> {
                "Almost Locked ($hsRate% HS)" to
                    "Halka +$recommendedDelta boost dene se mid-range headshots aur tez lock honge."
            }
            else -> {
                "Headshots Locked ($hsRate% HS)" to
                    "$safeHead head vs $safeBody body hits — aapki poori sensitivity bilkul sahi set hai!"
            }
        }

        return FfMatchReport(
            timestampMs = nowMs,
            matchDurationSec = matchDurationSec.coerceAtLeast(1),
            headHits = safeHead,
            bodyHits = safeBody,
            fightsCount = fightsCount.coerceAtLeast(0),
            radarAlertsCount = radarAlertsCount.coerceAtLeast(0),
            primaryWeaponLabel = primaryWeaponLabel.ifBlank { "GUN" },
            currentGeneral = currentProfile.general,
            currentRedDot = currentProfile.redDot,
            currentScope2x = currentProfile.scope2x,
            currentScope4x = currentProfile.scope4x,
            recommendedDelta = recommendedDelta,
            suggestedGeneral = suggestedGen,
            suggestedRedDot = suggestedRd,
            suggestedScope2x = suggested2x,
            suggestedScope4x = suggested4x,
            verdictTitle = title,
            verdictTip = tip,
            applied = false,
            currentSniperScope = currentProfile.sniperScope,
            currentFreeLook = currentProfile.freeLook,
            suggestedSniperScope = suggestedAwm,
            suggestedFreeLook = suggestedLook,
            recoilOvershoots = safeOvershoot,
            avgMatchFps = avgMatchFps.coerceIn(15, 144),
            confidencePct = confidencePct
        )
    }

    fun applyDeltaToProfile(
        profile: FfSensitivityProfile,
        generalDelta: Int,
        metrics: FfHardwareMetrics? = null,
        activeRange: FfEngagementRange = FfEngagementRange.MID_35M
    ): FfSensitivityProfile {
        val gen = (profile.general + generalDelta).coerceIn(90, 200)
        val rd = (profile.redDot + (generalDelta * 0.85f).roundToInt()).coerceIn(85, 200)
        val s2x = (profile.scope2x + (generalDelta * 0.60f).roundToInt()).coerceIn(70, 200)
        val s4x = (profile.scope4x + (generalDelta * 0.45f).roundToInt()).coerceIn(60, 200)
        val awm = (profile.sniperScope + (generalDelta * 0.35f).roundToInt()).coerceIn(45, 180)
        val look = (profile.freeLook + (generalDelta * 0.50f).roundToInt()).coerceIn(85, 200)

        if (metrics == null) {
            return profile.copy(
                general = gen,
                redDot = rd,
                scope2x = s2x,
                scope4x = s4x,
                sniperScope = awm,
                freeLook = look
            )
        }

        val closeBallistics = FfSensitivityCalculator.computeRangeBallistics(gen, rd, profile.playStyle, metrics, FfEngagementRange.CLOSE_10M)
        val midBallistics = FfSensitivityCalculator.computeRangeBallistics(gen, rd, profile.playStyle, metrics, FfEngagementRange.MID_35M)
        val longBallistics = FfSensitivityCalculator.computeRangeBallistics(gen, rd, profile.playStyle, metrics, FfEngagementRange.LONG_80M)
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

    fun formatReportForClipboard(r: FfMatchReport): String {
        val gen = if (r.applied) r.currentGeneral else r.suggestedGeneral
        val rd = if (r.applied) r.currentRedDot else r.suggestedRedDot
        val s2x = if (r.applied) r.currentScope2x else r.suggestedScope2x
        val s4x = if (r.applied) r.currentScope4x else r.suggestedScope4x
        val awm = if (r.applied) r.currentSniperScope else r.suggestedSniperScope
        val look = if (r.applied) r.currentFreeLook else r.suggestedFreeLook
        return "Free Fire Confirmed Sensitivity (${r.confidencePct}%): " +
            "General=$gen | Red Dot=$rd | 2x Scope=$s2x | 4x Scope=$s4x | Sniper(AWM)=$awm | Free Look=$look"
    }

    fun serializeReport(r: FfMatchReport): String = JSONObject().apply {
        put("ts", r.timestampMs)
        put("dur", r.matchDurationSec)
        put("head", r.headHits)
        put("body", r.bodyHits)
        put("fights", r.fightsCount)
        put("radar", r.radarAlertsCount)
        put("weapon", r.primaryWeaponLabel)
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
        put("title", r.verdictTitle)
        put("tip", r.verdictTip)
        put("applied", r.applied)
        put("overshoot", r.recoilOvershoots)
        put("fps", r.avgMatchFps)
        put("conf", r.confidencePct)
    }.toString()

    fun deserializeReport(raw: String?): FfMatchReport? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val j = JSONObject(raw)
            FfMatchReport(
                timestampMs = j.getLong("ts"),
                matchDurationSec = j.optInt("dur", 0),
                headHits = j.optInt("head", 0),
                bodyHits = j.optInt("body", 0),
                fightsCount = j.optInt("fights", 0),
                radarAlertsCount = j.optInt("radar", 0),
                primaryWeaponLabel = j.optString("weapon", "GUN"),
                currentGeneral = j.optInt("cGen", 176),
                currentRedDot = j.optInt("cRd", 164),
                currentScope2x = j.optInt("c2x", 138),
                currentScope4x = j.optInt("c4x", 114),
                recommendedDelta = j.optInt("delta", 0),
                suggestedGeneral = j.optInt("sGen", 176),
                suggestedRedDot = j.optInt("sRd", 164),
                suggestedScope2x = j.optInt("s2x", 138),
                suggestedScope4x = j.optInt("s4x", 114),
                verdictTitle = j.optString("title", "Match Logged"),
                verdictTip = j.optString("tip", ""),
                applied = j.optBoolean("applied", false),
                currentSniperScope = j.optInt("cAwm", 88),
                currentFreeLook = j.optInt("cLook", 140),
                suggestedSniperScope = j.optInt("sAwm", 88),
                suggestedFreeLook = j.optInt("sLook", 140),
                recoilOvershoots = j.optInt("overshoot", 0),
                avgMatchFps = j.optInt("fps", 60),
                confidencePct = j.optInt("conf", 78)
            )
        }.getOrNull()
    }
}

