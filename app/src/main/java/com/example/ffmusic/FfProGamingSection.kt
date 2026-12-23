package com.example.ffmusic

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.UnverifiedAmber
import com.example.ui.theme.VerifiedGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private enum class FfReflexPhase {
    IDLE,
    ARMED_WAIT,
    GO_GREEN,
    RESULT
}

@Composable
fun FfSensitivityAnalyzerCard(
    prefs: FfPreferencesState,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val hardwareMetrics = remember(context) {
        FfHardwareInspector.readHardwareMetrics(context)
    }

    var selectedPlayStyle by remember(prefs.selectedPlayStyle) { mutableStateOf(prefs.selectedPlayStyle) }
    var selectedClawMode by remember(prefs.selectedClawMode) { mutableStateOf(prefs.selectedClawMode) }
    var selectedRange by remember(prefs.activeRange) { mutableStateOf(prefs.activeRange) }
    var selectedMovement by remember(prefs.targetMovement) { mutableStateOf(prefs.targetMovement) }
    var selectedTuningLevel by remember(prefs.matchTuningLevel) { mutableStateOf(prefs.matchTuningLevel) }
    var selectedFireBtnPct by remember(prefs.customFireButtonPct) { mutableStateOf(prefs.customFireButtonPct) }
    var matchFeedbackNote by remember { mutableStateOf<String?>(null) }

    val calibratedSwipes = remember { mutableStateListOf<FfSwipeSample>() }
    val recordedTrails = remember { mutableStateListOf<List<Offset>>() }
    var liveStrokePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var lastEvaluation by remember { mutableStateOf<FfDragEvaluation?>(null) }

    var reflexPhase by remember { mutableStateOf(FfReflexPhase.IDLE) }
    var greenAtMs by remember { mutableStateOf(0L) }
    var reflexResultText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reflexPhase) {
        if (reflexPhase == FfReflexPhase.ARMED_WAIT) {
            delay(Random.nextLong(1200L, 2600L))
            greenAtMs = System.currentTimeMillis()
            reflexPhase = FfReflexPhase.GO_GREEN
        }
    }

    val savedStoredProfile = remember(prefs.savedSensitivityJson) {
        FfSensitivityCalculator.deserializeProfile(prefs.savedSensitivityJson)
    }
    val liveMatchReport by FfLiveVisionBus.lastMatchReport.collectAsStateWithLifecycle()
    val storedMatchReport = remember(prefs.lastMatchReportJson) {
        FfMatchReportAdvisor.deserializeReport(prefs.lastMatchReportJson)
    }
    val displayMatchReport = remember(liveMatchReport, storedMatchReport) {
        when {
            liveMatchReport != null && storedMatchReport != null ->
                if (storedMatchReport.timestampMs >= liveMatchReport!!.timestampMs && storedMatchReport.applied) {
                    storedMatchReport
                } else if (liveMatchReport!!.timestampMs >= storedMatchReport.timestampMs) {
                    liveMatchReport
                } else {
                    storedMatchReport
                }
            else -> liveMatchReport ?: storedMatchReport
        }
    }

    val computedProfile = remember(
        hardwareMetrics,
        calibratedSwipes.size,
        selectedPlayStyle,
        selectedClawMode,
        selectedRange,
        selectedTuningLevel,
        selectedFireBtnPct
    ) {
        FfSensitivityCalculator.calculateProfile(
            metrics = hardwareMetrics,
            swipes = calibratedSwipes.toList(),
            playStyle = selectedPlayStyle,
            clawMode = selectedClawMode,
            activeRange = selectedRange,
            matchTuningLevel = selectedTuningLevel,
            customFireButtonPct = selectedFireBtnPct
        )
    }

    val activeProfile = if (calibratedSwipes.isEmpty() &&
        savedStoredProfile != null &&
        savedStoredProfile.playStyle == selectedPlayStyle &&
        savedStoredProfile.clawMode == selectedClawMode &&
        selectedTuningLevel == prefs.matchTuningLevel &&
        selectedFireBtnPct == prefs.customFireButtonPct
    ) {
        savedStoredProfile
    } else {
        computedProfile
    }

    val matchDragScale = FfSensitivityCalculator.computeMatchDragScale(selectedTuningLevel)
    val liveCloseBallistics = remember(activeProfile, hardwareMetrics, selectedPlayStyle, matchDragScale) {
        FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = activeProfile.general,
            redDotSensitivity = activeProfile.redDot,
            playStyle = selectedPlayStyle,
            metrics = hardwareMetrics,
            range = FfEngagementRange.CLOSE_10M,
            matchDragMultiplier = matchDragScale
        )
    }
    val liveMidBallistics = remember(activeProfile, hardwareMetrics, selectedPlayStyle, matchDragScale) {
        FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = activeProfile.general,
            redDotSensitivity = activeProfile.redDot,
            playStyle = selectedPlayStyle,
            metrics = hardwareMetrics,
            range = FfEngagementRange.MID_35M,
            matchDragMultiplier = matchDragScale
        )
    }
    val liveLongBallistics = remember(activeProfile, hardwareMetrics, selectedPlayStyle, matchDragScale) {
        FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = activeProfile.general,
            redDotSensitivity = activeProfile.redDot,
            playStyle = selectedPlayStyle,
            metrics = hardwareMetrics,
            range = FfEngagementRange.LONG_80M,
            matchDragMultiplier = matchDragScale
        )
    }

    val activeBallistics = when (selectedRange) {
        FfEngagementRange.CLOSE_10M -> liveCloseBallistics
        FfEngagementRange.MID_35M -> liveMidBallistics
        FfEngagementRange.LONG_80M -> liveLongBallistics
    }
    val activeLeadDeg = remember(selectedRange, selectedMovement, selectedPlayStyle) {
        FfSensitivityCalculator.computeDirectionalDragLeadDeg(
            range = selectedRange,
            movement = selectedMovement,
            playStyle = selectedPlayStyle
        )
    }

    val currentPhase by rememberUpdatedState(reflexPhase)
    val currentGreenAtMs by rememberUpdatedState(greenAtMs)
    val currentRange by rememberUpdatedState(selectedRange)
    val currentMovement by rememberUpdatedState(selectedMovement)
    val currentTuning by rememberUpdatedState(selectedTuningLevel)
    val currentFireBtnPct by rememberUpdatedState(selectedFireBtnPct)
    val currentBallistics by rememberUpdatedState(activeBallistics)

    LaunchedEffect(Unit) {
        if (prefs.savedSensitivityJson.isBlank()) {
            FfMusicPreferencesStore.saveSensitivityProfile(context, computedProfile)
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MidnightSurfaceElevated,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(
                    ElectricCyan.copy(alpha = 0.65f),
                    SoftViolet.copy(alpha = 0.55f),
                    VerifiedGreen.copy(alpha = 0.55f)
                )
            )
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("ff_sensitivity_analyzer_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Confidence Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = ElectricCyan.copy(alpha = 0.16f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pro Sensitivity & Drag Lab",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Black),
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = "Real Hz + DPI + RAM + Thumb Drag Speed Math",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val confColor = if (activeProfile.confidencePct >= 93) VerifiedGreen else ChampagneGold
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = confColor.copy(alpha = 0.16f),
                    border = BorderStroke(0.8.dp, confColor.copy(alpha = 0.65f))
                ) {
                    Text(
                        text = "${activeProfile.confidencePct}% FIT",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 10.sp
                        ),
                        color = confColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Real Scanned Hardware Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HardwareStatPill("Refresh", "${hardwareMetrics.refreshRateHz.roundToInt()}Hz", ElectricCyan)
                HardwareStatPill(
                    "Display",
                    "${hardwareMetrics.densityDpi} DPI • ${"%.1f".format(hardwareMetrics.diagonalInches)}\"",
                    SoftViolet
                )
                HardwareStatPill(
                    "Memory",
                    "${"%.1f".format(hardwareMetrics.totalRamGb)}GB • ${hardwareMetrics.cpuCores}C",
                    VerifiedGreen
                )
                HardwareStatPill("Touch Slop", "${hardwareMetrics.touchSlopPx}px", ChampagneGold)
            }

            // Weapon / Playstyle Chips
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Gun & Playstyle",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FfPlayStyle.entries.forEach { style ->
                        val selected = selectedPlayStyle == style
                        FilterChip(
                            selected = selected,
                                onClick = {
                                    selectedPlayStyle = style
                                    scope.launch {
                                        val updated = FfSensitivityCalculator.calculateProfile(
                                            metrics = hardwareMetrics,
                                            swipes = calibratedSwipes.toList(),
                                            playStyle = style,
                                            clawMode = selectedClawMode,
                                            activeRange = selectedRange,
                                            matchTuningLevel = selectedTuningLevel,
                                            customFireButtonPct = selectedFireBtnPct
                                        )
                                        FfMusicPreferencesStore.saveSensitivityProfile(context, updated)
                                    }
                                },
                                label = { Text(style.label, fontSize = 11.sp, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                                    selectedLabelColor = ElectricCyan,
                                    containerColor = MidnightSurface,
                                    labelColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("ff_playstyle_${style.id}")
                            )
                        }
                    }

                    // Selected Weapon Cadence & Movement Speed Insight
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MidnightSurface,
                        border = BorderStroke(0.75.dp, ElectricCyan.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = ElectricCyan.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "${selectedPlayStyle.cadenceCue} • ${"%.2f".format(selectedPlayStyle.dragSpeedMultiplier)}×",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 9.5.sp
                                    ),
                                    color = ElectricCyan,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                text = selectedPlayStyle.weaponMovementTip,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Finger Grip Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FfClawMode.entries.forEach { claw ->
                        val selected = selectedClawMode == claw
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedClawMode = claw
                                scope.launch {
                                    val updated = FfSensitivityCalculator.calculateProfile(
                                        metrics = hardwareMetrics,
                                        swipes = calibratedSwipes.toList(),
                                        playStyle = selectedPlayStyle,
                                        clawMode = claw,
                                        activeRange = selectedRange,
                                        matchTuningLevel = selectedTuningLevel,
                                        customFireButtonPct = selectedFireBtnPct
                                    )
                                    FfMusicPreferencesStore.saveSensitivityProfile(context, updated)
                                }
                            },
                            label = { Text(claw.label, fontSize = 11.sp, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SoftViolet.copy(alpha = 0.2f),
                                selectedLabelColor = SoftViolet,
                                containerColor = MidnightSurface,
                                labelColor = TextSecondary
                            ),
                            modifier = Modifier.testTag("ff_claw_${claw.id}")
                        )
                    }
                }

                // Engagement Range Selector Chips (10m Close / 35m Mid / 80m Long)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Enemy Distance Target (Math Drag Length)",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FfEngagementRange.entries.forEach { range ->
                            val selected = selectedRange == range
                            val rangeAccent = when (range) {
                                FfEngagementRange.CLOSE_10M -> ElectricCyan
                                FfEngagementRange.MID_35M -> VerifiedGreen
                                FfEngagementRange.LONG_80M -> ChampagneGold
                            }
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedRange = range
                                    scope.launch {
                                        FfMusicPreferencesStore.setActiveRange(context, range)
                                        val updated = FfSensitivityCalculator.calculateProfile(
                                            metrics = hardwareMetrics,
                                            swipes = calibratedSwipes.toList(),
                                            playStyle = selectedPlayStyle,
                                            clawMode = selectedClawMode,
                                            activeRange = range,
                                            matchTuningLevel = selectedTuningLevel,
                                            customFireButtonPct = selectedFireBtnPct
                                        )
                                        FfMusicPreferencesStore.saveSensitivityProfile(context, updated)
                                    }
                                },
                                label = { Text(range.displayLabel, fontSize = 11.sp, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = rangeAccent.copy(alpha = 0.2f),
                                    selectedLabelColor = rangeAccent,
                                    containerColor = MidnightSurface,
                                    labelColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("ff_range_${range.id}")
                            )
                        }
                    }
                }

                // Enemy Movement Target (Straight ↑ vs Rotation J-Hook Left ↖ / Right ↗)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Enemy Running Direction (Rotation J-Hook)",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FfTargetMovement.entries.forEach { movement ->
                            val selected = selectedMovement == movement
                            val dirAccent = if (movement == FfTargetMovement.CENTER_STILL) ElectricCyan else ChampagneGold
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedMovement = movement
                                    scope.launch {
                                        FfMusicPreferencesStore.setTargetMovement(context, movement)
                                    }
                                },
                                label = { Text(movement.displayLabel, fontSize = 11.sp, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = dirAccent.copy(alpha = 0.22f),
                                    selectedLabelColor = dirAccent,
                                    containerColor = MidnightSurface,
                                    labelColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("ff_movement_${movement.id}")
                            )
                        }
                    }
                }

                // Interactive 3-Swipe Thumb Drag & Reflex Reaction Arena
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Gesture,
                                contentDescription = null,
                                tint = VerifiedGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Drag & Reflex Lab (${calibratedSwipes.size}/3)",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            onClick = {
                                if (reflexPhase == FfReflexPhase.ARMED_WAIT || reflexPhase == FfReflexPhase.GO_GREEN) {
                                    reflexPhase = FfReflexPhase.IDLE
                                    reflexResultText = null
                                } else {
                                    reflexResultText = null
                                    reflexPhase = FfReflexPhase.ARMED_WAIT
                                }
                            },
                            shape = RoundedCornerShape(99.dp),
                            color = if (reflexPhase == FfReflexPhase.ARMED_WAIT || reflexPhase == FfReflexPhase.GO_GREEN) {
                                VerifiedGreen.copy(alpha = 0.2f)
                            } else {
                                ElectricCyan.copy(alpha = 0.14f)
                            },
                            border = BorderStroke(
                                0.8.dp,
                                if (reflexPhase == FfReflexPhase.GO_GREEN) VerifiedGreen else ElectricCyan.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("ff_reflex_drill_btn")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = "Start Reflex Drill",
                                    tint = if (reflexPhase == FfReflexPhase.GO_GREEN) VerifiedGreen else ElectricCyan,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (reflexPhase == FfReflexPhase.ARMED_WAIT || reflexPhase == FfReflexPhase.GO_GREEN) "Cancel" else "Reflex Drill",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                            }
                        }
                        if (calibratedSwipes.isNotEmpty()) {
                            Surface(
                                onClick = {
                                    calibratedSwipes.clear()
                                    recordedTrails.clear()
                                    liveStrokePoints = emptyList()
                                    lastEvaluation = null
                                    reflexResultText = null
                                    reflexPhase = FfReflexPhase.IDLE
                                },
                                shape = RoundedCornerShape(99.dp),
                                color = MidnightSurface,
                                border = BorderStroke(0.7.dp, MidnightBorder),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ff_reset_swipes_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Reset Swipes",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text("Reset", fontSize = 10.5.sp, color = TextSecondary)
                                }
                            }
                        }
                    }

                    val padBgColor = when (reflexPhase) {
                        FfReflexPhase.ARMED_WAIT -> Color(0xFF1A1407)
                        FfReflexPhase.GO_GREEN -> Color(0xFF062315)
                        else -> Color(0xFF070B14)
                    }
                    val padBorderColor = when (reflexPhase) {
                        FfReflexPhase.ARMED_WAIT -> UnverifiedAmber
                        FfReflexPhase.GO_GREEN -> VerifiedGreen
                        else -> ElectricCyan.copy(alpha = 0.35f)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(padBgColor)
                            .border(if (reflexPhase == FfReflexPhase.GO_GREEN) 2.dp else 1.dp, padBorderColor, RoundedCornerShape(16.dp))
                            .pointerInput(selectedPlayStyle, hardwareMetrics) {
                                awaitEachGesture {
                                    var downChange: PointerInputChange? = null
                                    while (downChange == null) {
                                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                                        val first = ev.changes.firstOrNull { it.pressed }
                                        if (first != null) {
                                            first.consume()
                                            downChange = first
                                        }
                                    }
                                    val phaseAtDown = currentPhase
                                    val flashAtDown = currentGreenAtMs
                                    val rangeAtDown = currentRange
                                    val movementAtDown = currentMovement
                                    val ballisticsAtDown = currentBallistics
                                    val pointerId = downChange.id
                                    val startPos = downChange.position
                                    val startMs = System.currentTimeMillis()
                                    val pts = mutableListOf(startPos)
                                    val ptTimes = mutableListOf(startMs)
                                    liveStrokePoints = pts.toList()

                                    var endPos = startPos
                                    while (true) {
                                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = ev.changes.firstOrNull { it.id == pointerId } ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        change.consume()
                                        endPos = change.position
                                        pts.add(endPos)
                                        ptTimes.add(System.currentTimeMillis())
                                        liveStrokePoints = pts.toList()
                                    }

                                    val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(25L)
                                    if (phaseAtDown == FfReflexPhase.ARMED_WAIT) {
                                        reflexResultText = "False Start! Wait until the box turns GREEN before dragging."
                                        reflexPhase = FfReflexPhase.RESULT
                                        liveStrokePoints = emptyList()
                                        return@awaitEachGesture
                                    }

                                    val lateHalfRatio = if (pts.size >= 4) {
                                        val midIdx = pts.size / 2
                                        val firstDist = kotlin.math.hypot(
                                            (pts[midIdx].x - pts.first().x).toDouble(),
                                            (pts[midIdx].y - pts.first().y).toDouble()
                                        ).toFloat()
                                        val secondDist = kotlin.math.hypot(
                                            (pts.last().x - pts[midIdx].x).toDouble(),
                                            (pts.last().y - pts[midIdx].y).toDouble()
                                        ).toFloat()
                                        val dt1 = (ptTimes[midIdx] - ptTimes.first()).coerceAtLeast(8L).toFloat()
                                        val dt2 = (ptTimes.last() - ptTimes[midIdx]).coerceAtLeast(8L).toFloat()
                                        val v1 = (firstDist / dt1).coerceAtLeast(0.05f)
                                        val v2 = secondDist / dt2
                                        (v2 / v1).coerceIn(0.4f, 2.5f)
                                    } else {
                                        1.0f
                                    }

                                    val dx = endPos.x - startPos.x
                                    val dy = endPos.y - startPos.y
                                    val sample = FfSwipeSample(
                                        dxPx = dx,
                                        dyPx = dy,
                                        durationMs = elapsed,
                                        startX = startPos.x,
                                        startY = startPos.y,
                                        endX = endPos.x,
                                        endY = endPos.y,
                                        lateHalfAccelRatio = lateHalfRatio
                                    )
                                    val eval = FfSensitivityCalculator.evaluateSingleSwipe(
                                        sample = sample,
                                        metrics = hardwareMetrics,
                                        targetDragMm = ballisticsAtDown.requiredDragMm,
                                        range = rangeAtDown,
                                        movement = movementAtDown
                                    )
                                    lastEvaluation = eval

                                    if (phaseAtDown == FfReflexPhase.GO_GREEN && flashAtDown > 0L) {
                                        val reactionMs = (startMs - flashAtDown).coerceIn(45L, 2500L)
                                        val totalMs = reactionMs + elapsed
                                        val reflexGrade = when {
                                            totalMs <= 340L && eval.verdict == FfSwipeVerdict.HEADSHOT_LOCK -> "PRO INSTANT"
                                            totalMs <= 460L -> "FAST"
                                            else -> "WARMING UP"
                                        }
                                        reflexResultText = "$reflexGrade: Reaction ${reactionMs}ms + Drag ${elapsed}ms = ${totalMs}ms total (${eval.verdict.title})"
                                        reflexPhase = FfReflexPhase.RESULT
                                    }

                                    if (eval.upwardMm >= 4f) {
                                        if (calibratedSwipes.size >= 5) {
                                            calibratedSwipes.removeAt(0)
                                            recordedTrails.removeAt(0)
                                        }
                                        calibratedSwipes.add(sample)
                                        recordedTrails.add(pts.toList())
                                        val updated = FfSensitivityCalculator.calculateProfile(
                                            metrics = hardwareMetrics,
                                            swipes = calibratedSwipes.toList(),
                                            playStyle = selectedPlayStyle,
                                            clawMode = selectedClawMode,
                                            activeRange = rangeAtDown,
                                            matchTuningLevel = currentTuning,
                                            customFireButtonPct = currentFireBtnPct
                                        )
                                        scope.launch {
                                            FfMusicPreferencesStore.saveSensitivityProfile(context, updated)
                                        }
                                    }
                                    liveStrokePoints = emptyList()
                                }
                            }
                            .testTag("ff_drag_calibrator_pad")
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width / 2f
                            val baseY = size.height * 0.80f
                            val targetSpan = size.height * 0.56f * selectedRange.distanceFactor.coerceIn(0.45f, 1.05f)
                            val topY = baseY - targetSpan
                            val leadDegAbs = kotlin.math.abs(activeLeadDeg).takeIf { it > 1f }
                                ?: activeBallistics.recommendedTiltDeg.toFloat()
                            val tiltRad = Math.toRadians(leadDegAbs.toDouble())
                            val sideX = (targetSpan * sin(tiltRad)).toFloat()
                            val sideTopY = baseY - (targetSpan * cos(tiltRad)).toFloat()
                            val fireRingRadiusPx = FfSensitivityCalculator.computeFireRingRadiusDp(
                                activeProfile.recommendedFireButtonPct
                            ).dp.toPx()

                            // Bottom fire button ring (synced with actual/recommended Fire Button %)
                            drawCircle(
                                color = ElectricCyan.copy(alpha = 0.22f),
                                radius = fireRingRadiusPx,
                                center = Offset(cx, baseY)
                            )
                            drawCircle(
                                color = ElectricCyan.copy(alpha = 0.72f),
                                radius = fireRingRadiusPx,
                                center = Offset(cx, baseY),
                                style = Stroke(width = 1.6.dp.toPx())
                            )

                            // Directional guide rays & curved Rotation J-Hook path
                            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                            val centerActive = selectedMovement == FfTargetMovement.CENTER_STILL
                            val leftActive = selectedMovement == FfTargetMovement.LEFT_RUN
                            val rightActive = selectedMovement == FfTargetMovement.RIGHT_RUN

                            drawLine(
                                color = ElectricCyan.copy(alpha = if (centerActive) 0.92f else 0.25f),
                                start = Offset(cx, baseY - 12.dp.toPx()),
                                end = Offset(cx, topY),
                                strokeWidth = if (centerActive) 2.8.dp.toPx() else 1.4.dp.toPx(),
                                pathEffect = if (centerActive) null else dash
                            )

                            val leftHookPath = Path().apply {
                                if (leftActive) {
                                    moveTo(cx + 6.dp.toPx(), baseY + 5.dp.toPx())
                                    cubicTo(
                                        cx - 10.dp.toPx(), baseY + 12.dp.toPx(),
                                        cx - sideX * 0.45f, baseY - targetSpan * 0.28f,
                                        cx - sideX, sideTopY
                                    )
                                } else {
                                    moveTo(cx, baseY - 12.dp.toPx())
                                    lineTo(cx - sideX, sideTopY)
                                }
                            }
                            drawPath(
                                path = leftHookPath,
                                color = ChampagneGold.copy(alpha = if (leftActive) 0.96f else 0.25f),
                                style = Stroke(
                                    width = if (leftActive) 3.2.dp.toPx() else 1.3.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    pathEffect = if (leftActive) null else dash
                                )
                            )

                            val rightHookPath = Path().apply {
                                if (rightActive) {
                                    moveTo(cx - 6.dp.toPx(), baseY + 5.dp.toPx())
                                    cubicTo(
                                        cx + 10.dp.toPx(), baseY + 12.dp.toPx(),
                                        cx + sideX * 0.45f, baseY - targetSpan * 0.28f,
                                        cx + sideX, sideTopY
                                    )
                                } else {
                                    moveTo(cx, baseY - 12.dp.toPx())
                                    lineTo(cx + sideX, sideTopY)
                                }
                            }
                            drawPath(
                                path = rightHookPath,
                                color = ChampagneGold.copy(alpha = if (rightActive) 0.96f else 0.25f),
                                style = Stroke(
                                    width = if (rightActive) 3.2.dp.toPx() else 1.3.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    pathEffect = if (rightActive) null else dash
                                )
                            )

                            // Headshot Zone Arc
                            val zoneArc = Path().apply {
                                moveTo(cx - sideX - 10.dp.toPx(), sideTopY)
                                quadraticTo(cx, topY - 10.dp.toPx(), cx + sideX + 10.dp.toPx(), sideTopY)
                            }
                            drawPath(
                                path = zoneArc,
                                color = VerifiedGreen.copy(alpha = 0.7f),
                                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                            )

                            // Previous recorded swipe trails
                            recordedTrails.forEachIndexed { idx, pts ->
                                if (pts.size >= 2) {
                                    val p = Path().apply {
                                        moveTo(pts.first().x, pts.first().y)
                                        pts.drop(1).forEach { lineTo(it.x, it.y) }
                                    }
                                    drawPath(
                                        path = p,
                                        color = SoftViolet.copy(alpha = if (idx == recordedTrails.lastIndex) 0.8f else 0.35f),
                                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                                    )
                                }
                            }

                            // Active live swipe trail
                            if (liveStrokePoints.size >= 2) {
                                val activePath = Path().apply {
                                    moveTo(liveStrokePoints.first().x, liveStrokePoints.first().y)
                                    liveStrokePoints.drop(1).forEach { lineTo(it.x, it.y) }
                                }
                                drawPath(
                                    path = activePath,
                                    color = VerifiedGreen,
                                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                                )
                            }
                        }

                        val dirHint = when (selectedMovement) {
                            FfTargetMovement.LEFT_RUN -> "J-HOOK ↙→↖ ${kotlin.math.abs(activeLeadDeg).roundToInt()}°"
                            FfTargetMovement.RIGHT_RUN -> "J-HOOK ↘→↗ ${kotlin.math.abs(activeLeadDeg).roundToInt()}°"
                            FfTargetMovement.CENTER_STILL -> "STRAIGHT ↑"
                        }
                        val bannerText = when (reflexPhase) {
                            FfReflexPhase.ARMED_WAIT -> "WAIT FOR GREEN FLASH... DO NOT SWIPE YET"
                            FfReflexPhase.GO_GREEN -> "GREEN! DRAG $dirHint ${activeBallistics.requiredDragMm.roundToInt()}mm!"
                            else -> "${selectedRange.shortLabel} $dirHint • ${activeBallistics.requiredDragMm.roundToInt()}mm @ ${activeBallistics.targetSpeedMmPerSec.roundToInt()} mm/s"
                        }
                        val bannerColor = when (reflexPhase) {
                            FfReflexPhase.ARMED_WAIT -> UnverifiedAmber
                            FfReflexPhase.GO_GREEN -> VerifiedGreen
                            else -> ElectricCyan.copy(alpha = 0.9f)
                        }
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 10.sp
                            ),
                            color = bannerColor,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp)
                        )
                        Text(
                            text = "FIRE",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Black,
                                fontSize = 9.sp
                            ),
                            color = TextPrimary,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 26.dp)
                        )
                    }

                    reflexResultText?.let { rText ->
                        val isFalseStart = rText.startsWith("False Start")
                        val rColor = if (isFalseStart) ErrorCoral else VerifiedGreen
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = rColor.copy(alpha = 0.14f),
                            border = BorderStroke(0.75.dp, rColor.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = rText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = rColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }

                    lastEvaluation?.let { eval ->
                        val evalColor = when (eval.verdict) {
                            FfSwipeVerdict.HEADSHOT_LOCK -> VerifiedGreen
                            FfSwipeVerdict.TOO_SLOW, FfSwipeVerdict.UNDERSHOOT_CHEST -> UnverifiedAmber
                            FfSwipeVerdict.OVERSHOOT_HIGH, FfSwipeVerdict.TOO_CROOKED -> ErrorCoral
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = evalColor.copy(alpha = 0.14f),
                            border = BorderStroke(0.75.dp, evalColor.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "${eval.verdict.title} • ${eval.velocityMmPerSec.roundToInt()} mm/s • ${eval.angleFromUpDeg.roundToInt()}° • ${eval.upwardMm.roundToInt()}mm",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = evalColor
                                )
                                Text(
                                    text = eval.coachingTip,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }

                // 3-Range Ballistics Physics Strip (Real Close/Mid/Long Drag Length & Speed Math)
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MidnightSurface)
                        .border(0.8.dp, ElectricCyan.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                        .padding(11.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ballistic Drag Math",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = TextPrimary
                        )
                        Text(
                            text = "${"%.1f".format(activeBallistics.estimatedPitchDegPerMm)}°/mm pitch",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = ElectricCyan
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RangePhysicsBox(
                            title = "10m CLOSE",
                            dragMm = liveCloseBallistics.requiredDragMm,
                            speedMmPerSec = liveCloseBallistics.targetSpeedMmPerSec,
                            accent = ElectricCyan,
                            isActive = selectedRange == FfEngagementRange.CLOSE_10M,
                            modifier = Modifier.weight(1f)
                        )
                        RangePhysicsBox(
                            title = "35m MID",
                            dragMm = liveMidBallistics.requiredDragMm,
                            speedMmPerSec = liveMidBallistics.targetSpeedMmPerSec,
                            accent = VerifiedGreen,
                            isActive = selectedRange == FfEngagementRange.MID_35M,
                            modifier = Modifier.weight(1f)
                        )
                        RangePhysicsBox(
                            title = "80m LONG",
                            dragMm = liveLongBallistics.requiredDragMm,
                            speedMmPerSec = liveLongBallistics.targetSpeedMmPerSec,
                            accent = ChampagneGold,
                            isActive = selectedRange == FfEngagementRange.LONG_80M,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Closed-Loop Real Match Feedback Auto-Tuner (solves Chest-Lock vs Over-Head live)
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MidnightSurface)
                        .border(0.8.dp, ChampagneGold.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .padding(11.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Real Match Auto-Tuner",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = TextPrimary
                        )
                        val tuneLabel = when {
                            selectedTuningLevel > 0 -> "Tune +$selectedTuningLevel (+${selectedTuningLevel * 4} Sens)"
                            selectedTuningLevel < 0 -> "Tune $selectedTuningLevel (${selectedTuningLevel * 4} Sens)"
                            else -> "Neutral (0)"
                        }
                        Text(
                            text = tuneLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = ChampagneGold
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FfMatchShotOutcome.entries.forEach { outcome ->
                            val chipAccent = when (outcome) {
                                FfMatchShotOutcome.CHEST_LOCK -> UnverifiedAmber
                                FfMatchShotOutcome.OVER_HEAD -> ElectricCyan
                                FfMatchShotOutcome.LOCKED_HEAD -> VerifiedGreen
                            }
                            FilterChip(
                                selected = false,
                                onClick = {
                                    val nextLevel = (selectedTuningLevel + outcome.tuningStepDelta).coerceIn(-5, 6)
                                    selectedTuningLevel = nextLevel
                                    matchFeedbackNote = outcome.summaryTip
                                    scope.launch {
                                        if (outcome.tuningStepDelta != 0) {
                                            FfMusicPreferencesStore.adjustMatchTuningLevel(context, outcome.tuningStepDelta)
                                        }
                                        val updated = FfSensitivityCalculator.calculateProfile(
                                            metrics = hardwareMetrics,
                                            swipes = calibratedSwipes.toList(),
                                            playStyle = selectedPlayStyle,
                                            clawMode = selectedClawMode,
                                            activeRange = selectedRange,
                                            matchTuningLevel = nextLevel,
                                            customFireButtonPct = selectedFireBtnPct
                                        )
                                        FfMusicPreferencesStore.saveSensitivityProfile(context, updated)
                                        onFeedback("${outcome.label}: Gen ${updated.general} • RD ${updated.redDot}")
                                    }
                                },
                                label = { Text(outcome.label, fontSize = 11.sp, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = chipAccent.copy(alpha = 0.14f),
                                    labelColor = chipAccent
                                ),
                                modifier = Modifier.testTag("ff_match_outcome_${outcome.id}")
                            )
                        }
                        if (selectedTuningLevel != 0) {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    selectedTuningLevel = 0
                                    matchFeedbackNote = "Match tuner reset to baseline hardware math."
                                    scope.launch {
                                        FfMusicPreferencesStore.resetMatchTuningLevel(context)
                                        val updated = FfSensitivityCalculator.calculateProfile(
                                            metrics = hardwareMetrics,
                                            swipes = calibratedSwipes.toList(),
                                            playStyle = selectedPlayStyle,
                                            clawMode = selectedClawMode,
                                            activeRange = selectedRange,
                                            matchTuningLevel = 0,
                                            customFireButtonPct = selectedFireBtnPct
                                        )
                                        FfMusicPreferencesStore.saveSensitivityProfile(context, updated)
                                    }
                                },
                                label = { Text("Reset 0", fontSize = 11.sp, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MidnightSurfaceElevated,
                                    labelColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("ff_match_outcome_reset")
                            )
                        }
                    }
                    matchFeedbackNote?.let { note ->
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = TextSecondary
                        )
                    }
                }

                // Post-Match Score & Sensitivity Adjuster (Live Vision end-of-match report + +/- fine tuning)
                displayMatchReport?.let { report ->
                    val hsColor = when {
                        report.headshotRatePct >= 55 -> VerifiedGreen
                        report.headshotRatePct >= 35 -> ChampagneGold
                        else -> ErrorCoral
                    }
                    fun applyReportDelta(delta: Int) {
                        scope.launch {
                            val nextProfile = FfMusicPreferencesStore.applySensitivityDeltaFromReport(
                                context = context,
                                generalDelta = delta,
                                markReportApplied = true
                            )
                            val updatedReport = report.copy(
                                currentGeneral = nextProfile.general,
                                currentRedDot = nextProfile.redDot,
                                currentScope2x = nextProfile.scope2x,
                                currentScope4x = nextProfile.scope4x,
                                currentSniperScope = nextProfile.sniperScope,
                                currentFreeLook = nextProfile.freeLook,
                                applied = true
                            )
                            FfLiveVisionBus.emitMatchReport(updatedReport)
                            val sign = if (delta >= 0) "+$delta" else "$delta"
                            onFeedback("Post-Match Sensitivity $sign applied -> General ${nextProfile.general} • Red Dot ${nextProfile.redDot}")
                        }
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(hsColor.copy(alpha = 0.08f))
                            .border(1.dp, hsColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(12.dp)
                            .testTag("ff_post_match_scorecard")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Last Match Score & Sensitivity",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black),
                                    color = TextPrimary
                                )
                                Text(
                                    text = report.verdictTitle,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = hsColor
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(99.dp),
                                color = hsColor.copy(alpha = 0.18f),
                                border = BorderStroke(0.8.dp, hsColor.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = "${report.headshotRatePct}% HS",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 10.5.sp
                                    ),
                                    color = hsColor,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            HardwareStatPill("Head Hits", "${report.headHits}", VerifiedGreen)
                            HardwareStatPill("Body Hits", "${report.bodyHits}", ErrorCoral)
                            HardwareStatPill("Fights", "${report.fightsCount}", ElectricCyan)
                            HardwareStatPill("Gun", report.primaryWeaponLabel, ChampagneGold)
                            HardwareStatPill("Time", "${report.matchDurationSec}s", SoftViolet)
                        }

                        Text(
                            text = report.verdictTip,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = TextSecondary
                        )

                        Text(
                            text = if (report.recommendedDelta != 0 && !report.applied) {
                                "Suggested (${report.confidencePct}%): Gen ${report.currentGeneral}→${report.suggestedGeneral} • RD ${report.currentRedDot}→${report.suggestedRedDot} • 2x ${report.suggestedScope2x} • 4x ${report.suggestedScope4x} • AWM ${report.suggestedSniperScope} • Look ${report.suggestedFreeLook}"
                            } else {
                                "Active Gen ${report.currentGeneral} • RD ${report.currentRedDot} • 2x ${report.currentScope2x} • 4x ${report.currentScope4x} • AWM ${report.currentSniperScope} • Look ${report.currentFreeLook}"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = ElectricCyan
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { applyReportDelta(-5) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ff_report_delta_minus5")
                            ) {
                                Text("-5", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = TextPrimary, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { applyReportDelta(-2) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ff_report_delta_minus2")
                            ) {
                                Text("-2", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = TextPrimary, maxLines = 1)
                            }
                            if (report.recommendedDelta != 0 && !report.applied) {
                                val recLabel = if (report.recommendedDelta > 0) "+${report.recommendedDelta}" else "${report.recommendedDelta}"
                                Button(
                                    onClick = { applyReportDelta(report.recommendedDelta) },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = hsColor,
                                        contentColor = TextOnAccent
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("ff_report_apply_recommended")
                                ) {
                                    Text("Apply $recLabel", fontSize = 11.5.sp, fontWeight = FontWeight.Black, maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = { applyReportDelta(2) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ff_report_delta_plus2")
                            ) {
                                Text("+2", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = VerifiedGreen, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { applyReportDelta(5) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ff_report_delta_plus5")
                            ) {
                                Text("+5", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = ElectricCyan, maxLines = 1)
                            }
                        }
                    }
                } ?: run {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MidnightSurface,
                        border = BorderStroke(0.75.dp, MidnightBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ff_post_match_empty_hint")
                    ) {
                        Text(
                            text = "Post-Match Sensitivity Tuner: Play 1 Free Fire match with Live Vision ON — your Head/Body score & instant +/- sensitivity controls will appear right here when the match ends.",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                // Sensitivity Results Grid (0-200 Scale)
                Column(
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MidnightSurface)
                        .border(0.8.dp, MidnightBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recommended Settings (0–200)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Fire Btn: ${activeProfile.recommendedFireButtonPct}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = ChampagneGold
                        )
                    }

                    SensitivityBarRow("General", activeProfile.general, ElectricCyan)
                    SensitivityBarRow("Red Dot", activeProfile.redDot, VerifiedGreen)
                    SensitivityBarRow("2x Scope", activeProfile.scope2x, SoftViolet)
                    SensitivityBarRow("4x Scope", activeProfile.scope4x, ChampagneGold)
                    SensitivityBarRow("Sniper Scope", activeProfile.sniperScope, ErrorCoral)
                    SensitivityBarRow("Free Look", activeProfile.freeLook, TextSecondary)

                    // Custom Fire Button Size Sync (scales Drag-Arc overlay ring to match your FF Fire Button %)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (selectedFireBtnPct == 0) {
                                    "Fire Ring Size: Auto (${activeProfile.recommendedFireButtonPct}%)"
                                } else {
                                    "Fire Ring Size: ${selectedFireBtnPct}% (Custom)"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextSecondary
                            )
                            if (selectedFireBtnPct != 0) {
                                Text(
                                    text = "Use Auto",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = ElectricCyan,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable {
                                            selectedFireBtnPct = 0
                                            scope.launch {
                                                FfMusicPreferencesStore.setCustomFireButtonPct(context, 0)
                                                val updated = FfSensitivityCalculator.calculateProfile(
                                                    metrics = hardwareMetrics,
                                                    swipes = calibratedSwipes.toList(),
                                                    playStyle = selectedPlayStyle,
                                                    clawMode = selectedClawMode,
                                                    activeRange = selectedRange,
                                                    matchTuningLevel = selectedTuningLevel,
                                                    customFireButtonPct = 0
                                                )
                                                FfMusicPreferencesStore.saveSensitivityProfile(context, updated)
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                        .testTag("ff_fire_btn_auto_reset")
                                )
                            }
                        }
                        Slider(
                            value = (if (selectedFireBtnPct == 0) activeProfile.recommendedFireButtonPct else selectedFireBtnPct).toFloat(),
                            onValueChange = { v ->
                                selectedFireBtnPct = v.roundToInt().coerceIn(36, 72)
                            },
                            onValueChangeFinished = {
                                val chosen = selectedFireBtnPct
                                scope.launch {
                                    FfMusicPreferencesStore.setCustomFireButtonPct(context, chosen)
                                    val updated = FfSensitivityCalculator.calculateProfile(
                                        metrics = hardwareMetrics,
                                        swipes = calibratedSwipes.toList(),
                                        playStyle = selectedPlayStyle,
                                        clawMode = selectedClawMode,
                                        activeRange = selectedRange,
                                        matchTuningLevel = selectedTuningLevel,
                                        customFireButtonPct = chosen
                                    )
                                    FfMusicPreferencesStore.saveSensitivityProfile(context, updated)
                                }
                            },
                            valueRange = 36f..72f,
                            colors = SliderDefaults.colors(
                                thumbColor = ChampagneGold,
                                activeTrackColor = ChampagneGold
                            ),
                            modifier = Modifier.testTag("ff_fire_btn_size_slider")
                        )
                    }

                    Text(
                        text = activeProfile.diagnosticSummary,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = TextSecondary
                    )
                }

            // Analyze / Save + Copy Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        scope.launch {
                            FfMusicPreferencesStore.saveSensitivityProfile(context, activeProfile)
                            onFeedback("Sensitivity (${activeProfile.confidencePct}% fit) saved & synced to Drag-Arc HUD!")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = TextOnAccent
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("ff_analyze_sensitivity_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save & Sync HUD", fontWeight = FontWeight.Bold, maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(
                            ClipData.newPlainText(
                                "Naxora FF Sensitivity",
                                FfSensitivityCalculator.formatForClipboard(activeProfile)
                            )
                        )
                        onFeedback("All sensitivity numbers copied to clipboard!")
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("ff_copy_sensitivity_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy Sensitivity",
                        tint = ElectricCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Copy", color = TextPrimary, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun FfProHudControlsCard(
    prefs: FfPreferencesState,
    permStatus: FfPermissionStatus,
    isOverlaySessionActive: Boolean,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val visionState by FfLiveVisionBus.state.collectAsStateWithLifecycle()

    fun ensureOverlayRunningIfAllowed() {
        if (permStatus.hasOverlayPermission && !isOverlaySessionActive) {
            FfMusicPlaybackService.startMusic(context, previewOverlayOnly = true)
        } else if (!permStatus.hasOverlayPermission) {
            onFeedback("Allow 'Display Over Other Apps' permission below to show live Pro HUD over Free Fire.")
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MidnightSurfaceElevated,
        border = BorderStroke(0.9.dp, MidnightBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("ff_pro_hud_controls_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = VerifiedGreen.copy(alpha = 0.16f),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = VerifiedGreen,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Safe Pro Gaming HUD",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Black),
                        color = TextPrimary
                    )
                    Text(
                        text = "Zero-ban visual overlays • Also controllable inside floating bubble",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            // 1. Custom Sniper Crosshair
            HudFeatureSwitchRow(
                icon = Icons.Rounded.CenterFocusStrong,
                accent = Color(prefs.crosshairAccent.colorHex),
                title = "Sniper Aim Crosshair",
                subtitle = "Click-through center reticle + estimated ~m brackets when Screen Vision spots a red aim-reticle.",
                checked = prefs.crosshairEnabled,
                testTag = "ff_hud_crosshair_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setCrosshairEnabled(context, enable)
                        if (enable) ensureOverlayRunningIfAllowed()
                    }
                }
            )

            if (prefs.crosshairEnabled) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MidnightSurface)
                        .padding(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FfCrosshairStyle.entries.forEach { st ->
                            val selected = prefs.crosshairStyle == st
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    scope.launch { FfMusicPreferencesStore.setCrosshairStyle(context, st) }
                                },
                                label = { Text(st.label, fontSize = 11.sp, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(prefs.crosshairAccent.colorHex).copy(alpha = 0.2f),
                                    selectedLabelColor = Color(prefs.crosshairAccent.colorHex),
                                    containerColor = MidnightSurfaceElevated,
                                    labelColor = TextSecondary
                                )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FfIconAccent.entries.forEach { accent ->
                                val selected = prefs.crosshairAccent == accent
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(accent.colorHex))
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) Color.White else Color.White.copy(alpha = 0.2f),
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            scope.launch { FfMusicPreferencesStore.setCrosshairAccent(context, accent) }
                                        }
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF070B14))
                                    .border(0.8.dp, MidnightBorder, RoundedCornerShape(10.dp))
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val cx = size.width / 2f
                                    val cy = size.height / 2f
                                    val r = (prefs.crosshairSizeDp.dp.toPx() / 2f).coerceAtMost(size.minDimension * 0.42f)
                                    val c = Color(prefs.crosshairAccent.colorHex)
                                    val sw = 1.8.dp.toPx()
                                    when (prefs.crosshairStyle) {
                                        FfCrosshairStyle.TACTICAL_DOT -> {
                                            drawCircle(c, radius = (r * 0.35f).coerceAtLeast(2.5.dp.toPx()), center = Offset(cx, cy))
                                            drawCircle(c.copy(alpha = 0.55f), radius = r * 0.85f, center = Offset(cx, cy), style = Stroke(1.2.dp.toPx()))
                                        }
                                        FfCrosshairStyle.PRECISION_PLUS -> {
                                            val gap = r * 0.32f
                                            drawLine(c, Offset(cx - r, cy), Offset(cx - gap, cy), sw, StrokeCap.Round)
                                            drawLine(c, Offset(cx + gap, cy), Offset(cx + r, cy), sw, StrokeCap.Round)
                                            drawLine(c, Offset(cx, cy - r), Offset(cx, cy - gap), sw, StrokeCap.Round)
                                            drawLine(c, Offset(cx, cy + gap), Offset(cx, cy + r), sw, StrokeCap.Round)
                                        }
                                        FfCrosshairStyle.CIRCLE_DOT -> {
                                            drawCircle(c, radius = r * 0.82f, center = Offset(cx, cy), style = Stroke(sw))
                                            drawCircle(c, radius = 2.2.dp.toPx(), center = Offset(cx, cy))
                                        }
                                        FfCrosshairStyle.CYBER_X -> {
                                            val gap = r * 0.28f
                                            val arm = r * 0.9f
                                            drawLine(c, Offset(cx - arm, cy - arm), Offset(cx - gap, cy - gap), sw, StrokeCap.Round)
                                            drawLine(c, Offset(cx + gap, cy - gap), Offset(cx + arm, cy - arm), sw, StrokeCap.Round)
                                            drawLine(c, Offset(cx - arm, cy + arm), Offset(cx - gap, cy + gap), sw, StrokeCap.Round)
                                            drawLine(c, Offset(cx + gap, cy + gap), Offset(cx + arm, cy + arm), sw, StrokeCap.Round)
                                        }
                                        FfCrosshairStyle.RANGEFINDER_MIL -> {
                                            drawCircle(c, radius = 1.8.dp.toPx(), center = Offset(cx, cy))
                                            drawCircle(c.copy(alpha = 0.8f), radius = 1.8.dp.toPx(), center = Offset(cx, cy - r * 0.42f))
                                            listOf(0.28f to 0.3f, 0.56f to 0.55f, 0.88f to 0.8f).forEach { (dyF, hwF) ->
                                                val yTick = cy + r * dyF
                                                drawLine(c, Offset(cx - r * hwF, yTick), Offset(cx + r * hwF, yTick), 1.3.dp.toPx(), StrokeCap.Round)
                                            }
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "${prefs.crosshairSizeDp}dp",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = ElectricCyan
                            )
                        }
                    }

                    Slider(
                        value = prefs.crosshairSizeDp.toFloat(),
                        onValueChange = { sz ->
                            scope.launch {
                                FfMusicPreferencesStore.setCrosshairSizeDp(context, sz.roundToInt())
                            }
                        },
                        valueRange = 12f..32f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(prefs.crosshairAccent.colorHex),
                            activeTrackColor = Color(prefs.crosshairAccent.colorHex)
                        )
                    )
                }
            }

            // 2. Live FPS + Ping + Temp Telemetry HUD
            HudFeatureSwitchRow(
                icon = Icons.Rounded.Speed,
                accent = ElectricCyan,
                title = "Live FPS, Ping & Temp HUD",
                subtitle = "Draggable corner bar showing real FPS, network ms, °C temp & battery.",
                checked = prefs.telemetryHudEnabled,
                testTag = "ff_hud_telemetry_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setTelemetryHudEnabled(context, enable)
                        if (enable) ensureOverlayRunningIfAllowed()
                    }
                }
            )

            // 3. Fire-Button Drag-Arc Trajectory Guide
            HudFeatureSwitchRow(
                icon = Icons.Rounded.Gesture,
                accent = VerifiedGreen,
                title = "Fire-Button Drag-Arc Guide",
                subtitle = "Mathematical ↖ ↑ ↗ headshot drag path synced to your DPI & live enemy ~m range.",
                checked = prefs.dragArcGuideEnabled,
                testTag = "ff_hud_drag_arc_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setDragArcGuideEnabled(context, enable)
                        if (enable) ensureOverlayRunningIfAllowed()
                    }
                }
            )

            if (prefs.dragArcGuideEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val nextUnlock = !prefs.dragArcUnlocked
                                FfMusicPreferencesStore.setDragArcUnlocked(context, nextUnlock)
                                onFeedback(
                                    if (nextUnlock) {
                                        "Drag-Arc UNLOCKED: Drag the ring onto your Fire button, then tap 🔒 TAP TO LOCK."
                                    } else {
                                        "Drag-Arc LOCKED: 100% click-through so your Fire button never blocks."
                                    }
                                )
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("ff_drag_arc_lock_btn")
                    ) {
                        Icon(
                            imageVector = if (prefs.dragArcUnlocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = if (prefs.dragArcUnlocked) ChampagneGold else VerifiedGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (prefs.dragArcUnlocked) "Lock Click-Through" else "Move onto Fire Btn",
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (visionState.isActive) {
                                FfLiveVisionService.requestAutoLocateFireButton(context)
                                onFeedback("Scanning bottom-right Fire button to auto-snap your Drag-Arc ring!")
                            } else {
                                scope.launch {
                                    FfMusicPreferencesStore.setDragArcGuideEnabled(context, true)
                                    ensureOverlayRunningIfAllowed()
                                    FfVisionConsentActivity.launch(context)
                                    onFeedback("Allow Screen Vision first, then tap 🎯 Auto-Snap inside Free Fire!")
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("ff_auto_snap_fire_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CenterFocusStrong,
                            contentDescription = "Auto-Snap Fire Button",
                            tint = ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Auto-Snap",
                            fontSize = 11.sp,
                            color = ElectricCyan,
                            maxLines = 1
                        )
                    }
                }
            }

            // 3b. Live Enemy Aim Vision (MediaProjection Real-Time QTE, Distance ~m & Minimap Radar)
            HudFeatureSwitchRow(
                icon = Icons.Rounded.Visibility,
                accent = ChampagneGold,
                title = if (visionState.isActive) "Live Aim Vision (ACTIVE)" else "Live Aim Vision (Screen Pixel Trainer)",
                subtitle = "Uses Android screen capture to react to red aim-reticle pixels, estimated ~m, hit flashes & minimap pings (accuracy varies by HUD & contrast).",
                checked = visionState.isActive,
                testTag = "ff_hud_live_vision_switch",
                onCheckedChange = { enable ->
                    if (enable) {
                        scope.launch {
                            FfMusicPreferencesStore.setDragArcGuideEnabled(context, true)
                            ensureOverlayRunningIfAllowed()
                            val launched = FfVisionConsentActivity.launch(context)
                            onFeedback(
                                if (launched) "Allow Android Screen Capture to enable live pixel scanning."
                                else "Could not open Screen Capture prompt right now."
                            )
                        }
                    } else {
                        FfLiveVisionService.stop(context)
                        onFeedback("Live Enemy Vision turned off.")
                    }
                }
            )

            if (visionState.isActive) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MidnightSurface,
                    border = BorderStroke(
                        0.8.dp,
                        when {
                            visionState.lowHpAlert -> ErrorCoral.copy(alpha = 0.85f)
                            visionState.inBuyPhase -> ChampagneGold.copy(alpha = 0.7f)
                            visionState.enemyLocked -> VerifiedGreen.copy(alpha = 0.7f)
                            visionState.radarAlert != FfRadarAlert.NONE -> ChampagneGold.copy(alpha = 0.7f)
                            visionState.inMatch -> ElectricCyan.copy(alpha = 0.6f)
                            else -> TextSecondary.copy(alpha = 0.45f)
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ff_live_vision_status_banner")
                ) {
                    val mTxt = visionState.estimatedMeters?.let { "~${it}m (${visionState.detectedRange.shortLabel})" } ?: "--m"
                    val radarTxt = when {
                        visionState.radarAlert != FfRadarAlert.NONE -> "${visionState.radarAlert.arrow} ${visionState.radarAlert.label}"
                        visionState.flankAlert != FfRadarAlert.NONE -> "FLANK ${visionState.flankAlert.arrow}"
                        else -> "CLEAR"
                    }
                    val adsTxt = if (visionState.isScopedIn) " • 🎯ADS" else ""
                    val duckTxt = if (prefs.footstepFocusActive && visionState.combatActive) " • 👣 DUCKED" else ""
                    val hpTxt = if (visionState.lowHpAlert) " • 🛡 LOW HP" else ""
                    val autoTxt = if (visionState.autoTuningAppliedStep > 0) " • ⚡AUTO+${visionState.autoTuningAppliedStep}" else ""
                    val weaponTxt = "${visionState.weaponClass.badgeIcon} ${visionState.weaponClass.shortLabel}"
                    val bannerText = when {
                        !visionState.inMatch -> "IN LOBBY — Combat HUD auto-hidden until you enter a Match / Training"
                        visionState.inBuyPhase -> "🛒 CS BUY PHASE ($weaponTxt) • HUD Quiet till Round Starts"
                        else -> "IN MATCH ($weaponTxt$adsTxt) • ${visionState.qtePrompt} • Range: $mTxt • H:${visionState.matchHeadHits}/B:${visionState.matchBodyHits}$autoTxt • Radar: $radarTxt$hpTxt$duckTxt"
                    }
                    Text(
                        text = bannerText,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = when {
                            visionState.lowHpAlert -> ErrorCoral
                            visionState.enemyLocked -> VerifiedGreen
                            visionState.inBuyPhase -> ChampagneGold
                            visionState.inMatch -> ElectricCyan
                            else -> TextSecondary
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            // 3c. Match-Only Auto-HUD (Hide in Lobby / Menus)
            HudFeatureSwitchRow(
                icon = Icons.Rounded.Lock,
                accent = VerifiedGreen,
                title = "Match-Only Auto-HUD (Hide in Lobby)",
                subtitle = "Hides crosshair, drag-arc & cooldown in Lobby/Menus — pops in live automatically when Match starts.",
                checked = prefs.matchOnlyHud,
                testTag = "ff_hud_match_only_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setMatchOnlyHud(context, enable)
                    }
                }
            )

            // 3d. Combat Clean Mode (Auto-Fade Pills in Gunfights + CS Buy Quiet)
            HudFeatureSwitchRow(
                icon = Icons.Rounded.Tune,
                accent = ElectricCyan,
                title = "Combat Clean Mode (Auto-Fade HUD)",
                subtitle = "Dims top telemetry, bubble & cooldown to 25% opacity during gunfights and hides overlays in CS Buy Phase.",
                checked = prefs.combatCleanMode,
                testTag = "ff_hud_combat_clean_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setCombatCleanMode(context, enable)
                    }
                }
            )

            // 3e. Auto-Start Live Vision on Free Fire launch
            HudFeatureSwitchRow(
                icon = Icons.Rounded.AutoAwesome,
                accent = ChampagneGold,
                title = "Auto-Start Live Vision in Free Fire",
                subtitle = "Automatically prompts 1-tap Screen Vision when Free Fire opens + auto-aligns your Fire Ring on first match.",
                checked = prefs.autoVisionOnFfLaunch,
                testTag = "ff_hud_auto_vision_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setAutoVisionOnFfLaunch(context, enable)
                    }
                }
            )

            // 3f. Sixth-Sense Peripheral Flank Detector
            HudFeatureSwitchRow(
                icon = Icons.Rounded.Visibility,
                accent = ElectricCyan,
                title = "Sixth-Sense Flank Warning (Auto)",
                subtitle = "Detects sudden Left/Right edge movement when camera is steady & flashes flank arc + auto-ducks music before shots fire.",
                checked = prefs.sixthSenseFlankEnabled,
                testTag = "ff_hud_flank_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setSixthSenseFlankEnabled(context, enable)
                    }
                }
            )

            // 3g. Auto Headshot Drag Tuner
            HudFeatureSwitchRow(
                icon = Icons.Rounded.Bolt,
                accent = VerifiedGreen,
                title = "Auto Headshot Tuner (+Drag on Chest Hits)",
                subtitle = "Automatically steps up drag lift & sensitivity by +1 if 2 chest locks happen back-to-back in a fight.",
                checked = prefs.autoAdaptiveTuning,
                testTag = "ff_hud_auto_tuner_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setAutoAdaptiveTuning(context, enable)
                    }
                }
            )

            // 3h. Tactile Haptic Lock Pulse
            HudFeatureSwitchRow(
                icon = Icons.Rounded.Gesture,
                accent = SoftViolet,
                title = "Tactile Haptic Lock Pulse",
                subtitle = "Crisp micro-vibration tick on red enemy lock, double-tick on Headshot Lock, and alert pulse on flank/damage.",
                checked = prefs.hapticLockEnabled,
                testTag = "ff_hud_haptic_lock_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setHapticLockEnabled(context, enable)
                    }
                }
            )

            // 4. Footstep Focus Mode (Auto-Ducks during combat when Live Vision is active)
            HudFeatureSwitchRow(
                icon = Icons.AutoMirrored.Rounded.VolumeDown,
                accent = SoftViolet,
                title = if (visionState.isActive && prefs.footstepFocusActive) {
                    "Footstep Focus (Smart Auto-Duck)"
                } else {
                    "Footstep Focus (Clutch Audio)"
                },
                subtitle = if (visionState.isActive) {
                    "Auto-drops music to 12% only when radar or enemy lock triggers, then restores volume."
                } else {
                    "Drops music to 12% manually — or turn on Live Vision for automatic combat ducking."
                },
                checked = prefs.footstepFocusActive,
                testTag = "ff_hud_footstep_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        val smartMode = visionState.isActive
                        FfMusicPreferencesStore.toggleFootstepFocus(context, enable, smartAutoMode = smartMode)
                        onFeedback(
                            when {
                                !enable -> "Music volume restored."
                                smartMode -> "Smart Footstep Auto-Duck ON (ducks to 12% on radar/enemy lock)."
                                else -> "Footstep Focus ON (music ducked to 12%)."
                            }
                        )
                    }
                }
            )

            // 5. Skill / Zone Cooldown Timer HUD
            HudFeatureSwitchRow(
                icon = Icons.Rounded.Timer,
                accent = SoftViolet,
                title = "Skill & Safe-Zone Timer Pill",
                subtitle = "Draggable 1-tap countdown overlay (${prefs.cooldownPresetSec}s) for active skills & zone shrink.",
                checked = prefs.cooldownHudEnabled,
                testTag = "ff_hud_cooldown_switch",
                onCheckedChange = { enable ->
                    scope.launch {
                        FfMusicPreferencesStore.setCooldownHudEnabled(context, enable)
                        if (enable) ensureOverlayRunningIfAllowed()
                    }
                }
            )

            if (prefs.cooldownHudEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(30, 45, 60, 90).forEach { sec ->
                        val selected = prefs.cooldownPresetSec == sec
                        FilterChip(
                            selected = selected,
                            onClick = {
                                scope.launch {
                                    FfMusicPreferencesStore.setCooldownPresetSec(context, sec)
                                }
                            },
                            label = { Text("${sec}s", fontSize = 11.sp, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SoftViolet.copy(alpha = 0.22f),
                                selectedLabelColor = SoftViolet,
                                containerColor = MidnightSurface,
                                labelColor = TextSecondary
                            ),
                            modifier = Modifier.testTag("ff_timer_preset_$sec")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RangePhysicsBox(
    title: String,
    dragMm: Float,
    speedMmPerSec: Float,
    accent: Color,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isActive) accent.copy(alpha = 0.14f) else MidnightSurfaceElevated,
        border = BorderStroke(
            width = if (isActive) 1.1.dp else 0.7.dp,
            color = if (isActive) accent else MidnightBorder
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.ExtraBold),
                color = accent,
                maxLines = 1
            )
            Text(
                text = "${dragMm.roundToInt()} mm",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
                color = TextPrimary,
                maxLines = 1
            )
            Text(
                text = "${speedMmPerSec.roundToInt()} mm/s",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HardwareStatPill(
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.11f),
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                color = accent
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold, fontSize = 11.sp),
                color = TextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SensitivityBarRow(
    label: String,
    value: Int,
    accent: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = TextPrimary,
            modifier = Modifier.width(92.dp),
            maxLines = 1
        )
        LinearProgressIndicator(
            progress = { (value / 200f).coerceIn(0f, 1f) },
            color = accent,
            trackColor = accent.copy(alpha = 0.15f),
            modifier = Modifier
                .weight(1f)
                .height(7.dp)
                .clip(RoundedCornerShape(99.dp))
        )
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
            color = accent,
            modifier = Modifier.width(34.dp)
        )
    }
}

