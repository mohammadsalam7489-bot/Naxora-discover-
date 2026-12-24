package com.example.ffmusic

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

enum class FfWeaponSlot(val shortLabel: String) {
    UNKNOWN("HUD"),
    SLOT_1_PRIMARY("AR/SG"),
    SLOT_2_SECONDARY("SMG"),
    SLOT_3_MELEE("FIST")
}

enum class FfWeaponClass(
    val shortLabel: String,
    val suggestedStyle: FfPlayStyle
) {
    UNKNOWN("HUD", FfPlayStyle.ALL_ROUNDER),
    SHOTGUN_ONETAP("1-TAP", FfPlayStyle.ONE_TAP),
    SMG_RUSH("SMG", FfPlayStyle.SMG_RUSH),
    AR_RIFLE("AR", FfPlayStyle.AR_SPRAY),
    SNIPER_MR("AWM", FfPlayStyle.SNIPER),
    MELEE_FIST("FIST", FfPlayStyle.ONE_TAP)
}

enum class FfHitFeedback {
    NONE,
    HEADSHOT_CONFIRMED,
    BODY_CHEST_HIT
}

enum class FfSessionMode(val label: String) {
    STANDBY("Standby"),
    MATCH("Match"),
    TRAINING("Training")
}

/**
 * Passive, 100% Fair-Play Cast state published by [FfLiveVisionService]
 * while guiding the user through the 5 Calibration Missions.
 */
data class FfLiveVisionState(
    val isActive: Boolean = false,
    val inMatch: Boolean = false,
    val inBuyPhase: Boolean = false,
    val sessionMode: FfSessionMode = FfSessionMode.STANDBY,
    val currentMission: FfCalibrationMission = FfCalibrationMission.M1_CAMERA_PAN,
    val currentMissionProgress: Int = 0,
    val currentMissionTarget: Int = FfCalibrationMission.M1_CAMERA_PAN.targetUnits,
    val completedMissionsCount: Int = 0,
    val skippedMissionsCount: Int = 0,
    val hudHealthLabel: String = "Checking HUD…",
    val matchElapsedSec: Int = 0,
    val headHits: Int = 0,
    val bodyHits: Int = 0,
    val activeWeaponClass: FfWeaponClass = FfWeaponClass.UNKNOWN,
    val isScopedIn: Boolean = false,
    val avgMatchFps: Int = 60,
    val cameraPanPaceLabel: String = "Balanced",
    val overallProgressPct: Int = 0,
    val statusNote: String = "Enter Free Fire Training Ground to start Mission 1",
    val lastUpdatedMs: Long = 0L
)

/**
 * Pure JVM-testable 5-Mission State Machine tracking per-mission gameplay events
 * honestly: skipping a mission NEVER inflates `completedMissionsCount` (measured count).
 */
class FfMissionTracker {
    var currentMission: FfCalibrationMission = FfCalibrationMission.M1_CAMERA_PAN
        private set
    var completedMissionsCount: Int = 0
        private set
    var skippedMissionsCount: Int = 0
        private set

    var currentStepProgress: Int = 0
        private set

    private var panScoreSum = 0f
    private var panSamples = 0
    private var m2Shots = 0
    private var m2HeadHits = 0
    private var m2BodyHits = 0
    private var m2ShortTaps = 0
    private var m2LongSprays = 0
    private var m2OneTapFrames = 0
    private var m2SmgFrames = 0
    private var m3Bursts = 0
    private var m3HeadHits = 0
    private var m3BodyHits = 0
    private var m3Overruns = 0
    private var m4Bursts = 0
    private var m4HeadHits = 0
    private var m4BodyHits = 0
    private var m4Overruns = 0
    private var m5Shots = 0
    private var m5QuickScopes = 0
    private var m5PanSum = 0f
    private var m5PanSamples = 0
    private var lastShotEventMs = 0L
    private var lastHitEventMs = 0L

    fun reset() {
        currentMission = FfCalibrationMission.M1_CAMERA_PAN
        completedMissionsCount = 0
        skippedMissionsCount = 0
        currentStepProgress = 0
        panScoreSum = 0f
        panSamples = 0
        m2Shots = 0
        m2HeadHits = 0
        m2BodyHits = 0
        m2ShortTaps = 0
        m2LongSprays = 0
        m2OneTapFrames = 0
        m2SmgFrames = 0
        m3Bursts = 0
        m3HeadHits = 0
        m3BodyHits = 0
        m3Overruns = 0
        m4Bursts = 0
        m4HeadHits = 0
        m4BodyHits = 0
        m4Overruns = 0
        m5Shots = 0
        m5QuickScopes = 0
        m5PanSum = 0f
        m5PanSamples = 0
        lastShotEventMs = 0L
        lastHitEventMs = 0L
    }

