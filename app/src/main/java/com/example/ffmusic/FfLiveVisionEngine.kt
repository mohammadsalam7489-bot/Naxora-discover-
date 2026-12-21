package com.example.ffmusic

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

enum class FfRadarAlert(val arrow: String, val label: String) {
    NONE("•", "CLEAR"),
    FRONT("⬆", "FRONT"),
    LEFT("⬅", "LEFT"),
    RIGHT("➡", "RIGHT"),
    BACK("⬇", "BACK")
}

enum class FfWeaponSlot(val shortLabel: String) {
    UNKNOWN("GUN"),
    SLOT_1_PRIMARY("S1"),
    SLOT_2_SECONDARY("S2"),
    SLOT_3_MELEE("FIST")
}

/**
 * Real-time live screen vision telemetry emitted by [FfLiveVisionService]
 * when the user grants Android MediaProjection permission.
 */
data class FfLiveVisionState(
    val isActive: Boolean = false,
    val inMatch: Boolean = false,
    val enemyLocked: Boolean = false,
    val suggestedMovement: FfTargetMovement = FfTargetMovement.CENTER_STILL,
    val detectedRange: FfEngagementRange = FfEngagementRange.MID_35M,
    val estimatedMeters: Int? = null,
    val radarAlert: FfRadarAlert = FfRadarAlert.NONE,
    val combatActive: Boolean = false,
    val activeWeaponSlot: FfWeaponSlot = FfWeaponSlot.UNKNOWN,
    val matchElapsedSec: Int = 0,
    val combatElapsedSec: Int = 0,
    val confidence: Float = 0f,
    val qtePrompt: String = "STANDBY",
    val redCrosshairScore: Float = 0f,
    val cxBias: Float = 0f,
    val lastUpdatedMs: Long = 0L
)

object FfLiveVisionBus {
    private val _state = MutableStateFlow(FfLiveVisionState())
    val state: StateFlow<FfLiveVisionState> = _state.asStateFlow()

    @Volatile
    var consentDeclinedThisSession: Boolean = false

    fun update(newState: FfLiveVisionState) {
        _state.value = newState
    }

    fun reset() {
        _state.value = FfLiveVisionState()
    }
}

/**
 * Pure-Kotlin real-time visual analyzer for:
 * 1) In-Match vs Lobby verification (bottom-center HP bar + minimap arrow + top-right weapon bar)
 * 2) Active Weapon Slot detection (Slot 1 Primary / Slot 2 Secondary / Slot 3 Fist)
 * 3) Center aim-reticle red lock, Left/Right target movement & visual stadia range (~m)
 * 4) Top-left minimap gunshot/footstep radar alerts (⬅/⬆/➡/⬇)
 *
 * Strictly Fair-Play visual analysis: inspects downscaled pixels from Android MediaProjection
 * without touching game memory, files, or touch injection.
 */
object FfLiveVisionAnalyzer {

    data class AnalysisResult(
        val enemyLocked: Boolean,
        val suggestedMovement: FfTargetMovement,
        val detectedRange: FfEngagementRange,
        val estimatedMeters: Int?,
        val confidence: Float,
        val redRatio: Float,
        val cxBias: Float,
        val nextLuma: ByteArray,
        val nextBaselineRedRatio: Float
    )

    data class MinimapRadarResult(
        val alert: FfRadarAlert,
        val dangerRatio: Float,
        val nextBaselineRedRatio: Float,
        val hasMinimapStructure: Boolean = false
    )

    data class WeaponBarAnalysisResult(
        val activeSlot: FfWeaponSlot,
        val hasWeaponHud: Boolean
    )

