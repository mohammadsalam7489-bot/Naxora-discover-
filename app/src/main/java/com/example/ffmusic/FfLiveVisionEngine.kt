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
    UNKNOWN("HUD"),
    SLOT_1_PRIMARY("GUN"),
    SLOT_2_SECONDARY("CQC"),
    SLOT_3_MELEE("FIST")
}

enum class FfWeaponClass(
    val shortLabel: String,
    val badgeIcon: String,
    val suggestedStyle: FfPlayStyle
) {
    UNKNOWN("HUD", "🔫", FfPlayStyle.ALL_ROUNDER),
    SHOTGUN_ONETAP("1-TAP", "💥", FfPlayStyle.ONE_TAP),
    SMG_RUSH("SMG", "⚡", FfPlayStyle.SMG_RUSH),
    AR_RIFLE("AR", "🎯", FfPlayStyle.AR_SPRAY),
    SNIPER_MR("AWM", "🔭", FfPlayStyle.SNIPER),
    MELEE_FIST("FIST", "✊", FfPlayStyle.ONE_TAP)
}

enum class FfHitFeedback(val label: String) {
    NONE(""),
    HEADSHOT_CONFIRMED("HEAD LOCK!"),
    BODY_CHEST_HIT("BODY HIT • DRAG ↑")
}

enum class FfRecoilCoachState(val label: String) {
    READY(""),
    BURST_FIRING("BURST"),
    RESET_NOW("↻ RESET RECOIL"),
    SWAP_GLOO("⚡ GLOO / SWAP")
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
    val weaponClass: FfWeaponClass = FfWeaponClass.UNKNOWN,
    val hitFeedback: FfHitFeedback = FfHitFeedback.NONE,
    val recoilState: FfRecoilCoachState = FfRecoilCoachState.READY,
    val damageDirection: FfRadarAlert = FfRadarAlert.NONE,
    val hpFraction: Float = 1.0f,
    val lowHpAlert: Boolean = false,
    val inBuyPhase: Boolean = false,
    val matchHeadHits: Int = 0,
    val matchBodyHits: Int = 0,
    val liveTuningHint: String? = null,
    val flankAlert: FfRadarAlert = FfRadarAlert.NONE,
    val isScopedIn: Boolean = false,
    val autoTuningAppliedStep: Int = 0,
    val autoFireAligned: Boolean = false,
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

    private val _lastMatchReport = MutableStateFlow<FfMatchReport?>(null)
    val lastMatchReport: StateFlow<FfMatchReport?> = _lastMatchReport.asStateFlow()

    private val _fireSnapEvent = MutableStateFlow<Pair<Long, String>?>(null)
    val fireSnapEvent: StateFlow<Pair<Long, String>?> = _fireSnapEvent.asStateFlow()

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

    fun emitFireSnapFeedback(message: String) {
        _fireSnapEvent.value = System.currentTimeMillis() to message
    }

    fun reset() {
        _state.value = FfLiveVisionState()
        _fireSnapEvent.value = null
    }
}