    /**
     * Advances the active mission strictly when genuine matching frame telemetry is observed.
     * Returns `true` when all 5 missions have been traversed (`currentMission == COMPLETED`).
     */
    fun recordFrame(
        nowMs: Long,
        inActiveGameplay: Boolean,
        isTurning: Boolean,
        panScore: Float,
        isScopedIn: Boolean,
        weaponClass: FfWeaponClass,
        shotFiredNow: Boolean,
        shotDurationMs: Long,
        recoilOverrunNow: Boolean,
        hitFeedback: FfHitFeedback
    ): Boolean {
        if (!inActiveGameplay || currentMission == FfCalibrationMission.COMPLETED) return false

        val canCountShot = shotFiredNow && (nowMs - lastShotEventMs >= 450L)
        if (canCountShot) lastShotEventMs = nowMs

        val canCountHit = hitFeedback != FfHitFeedback.NONE && (nowMs - lastHitEventMs >= 500L)
        if (canCountHit) lastHitEventMs = nowMs

        when (currentMission) {
            FfCalibrationMission.M1_CAMERA_PAN -> {
                if (isTurning) {
                    panScoreSum += panScore
                    panSamples++
                    currentStepProgress = panSamples
                    if (currentStepProgress >= currentMission.targetUnits) {
                        advanceToNextMission(wasMeasured = true)
                    }
                }
            }
            FfCalibrationMission.M2_CLOSE_HIPFIRE -> {
                if (weaponClass == FfWeaponClass.SHOTGUN_ONETAP) m2OneTapFrames++
                if (weaponClass == FfWeaponClass.SMG_RUSH) m2SmgFrames++
                if (!isScopedIn) {
                    if (canCountShot) {
                        m2Shots++
                        if (shotDurationMs in 1L..270L) m2ShortTaps++ else m2LongSprays++
                        currentStepProgress++
                    }
                    if (canCountHit) {
                        if (hitFeedback == FfHitFeedback.HEADSHOT_CONFIRMED) m2HeadHits++ else m2BodyHits++
                        if (!canCountShot) currentStepProgress++
                    }
                    if (currentStepProgress >= currentMission.targetUnits) {
                        advanceToNextMission(wasMeasured = true)
                    }
                }
            }
            FfCalibrationMission.M3_SCOPE_2X -> {
                if (isScopedIn) {
                    if (canCountShot) {
                        m3Bursts++
                        currentStepProgress++
                    }
                    if (recoilOverrunNow) m3Overruns++
                    if (canCountHit) {
                        if (hitFeedback == FfHitFeedback.HEADSHOT_CONFIRMED) m3HeadHits++ else m3BodyHits++
                        if (!canCountShot) currentStepProgress++
                    }
                    if (currentStepProgress >= currentMission.targetUnits) {
                        advanceToNextMission(wasMeasured = true)
                    }
                }
            }
            FfCalibrationMission.M4_SCOPE_4X -> {
                if (isScopedIn) {
                    if (canCountShot) {
                        m4Bursts++
                        currentStepProgress++
                    }
                    if (recoilOverrunNow) m4Overruns++
                    if (canCountHit) {
                        if (hitFeedback == FfHitFeedback.HEADSHOT_CONFIRMED) m4HeadHits++ else m4BodyHits++
                        if (!canCountShot) currentStepProgress++
                    }
                    if (currentStepProgress >= currentMission.targetUnits) {
                        advanceToNextMission(wasMeasured = true)
                    }
                }
            }
            FfCalibrationMission.M5_AWM_VERIFY -> {
                if (isTurning) {
                    m5PanSum += panScore
                    m5PanSamples++
                }
                if (isScopedIn && canCountShot) {
                    m5Shots++
                    m5QuickScopes++
                    currentStepProgress++
                } else if (canCountShot || canCountHit) {
                    m5Shots++
                    currentStepProgress++
                }
                if (currentStepProgress >= currentMission.targetUnits) {
                    advanceToNextMission(wasMeasured = true)
                }
            }
            FfCalibrationMission.COMPLETED -> Unit
        }
        return currentMission == FfCalibrationMission.COMPLETED
    }