    fun analyzeCenterRoi(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        previousLuma: ByteArray?,
        baselineRedRatio: Float,
        ignoreInnerRedDot: Boolean
    ): AnalysisResult {
        if (width <= 8 || height <= 8 || argbPixels.size < width * height) {
            return AnalysisResult(
                enemyLocked = false,
                suggestedMovement = FfTargetMovement.CENTER_STILL,
                detectedRange = FfEngagementRange.MID_35M,
                estimatedMeters = null,
                confidence = 0f,
                redRatio = 0f,
                cxBias = 0f,
                nextLuma = previousLuma ?: ByteArray(0),
                nextBaselineRedRatio = baselineRedRatio
            )
        }

        val cx = width / 2
        val cy = height / 2
        val innerHalfW = (width * 0.16f).roundToInt().coerceAtLeast(4)
        val innerHalfH = (height * 0.20f).roundToInt().coerceAtLeast(4)
        val upperMinY = (cy - (height * 0.42f).roundToInt()).coerceAtLeast(0)
        val upperMaxY = (cy + (height * 0.18f).roundToInt()).coerceAtMost(height - 1)
        val hasPrev = previousLuma != null && previousLuma.size == width * height
        val nextLuma = ByteArray(width * height)

        var innerRedCount = 0
        var innerTotal = 0
        var upperRedCount = 0
        var upperTotal = 0

        var leftWeight = 0f
        var centerWeight = 0f
        var rightWeight = 0f

        var activeMinY = height
        var activeMaxY = -1
        var activePixelHits = 0

        val leftBoundary = width * 0.37f
        val rightBoundary = width * 0.63f

        for (y in 0 until height) {
            val rowOffset = y * width
            val inInnerY = abs(y - cy) <= innerHalfH
            val inUpperZoneY = y in upperMinY..upperMaxY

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
                val inSelfCrosshairSpot = ignoreInnerRedDot && (dx * dx + dy * dy <= 10)
                val isAimRed = !inSelfCrosshairSpot && r >= 165 && (r - g) >= 58 && (r - b) >= 58

                if (inInnerY && abs(dx) <= innerHalfW && !inSelfCrosshairSpot) {
                    innerTotal++
                    if (isAimRed) innerRedCount++
                }
                if (inUpperZoneY && abs(dx) <= (width * 0.38f) && !inSelfCrosshairSpot) {
                    upperTotal++
                    if (isAimRed) upperRedCount++
                }

                val motionScore = if (hasPrev) {
                    val prev = previousLuma[idx].toInt() and 0xFF
                    val diff = abs(luma - prev)
                    if (diff > 20) (diff / 28f).coerceAtMost(3.0f) else 0f
                } else {
                    0f
                }

                val pixelEnergy = motionScore + if (isAimRed && inUpperZoneY) 2.8f else 0f
                if (pixelEnergy > 0f) {
                    when {
                        x < leftBoundary -> leftWeight += pixelEnergy
                        x > rightBoundary -> rightWeight += pixelEnergy
                        else -> centerWeight += pixelEnergy
                    }
                    if (!inSelfCrosshairSpot && abs(dx) <= (width * 0.36f) &&
                        (isAimRed || motionScore >= 1.15f)
                    ) {
                        activePixelHits++
                        if (y < activeMinY) activeMinY = y
                        if (y > activeMaxY) activeMaxY = y
                    }
                }
            }
        }

        val innerRedRatio = if (innerTotal > 0) innerRedCount.toFloat() / innerTotal.toFloat() else 0f
        val upperRedRatio = if (upperTotal > 0) upperRedCount.toFloat() / upperTotal.toFloat() else 0f
        val combinedRedRatio = (innerRedRatio * 0.72f) + (upperRedRatio * 0.28f)

        val deltaRed = (combinedRedRatio - baselineRedRatio).coerceAtLeast(0f)
        val enemyLocked = deltaRed >= 0.028f || innerRedRatio >= 0.048f || upperRedRatio >= 0.026f

        val nextBaseline = if (enemyLocked) {
            baselineRedRatio
        } else {
            ((baselineRedRatio * 0.90f) + (combinedRedRatio * 0.10f)).coerceIn(0f, 0.25f)
        }

        val totalEnergy = leftWeight + centerWeight + rightWeight
        val cxBias = if (totalEnergy >= 6f) {
            ((rightWeight - leftWeight) / totalEnergy).coerceIn(-1f, 1f)
        } else {
            0f
        }

        val movement = when {
            cxBias <= -0.14f -> FfTargetMovement.LEFT_RUN
            cxBias >= 0.14f -> FfTargetMovement.RIGHT_RUN
            else -> FfTargetMovement.CENTER_STILL
        }

        // Visual stadia range estimation from active target vertical span inside center combat ROI
        val (detectedRange, estimatedMeters) = if (enemyLocked && activeMaxY > activeMinY && activePixelHits >= 6) {
            val spanRatio = ((activeMaxY - activeMinY + 1).toFloat() / height.toFloat()).coerceIn(0.06f, 0.92f)
            estimateDistanceFromSpanRatio(spanRatio)
        } else if (enemyLocked) {
            FfEngagementRange.MID_35M to 35
        } else {
            FfEngagementRange.MID_35M to null
        }