/**
 * Pure-Kotlin real-time visual analyzer for:
 * 1) In-Match vs Lobby & CS Buy-Phase verification (bottom-center HP bar + fill %, BUY cart & minimap arrow)
 * 2) Active Held Weapon classification from top-right equipped box (1-TAP / SMG / AR / FIST + ammo-flux firing)
 * 3) Center pure-crimson aim-reticle lock, Left/Right drift, 360° Damage-Arc & Head/Body hit-number flash
 * 4) Circular top-left minimap gunshot radar alerts (⬅/⬆/➡/⬇)
 * 5) Bottom-right circular Fire Button auto-locator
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
        val nextBaselineRedRatio: Float,
        val hitFeedback: FfHitFeedback = FfHitFeedback.NONE,
        val damageDirection: FfRadarAlert = FfRadarAlert.NONE
    )

    data class MinimapRadarResult(
        val alert: FfRadarAlert,
        val dangerRatio: Float,
        val nextBaselineRedRatio: Float,
        val hasMinimapStructure: Boolean = false
    )

    data class WeaponBarAnalysisResult(
        val activeSlot: FfWeaponSlot,
        val hasWeaponHud: Boolean,
        val weaponClass: FfWeaponClass = when (activeSlot) {
            FfWeaponSlot.SLOT_1_PRIMARY -> FfWeaponClass.AR_RIFLE
            FfWeaponSlot.SLOT_2_SECONDARY -> FfWeaponClass.SMG_RUSH
            FfWeaponSlot.SLOT_3_MELEE -> FfWeaponClass.MELEE_FIST
            FfWeaponSlot.UNKNOWN -> FfWeaponClass.UNKNOWN
        },
        val ammoChanged: Boolean = false,
        val nextAmmoMask: ByteArray = ByteArray(0)
    )

    data class HpBarStatus(
        val hasHpBar: Boolean,
        val hpFraction: Float
    )

    data class FireButtonDetectionResult(
        val found: Boolean,
        val xFraction: Float,
        val yFraction: Float,
        val recommendedSizePct: Int
    )

    data class FlankMotionResult(
        val flankAlert: FfRadarAlert,
        val leftMotionRatio: Float,
        val rightMotionRatio: Float,
        val centerMotionRatio: Float,
        val nextBandLuma: ByteArray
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
        val reticleHalfW = (width * 0.14f).roundToInt().coerceAtLeast(4)
        val reticleMinY = (cy - (height * 0.14f).roundToInt()).coerceAtLeast(0)
        val reticleMaxY = (cy + (height * 0.12f).roundToInt()).coerceAtMost(height - 1)
        val selfExclusionX = -(width * 0.04f)
        val selfExclusionY = height * 0.06f
        val hasPrev = previousLuma != null && previousLuma.size == width * height
        val nextLuma = ByteArray(width * height)

        var reticleRedCount = 0
        var reticleTotal = 0

        var leftWeight = 0f
        var centerWeight = 0f
        var rightWeight = 0f

        var redMinY = height
        var redMaxY = -1
        var redClusterHits = 0

        // 360° perimeter red damage-indicator counters (outer edges of center crop)
        var dmgLeft = 0
        var dmgRight = 0
        var dmgFront = 0
        var dmgBack = 0
        val outerX = width * 0.30f
        val outerY = height * 0.30f

        // Upper hit-number popup zone strictly above aim reticle so red crosshair lock never mimics headshot digits
        var headNumberHits = 0
        var bodyWhiteEdgeHits = 0
        var bodyWhiteRawCount = 0
        val hitMinY = (cy - (height * 0.42f).roundToInt()).coerceAtLeast(1)
        val hitMaxY = (cy - (height * 0.13f).roundToInt()).coerceAtLeast(hitMinY)
        val hitHalfW = (width * 0.28f).roundToInt().coerceAtLeast(4)

        val leftBoundary = width * 0.40f
        val rightBoundary = width * 0.60f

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

                // Exclude player's own character/backpack/fiery wings in bottom-left quadrant below crosshair
                val isSelfCharacterZone = dx < selfExclusionX && dy > selfExclusionY
                val inSelfCrosshairDot = ignoreInnerRedDot && (dx * dx + dy * dy <= 6)

                // Strictly pure crimson red (rejects fiery orange wings, yellow/gold BOOYAH & CS banners)
                val isCrimsonAimRed = !isSelfCharacterZone &&
                    !inSelfCrosshairDot &&
                    r >= 180 &&
                    g <= 98 &&
                    b <= 98 &&
                    (r - g) >= 88 &&
                    (r - b) >= 88

                if (inReticleY && abs(dx) <= reticleHalfW && !isSelfCharacterZone && !inSelfCrosshairDot) {
                    reticleTotal++
                    if (isCrimsonAimRed) {
                        reticleRedCount++
                    }
                }

                if (isCrimsonAimRed && !isSelfCharacterZone) {
                    redClusterHits++
                    if (y < redMinY) redMinY = y
                    if (y > redMaxY) redMaxY = y
                }

                // 360° off-screen damage crescent check along outer ring (intense bright crimson)
                if (!isSelfCharacterZone && (abs(dx) >= outerX || abs(dy) >= outerY)) {
                    val isIntenseDamageRed = r >= 205 && g <= 75 && b <= 75 && (r - g) >= 120 && (r - b) >= 120
                    if (isIntenseDamageRed) {
                        if (abs(dx) >= abs(dy)) {
                            if (dx < 0) dmgLeft++ else dmgRight++
                        } else {
                            if (dy < 0) dmgFront++ else dmgBack++
                        }
                    }
                }

                // Crisp hit-damage popup detector above center crosshair
                if (inHitY && abs(dx) <= hitHalfW && !inSelfCrosshairDot) {
                    val isBrightHeadNum = r >= 218 && g <= 68 && b <= 68 && (r - g) >= 132 && (r - b) >= 132
                    if (isBrightHeadNum) {
                        headNumberHits++
                    } else if (r >= 234 && g >= 234 && b >= 234) {
                        bodyWhiteRawCount++
                        // Check left/top neighbor contrast so flat white walls/clouds are NEVER counted as body hits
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

                // Target directional bias only from upper/center combat corridor, strictly excluding own wings/character
                if (!isSelfCharacterZone && !inSelfCrosshairDot && abs(dx) <= (width * 0.28f) && dy <= (height * 0.16f)) {
                    val motionScore = if (hasPrev && isCrimsonAimRed) {
                        val prev = previousLuma[idx].toInt() and 0xFF
                        val diff = abs(luma - prev)
                        if (diff > 18) 1.5f else 0f
                    } else {
                        0f
                    }
                    val pixelEnergy = motionScore + if (isCrimsonAimRed) 3.0f else 0f
                    if (pixelEnergy > 0f) {
                        when {
                            x < leftBoundary -> leftWeight += pixelEnergy
                            x > rightBoundary -> rightWeight += pixelEnergy
                            else -> centerWeight += pixelEnergy
                        }
                    }
                }
            }
        }

        val reticleRedRatio = if (reticleTotal > 0) reticleRedCount.toFloat() / reticleTotal.toFloat() else 0f
        val deltaRed = (reticleRedRatio - baselineRedRatio).coerceAtLeast(0f)
        val minReticleHits = if (width < 80) 5 else 6
        val enemyLocked = reticleRedCount >= minReticleHits && (deltaRed >= 0.032f || reticleRedRatio >= 0.055f)

        val nextBaseline = if (enemyLocked) {
            baselineRedRatio
        } else {
            ((baselineRedRatio * 0.90f) + (reticleRedRatio * 0.10f)).coerceIn(0f, 0.20f)
        }

        val totalEnergy = leftWeight + centerWeight + rightWeight
        val cxBias = if (totalEnergy >= 9f) {
            ((rightWeight - leftWeight) / totalEnergy).coerceIn(-1f, 1f)
        } else {
            0f
        }

        val movement = when {
            cxBias <= -0.18f -> FfTargetMovement.LEFT_RUN
            cxBias >= 0.18f -> FfTargetMovement.RIGHT_RUN
            else -> FfTargetMovement.CENTER_STILL
        }

        val crimsonSpanPx = if (redMaxY >= redMinY) (redMaxY - redMinY + 1) else 0
        val (detectedRange, estimatedMeters) = if (enemyLocked && crimsonSpanPx >= 4 && redClusterHits >= 12) {
            val spanRatio = (crimsonSpanPx.toFloat() / height.toFloat()).coerceIn(0.08f, 0.85f)
            estimateDistanceFromSpanRatio(spanRatio)
        } else {
            FfEngagementRange.MID_35M to null
        }

        val maxDmg = maxOf(dmgLeft, dmgRight, dmgFront, dmgBack)
        val damageDirection = when {
            maxDmg < 6 -> FfRadarAlert.NONE
            maxDmg == dmgLeft -> FfRadarAlert.LEFT
            maxDmg == dmgRight -> FfRadarAlert.RIGHT
            maxDmg == dmgBack -> FfRadarAlert.BACK
            else -> FfRadarAlert.FRONT
        }

        val hitZoneArea = ((hitMaxY - hitMinY + 1) * (hitHalfW * 2 + 1)).coerceAtLeast(1)
        val bodyWhiteRatio = bodyWhiteRawCount.toFloat() / hitZoneArea.toFloat()
        val hitFeedback = when {
            enemyLocked && headNumberHits >= 5 -> FfHitFeedback.HEADSHOT_CONFIRMED
            enemyLocked && bodyWhiteEdgeHits >= 4 && bodyWhiteRatio <= 0.35f -> FfHitFeedback.BODY_CHEST_HIT
            else -> FfHitFeedback.NONE
        }

        val redConfidence = (deltaRed / 0.085f).coerceIn(0f, 1f)
        val clusterConfidence = (redClusterHits / 35f).coerceIn(0f, 1f)
        val confidence = ((redConfidence * 0.72f) + (clusterConfidence * 0.28f)).coerceIn(0f, 1f)

        return AnalysisResult(
            enemyLocked = enemyLocked,
            suggestedMovement = movement,
            detectedRange = detectedRange,
            estimatedMeters = estimatedMeters,
            confidence = confidence,
            redRatio = reticleRedRatio,
            cxBias = cxBias,
            nextLuma = nextLuma,
            nextBaselineRedRatio = nextBaseline,
            hitFeedback = hitFeedback,
            damageDirection = damageDirection
        )
    }

    /**
     * Maps visual crimson target cluster vertical span ratio inside the center combat crop to
     * approximate Free Fire engagement distance using pinhole stadia geometry.
     */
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

    /**
     * Detects Free Fire's horizontal bottom-center HP bar (`HP 200/200`) and estimates remaining HP fill.
     */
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
                if (isWhiteBar || isGreenBar) {
                    brightCols++
                }
            }
            val ratio = brightCols.toFloat() / width.toFloat()
            rowRatios[y] = ratio
            if (ratio > maxRowRatio) maxRowRatio = ratio
            if (ratio < minRowRatio) minRowRatio = ratio
        }
        val sortedRatios = rowRatios.copyOf().apply { sort() }
        val medianRowRatio = sortedRatios[height / 2]
        // Allows crisp horizontal HP bar even over bright Training Ground asphalt/lane markings
        val hasBar = maxRowRatio >= 0.22f &&
            (minRowRatio <= 0.24f || (maxRowRatio - medianRowRatio) >= 0.14f)
        val hpFraction = if (hasBar) (maxRowRatio / 0.56f).coerceIn(0.08f, 1.0f) else 1.0f
        return HpBarStatus(hasHpBar = hasBar, hpFraction = hpFraction)
    }

    fun analyzeBottomHpBar(
        argbPixels: IntArray,
        width: Int,
        height: Int
    ): Boolean = analyzeBottomHpBarStatus(argbPixels, width, height).hasHpBar

    /**
     * Inspects Clash Squad BUY cart / freeze-wall zone (`x: 56%..67% W, y: 47%..65% H`).
     * Requires crisp ring/cart contrast (rejects solid bright white smoke/sky).
     */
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

    /**
     * Inspects Free Fire's TOP-RIGHT active equipped weapon banner (`x: 80%..99% W, y: 2%..13% H`):
     * - Classifies FIST/Melee vs 1-TAP Shotgun vs SMG vs AR Rifle
     * - Tracks live ammo-digit pixel flux so Recoil Coach detects real bursts
     */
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

    /**
     * Locates Free Fire's circular white Fire Button inside a bottom-right screen crop
     * (`cropX0..cropX0+width`, `cropY0..cropY0+height` mapped back to normalized `0..1` screen coordinates).
     */
    fun autoLocateFireButtonNormalized(
        argbPixels: IntArray,
        cropW: Int,
        cropH: Int,
        cropStartXFrac: Float,
        cropStartYFrac: Float,
        cropWFrac: Float,
        cropHFrac: Float
    ): FireButtonDetectionResult {
        if (cropW < 24 || cropH < 24 || argbPixels.size < cropW * cropH) {
            return FireButtonDetectionResult(false, 0.84f, 0.74f, 50)
        }
        val binary = BooleanArray(cropW * cropH)
        for (i in 0 until cropW * cropH) {
            val px = argbPixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            binary[i] = r >= 152 && g >= 152 && b >= 152
        }

        // Slide a ring+core template to find the circular bullet button center
        val step = 2
        val minR = (minOf(cropW, cropH) * 0.14f).roundToInt().coerceAtLeast(5)
        val maxR = (minOf(cropW, cropH) * 0.28f).roundToInt().coerceAtLeast(minR + 2)
        var bestScore = -1f
        var bestCx = cropW / 2
        var bestCy = cropH / 2
        var bestR = (minR + maxR) / 2

        for (r in minR..maxR) {
            val rOuter2 = (r * 1.15f).let { it * it }
            val rInner2 = (r * 0.80f).let { it * it }
            val coreR2 = (r * 0.50f).let { it * it }
            val haloMaxR2 = (r * 1.42f).let { it * it }
            for (cy in r until (cropH - r) step step) {
                for (cx in r until (cropW - r) step step) {
                    var ringHits = 0
                    var ringTotal = 0
                    var coreHits = 0
                    var haloHits = 0
                    var haloTotal = 0
                    val bound = (r * 1.3f).roundToInt().coerceAtMost(minOf(cx, cy, cropW - 1 - cx, cropH - 1 - cy))
                    for (dy in -bound..bound step 2) {
                        val yy = (cy + dy) * cropW
                        for (dx in -bound..bound step 2) {
                            val d2 = (dx * dx + dy * dy).toFloat()
                            val hit = binary[yy + cx + dx]
                            if (d2 in rInner2..rOuter2) {
                                ringTotal++
                                if (hit) ringHits++
                            } else if (d2 <= coreR2 && hit) {
                                coreHits++
                            } else if (d2 > rOuter2 && d2 <= haloMaxR2) {
                                haloTotal++
                                if (hit) haloHits++
                            }
                        }
                    }
                    if (ringTotal >= 6) {
                        val ringRatio = ringHits.toFloat() / ringTotal.toFloat()
                        val haloRatio = if (haloTotal > 0) haloHits.toFloat() / haloTotal.toFloat() else 0f
                        val score = ringRatio * 2.0f + (coreHits / (ringTotal.toFloat() + 1f)) - haloRatio * 1.2f
                        if (ringRatio >= 0.21f && haloRatio <= 0.62f && score > bestScore) {
                            bestScore = score
                            bestCx = cx
                            bestCy = cy
                            bestR = r
                        }
                    }
                }
            }
        }

        if (bestScore < 0.48f) {
            return FireButtonDetectionResult(false, 0.84f, 0.74f, 50)
        }
        val normX = (cropStartXFrac + (bestCx.toFloat() / cropW.toFloat()) * cropWFrac).coerceIn(0.55f, 0.94f)
        val normY = (cropStartYFrac + (bestCy.toFloat() / cropH.toFloat()) * cropHFrac).coerceIn(0.42f, 0.90f)
        val radiusRatioToCrop = bestR.toFloat() / minOf(cropW, cropH).toFloat()
        val estPct = (radiusRatioToCrop * 245f).roundToInt().coerceIn(38, 70)
        return FireButtonDetectionResult(
            found = true,
            xFraction = normX,
            yFraction = normY,
            recommendedSizePct = estPct
        )
    }

    /**
     * Inspects a horizontal 3-slot strip `[Slot 1] [Slot 2] [Slot 3]` for slot highlight cues
     * (retained for legacy strip diagnostics & unit tests).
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
     * Scans inside the circular top-left minimap crop for pure-crimson gunshot/footstep pings
     * across Front / Left / Right / Back quadrants (ignoring center self-marker & yellow/orange map details).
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
        val minDim = minOf(width, height)
        val centerIgnoreR2 = (minDim * 0.21f).let { it * it }
        val outerCircleR2 = (minDim * 0.45f).let { it * it }
        // Expanded so Training Ground's corner rectangular radar arrow still registers as minimap structure
        val selfArrowR2 = (minDim * 0.36f).let { it * it }

        var redCount = 0
        var totalSampled = 0
        var frontScore = 0
        var leftScore = 0
        var rightScore = 0
        var backScore = 0
        var centerSelfMarkerHits = 0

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
                if (d2 <= centerIgnoreR2 || d2 >= outerCircleR2) continue

                totalSampled++
                // Strictly pure crimson radar ping (rejects brownish-red roofs, yellow/orange teammates & snow/terrain accents)
                val isRadarCrimson = r >= 205 && g <= 80 && b <= 80 && (r - b) >= 115 && (r - g) >= 115
                if (isRadarCrimson) {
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
        val minRedCount = if (width < 60) 9 else 13
        val hasAlert = (delta >= 0.026f || ratio >= 0.055f) && redCount >= minRedCount

        val nextBaseline = if (hasAlert) {
            baselineRedRatio
        } else {
            ((baselineRedRatio * 0.90f) + (ratio * 0.10f)).coerceIn(0f, 0.20f)
        }

        val alert = if (!hasAlert) {
            FfRadarAlert.NONE
        } else {
            val maxScore = maxOf(frontScore, leftScore, rightScore, backScore)
            when {
                maxScore < 3 -> FfRadarAlert.NONE
                maxScore == leftScore -> FfRadarAlert.LEFT
                maxScore == rightScore -> FfRadarAlert.RIGHT
                maxScore == backScore -> FfRadarAlert.BACK
                else -> FfRadarAlert.FRONT
            }
        }
        return MinimapRadarResult(
            alert = alert,
            dangerRatio = ratio,
            nextBaselineRedRatio = nextBaseline,
            hasMinimapStructure = centerSelfMarkerHits >= 2
        )
    }

    fun buildQteActionPrompt(
        enemyLocked: Boolean,
        movement: FfTargetMovement,
        playStyle: FfPlayStyle,
        inMatch: Boolean = true,
        activeWeaponSlot: FfWeaponSlot = FfWeaponSlot.UNKNOWN,
        recoilState: FfRecoilCoachState = FfRecoilCoachState.READY
    ): String {
        if (!inMatch) return "LOBBY • STANDBY"
        if (recoilState == FfRecoilCoachState.RESET_NOW) {
            return "↻ RESET RECOIL"
        }
        if (recoilState == FfRecoilCoachState.SWAP_GLOO) {
            return "⚡ GLOO / SWAP"
        }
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

    /**
     * "Sixth Sense" Peripheral Flank Motion Detector:
     * Inspects a mid-screen horizontal combat panorama band (`y: 26%..66% H, x: 0%..100% W`).
     * Compares left/right peripheral motion against center camera motion so camera panning does NOT
     * false-trigger; only localized lateral movement on one flank while camera is steady fires LEFT/RIGHT.
     */
    fun analyzeFlankMotion(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        previousBandLuma: ByteArray?
    ): FlankMotionResult {
        if (width < 48 || height < 12 || argbPixels.size < width * height) {
            return FlankMotionResult(
                flankAlert = FfRadarAlert.NONE,
                leftMotionRatio = 0f,
                rightMotionRatio = 0f,
                centerMotionRatio = 0f,
                nextBandLuma = previousBandLuma ?: ByteArray(0)
            )
        }
        val nextLuma = ByteArray(width * height)
        val hasPrev = previousBandLuma != null && previousBandLuma.size == width * height

        val leftMinX = (width * 0.05f).roundToInt()
        val leftMaxX = (width * 0.22f).roundToInt()
        val centerMinX = (width * 0.36f).roundToInt()
        val centerMaxX = (width * 0.64f).roundToInt()
        val rightMinX = (width * 0.78f).roundToInt()
        val rightMaxX = (width * 0.95f).roundToInt().coerceAtMost(width - 1)
        val selfCutY = (height * 0.56f).roundToInt()
        val selfCutX = (width * 0.48f).roundToInt()

        var leftMoving = 0
        var leftTotal = 0
        var centerMoving = 0
        var centerTotal = 0
        var rightMoving = 0
        var rightTotal = 0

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
                val diff = abs(luma - (previousBandLuma!![idx].toInt() and 0xFF))
                val isMoving = diff >= 24

                when {
                    x in leftMinX..leftMaxX -> {
                        leftTotal++
                        if (isMoving) leftMoving++
                    }
                    x in centerMinX..centerMaxX && !(y >= selfCutY && x <= selfCutX) -> {
                        centerTotal++
                        if (isMoving) centerMoving++
                    }
                    x in rightMinX..rightMaxX -> {
                        rightTotal++
                        if (isMoving) rightMoving++
                    }
                }
            }
        }

        if (!hasPrev) {
            return FlankMotionResult(
                flankAlert = FfRadarAlert.NONE,
                leftMotionRatio = 0f,
                rightMotionRatio = 0f,
                centerMotionRatio = 0f,
                nextBandLuma = nextLuma
            )
        }

        val leftRatio = if (leftTotal > 0) leftMoving.toFloat() / leftTotal.toFloat() else 0f
        val centerRatio = if (centerTotal > 0) centerMoving.toFloat() / centerTotal.toFloat() else 0f
        val rightRatio = if (rightTotal > 0) rightMoving.toFloat() / rightTotal.toFloat() else 0f

        val cameraSteady = centerRatio <= 0.16f
        val alert = if (!cameraSteady) {
            FfRadarAlert.NONE
        } else {
            val leftDominant = leftRatio >= 0.16f &&
                leftRatio >= rightRatio * 1.45f &&
                leftRatio >= centerRatio + 0.09f
            val rightDominant = rightRatio >= 0.16f &&
                rightRatio >= leftRatio * 1.45f &&
                rightRatio >= centerRatio + 0.09f
            when {
                leftDominant -> FfRadarAlert.LEFT
                rightDominant -> FfRadarAlert.RIGHT
                else -> FfRadarAlert.NONE
            }
        }

        return FlankMotionResult(
            flankAlert = alert,
            leftMotionRatio = leftRatio,
            rightMotionRatio = rightRatio,
            centerMotionRatio = centerRatio,
            nextBandLuma = nextLuma
        )
    }

    /**
     * Detects active Free Fire ADS Scope-In (2x / 4x / Sniper zoom frame) inside the center ROI
     * by checking either dark outer sniper vignette corners OR symmetric dark reticle cross-axes.
     */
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

        // 1. Check Sniper / Dark Circular Scope Vignette in outer corners vs center bore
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

        // 2. Check crisp 2x / 4x / Sniper cross-axis reticle lines across cy and cx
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
            if (axisL <= 78 && (avgBg - axisL) >= 24f) {
                hCrossHits++
            }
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
            if (axisL <= 78 && (avgBg - axisL) >= 24f) {
                vCrossHits++
            }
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
        enemyLocked: Boolean,
        ammoChanged: Boolean,
        damageDirection: FfRadarAlert,
        hasHpBar: Boolean,
        hpFraction: Float
    ): Boolean {
        if (!inMatch || !buyButtonDetected) return false
        if (enemyLocked || ammoChanged || damageDirection != FfRadarAlert.NONE) return false
        // Reject mid-fight / Training Ground STORE cart popup when player is injured
        if (hasHpBar && hpFraction < 0.85f) return false
        return true
    }
}