    /**
     * Manual skip fallback if custom button layout prevents automatic counting.
     * STRICTLY marks this step as SKIPPED (never increments `completedMissionsCount`).
     */
    fun forceCompleteCurrentMission(): Boolean {
        if (currentMission == FfCalibrationMission.COMPLETED) return true
        advanceToNextMission(wasMeasured = false)
        return currentMission == FfCalibrationMission.COMPLETED
    }

    private fun advanceToNextMission(wasMeasured: Boolean) {
        if (wasMeasured) {
            completedMissionsCount = (completedMissionsCount + 1).coerceAtMost(5)
        } else {
            skippedMissionsCount = (skippedMissionsCount + 1).coerceAtMost(5)
        }
        currentMission = currentMission.next()
        currentStepProgress = 0
    }

    fun overallProgressPct(): Int {
        if (currentMission == FfCalibrationMission.COMPLETED) return 100
        val traversed = (completedMissionsCount + skippedMissionsCount).coerceAtMost(5)
        val stepFrac = (currentStepProgress.toFloat() / currentMission.targetUnits.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        return (((traversed + stepFrac) / 5f) * 100f).roundToInt().coerceIn(0, 99)
    }

    fun buildTelemetrySnapshot(
        durationSec: Int,
        sessionModeLabel: String,
        avgMatchFps: Int,
        fpsDropPct: Int,
        primaryWeaponLabel: String,
        hudHealthNote: String = "HUD OK"
    ): FfMissionTelemetry = FfMissionTelemetry(
        durationSec = durationSec.coerceAtLeast(1),
        sessionModeLabel = sessionModeLabel,
        completedMissions = completedMissionsCount,
        skippedMissions = skippedMissionsCount,
        hudHealthNote = hudHealthNote,
        m1AvgPanScore = if (panSamples > 0) (panScoreSum / panSamples).coerceIn(0.10f, 0.90f) else 0.35f,
        m1TurnSamples = panSamples,
        m2Shots = m2Shots,
        m2HeadHits = m2HeadHits,
        m2BodyHits = m2BodyHits,
        m2ShortTaps = m2ShortTaps,
        m2LongSprays = m2LongSprays,
        m2OneTapFrames = m2OneTapFrames,
        m2SmgFrames = m2SmgFrames,
        m3Bursts = m3Bursts,
        m3HeadHits = m3HeadHits,
        m3BodyHits = m3BodyHits,
        m3RecoilOverruns = m3Overruns,
        m4Bursts = m4Bursts,
        m4HeadHits = m4HeadHits,
        m4BodyHits = m4BodyHits,
        m4RecoilOverruns = m4Overruns,
        m5Shots = m5Shots,
        m5QuickScopes = m5QuickScopes,
        m5PanAvgScore = if (m5PanSamples > 0) (m5PanSum / m5PanSamples).coerceIn(0.10f, 0.90f) else 0.35f,
        avgMatchFps = avgMatchFps,
        fpsDropPct = fpsDropPct,
        primaryWeaponLabel = primaryWeaponLabel
    )
}

object FfLiveVisionBus {
    private val _state = MutableStateFlow(FfLiveVisionState())
    val state: StateFlow<FfLiveVisionState> = _state.asStateFlow()

    private val _lastMatchReport = MutableStateFlow<FfMatchReport?>(null)
    val lastMatchReport: StateFlow<FfMatchReport?> = _lastMatchReport.asStateFlow()

    @Volatile
    var consentDeclinedThisSession: Boolean = false

    fun update(newState: FfLiveVisionState) {
        _state.value = newState
    }

    fun emitMatchReport(report: FfMatchReport) {
        _lastMatchReport.value = report
    }

    fun dismissMatchReport() {
        _lastMatchReport.value = null
    }

    fun reset() {
        _state.value = FfLiveVisionState()
    }
}

object FfLiveVisionAnalyzer {

    data class CenterRoiResult(
        val enemyPresent: Boolean,
        val detectedRange: FfEngagementRange,
        val estimatedMeters: Int?,
        val hitFeedback: FfHitFeedback,
        val damageFlashActive: Boolean,
        val nextLuma: ByteArray,
        val nextBaselineRedRatio: Float
    )

    data class WeaponBarAnalysisResult(
        val activeSlot: FfWeaponSlot,
        val hasWeaponHud: Boolean,
        val weaponClass: FfWeaponClass,
        val ammoChanged: Boolean = false,
        val nextAmmoMask: ByteArray = ByteArray(0)
    )

