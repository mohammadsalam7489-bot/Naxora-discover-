package com.example.ffmusic

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun FfCastSensitivityScreen(
    onBack: () -> Unit,
    embeddedInTab: Boolean = false,
    onShowMessage: (String) -> Unit = {}
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val prefs by FfMusicPreferencesStore.observe(context).collectAsStateWithLifecycle(
        initialValue = FfPreferencesState()
    )
    val visionState by FfLiveVisionBus.state.collectAsStateWithLifecycle()
    val busReport by FfLiveVisionBus.lastMatchReport.collectAsStateWithLifecycle()
    val runtimeSnapshot by FfMusicRuntimeBus.snapshot.collectAsStateWithLifecycle()

    var permissionStatus by remember { mutableStateOf(FfPermissionHelper.checkStatus(context)) }
    val hardwareMetrics = remember { FfHardwareInspector.readHardwareMetrics(context) }

    val swipes = remember { mutableStateListOf<FfSwipeSample>() }
    var lastSwipeEval by remember { mutableStateOf<FfDragEvaluation?>(null) }
    var activeSwipeTrail by remember { mutableStateOf<List<Offset>>(emptyList()) }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        permissionStatus = FfPermissionHelper.checkStatus(context)
    }

    LaunchedEffect(Unit) {
        FfMusicPreferencesStore.purgeLegacyMusicAndHackStorage(context)
        val snap = FfMusicPreferencesStore.getSnapshot(context)
        val savedSwipes = FfSensitivityCalculator.deserializeSwipes(snap.savedSwipesJson)
        if (savedSwipes.isNotEmpty() && swipes.isEmpty()) {
            swipes.addAll(savedSwipes)
            lastSwipeEval = FfSensitivityCalculator.evaluateSingleSwipe(
                sample = savedSwipes.last(),
                metrics = hardwareMetrics,
                targetDragMm = snap.selectedPlayStyle.idealDragMm,
                range = snap.activeRange
            )
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionStatus = FfPermissionHelper.checkStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val persistedReport = remember(prefs.lastMatchReportJson) {
        FfMatchReportAdvisor.deserializeReport(prefs.lastMatchReportJson)
    }
    val activeReport = busReport ?: persistedReport

    val savedFfBaseline = remember(prefs.currentFfSensJson) {
        FfVerifyEngine.deserializeCurrentBaseline(prefs.currentFfSensJson)
    }
    val baselineReport = remember(prefs.baselineReportJson) {
        FfMatchReportAdvisor.deserializeReport(prefs.baselineReportJson)
    }
    val verifyComparison = remember(prefs.verifyComparisonJson) {
        FfVerifyEngine.deserializeComparison(prefs.verifyComparisonJson)
    }

    val savedProfile = remember(prefs.savedSensitivityJson) {
        FfSensitivityCalculator.deserializeProfile(prefs.savedSensitivityJson)
    }
    val currentProfile = remember(
        hardwareMetrics,
        swipes.size,
        prefs.selectedPlayStyle,
        prefs.selectedClawMode,
        prefs.activeRange,
        prefs.customFireButtonPct,
        savedProfile
    ) {
        if (savedProfile != null &&
            savedProfile.clawMode == prefs.selectedClawMode &&
            savedProfile.calibratedSwipesCount == swipes.size
        ) {
            savedProfile
        } else {
            FfSensitivityCalculator.calculateProfile(
                metrics = hardwareMetrics,
                swipes = swipes.toList(),
                playStyle = prefs.selectedPlayStyle,
                clawMode = prefs.selectedClawMode,
                activeRange = prefs.activeRange,
                customFireButtonPct = prefs.customFireButtonPct
            )
        }
    }

    val displayGen = activeReport?.suggestedGeneral ?: currentProfile.general
    val displayRd = activeReport?.suggestedRedDot ?: currentProfile.redDot
    val display2x = activeReport?.suggestedScope2x ?: currentProfile.scope2x
    val display4x = activeReport?.suggestedScope4x ?: currentProfile.scope4x
    val displayAwm = activeReport?.suggestedSniperScope ?: currentProfile.sniperScope
    val displayLook = activeReport?.suggestedFreeLook ?: currentProfile.freeLook
    val displayFire = activeReport?.suggestedFireButtonPct ?: currentProfile.recommendedFireButtonPct

    val copyNumbersToClipboard: (String) -> Unit = { text ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Naxora Cast Sensitivity", text))
        onShowMessage("Sensitivity numbers copied to clipboard!")
    }

    val launchCastConsent: () -> Unit = {
        if (!permissionStatus.hasNotificationPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val launched = FfVisionConsentActivity.launch(context)
        if (!launched) {
            onShowMessage("Could not open screen cast dialog.")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("cast_sensitivity_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "cast_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!embeddedInTab) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("cast_back_button")) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Go back",
                                tint = TextPrimary
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ElectricCyan.copy(alpha = 0.16f),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Cast,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "5-Mission Cast Calibration",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Fair-Play Pixel Calibration • Measured vs Skipped Transparency",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                }
            }

            item(key = "cast_control_card") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MidnightSurface,
                    border = BorderStroke(
                        1.dp,
                        if (visionState.isActive) VerifiedGreen.copy(alpha = 0.7f) else ElectricCyan.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (visionState.isActive) Icons.Rounded.CheckCircle else Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = if (visionState.isActive) VerifiedGreen else ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (visionState.isActive) {
                                    "CAST LIVE • ${visionState.currentMission.shortTitle} (${visionState.overallProgressPct}%)"
                                } else {
                                    "Start 5-Mission Cast in Training Ground"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (visionState.isActive) VerifiedGreen else TextPrimary
                            )
                        }

                        Text(
                            text = if (visionState.isActive) {
                                visionState.statusNote
                            } else {
                                "Start Cast, open Free Fire Training Ground, aur har ek gun mission (Camera Turn → Close Hipfire → 2x → 4x → AWM) pura karein. Cast har axis alag-alag measure karke aapke exact 6 confirmed numbers lock kar dega."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        if (visionState.isActive) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MidnightSurfaceElevated,
                                border = BorderStroke(1.dp, MidnightBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Step: ${visionState.currentMissionProgress}/${visionState.currentMissionTarget} ${visionState.currentMission.unitLabel} • ${visionState.completedMissionsCount}/5 Measured • ${visionState.skippedMissionsCount} Skipped",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "${visionState.sessionMode.label} ${visionState.matchElapsedSec}s • ${visionState.hudHealthLabel} • Scoped: ${if (visionState.isScopedIn) "YES" else "NO"} • ${visionState.avgMatchFps} cap fps",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricCyan
                                    )
                                    LinearProgressIndicator(
                                        progress = { (visionState.overallProgressPct / 100f).coerceIn(0.05f, 1f) },
                                        color = VerifiedGreen,
                                        trackColor = MidnightBorder,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { FfLiveVisionService.advanceMission(context) },
                                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("skip_mission_step_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SkipNext,
                                        contentDescription = "Skip mission step",
                                        tint = ChampagneGold,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Skip Step", color = ChampagneGold, fontWeight = FontWeight.Bold)
                                }
                                Button(
                                    onClick = { FfLiveVisionService.finishAndAnalyze(context) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = VerifiedGreen,
                                        contentColor = TextOnAccent
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("finish_cast_analyze_button")
                                ) {
                                    Text("Finish", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { FfLiveVisionService.stop(context) },
                                    border = BorderStroke(1.dp, ErrorCoral.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("stop_cast_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.StopCircle,
                                        contentDescription = "Stop Cast",
                                        tint = ErrorCoral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else {
                            Button(
                                onClick = launchCastConsent,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCyan,
                                    contentColor = TextOnAccent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("start_cast_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cast,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (activeReport?.isMissionConfirmed == true) {
                                        "Re-run 5-Mission Cast Calibration"
                                    } else {
                                        "Start 5-Mission Cast in Training Ground"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (!permissionStatus.hasOverlayPermission) {
                            OutlinedButton(
                                onClick = { FfPermissionHelper.openOverlayPermissionSettings(context) },
                                border = BorderStroke(1.dp, UnverifiedAmber.copy(alpha = 0.75f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("grant_overlay_permission_button")
                            ) {
                                Text(
                                    text = "Allow Overlay to See Live Mission Pill & Final Result",
                                    color = UnverifiedAmber,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        runtimeSnapshot.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = UnverifiedAmber
                            )
                        }

                        HorizontalDivider(color = MidnightBorder)

                        Text(
                            text = "Your Grip / Finger Layout",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextSecondary
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FfClawMode.entries.forEach { claw ->
                                FilterChip(
                                    selected = prefs.selectedClawMode == claw,
                                    onClick = {
                                        scope.launch {
                                            FfMusicPreferencesStore.setPlayStyleAndClaw(
                                                context = context,
                                                playStyle = prefs.selectedPlayStyle,
                                                clawMode = claw
                                            )
                                            val recalculated = FfSensitivityCalculator.calculateProfile(
                                                metrics = hardwareMetrics,
                                                swipes = swipes.toList(),
                                                playStyle = prefs.selectedPlayStyle,
                                                clawMode = claw,
                                                activeRange = prefs.activeRange,
                                                customFireButtonPct = prefs.customFireButtonPct
                                            )
                                            FfMusicPreferencesStore.saveSensitivityProfile(context, recalculated)
                                        }
                                    },
                                    label = { Text(claw.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ElectricCyan.copy(alpha = 0.22f),
                                        selectedLabelColor = ElectricCyan
                                    ),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Show Mission Pill & Result Overlay",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Top pill guides M1–M5 live + shows Measured/Skipped card once done",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            Switch(
                                checked = prefs.showFloatingPill,
                                onCheckedChange = { checked ->
                                    scope.launch { FfMusicPreferencesStore.setShowFloatingPill(context, checked) }
                                },
                                colors = SwitchDefaults.colors(checkedTrackColor = ElectricCyan),
                                modifier = Modifier.testTag("toggle_cast_pill")
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Auto-Prompt Cast When Free Fire Opens",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = if (permissionStatus.hasUsageAccess) {
                                        "Sends a 1-tap Start Cast notification when game launches"
                                    } else {
                                        "Optional — requires Usage Access permission"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            Switch(
                                checked = prefs.autoPromptOnFfLaunch,
                                onCheckedChange = { checked ->
                                    if (checked && !permissionStatus.hasUsageAccess) {
                                        FfPermissionHelper.openUsageAccessSettings(context)
                                    }
                                    scope.launch {
                                        FfMusicPreferencesStore.setAutoPromptOnFfLaunch(context, checked)
                                        if (checked && permissionStatus.hasUsageAccess) {
                                            FfMonitorService.startSafely(context)
                                        } else if (!checked) {
                                            FfMonitorService.stopSafely(context)
                                        }
                                    }
                                },
                                colors = SwitchDefaults.colors(checkedTrackColor = VerifiedGreen),
                                modifier = Modifier.testTag("toggle_auto_prompt_cast")
                            )
                        }
                    }
                }
            }

            item(key = "current_ff_baseline_card") {
                CurrentFfBaselineCard(
                    savedBaseline = savedFfBaseline,
                    useBaseline = prefs.useCurrentFfBaseline,
                    onToggleUseBaseline = { enabled ->
                        if (enabled && savedFfBaseline == null) {
                            onShowMessage("Enter & save your current FF numbers below first.")
                        }
                        scope.launch {
                            FfMusicPreferencesStore.setUseCurrentFfBaseline(context, enabled)
                        }
                    },
                    onSaveBaseline = { baseline ->
                        scope.launch {
                            FfMusicPreferencesStore.saveCurrentFfBaseline(context, baseline, enableImmediately = true)
                            onShowMessage("Current FF sensitivity saved! Next Cast will adjust from it.")
                        }
                    }
                )
            }

            item(key = "verify_comparison_card") {
                VerifyComparisonCard(
                    comparison = verifyComparison,
                    hasBaselineReport = baselineReport != null,
                    isVerifyArmed = prefs.nextCastIsVerifyRound,
                    onRunVerifyRound = {
                        scope.launch {
                            FfMusicPreferencesStore.setNextCastIsVerifyRound(context, true)
                            launchCastConsent()
                        }
                    },
                    onCancelVerifyMode = {
                        scope.launch {
                            FfMusicPreferencesStore.setNextCastIsVerifyRound(context, false)
                        }
                    }
                )
            }

            item(key = "mission_program_checklist") {
                val missions = remember {
                    FfCalibrationMission.entries.filter { it != FfCalibrationMission.COMPLETED }
                }
                val completedFromReport = activeReport?.missionsCompleted ?: 0
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MidnightSurface,
                    border = BorderStroke(1.dp, MidnightBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Flag,
                                contentDescription = null,
                                tint = ChampagneGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "5-Mission Guided Cast Plan",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                        }

                        missions.forEach { mission ->
                            val isDone = if (visionState.isActive) {
                                mission.stepNumber <= visionState.completedMissionsCount
                            } else {
                                mission.stepNumber <= completedFromReport
                            }
                            val isCurrent = visionState.isActive && visionState.currentMission == mission
                            val statusText = when {
                                isDone -> "Done ✓"
                                isCurrent -> "${visionState.currentMissionProgress}/${visionState.currentMissionTarget}"
                                else -> "${mission.targetUnits} ${mission.unitLabel}"
                            }
                            val accent = when {
                                isDone -> VerifiedGreen
                                isCurrent -> ElectricCyan
                                else -> TextMuted
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isCurrent) ElectricCyan.copy(alpha = 0.08f) else MidnightSurfaceElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (isCurrent) ElectricCyan.copy(alpha = 0.55f) else MidnightBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                        Text(
                                            text = mission.shortTitle,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = if (isDone) VerifiedGreen else TextPrimary
                                        )
                                        val missionHint = if (mission == FfCalibrationMission.M3_SCOPE_2X || mission == FfCalibrationMission.M4_SCOPE_4X) {
                                            "${mission.cardInstruction} (Pixel cast detects Scope-open vs Unscoped, not lens label.)"
                                        } else {
                                            mission.cardInstruction
                                        }
                                        Text(
                                            text = missionHint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = accent.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = statusText,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = accent,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (activeReport != null) {
                item(key = "cast_report_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MidnightSurface,
                        border = BorderStroke(
                            1.dp,
                            if (activeReport.isMissionConfirmed) VerifiedGreen.copy(alpha = 0.7f) else ChampagneGold.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Verified,
                                        contentDescription = null,
                                        tint = if (activeReport.isMissionConfirmed) VerifiedGreen else ChampagneGold,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    val badgeColor = when {
                                        activeReport.confidencePct == 0 -> ErrorCoral
                                        activeReport.isMissionConfirmed -> VerifiedGreen
                                        else -> ChampagneGold
                                    }
                                    Column {
                                        Text(
                                            text = when {
                                                activeReport.confidencePct == 0 ->
                                                    "NO REAL DATA (${activeReport.missionsCompleted}/5 Measured • ${activeReport.skippedMissionsCount} Skipped)"
                                                activeReport.isMissionConfirmed ->
                                                    "5/5 MEASURED • ${activeReport.detectedArchetype}"
                                                else ->
                                                    "${activeReport.missionsCompleted}/5 MEASURED • ${activeReport.skippedMissionsCount} SKIPPED"
                                            },
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                            color = badgeColor
                                        )
                                        Text(
                                            text = activeReport.verdictTitle,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TextSecondary
                                        )
                                    }
                                }
                                val confColor = when {
                                    activeReport.confidencePct == 0 -> ErrorCoral
                                    activeReport.isMissionConfirmed -> VerifiedGreen
                                    else -> ElectricCyan
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = confColor.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = "${activeReport.confidencePct}% • ${activeReport.dataQualityLabel}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = confColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Text(
                                text = activeReport.verdictTip,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MidnightSurfaceElevated,
                                border = BorderStroke(1.dp, MidnightBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "${activeReport.sessionModeLabel} ${activeReport.matchDurationSec}s • Fights ${activeReport.fightsCount} • Weapon ${activeReport.primaryWeaponLabel}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "Head ${activeReport.headHits} vs Body ${activeReport.bodyHits} (${activeReport.headshotRatePct}% HS) • Recoil ${activeReport.recoilOvershoots} • ${activeReport.avgMatchFps} cap fps",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                    if (activeReport.rawEvidenceSummary.isNotBlank()) {
                                        Text(
                                            text = activeReport.rawEvidenceSummary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ElectricCyan
                                        )
                                    }
                                    Text(
                                        text = "Pan: ${activeReport.cameraPaceLabel} • ${activeReport.burstStyleLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    scope.launch {
                                        FfMusicPreferencesStore.saveMissionConfirmedResult(context, activeReport)
                                        onShowMessage("Sensitivity numbers saved!")
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (activeReport.applied) MidnightSurfaceElevated else VerifiedGreen,
                                    contentColor = if (activeReport.applied) VerifiedGreen else TextOnAccent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("apply_report_button")
                            ) {
                                Text(
                                    text = if (activeReport.applied) "Numbers Saved ✓" else "Save These Numbers ✓",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            item(key = "confirmed_sliders_card") {
                val isConfirmed = activeReport?.isMissionConfirmed == true
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MidnightSurface,
                    border = BorderStroke(1.dp, if (isConfirmed) VerifiedGreen.copy(alpha = 0.55f) else MidnightBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = null,
                                    tint = if (isConfirmed) VerifiedGreen else ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isConfirmed) {
                                        "Measured Sensitivity (5/5)"
                                    } else {
                                        "Free Fire Sensitivity Values"
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                            }
                            Text(
                                text = currentProfile.clawMode.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = SoftViolet
                            )
                        }

                        SensitivitySliderRow("General", displayGen, activeReport?.generalReason ?: "Complete Mission 1 & 2 to measure from real camera spin", status = activeReport?.generalStatus)
                        SensitivitySliderRow("Red Dot", displayRd, activeReport?.redDotReason ?: "Complete Mission 2 close hipfire to measure chest-to-head lift", status = activeReport?.redDotStatus)
                        SensitivitySliderRow("2x Scope (Scope-open M3)", display2x, activeReport?.scope2xReason ?: "Complete Mission 3 (Scope-open bursts) to measure mid-range recoil", status = activeReport?.scope2xStatus)
                        SensitivitySliderRow("4x Scope (Scope-open M4)", display4x, activeReport?.scope4xReason ?: "Complete Mission 4 (Scope-open bursts) to measure long-range stability", status = activeReport?.scope4xStatus)
                        SensitivitySliderRow("Sniper (AWM)", displayAwm, activeReport?.sniperReason ?: "Complete Mission 5 (AWM) to measure sniper quick-scope pace", status = activeReport?.sniperStatus)
                        SensitivitySliderRow("Free Look", displayLook, activeReport?.freeLookReason ?: "Derived from Mission 1 camera rotation speed", status = activeReport?.freeLookStatus)
                        SensitivitySliderRow("Fire Button %", displayFire, activeReport?.fireButtonReason ?: "Upward drag room tailored for your grip", suffix = "%")

                        Button(
                            onClick = {
                                val text = if (activeReport != null) {
                                    FfMatchReportAdvisor.formatReportForClipboard(activeReport)
                                } else {
                                    FfSensitivityCalculator.formatForClipboard(currentProfile)
                                }
                                copyNumbersToClipboard(text)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCyan,
                                contentColor = TextOnAccent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("copy_sensitivity_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Copy All Sensitivity Numbers", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item(key = "swipe_calibration_card") {
                val latestSwipes by rememberUpdatedState(swipes.toList())
                val latestPrefs by rememberUpdatedState(prefs)

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MidnightSurface,
                    border = BorderStroke(1.dp, MidnightBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Gesture,
                                    contentDescription = null,
                                    tint = SoftViolet,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Thumb Speed Calibration (${swipes.size}/5)",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                            }
                            if (swipes.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        swipes.clear()
                                        lastSwipeEval = null
                                        scope.launch {
                                            FfMusicPreferencesStore.saveSwipes(context, emptyList())
                                            val resetProf = FfSensitivityCalculator.calculateProfile(
                                                metrics = hardwareMetrics,
                                                swipes = emptyList(),
                                                playStyle = prefs.selectedPlayStyle,
                                                clawMode = prefs.selectedClawMode,
                                                activeRange = prefs.activeRange,
                                                customFireButtonPct = prefs.customFireButtonPct
                                            )
                                            FfMusicPreferencesStore.saveSensitivityProfile(context, resetProf)
                                        }
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("reset_swipes_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Reset thumb swipes",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Reset")
                                }
                            }
                        }

                        Text(
                            text = "Optional: Swipe UP naturally 3–5 times inside the pad below so we measure your exact thumb speed (mm/s) alongside the 5 Missions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(164.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF0A1424), Color(0xFF101D34))
                                    )
                                )
                                .pointerInput(hardwareMetrics) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val downEvent = awaitPointerEvent(PointerEventPass.Initial)
                                            val downChange = downEvent.changes.firstOrNull { it.pressed } ?: continue
                                            val startPos = downChange.position
                                            val startTime = System.currentTimeMillis()
                                            val points = mutableListOf(startPos)
                                            val times = mutableListOf(startTime)
                                            var lastPos = startPos
                                            var endTime = startTime

                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                val change = event.changes.firstOrNull { it.id == downChange.id }
                                                    ?: event.changes.firstOrNull()
                                                    ?: break
                                                lastPos = change.position
                                                endTime = System.currentTimeMillis()
                                                points.add(lastPos)
                                                times.add(endTime)
                                                activeSwipeTrail = points.toList()
                                                change.consume()
                                                if (!change.pressed) break
                                            }

                                            val dy = lastPos.y - startPos.y
                                            val dx = lastPos.x - startPos.x
                                            val duration = (endTime - startTime).coerceAtLeast(25L)
                                            if (dy < -18f) {
                                                val midIdx = (points.size / 2).coerceAtLeast(1)
                                                val halfPt = points[midIdx]
                                                val firstDur = (times[midIdx] - startTime).coerceAtLeast(10L)
                                                val secondDur = (endTime - times[midIdx]).coerceAtLeast(10L)
                                                val firstSpeed = kotlin.math.hypot(
                                                    (halfPt.x - startPos.x).toDouble(),
                                                    (halfPt.y - startPos.y).toDouble()
                                                ) / firstDur
                                                val secondSpeed = kotlin.math.hypot(
                                                    (lastPos.x - halfPt.x).toDouble(),
                                                    (lastPos.y - halfPt.y).toDouble()
                                                ) / secondDur
                                                val whipRatio = if (firstSpeed > 0.01) {
                                                    (secondSpeed / firstSpeed).toFloat().coerceIn(0.4f, 2.4f)
                                                } else 1.0f

                                                val sample = FfSwipeSample(
                                                    dxPx = dx,
                                                    dyPx = dy,
                                                    durationMs = duration,
                                                    lateHalfAccelRatio = whipRatio
                                                )
                                                val nextList = (latestSwipes + sample).takeLast(5)
                                                swipes.clear()
                                                swipes.addAll(nextList)
                                                lastSwipeEval = FfSensitivityCalculator.evaluateSingleSwipe(
                                                    sample = sample,
                                                    metrics = hardwareMetrics,
                                                    targetDragMm = latestPrefs.selectedPlayStyle.idealDragMm,
                                                    range = latestPrefs.activeRange
                                                )
                                                scope.launch {
                                                    FfMusicPreferencesStore.saveSwipes(context, nextList)
                                                    val updated = FfSensitivityCalculator.calculateProfile(
                                                        metrics = hardwareMetrics,
                                                        swipes = nextList,
                                                        playStyle = latestPrefs.selectedPlayStyle,
                                                        clawMode = latestPrefs.selectedClawMode,
                                                        activeRange = latestPrefs.activeRange,
                                                        customFireButtonPct = latestPrefs.customFireButtonPct
                                                    )
                                                    FfMusicPreferencesStore.saveSensitivityProfile(context, updated)
                                                }
                                            }
                                            activeSwipeTrail = emptyList()
                                        }
                                    }
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val midX = size.width / 2f
                                drawLine(
                                    color = ElectricCyan.copy(alpha = 0.25f),
                                    start = Offset(midX, size.height - 20f),
                                    end = Offset(midX, 20f),
                                    strokeWidth = 2f,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                                )
                                if (activeSwipeTrail.size >= 2) {
                                    val path = Path().apply {
                                        moveTo(activeSwipeTrail.first().x, activeSwipeTrail.first().y)
                                        for (pt in activeSwipeTrail.drop(1)) lineTo(pt.x, pt.y)
                                    }
                                    drawPath(
                                        path = path,
                                        color = VerifiedGreen,
                                        style = Stroke(width = 6f, cap = StrokeCap.Round)
                                    )
                                }
                            }
                            Text(
                                text = lastSwipeEval?.let { "${it.verdict.title}: ${it.coachingTip}" }
                                    ?: "Swipe UP here to measure your thumb drag speed",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (lastSwipeEval != null) VerifiedGreen else TextMuted,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(10.dp)
                            )
                        }
                    }
                }
            }

            item(key = "device_metrics_footer") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MidnightSurfaceElevated,
                    border = BorderStroke(1.dp, MidnightBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Device Physics: ${currentProfile.hardwareSummary} • ${hardwareMetrics.tier.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SensitivitySliderRow(
    label: String,
    value: Int,
    reason: String,
    suffix: String = "",
    status: FfAxisQuality? = null
) {
    val badgeColor = when (status) {
        FfAxisQuality.MEASURED -> VerifiedGreen
        FfAxisQuality.LOW_DATA -> ChampagneGold
        FfAxisQuality.SKIPPED -> TextMuted
        null -> null
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MidnightSurfaceElevated,
        border = BorderStroke(1.dp, MidnightBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (status != null && badgeColor != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = badgeColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = when (status) {
                                    FfAxisQuality.MEASURED -> "MEASURED ✓"
                                    FfAxisQuality.LOW_DATA -> "LOW DATA"
                                    FfAxisQuality.SKIPPED -> "SKIPPED"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                ),
                                color = badgeColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (status == FfAxisQuality.SKIPPED) {
                    MidnightBorder.copy(alpha = 0.45f)
                } else {
                    ElectricCyan.copy(alpha = 0.16f)
                }
            ) {
                Text(
                    text = "$value$suffix",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    ),
                    color = if (status == FfAxisQuality.SKIPPED) TextMuted else ElectricCyan,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
    }
}