@Composable
private fun HudFeatureSwitchRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(17.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TextOnAccent,
                checkedTrackColor = accent
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
fun FfUserTrainingGuideCard(
    selectedPlayStyle: FfPlayStyle,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(true) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MidnightSurfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = ChampagneGold.copy(alpha = 0.5f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("ff_user_training_guide_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 2.dp, vertical = 4.dp)
                    .testTag("ff_training_guide_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = ChampagneGold.copy(alpha = 0.16f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = "Free Fire Training Guide",
                            tint = ChampagneGold,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "How To Use In Free Fire (4 Steps)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Black),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (expanded) {
                            "Follow once in Training Ground • Tap to collapse"
                        } else {
                            "Tap to open step-by-step setup & gun guide"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse Guide" else "Expand Guide",
                    tint = ChampagneGold,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (expanded) {
                TrainingGuideStepRow(
                    stepNumber = "1",
                    accent = ElectricCyan,
                    title = "Calibrate & Enter Manually in Free Fire",
                    body = "Select your Gun (${selectedPlayStyle.label}), match your Fire Btn %, do 3 swipe flicks below, then type General / Red Dot / 2x inside Free Fire Settings (Android apps cannot edit game settings)."
                )
                TrainingGuideStepRow(
                    stepNumber = "2",
                    accent = VerifiedGreen,
                    title = "Training Ground → Align & Lock Ring",
                    body = "Open Free Fire, tap the bubble → ↗ Arc → ✥ Move, place the green ring on your Fire Button, then tap 🔒 TAP TO LOCK right above the ring."
                )
                TrainingGuideStepRow(
                    stepNumber = "3",
                    accent = SoftViolet,
                    title = "Enable 👁 Live Vision & Gun Switch",
                    body = "Tap 👁 Live to allow Android screen pixel scanning. When Free Fire's crosshair turns red on an enemy, the Drag-Arc QTE ring animates as a trainer (tap ${selectedPlayStyle.shortHudTag} manually if needed)."
                )
                TrainingGuideStepRow(
                    stepNumber = "4",
                    accent = ChampagneGold,
                    title = "2-Shot Match Quick Tune",
                    body = "Shots sticking on chest? Tap Chest+ once. Flying over head? Tap Over- once. Tap ? inside the floating panel anytime for help."
                )
            }
        }
    }
}

@Composable
private fun TrainingGuideStepRow(
    stepNumber: String,
    accent: Color,
    title: String,
    body: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MidnightSurface,
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accent.copy(alpha = 0.18f),
                border = BorderStroke(0.8.dp, accent.copy(alpha = 0.65f)),
                modifier = Modifier.size(24.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = stepNumber,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                        color = accent
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}