    data class HpBarStatus(
        val hasHpBar: Boolean,
        val hpFraction: Float
    )

    data class MinimapStructureResult(
        val hasMinimapStructure: Boolean,
        val isTrainingCornerShape: Boolean = false
    )

    data class CameraPanResult(
        val panMotionScore: Float,
        val isCameraTurning: Boolean,
        val nextBandLuma: ByteArray
    )

    fun analyzeCenterRoi(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        previousLuma: ByteArray?,
        baselineRedRatio: Float
    ): CenterRoiResult {
        if (width <= 8 || height <= 8 || argbPixels.size < width * height) {
            return CenterRoiResult(
                enemyPresent = false,
                detectedRange = FfEngagementRange.MID_35M,
                estimatedMeters = null,
                hitFeedback = FfHitFeedback.NONE,
                damageFlashActive = false,
                nextLuma = previousLuma ?: ByteArray(0),
                nextBaselineRedRatio = baselineRedRatio
            )
        }

        val cx = width / 2
        val cy = height / 2
        val reticleHalfW = (width * 0.14f).roundToInt().coerceAtLeast(4)
        val reticleMinY = (cy - (height * 0.14f).roundToInt()).coerceAtLeast(0)
        val reticleMaxY = (cy + (height * 0.12f).roundToInt()).coerceAtMost(height - 1)
        val selfExclusionX = -(width * 0.04f)
        val selfExclusionY = height * 0.06f
        val hasPrev = previousLuma != null && previousLuma.size == width * height
        val nextLuma = ByteArray(width * height)

        var reticleRedCount = 0
        var reticleTotal = 0
        var redMinY = height
        var redMaxY = -1
        var redClusterHits = 0
        var outerDmgHits = 0

        val outerX = width * 0.30f
        val outerY = height * 0.30f

        var headNumberHits = 0
        var bodyWhiteEdgeHits = 0
        var bodyWhiteRawCount = 0
        val hitMinY = (cy - (height * 0.42f).roundToInt()).coerceAtLeast(1)
        val hitMaxY = (cy - (height * 0.13f).roundToInt()).coerceAtLeast(hitMinY)
        val hitHalfW = (width * 0.28f).roundToInt().coerceAtLeast(4)

        for (y in 0 until height) {
            val rowOffset = y * width
            val inReticleY = y in reticleMinY..reticleMaxY
            val inHitY = y in hitMinY..hitMaxY

            for (x in 0 until width) {
                val idx = rowOffset + x
                val px = argbPixels[idx]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF

                val luma = ((r + (g shl 1) + b) ushr 2).coerceIn(0, 255)
                nextLuma[idx] = luma.toByte()

                val dx = x - cx
                val dy = y - cy
                val isSelfCharacterZone = dx < selfExclusionX && dy > selfExclusionY

                val isCrimsonAimRed = !isSelfCharacterZone &&
                    r >= 180 &&
                    g <= 98 &&
                    b <= 98 &&
                    (r - g) >= 88 &&
                    (r - b) >= 88

                if (inReticleY && abs(dx) <= reticleHalfW && !isSelfCharacterZone) {
                    reticleTotal++
                    if (isCrimsonAimRed) reticleRedCount++
                }

                if (isCrimsonAimRed) {
                    redClusterHits++
                    if (y < redMinY) redMinY = y
                    if (y > redMaxY) redMaxY = y
                }

                if (!isSelfCharacterZone && (abs(dx) >= outerX || abs(dy) >= outerY)) {
                    val isIntenseDamageRed = r >= 205 && g <= 75 && b <= 75 && (r - g) >= 120 && (r - b) >= 120
                    if (isIntenseDamageRed) outerDmgHits++
                }

                if (inHitY && abs(dx) <= hitHalfW) {
                    val isBrightHeadNum = r >= 218 && g <= 68 && b <= 68 && (r - g) >= 132 && (r - b) >= 132
                    if (isBrightHeadNum) {
                        headNumberHits++
                    } else if (r >= 234 && g >= 234 && b >= 234) {
                        bodyWhiteRawCount++
                        val leftPx = if (x > 0) argbPixels[idx - 1] else px
                        val lr = (leftPx ushr 16) and 0xFF
                        val lg = (leftPx ushr 8) and 0xFF
                        val lb = leftPx and 0xFF
                        val lPrevLuma = ((lr + (lg shl 1) + lb) ushr 2)
                        val temporalJump = if (hasPrev) abs(luma - (previousLuma[idx].toInt() and 0xFF)) >= 28 else false
                        if ((luma - lPrevLuma >= 55) && temporalJump) {
                            bodyWhiteEdgeHits++
                        }
                    }
                }
            }
        }

        val reticleRedRatio = if (reticleTotal > 0) reticleRedCount.toFloat() / reticleTotal.toFloat() else 0f
        val deltaRed = (reticleRedRatio - baselineRedRatio).coerceAtLeast(0f)
        val minReticleHits = if (width < 80) 5 else 6
        val enemyPresent = reticleRedCount >= minReticleHits && (deltaRed >= 0.032f || reticleRedRatio >= 0.055f)

        val nextBaseline = if (enemyPresent) {
            baselineRedRatio
        } else {
            ((baselineRedRatio * 0.90f) + (reticleRedRatio * 0.10f)).coerceIn(0f, 0.20f)
        }

        val crimsonSpanPx = if (redMaxY >= redMinY) (redMaxY - redMinY + 1) else 0
        val (detectedRange, estimatedMeters) = if (enemyPresent && crimsonSpanPx >= 4 && redClusterHits >= 12) {
            val spanRatio = (crimsonSpanPx.toFloat() / height.toFloat()).coerceIn(0.08f, 0.85f)
            estimateDistanceFromSpanRatio(spanRatio)
        } else {
            FfEngagementRange.MID_35M to null
        }

        val hitZoneArea = ((hitMaxY - hitMinY + 1) * (hitHalfW * 2 + 1)).coerceAtLeast(1)
        val bodyWhiteRatio = bodyWhiteRawCount.toFloat() / hitZoneArea.toFloat()
        val hitFeedback = when {
            enemyPresent && headNumberHits >= 5 -> FfHitFeedback.HEADSHOT_CONFIRMED
            enemyPresent && bodyWhiteEdgeHits >= 4 && bodyWhiteRatio <= 0.35f -> FfHitFeedback.BODY_CHEST_HIT
            else -> FfHitFeedback.NONE
        }

        return CenterRoiResult(
            enemyPresent = enemyPresent,
            detectedRange = detectedRange,
            estimatedMeters = estimatedMeters,
            hitFeedback = hitFeedback,
            damageFlashActive = outerDmgHits >= 6,
            nextLuma = nextLuma,
            nextBaselineRedRatio = nextBaseline
        )
    }