        val redConfidence = (deltaRed / 0.075f).coerceIn(0f, 1f)
        val motionConfidence = (totalEnergy / 42f).coerceIn(0f, 1f)
        val confidence = ((redConfidence * 0.72f) + (motionConfidence * 0.28f)).coerceIn(0f, 1f)

        return AnalysisResult(
            enemyLocked = enemyLocked,
            suggestedMovement = movement,
            detectedRange = detectedRange,
            estimatedMeters = estimatedMeters,
            confidence = confidence,
            redRatio = combinedRedRatio,
            cxBias = cxBias,
            nextLuma = nextLuma,
            nextBaselineRedRatio = nextBaseline
        )
    }

    /**
     * Maps visual target cluster vertical span ratio inside the center combat crop to
     * approximate Free Fire engagement distance using pinhole stadia geometry.
     */
    fun estimateDistanceFromSpanRatio(spanRatio: Float): Pair<FfEngagementRange, Int> {
        val clamped = spanRatio.coerceIn(0.05f, 0.95f)
        val approxMeters = (6.8f / clamped).roundToInt().coerceIn(7, 105)
        val bracket = when {
            clamped >= 0.34f -> FfEngagementRange.CLOSE_10M
            clamped >= 0.145f -> FfEngagementRange.MID_35M
            else -> FfEngagementRange.LONG_80M
        }
        return bracket to approxMeters
    }

    /**
     * Detects Free Fire's unmistakable horizontal bottom-center HP bar (`HP 200/200`)
     * by looking for a crisp horizontal bright-white/green bar bounded by contrasting rows.
     */
    fun analyzeBottomHpBar(
        argbPixels: IntArray,
        width: Int,
        height: Int
    ): Boolean {
        if (width < 12 || height < 6 || argbPixels.size < width * height) return false
        var maxRowRatio = 0f
        var minRowRatio = 1f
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
                if (isWhiteBar || isGreenBar) {
                    brightCols++
                }
            }
            val ratio = brightCols.toFloat() / width.toFloat()
            if (ratio > maxRowRatio) maxRowRatio = ratio
            if (ratio < minRowRatio) minRowRatio = ratio
        }
        return maxRowRatio >= 0.28f && minRowRatio <= 0.22f
    }

    /**
     * Inspects Free Fire's top-right 3-slot weapon HUD (`[Slot 1 Primary] [Slot 2 Secondary] [Slot 3 Fist]`)
     * to identify both presence of in-match weapon HUD and whichever slot is actively highlighted.
     */
    fun analyzeWeaponSlotBar(
        argbPixels: IntArray,
        width: Int,
        height: Int
    ): WeaponBarAnalysisResult {
        if (width < 18 || height < 8 || argbPixels.size < width * height) {
            return WeaponBarAnalysisResult(FfWeaponSlot.UNKNOWN, false)
        }
        val t1End = width / 3
        val t2End = (width * 2) / 3
        var hits1 = 0
        var hits2 = 0
        var hits3 = 0

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val px = argbPixels[rowOffset + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF

                val isWhiteHighlight = r >= 215 && g >= 215 && b >= 215
                val isRedHighlight = r >= 175 && (r - g) >= 55 && (r - b) >= 55
                val isCyanOrGold = (b >= 185 && g >= 165 && r < 140) || (r >= 200 && g >= 155 && b < 100)
                if (isWhiteHighlight || isRedHighlight || isCyanOrGold) {
                    when {
                        x < t1End -> hits1++
                        x < t2End -> hits2++
                        else -> hits3++
                    }
                }
            }
        }

        val totalPixels = width * height
        val hasWeaponHud = (hits1 + hits2 + hits3) >= (totalPixels * 0.03f)
        val thirdPixels = (t1End * height).coerceAtLeast(1)
        val minSlotThreshold = (thirdPixels * 0.045f)

        val sorted = listOf(
            FfWeaponSlot.SLOT_1_PRIMARY to hits1,
            FfWeaponSlot.SLOT_2_SECONDARY to hits2,
            FfWeaponSlot.SLOT_3_MELEE to hits3
        ).sortedByDescending { it.second }

        val top = sorted[0]
        val second = sorted[1]
        val activeSlot = if (top.second >= minSlotThreshold && top.second >= second.second * 1.15f) {
            top.first
        } else {
            FfWeaponSlot.UNKNOWN
        }
        return WeaponBarAnalysisResult(activeSlot = activeSlot, hasWeaponHud = hasWeaponHud)
    }

    /**
     * Scans the top-left minimap crop for red/orange gunshot or footstep alert markers
     * across Front / Left / Right / Back quadrants (ignoring the player's own center blue/white arrow).
     */
    fun analyzeMinimapRadar(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        baselineRedRatio: Float
    ): MinimapRadarResult {
        if (width < 12 || height < 12 || argbPixels.size < width * height) {
            return MinimapRadarResult(FfRadarAlert.NONE, 0f, baselineRedRatio, false)
        }
        val cx = width / 2f
        val cy = height / 2f
        val centerIgnoreR2 = (minOf(width, height) * 0.12f).let { it * it }
        val selfArrowR2 = (minOf(width, height) * 0.18f).let { it * it }

        var redCount = 0
        var totalSampled = 0
        var frontScore = 0
        var leftScore = 0
        var rightScore = 0
        var backScore = 0
        var centerCyanHits = 0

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

                if (d2 <= selfArrowR2 && b >= 150 && (b - r) >= 25 && g >= 110) {
                    centerCyanHits++
                }
                if (d2 <= centerIgnoreR2) continue

                totalSampled++
                val isRadarRedOrOrange = r >= 175 && (r - b) >= 75 && (r - g) >= 34
                if (isRadarRedOrOrange) {
                    redCount++
                    if (abs(dx) > abs(dy)) {
                        if (dx < 0f) leftScore++ else rightScore++
                    } else {
                        if (dy <= 0f) frontScore++ else backScore++
                    }
                }
            }
        }

        val ratio = if (totalSampled > 0) redCount.toFloat() / totalSampled.toFloat() else 0f
        val delta = (ratio - baselineRedRatio).coerceAtLeast(0f)
        val hasAlert = (delta >= 0.015f || ratio >= 0.032f) && redCount >= 4

        val nextBaseline = if (hasAlert) {
            baselineRedRatio
        } else {
            ((baselineRedRatio * 0.90f) + (ratio * 0.10f)).coerceIn(0f, 0.20f)
        }

        val alert = if (!hasAlert) {
            FfRadarAlert.NONE
        } else {
            val maxScore = maxOf(frontScore, leftScore, rightScore, backScore)
            when (maxScore) {
                leftScore -> FfRadarAlert.LEFT
                rightScore -> FfRadarAlert.RIGHT
                backScore -> FfRadarAlert.BACK
                else -> FfRadarAlert.FRONT
            }
        }
        return MinimapRadarResult(
            alert = alert,
            dangerRatio = ratio,
            nextBaselineRedRatio = nextBaseline,
            hasMinimapStructure = centerCyanHits >= 2
        )
    }

    fun buildQteActionPrompt(
        enemyLocked: Boolean,
        movement: FfTargetMovement,
        playStyle: FfPlayStyle,
        inMatch: Boolean = true,
        activeWeaponSlot: FfWeaponSlot = FfWeaponSlot.UNKNOWN
    ): String {
        if (!inMatch) return "LOBBY • STANDBY"
        if (!enemyLocked) {
            return if (activeWeaponSlot == FfWeaponSlot.SLOT_3_MELEE) {
                "FIST • SPRINT"
            } else {
                "SCANNING AIM"
            }
        }
        if (activeWeaponSlot == FfWeaponSlot.SLOT_3_MELEE) {
            return "SWAP GUN / GLOO"
        }
        val dirArrow = when (movement) {
            FfTargetMovement.LEFT_RUN -> "↖"
            FfTargetMovement.RIGHT_RUN -> "↗"
            FfTargetMovement.CENTER_STILL -> "↑"
        }
        return when (playStyle) {
            FfPlayStyle.ONE_TAP -> "WHIP $dirArrow → GLOO"
            FfPlayStyle.SMG_RUSH -> "BURST $dirArrow NOW"
            FfPlayStyle.AR_SPRAY -> "3-TAP $dirArrow NOW"
            FfPlayStyle.SNIPER -> "FLICK $dirArrow → SWAP"
            FfPlayStyle.ALL_ROUNDER -> "DRAG $dirArrow NOW"
        }
    }
}