    fun estimateDistanceFromSpanRatio(spanRatio: Float): Pair<FfEngagementRange, Int> {
        val clamped = spanRatio.coerceIn(0.06f, 0.88f)
        val approxMeters = (6.8f / clamped).roundToInt().coerceIn(9, 95)
        val bracket = when {
            clamped >= 0.36f -> FfEngagementRange.CLOSE_10M
            clamped >= 0.15f -> FfEngagementRange.MID_35M
            else -> FfEngagementRange.LONG_80M
        }
        return bracket to approxMeters
    }

    fun analyzeCameraPanSpeed(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        previousBandLuma: ByteArray?
    ): CameraPanResult {
        if (width < 48 || height < 12 || argbPixels.size < width * height) {
            return CameraPanResult(0f, false, previousBandLuma ?: ByteArray(0))
        }
        val nextLuma = ByteArray(width * height)
        val hasPrev = previousBandLuma != null && previousBandLuma.size == width * height

        val selfCutY = (height * 0.56f).roundToInt()
        val selfCutX = (width * 0.42f).roundToInt()
        var sampledCount = 0
        var diffSum = 0L
        var movingPixels = 0

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val idx = rowOffset + x
                val px = argbPixels[idx]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val luma = ((r + (g shl 1) + b) ushr 2).coerceIn(0, 255)
                nextLuma[idx] = luma.toByte()

                if (!hasPrev) continue
                if (y >= selfCutY && x <= selfCutX) continue

                val diff = abs(luma - (previousBandLuma!![idx].toInt() and 0xFF))
                sampledCount++
                diffSum += diff
                if (diff >= 18) movingPixels++
            }
        }

        if (!hasPrev || sampledCount == 0) {
            return CameraPanResult(0f, false, nextLuma)
        }

        val meanDelta = diffSum.toFloat() / sampledCount.toFloat()
        val moveRatio = movingPixels.toFloat() / sampledCount.toFloat()
        val panScore = ((meanDelta / 34f) * 0.55f + (moveRatio / 0.55f) * 0.45f).coerceIn(0f, 1f)
        val isTurning = moveRatio >= 0.14f && meanDelta >= 6.5f
        return CameraPanResult(
            panMotionScore = panScore,
            isCameraTurning = isTurning,
            nextBandLuma = nextLuma
        )
    }

    fun analyzeBottomHpBarStatus(
        argbPixels: IntArray,
        width: Int,
        height: Int
    ): HpBarStatus {
        if (width < 12 || height < 6 || argbPixels.size < width * height) {
            return HpBarStatus(hasHpBar = false, hpFraction = 1.0f)
        }
        var maxRowRatio = 0f
        var minRowRatio = 1f
        val rowRatios = FloatArray(height)
        for (y in 0 until height) {
            val rowOffset = y * width
            var brightCols = 0
            for (x in 0 until width) {
                val px = argbPixels[rowOffset + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val isWhiteBar = r >= 200 && g >= 200 && b >= 200
                val isGreenBar = g >= 180 && (g - r) >= 24 && (g - b) >= 20
                if (isWhiteBar || isGreenBar) brightCols++
            }
            val ratio = brightCols.toFloat() / width.toFloat()
            rowRatios[y] = ratio
            if (ratio > maxRowRatio) maxRowRatio = ratio
            if (ratio < minRowRatio) minRowRatio = ratio
        }
        val sortedRatios = rowRatios.copyOf().apply { sort() }
        val medianRowRatio = sortedRatios[height / 2]
        val hasBar = maxRowRatio >= 0.22f &&
            (minRowRatio <= 0.24f || (maxRowRatio - medianRowRatio) >= 0.14f)
        val hpFraction = if (hasBar) (maxRowRatio / 0.56f).coerceIn(0.08f, 1.0f) else 1.0f
        return HpBarStatus(hasHpBar = hasBar, hpFraction = hpFraction)
    }

    fun analyzeBuyPhaseHud(
        argbPixels: IntArray,
        width: Int,
        height: Int
    ): Boolean {
        if (width < 12 || height < 12 || argbPixels.size < width * height) return false
        var brightPixels = 0
        var edgeTransitions = 0
        val total = width * height
        for (y in 0 until height) {
            val rowOffset = y * width
            var prevBright = false
            for (x in 0 until width) {
                val px = argbPixels[rowOffset + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val isBright = r >= 205 && g >= 205 && b >= 205
                if (isBright) brightPixels++
                if (x > 0 && isBright != prevBright) edgeTransitions++
                prevBright = isBright
            }
        }
        val brightRatio = brightPixels.toFloat() / total.toFloat()
        return brightRatio in 0.08f..0.48f && edgeTransitions >= width
    }

    fun analyzeMinimapStructure(
        argbPixels: IntArray,
        width: Int,
        height: Int
    ): MinimapStructureResult {
        if (width < 12 || height < 12 || argbPixels.size < width * height) {
            return MinimapStructureResult(false, false)
        }
        val cx = width / 2f
        val cy = height / 2f
        val selfArrowR2 = (minOf(width, height) * 0.38f).let { it * it }
        var centerSelfMarkerHits = 0
        var topRightCornerTextOrBoxHits = 0

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val dx = x - cx
                val dy = y - cy
                val d2 = dx * dx + dy * dy
                val px = argbPixels[rowOffset + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF

                val isCyanSelf = b >= 145 && (b - r) >= 22 && g >= 105
                val isYellowSelf = r >= 190 && g >= 145 && b <= 90
                if (d2 <= selfArrowR2 && (isCyanSelf || isYellowSelf)) {
                    centerSelfMarkerHits++
                }
                if (y < height * 0.28f && x > width * 0.72f && r >= 200 && g >= 200 && b >= 200) {
                    topRightCornerTextOrBoxHits++
                }
            }
        }
        return MinimapStructureResult(
            hasMinimapStructure = centerSelfMarkerHits >= 2,
            isTrainingCornerShape = centerSelfMarkerHits >= 2 && topRightCornerTextOrBoxHits >= 3
        )
    }

    fun analyzeTopActiveWeapon(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        previousAmmoMask: ByteArray? = null
    ): WeaponBarAnalysisResult {
        if (width < 18 || height < 8 || argbPixels.size < width * height) {
            return WeaponBarAnalysisResult(
                activeSlot = FfWeaponSlot.UNKNOWN,
                hasWeaponHud = false,
                weaponClass = FfWeaponClass.UNKNOWN,
                ammoChanged = false,
                nextAmmoMask = previousAmmoMask ?: ByteArray(0)
            )
        }
        val ammoMaxX = (width * 0.42f).roundToInt().coerceAtLeast(4)
        val ammoMinY = (height * 0.08f).roundToInt()
        val ammoMaxY = (height * 0.64f).roundToInt().coerceAtMost(height - 1)
        val gunMinX = (width * 0.45f).roundToInt()
        val gunMaxX = (width * 0.96f).roundToInt().coerceAtMost(width - 1)

        var ammoWhiteHits = 0
        var ammoCells = 0
        var ammoDiffs = 0
        var gunColsWithPixels = 0
        var totalHudActivity = 0

        val ammoRows = (ammoMaxY - ammoMinY + 1).coerceAtLeast(1)
        val ammoMaskSize = ammoRows * ammoMaxX
        val nextAmmoMask = ByteArray(ammoMaskSize)
        val canCompareMask = previousAmmoMask != null && previousAmmoMask.size == ammoMaskSize

        for (y in ammoMinY..ammoMaxY) {
            val rowOffset = y * width
            val maskRow = (y - ammoMinY) * ammoMaxX
            for (x in 0 until ammoMaxX) {
                ammoCells++
                val px = argbPixels[rowOffset + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val isWhite = r >= 195 && g >= 195 && b >= 195
                val maskVal: Byte = if (isWhite) 1 else 0
                val mIdx = maskRow + x
                nextAmmoMask[mIdx] = maskVal
                if (canCompareMask && previousAmmoMask[mIdx] != maskVal) {
                    ammoDiffs++
                }
                if (isWhite) {
                    ammoWhiteHits++
                    totalHudActivity++
                }
            }
        }

        val gunColHits = IntArray((gunMaxX - gunMinX + 1).coerceAtLeast(1))
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in gunMinX..gunMaxX) {
                val px = argbPixels[rowOffset + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val isBrightWhite = r >= 185 && g >= 185 && b >= 185
                val isColoredWeaponArt = maxOf(r, g, b) >= 165 && (maxOf(r, g, b) - minOf(r, g, b)) >= 45
                if (isBrightWhite || isColoredWeaponArt) {
                    totalHudActivity++
                    gunColHits[x - gunMinX]++
                }
            }
        }
        for (c in gunColHits) {
            if (c >= 1) gunColsWithPixels++
        }

        val totalPixels = width * height
        val hasWeaponHud = totalHudActivity >= (totalPixels * 0.025f)
        val ammoWhiteRatio = if (ammoCells > 0) ammoWhiteHits.toFloat() / ammoCells.toFloat() else 0f
        val gunSpanRatio = if (gunColHits.isNotEmpty()) gunColsWithPixels.toFloat() / gunColHits.size.toFloat() else 0f
        val ammoFluxRatio = if (canCompareMask && ammoCells > 0) ammoDiffs.toFloat() / ammoCells.toFloat() else 0f

        val (activeSlot, weaponClass) = when {
            !hasWeaponHud -> FfWeaponSlot.UNKNOWN to FfWeaponClass.UNKNOWN
            ammoWhiteRatio < 0.032f -> FfWeaponSlot.SLOT_3_MELEE to FfWeaponClass.MELEE_FIST
            gunSpanRatio >= 0.56f && ammoWhiteRatio < 0.11f -> FfWeaponSlot.SLOT_1_PRIMARY to FfWeaponClass.SHOTGUN_ONETAP
            gunSpanRatio >= 0.56f -> FfWeaponSlot.SLOT_1_PRIMARY to FfWeaponClass.AR_RIFLE
            ammoWhiteRatio < 0.085f -> FfWeaponSlot.SLOT_2_SECONDARY to FfWeaponClass.SHOTGUN_ONETAP
            else -> FfWeaponSlot.SLOT_2_SECONDARY to FfWeaponClass.SMG_RUSH
        }
        val ammoChanged = hasWeaponHud && activeSlot != FfWeaponSlot.SLOT_3_MELEE && ammoFluxRatio in 0.045f..0.42f
        return WeaponBarAnalysisResult(
            activeSlot = activeSlot,
            hasWeaponHud = hasWeaponHud,
            weaponClass = weaponClass,
            ammoChanged = ammoChanged,
            nextAmmoMask = nextAmmoMask
        )
    }

    fun analyzeScopeInState(
        argbPixels: IntArray,
        width: Int,
        height: Int
    ): Boolean {
        if (width < 24 || height < 24 || argbPixels.size < width * height) return false
        val cx = width / 2
        val cy = height / 2

        fun lumaAt(x: Int, y: Int): Int {
            val px = argbPixels[y * width + x]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            return (r + (g shl 1) + b) ushr 2
        }

        val cornerW = (width * 0.16f).roundToInt().coerceAtLeast(3)
        val cornerH = (height * 0.18f).roundToInt().coerceAtLeast(3)
        var cornerLumaSum = 0L
        var cornerCount = 0
        val cornerBands = listOf(0 until cornerH, (height - cornerH) until height)
        val cornerCols = listOf(0 until cornerW, (width - cornerW) until width)
        for (yr in cornerBands) {
            for (y in yr) {
                for (xr in cornerCols) {
                    for (x in xr) {
                        cornerLumaSum += lumaAt(x, y)
                        cornerCount++
                    }
                }
            }
        }
        var coreLumaSum = 0L
        var coreCount = 0
        val coreR = (minOf(width, height) * 0.16f).roundToInt().coerceAtLeast(3)
        for (y in (cy - coreR)..(cy + coreR)) {
            for (x in (cx - coreR)..(cx + coreR)) {
                coreLumaSum += lumaAt(x, y)
                coreCount++
            }
        }
        val avgCorner = if (cornerCount > 0) cornerLumaSum.toFloat() / cornerCount else 128f
        val avgCore = if (coreCount > 0) coreLumaSum.toFloat() / coreCount else 128f
        if (avgCorner <= 52f && (avgCore - avgCorner) >= 42f) {
            return true
        }

        val offset = 4.coerceAtMost(minOf(width, height) / 6)
        val hMinX = (width * 0.14f).roundToInt()
        val hMaxX = (width * 0.86f).roundToInt().coerceAtMost(width - 1)
        var hCrossHits = 0
        var hSamples = 0
        for (x in hMinX..hMaxX) {
            if (abs(x - cx) <= 2) continue
            hSamples++
            val axisL = lumaAt(x, cy)
            val topBg = lumaAt(x, (cy - offset).coerceAtLeast(0))
            val botBg = lumaAt(x, (cy + offset).coerceAtMost(height - 1))
            val avgBg = (topBg + botBg) * 0.5f
            if (axisL <= 78 && (avgBg - axisL) >= 24f) hCrossHits++
        }

        val vMinY = (height * 0.14f).roundToInt()
        val vMaxY = (height * 0.86f).roundToInt().coerceAtMost(height - 1)
        var vCrossHits = 0
        var vSamples = 0
        for (y in vMinY..vMaxY) {
            if (abs(y - cy) <= 2) continue
            vSamples++
            val axisL = lumaAt(cx, y)
            val leftBg = lumaAt((cx - offset).coerceAtLeast(0), y)
            val rightBg = lumaAt((cx + offset).coerceAtMost(width - 1), y)
            val avgBg = (leftBg + rightBg) * 0.5f
            if (axisL <= 78 && (avgBg - axisL) >= 24f) vCrossHits++
        }

        val hRatio = if (hSamples > 0) hCrossHits.toFloat() / hSamples.toFloat() else 0f
        val vRatio = if (vSamples > 0) vCrossHits.toFloat() / vSamples.toFloat() else 0f
        return hRatio >= 0.48f && vRatio >= 0.48f
    }

    fun isMatchPositiveFrame(
        hpBarDetected: Boolean,
        hasMinimapStructure: Boolean,
        hasWeaponHud: Boolean,
        wasInMatch: Boolean
    ): Boolean {
        return hpBarDetected ||
            (hasMinimapStructure && hasWeaponHud) ||
            (wasInMatch && hasWeaponHud)
    }

    fun isEffectiveBuyPhase(
        inMatch: Boolean,
        buyButtonDetected: Boolean,
        enemyPresent: Boolean,
        ammoChanged: Boolean,
        damageFlashActive: Boolean,
        hasHpBar: Boolean,
        hpFraction: Float
    ): Boolean {
        if (!inMatch || !buyButtonDetected) return false
        if (enemyPresent || ammoChanged || damageFlashActive) return false
        if (hasHpBar && hpFraction < 0.85f) return false
        return true
    }
}
