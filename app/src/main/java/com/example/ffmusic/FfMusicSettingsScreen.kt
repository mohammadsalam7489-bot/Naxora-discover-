package com.example.ffmusic

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.MidnightBg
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

/**
 * Dedicated FF Music Mode Setup, Floating Icon Customizer, and Isolated 50-Song Online Database.
 */
@Composable
fun FfMusicSettingsScreen(
    onBack: () -> Unit,
    embeddedInTab: Boolean = false,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val prefs by FfMusicPreferencesStore.observe(context).collectAsStateWithLifecycle(
        initialValue = FfPreferencesState()
    )
    val dbLibrary by FfMusicDatabase.observeLibrary(context).collectAsStateWithLifecycle(
        initialValue = FfMusicCatalog.candidateTracks
    )
    val runtime by FfMusicRuntimeBus.snapshot.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        FfMusicDatabase.ensureSeeded(context)
    }

    var permStatus by remember { mutableStateOf(FfPermissionHelper.checkStatus(context)) }
    var selectedCategory by remember { mutableStateOf<FfMusicCategory?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var isSyncingOnline by remember { mutableStateOf(false) }
    var syncDoneCount by remember { mutableIntStateOf(0) }
    var syncReadyCount by remember { mutableIntStateOf(0) }
    var bannerFeedback by remember { mutableStateOf<String?>(null) }
    var editingTrack by remember { mutableStateOf<FfMusicTrack?>(null) }
    var singlePickTargetTrackId by remember { mutableStateOf<String?>(null) }
    var onlineSearchQuery by rememberSaveable { mutableStateOf("") }
    var onlineSearchResults by remember { mutableStateOf<List<FfOnlineCandidate>>(emptyList()) }
    var isSearchingOnline by remember { mutableStateOf(false) }
    var onlineSearchError by remember { mutableStateOf<String?>(null) }
    var onlineSearchDone by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, prefs.enabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = FfPermissionHelper.checkStatus(context)
                permStatus = updated
                FfMusicRuntimeBus.update { it.copy(hasOverlayPermission = updated.hasOverlayPermission) }
                if (prefs.enabled && updated.hasUsageAccess) {
                    FfMonitorService.startSafely(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        permStatus = FfPermissionHelper.checkStatus(context)
    }

    val singleAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val targetId = singlePickTargetTrackId
        singlePickTargetTrackId = null
        if (uri != null && targetId != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            scope.launch {
                FfMusicDatabase.ensureSeeded(context).updateLocalAudio(targetId, uri.toString())
                bannerFeedback = "Local audio saved to FF database."
            }
        }
    }

    val batchAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val dao = FfMusicDatabase.ensureSeeded(context)
            var matched = 0
            var unmatched = 0
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val fileName = queryDisplayName(context, uri).orEmpty()
                val matchId = FfAudioMatcher.findBestMatchingTrackId(fileName, dbLibrary)
                if (matchId != null) {
                    dao.updateLocalAudio(matchId, uri.toString())
                    matched++
                } else {
                    unmatched++
                }
            }
            bannerFeedback = "Matched $matched audio file(s) into FF DB" +
                if (unmatched > 0) " • $unmatched unmatched" else ""
        }
    }

    val readyCount = remember(dbLibrary) { dbLibrary.count { it.isPlayable } }
    val savedTrackIds = remember(dbLibrary) { dbLibrary.map { it.id }.toSet() }
    val totalCount = dbLibrary.size.coerceAtLeast(1)
    val filteredTracks = remember(dbLibrary, selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase()
        dbLibrary.filter { track ->
            val catOk = selectedCategory == null || track.category == selectedCategory
            val qOk = q.isBlank() ||
                track.title.lowercase().contains(q) ||
                track.artist.lowercase().contains(q) ||
                track.number.toString() == q
            catOk && qOk
        }
    }

    val modeStatusLabel = when {
        !prefs.enabled -> "OFF"
        !permStatus.hasUsageAccess -> "SETUP NEEDED"
        !runtime.monitorServiceRunning -> "STOPPED"
        runtime.freeFireDetected -> "FREE FIRE ACTIVE"
        else -> "ARMED • LIVE"
    }
    val modeStatusColor = when {
        !prefs.enabled -> TextMuted
        !permStatus.hasUsageAccess -> UnverifiedAmber
        !runtime.monitorServiceRunning -> ErrorCoral
        runtime.freeFireDetected -> VerifiedGreen
        else -> ElectricCyan
    }

    val containerModifier = if (embeddedInTab) {
        modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("ff_music_settings_screen")
    } else {
        modifier
            .fillMaxSize()
            .background(MidnightBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("ff_music_settings_screen")
    }

    Box(modifier = containerModifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (embeddedInTab) 16.dp else 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!embeddedInTab) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("ff_music_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                }
                Image(
                    painter = painterResource(id = R.drawable.noxora_icon_art),
                    contentDescription = "Naxora FF Music",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "FF Music Mode",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = "Personal ${dbLibrary.size}-Track Free Fire Player",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = modeStatusColor.copy(alpha = 0.16f),
                    border = BorderStroke(0.8.dp, modeStatusColor.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = modeStatusLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 9.5.sp
                        ),
                        color = modeStatusColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. One-time Permanent Enable Toggle + Auto-Start Toggle
                item(key = "ff_hero_toggle") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MidnightSurfaceElevated,
                        border = BorderStroke(
                            1.1.dp,
                            Brush.horizontalGradient(
                                listOf(
                                    if (prefs.enabled) VerifiedGreen else ElectricCyan,
                                    SoftViolet.copy(alpha = 0.7f)
                                )
                            )
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Enable FF Mode",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "One-time setup. Closing Naxora or restarting your phone keeps FF Mode armed.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                                Switch(
                                    checked = prefs.enabled,
                                    onCheckedChange = { enable ->
                                        scope.launch {
                                            FfMusicPreferencesStore.setEnabled(context, enable)
                                            if (enable) {
                                                if (FfPermissionHelper.hasUsageStatsPermission(context)) {
                                                    FfMonitorService.startSafely(context)
                                                    bannerFeedback = "FF Mode ON! Free Fire khulte hi gaming music ready milega."
                                                } else {
                                                    bannerFeedback = "Grant Usage Access below so Naxora can detect Free Fire."
                                                }
                                            } else {
                                                FfMonitorService.stopSafely(context)
                                                FfMusicPlaybackService.stopSessionSafely(context)
                                                bannerFeedback = "FF Mode disabled."
                                            }
                                        }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = TextOnAccent,
                                        checkedTrackColor = VerifiedGreen
                                    ),
                                    modifier = Modifier.testTag("ff_mode_enable_switch")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Auto-Play when Free Fire opens",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "ON = tries playing immediately on FF launch (notification stays as fallback).",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                                Switch(
                                    checked = prefs.autoStartOnFfLaunch,
                                    onCheckedChange = { auto ->
                                        scope.launch {
                                            FfMusicPreferencesStore.setAutoStartOnFfLaunch(context, auto)
                                        }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = TextOnAccent,
                                        checkedTrackColor = ElectricCyan
                                    ),
                                    modifier = Modifier.testTag("ff_auto_start_switch")
                                )
                            }

                            val ffInstalledLabel = if (permStatus.installedFreeFirePackages.isEmpty()) {
                                "Supports Free Fire & Free Fire MAX"
                            } else {
                                val names = permStatus.installedFreeFirePackages.joinToString(", ") {
                                    if (it.contains("max")) "Free Fire MAX" else "Free Fire"
                                }
                                "Detected on phone: $names"
                            }
                            Text(
                                text = ffInstalledLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (permStatus.installedFreeFirePackages.isEmpty()) TextMuted else VerifiedGreen
                            )

                            if (prefs.enabled && permStatus.hasUsageAccess) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (runtime.monitorServiceRunning) VerifiedGreen.copy(alpha = 0.11f) else ErrorCoral.copy(alpha = 0.14f),
                                    border = BorderStroke(
                                        0.8.dp,
                                        if (runtime.monitorServiceRunning) VerifiedGreen.copy(alpha = 0.45f) else ErrorCoral.copy(alpha = 0.5f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (runtime.monitorServiceRunning) {
                                                "Detector running live in background (survives app close)."
                                            } else {
                                                "Detector stopped by Android. Tap Restart to re-arm."
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (runtime.monitorServiceRunning) VerifiedGreen else ErrorCoral,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                FfMonitorService.startSafely(context)
                                                bannerFeedback = "FF auto-detector restarted live."
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("ff_restart_detector_btn")
                                        ) {
                                            Text("Restart", fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                }
                                Text(
                                    text = "Tip (Realme/Oppo/Vivo/Xiaomi): Battery = Unrestricted & enable Autostart/Lock in Recents so Android never kills Free Fire detection.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }

                            Button(
                                onClick = {
                                    if (runtime.sessionActive) {
                                        FfMusicPlaybackService.sendAction(
                                            context,
                                            FfMusicPlaybackService.ACTION_STOP_FF_SESSION
                                        )
                                    } else {
                                        FfMusicPlaybackService.startMusic(context)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (runtime.sessionActive) ErrorCoral else ElectricCyan,
                                    contentColor = if (runtime.sessionActive) Color.White else TextOnAccent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("ff_start_stop_session_btn")
                            ) {
                                Icon(
                                    imageVector = if (runtime.sessionActive) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (runtime.sessionActive) "Stop FF Player" else "Play FF Music Now",
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                if (!permStatus.hasOverlayPermission) {
                    item(key = "ff_overlay_missing_banner") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = ErrorCoral.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, ErrorCoral.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ff_overlay_missing_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Layers,
                                        contentDescription = "Overlay permission required",
                                        tint = ErrorCoral,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Floating Icon & Pro HUD Blocked",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                        color = TextPrimary
                                    )
                                }
                                Text(
                                    text = "Display over other apps is OFF (Android/Realme often resets it after reinstalling). Allow it so the N bubble and Pro HUD appear over Free Fire.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Button(
                                    onClick = { FfPermissionHelper.openOverlayPermissionSettings(context) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ErrorCoral,
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("ff_alert_allow_overlay_btn")
                                ) {
                                    Text("Allow Overlay Now", fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                Text(
                                    text = "Realme/ColorOS tip: In Game Assistant, keep Focus Mode OFF or allow floating windows over games.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                } else if (!runtime.overlayAttachError.isNullOrBlank()) {
                    item(key = "ff_overlay_error_banner") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = UnverifiedAmber.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, UnverifiedAmber.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ff_overlay_error_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Overlay Blocked by System",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = UnverifiedAmber
                                )
                                Text(
                                    text = runtime.overlayAttachError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            FfMusicPlaybackService.startMusic(
                                                context,
                                                previewOverlayOnly = !runtime.sessionActive
                                            )
                                            bannerFeedback = "Retrying floating icon & Pro HUD…"
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = UnverifiedAmber,
                                            contentColor = TextOnAccent
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("ff_alert_retry_overlay_btn")
                                    ) {
                                        Text("Retry Icon", fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = { FfPermissionHelper.openOverlayPermissionSettings(context) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("ff_alert_review_overlay_btn")
                                    ) {
                                        Text("Overlay Settings", fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                } else if (prefs.isIconHidden && runtime.sessionActive) {
                    item(key = "ff_icon_hidden_banner") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ElectricCyan.copy(alpha = 0.12f),
                            border = BorderStroke(0.9.dp, ElectricCyan.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ff_icon_hidden_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Floating N icon is currently hidden.",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        FfMusicPlaybackService.sendAction(
                                            context,
                                            FfMusicPlaybackService.ACTION_SHOW_ICON
                                        )
                                        bannerFeedback = "Floating N icon restored."
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ElectricCyan,
                                        contentColor = TextOnAccent
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("ff_alert_unhide_icon_btn")
                                ) {
                                    Text("Unhide Icon", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                bannerFeedback?.let { msg ->
                    item(key = "ff_feedback_banner") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ElectricCyan.copy(alpha = 0.14f),
                            border = BorderStroke(0.8.dp, ElectricCyan.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = ElectricCyan,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                // 1a. Live Self-Test & Overlay Check Card
                item(key = "ff_live_self_test") {
                    val visionState by FfLiveVisionBus.state.collectAsStateWithLifecycle()
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MidnightSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            when {
                                !permStatus.hasOverlayPermission || !runtime.overlayAttachError.isNullOrBlank() ->
                                    ErrorCoral.copy(alpha = 0.65f)
                                runtime.isFloatingVisible -> VerifiedGreen.copy(alpha = 0.65f)
                                else -> ElectricCyan.copy(alpha = 0.55f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ff_diagnostics_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SportsEsports,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Live Self-Test & Overlay Check",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Black),
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "Test overlays right here before opening Free Fire & inspect real OS blocks.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val chips = listOf(
                                    Triple(
                                        "Overlay",
                                        if (!permStatus.hasOverlayPermission) "OFF"
                                        else if (!runtime.overlayAttachError.isNullOrBlank()) "BLOCKED"
                                        else if (runtime.isFloatingVisible) "ON SCREEN"
                                        else "READY",
                                        permStatus.hasOverlayPermission && runtime.overlayAttachError.isNullOrBlank()
                                    ),
                                    Triple(
                                        "Detector",
                                        if (runtime.monitorServiceRunning) "RUNNING" else "STOPPED",
                                        runtime.monitorServiceRunning
                                    ),
                                    Triple(
                                        "Usage",
                                        if (permStatus.hasUsageAccess) "OK" else "MISSING",
                                        permStatus.hasUsageAccess
                                    ),
                                    Triple(
                                        "Battery",
                                        if (permStatus.isIgnoringBatteryOptimization) "UNRESTRICTED" else "OPTIMIZED",
                                        permStatus.isIgnoringBatteryOptimization
                                    ),
                                    Triple(
                                        "Vision",
                                        if (visionState.isActive) visionState.qtePrompt else "STANDBY",
                                        visionState.isActive
                                    )
                                )
                                chips.forEach { (label, value, ok) ->
                                    val c = if (ok) VerifiedGreen else UnverifiedAmber
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = c.copy(alpha = 0.12f),
                                        border = BorderStroke(0.75.dp, c.copy(alpha = 0.45f))
                                    ) {
                                        Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
                                            Text(
                                                text = label.uppercase(),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                                                color = c
                                            )
                                            Text(
                                                text = value,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold, fontSize = 10.5.sp),
                                                color = TextPrimary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            val liveDiagnosticNote = runtime.overlayAttachError?.let { "Overlay error: $it" }
                                ?: runtime.statusMessage
                            if (!liveDiagnosticNote.isNullOrBlank()) {
                                Text(
                                    text = "Live status: $liveDiagnosticNote",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (!runtime.overlayAttachError.isNullOrBlank()) ErrorCoral else ElectricCyan
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (!FfPermissionHelper.hasOverlayPermission(context)) {
                                            FfPermissionHelper.openOverlayPermissionSettings(context)
                                            bannerFeedback = "Allow 'Display over other apps' first, then return and tap Test Overlays Now."
                                        } else {
                                            val ok = FfMusicPlaybackService.startPreviewHud(context)
                                            bannerFeedback = if (ok) {
                                                "12s Overlay Self-Test active — Crosshair, Drag Ring, Telemetry & N bubble are live now!"
                                            } else {
                                                "Android blocked starting the test overlay. Check battery/background permissions."
                                            }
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
                                        .testTag("ff_test_hud_now_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Layers,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (permStatus.hasOverlayPermission) "Test Overlays Now (12s)" else "Allow Overlay First",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        maxLines = 1
                                    )
                                }

                                if (runtime.sessionActive) {
                                    OutlinedButton(
                                        onClick = {
                                            FfMusicPlaybackService.sendAction(
                                                context,
                                                FfMusicPlaybackService.ACTION_STOP_FF_SESSION
                                            )
                                            bannerFeedback = "Stopped overlay test session."
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("ff_stop_hud_test_btn")
                                    ) {
                                        Text("Stop", fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            }

                            Text(
                                text = "Fair-Play Notice: Android blocks external apps from reading Free Fire's 3D player positions, editing game sensitivity automatically, or injecting touches. Overlays act as visual training guides and screen-pixel helpers only.",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = TextMuted
                            )
                        }
                    }
                }

                // 1b. Step-by-Step Free Fire Onboarding & Training Ground Guide
                item(key = "ff_training_guide") {
                    FfUserTrainingGuideCard(selectedPlayStyle = prefs.selectedPlayStyle)
                }

                // 1c. Pro Sensitivity & Thumb-Drag Calibration Lab
                item(key = "ff_sensitivity_analyzer") {
                    FfSensitivityAnalyzerCard(
                        prefs = prefs,
                        onFeedback = { msg -> bannerFeedback = msg }
                    )
                }

                // 1d. Safe Pro Gaming HUD Overlays
                item(key = "ff_pro_hud_controls") {
                    FfProHudControlsCard(
                        prefs = prefs,
                        permStatus = permStatus,
                        isOverlaySessionActive = runtime.sessionActive,
                        onFeedback = { msg -> bannerFeedback = msg }
                    )
                }

                // 2. Permissions Checklist
                item(key = "ff_permissions_header") {
                    Text(
                        text = "Required Permissions",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                }

                item(key = "ff_permissions_list") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FfPermissionCard(
                            icon = Icons.Rounded.Security,
                            title = "Usage Access (Detect Free Fire)",
                            description = "Detects when Free Fire opens or closes without touching game files.",
                            granted = permStatus.hasUsageAccess,
                            actionLabel = "Grant",
                            testTag = "ff_perm_usage_btn",
                            onAction = { FfPermissionHelper.openUsageAccessSettings(context) }
                        )
                        FfPermissionCard(
                            icon = Icons.Rounded.Layers,
                            title = "Display Over Other Apps",
                            description = "Shows the draggable floating music icon over Free Fire.",
                            granted = permStatus.hasOverlayPermission,
                            actionLabel = "Allow",
                            testTag = "ff_perm_overlay_btn",
                            onAction = { FfPermissionHelper.openOverlayPermissionSettings(context) }
                        )
                        FfPermissionCard(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "Notifications",
                            description = "Shows the Start Music / Not Now controls when Free Fire launches.",
                            granted = permStatus.hasNotificationPermission,
                            actionLabel = "Enable",
                            testTag = "ff_perm_notif_btn",
                            onAction = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    FfPermissionHelper.openNotificationSettings(context)
                                }
                            }
                        )
                        FfPermissionCard(
                            icon = Icons.Rounded.BatteryChargingFull,
                            title = "Battery Optimization (Recommended)",
                            description = "Keeps FF detection alive when Naxora is closed.",
                            granted = permStatus.isIgnoringBatteryOptimization,
                            actionLabel = "Review",
                            testTag = "ff_perm_battery_btn",
                            onAction = { FfPermissionHelper.openBatteryOptimizationSettings(context) }
                        )
                    }
                }

                // 3. Volume & Playback Options
                item(key = "ff_volume_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MidnightSurfaceElevated,
                        border = BorderStroke(0.9.dp, MidnightBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = null,
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "FF Music Volume",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                }
                                Text(
                                    text = "${(prefs.musicVolume * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                    color = ElectricCyan
                                )
                            }
                            Slider(
                                value = prefs.musicVolume,
                                onValueChange = { v ->
                                    scope.launch { FfMusicPreferencesStore.setMusicVolume(context, v) }
                                },
                                colors = SliderDefaults.colors(thumbColor = ElectricCyan, activeTrackColor = ElectricCyan),
                                modifier = Modifier.testTag("ff_music_volume_slider")
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = prefs.shuffleEnabled,
                                    onClick = { scope.launch { FfMusicPreferencesStore.setShuffle(context, !prefs.shuffleEnabled) } },
                                    leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("Shuffle") },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                                FilterChip(
                                    selected = prefs.repeatEnabled,
                                    onClick = { scope.launch { FfMusicPreferencesStore.setRepeat(context, !prefs.repeatEnabled) } },
                                    leadingIcon = { Icon(Icons.Rounded.Repeat, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("Repeat All") },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }
                    }
                }

                // 4. Floating Icon Customizer
                item(key = "ff_floating_customizer") {
                    FfFloatingCustomizerCard(
                        prefs = prefs,
                        hasOverlayPermission = permStatus.hasOverlayPermission,
                        isSessionActive = runtime.sessionActive,
                        onSizeChange = { sz -> scope.launch { FfMusicPreferencesStore.setIconSize(context, sz) } },
                        onAccentChange = { ac -> scope.launch { FfMusicPreferencesStore.setIconAccent(context, ac) } },
                        onOpacityChange = { op -> scope.launch { FfMusicPreferencesStore.setIconOpacity(context, op) } },
                        onToggleHidden = {
                            scope.launch { FfMusicPreferencesStore.setIconHidden(context, !prefs.isIconHidden) }
                        },
                        onTestOverlay = {
                            FfMusicPlaybackService.startMusic(context, previewOverlayOnly = !runtime.sessionActive)
                            bannerFeedback = "Floating icon active — drag it anywhere on screen."
                        }
                    )
                }

                // 5. Dedicated Separate FF Music Database (50 Tracks)
                item(key = "ff_library_header") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MidnightSurfaceElevated,
                        border = BorderStroke(0.9.dp, MidnightBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "FF Music Database (${dbLibrary.size} Songs)",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = "$readyCount / ${dbLibrary.size} Cached",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (readyCount > 0) VerifiedGreen else ElectricCyan
                                )
                            }
                            LinearProgressIndicator(
                                progress = {
                                    if (isSyncingOnline) (syncDoneCount / totalCount.toFloat()).coerceIn(0f, 1f)
                                    else (readyCount / totalCount.toFloat()).coerceIn(0f, 1f)
                                },
                                color = if (isSyncingOnline) ElectricCyan else VerifiedGreen,
                                trackColor = MidnightBg,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(99.dp))
                            )
                            Text(
                                text = "Separate database (`naxora_ff_music_db`) only for Free Fire. Press Play on any song, tap Load All Online, or search ANY phonk from the internet below to play & save it.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (isSyncingOnline) return@Button
                                        isSyncingOnline = true
                                        syncDoneCount = 0
                                        syncReadyCount = readyCount
                                        bannerFeedback = "Searching online streams for all 50 FF tracks…"
                                        scope.launch {
                                            val result = FfOnlineMusicResolver.syncAllOnline(
                                                context = context,
                                                forceRefresh = false
                                            ) { done, _, foundReady, _ ->
                                                syncDoneCount = done
                                                syncReadyCount = foundReady
                                            }
                                            isSyncingOnline = false
                                            val totalReady = result.newlyResolved + result.alreadyReady
                                            bannerFeedback = "FF DB synced: $totalReady/50 ready online (${result.newlyResolved} new)" +
                                                if (result.missing > 0) " • ${result.missing} not matched yet (can add local file)." else "!"
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ElectricCyan,
                                        contentColor = TextOnAccent
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("ff_load_all_online_btn")
                                ) {
                                    if (isSyncingOnline) {
                                        CircularProgressIndicator(
                                            color = TextOnAccent,
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isSyncingOnline) "$syncDoneCount/${dbLibrary.size} ($syncReadyCount)" else "Load All Online",
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }

                                OutlinedButton(
                                    onClick = { batchAudioPicker.launch(arrayOf("audio/*")) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(0.85f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("ff_batch_import_audio_btn")
                                ) {
                                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Local Files", maxLines = 1)
                                }
                            }

                            // Search ANY Online Phonk panel
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MidnightBg,
                                border = BorderStroke(0.9.dp, ElectricCyan.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Search Any Online Phonk",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                        color = ElectricCyan
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = onlineSearchQuery,
                                            onValueChange = { onlineSearchQuery = it },
                                            placeholder = { Text("e.g. Murder in My Mind", fontSize = 12.sp) },
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = ElectricCyan,
                                                unfocusedBorderColor = MidnightBorder
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("ff_online_search_input")
                                        )
                                        Button(
                                            onClick = {
                                                val q = onlineSearchQuery.trim()
                                                if (q.length < 2 || isSearchingOnline) return@Button
                                                isSearchingOnline = true
                                                onlineSearchError = null
                                                onlineSearchDone = false
                                                scope.launch {
                                                    val hits = runCatching {
                                                        FfOnlineMusicResolver.searchOnlinePhonks(q, limit = 8)
                                                    }.getOrElse {
                                                        onlineSearchError = "Network error — check internet connection."
                                                        emptyList()
                                                    }
                                                    onlineSearchResults = hits
                                                    isSearchingOnline = false
                                                    onlineSearchDone = true
                                                }
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = ElectricCyan,
                                                contentColor = TextOnAccent
                                            ),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("ff_online_search_btn")
                                        ) {
                                            if (isSearchingOnline) {
                                                CircularProgressIndicator(
                                                    color = TextOnAccent,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            } else {
                                                Icon(Icons.Rounded.Search, contentDescription = "Search online", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }

                                    onlineSearchError?.let { err ->
                                        Text(
                                            text = err,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ErrorCoral
                                        )
                                    }

                                    if (onlineSearchDone && onlineSearchError == null && onlineSearchResults.isEmpty()) {
                                        Text(
                                            text = "No matching online phonks found. Try another keyword.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextMuted
                                        )
                                    }

                                    onlineSearchResults.forEach { cand ->
                                        val candidateId = remember(cand) {
                                            FfOnlineMusicResolver.buildCustomTrackId(cand)
                                        }
                                        val alreadySaved = candidateId in savedTrackIds
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MidnightSurface,
                                            border = BorderStroke(0.6.dp, MidnightBorder),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = cand.title,
                                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                                        color = TextPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    val durTxt = if (cand.durationMs > 0L) {
                                                        val sec = cand.durationMs / 1000L
                                                        " • ${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"
                                                    } else ""
                                                    Text(
                                                        text = "${cand.artist.ifBlank { "Online Artist" }} • ${cand.sourceLabel}$durTxt",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                        color = TextSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        FfMusicPlaybackService.startOnlineCandidate(context, cand, saveToDb = false)
                                                        bannerFeedback = "Streaming \"${cand.title}\" from ${cand.sourceLabel}."
                                                    },
                                                    modifier = Modifier.minimumInteractiveComponentSize()
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.PlayArrow,
                                                        contentDescription = "Play ${cand.title}",
                                                        tint = ElectricCyan,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        scope.launch {
                                                            FfMusicDatabase.saveOnlineCandidate(context, cand)
                                                            bannerFeedback = "Saved \"${cand.title}\" into your FF DB!"
                                                        }
                                                    },
                                                    enabled = !alreadySaved,
                                                    shape = RoundedCornerShape(9.dp),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                                    modifier = Modifier.minimumInteractiveComponentSize()
                                                ) {
                                                    if (!alreadySaved) {
                                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    }
                                                    Text(
                                                        text = if (alreadySaved) "Saved" else "Save",
                                                        fontSize = 10.5.sp,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Filter saved FF tracks or #number…") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = ElectricCyan,
                                    unfocusedBorderColor = MidnightBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = selectedCategory == null,
                                    onClick = { selectedCategory = null },
                                    label = { Text("All (${dbLibrary.size})") },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                                FfMusicCategory.entries.forEach { cat ->
                                    val accent = Color(cat.accentHex)
                                    FilterChip(
                                        selected = selectedCategory == cat,
                                        onClick = { selectedCategory = cat },
                                        label = { Text("${cat.code} • ${cat.title.substringBefore(" /")}") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = accent.copy(alpha = 0.2f),
                                            selectedLabelColor = accent
                                        ),
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    )
                                }
                            }
                        }
                    }
                }

                // 6. All 50 Track Rows (Every Play button works immediately!)
                items(filteredTracks, key = { it.id }) { track ->
                    val isCurrent = runtime.currentTrack?.id == track.id
                    val isPlayingThis = isCurrent && runtime.isPlaying
                    val isLoadingThis = isCurrent && runtime.isBuffering
                    val catColor = Color(track.category.accentHex)

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isCurrent) catColor.copy(alpha = 0.12f) else MidnightSurface,
                        border = BorderStroke(
                            0.85.dp,
                            if (isCurrent) catColor.copy(alpha = 0.65f) else MidnightBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ff_track_${track.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(catColor.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${track.number}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black),
                                    color = catColor
                                )
                            }

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.category.code} • ${track.displayArtist}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val badgeText = when {
                                    isLoadingThis -> "Loading online…"
                                    !track.localAudioUri.isNullOrBlank() -> "Local File"
                                    track.isPlayable -> "${track.sourceLabel} • Cached"
                                    else -> "Auto Online"
                                }
                                val badgeColor = when {
                                    isLoadingThis -> ElectricCyan
                                    !track.localAudioUri.isNullOrBlank() -> VerifiedGreen
                                    track.isPlayable -> ElectricCyan
                                    else -> TextMuted
                                }
                                val isCustomTrack = track.id.startsWith("ff_custom_")
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = badgeText,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 10.sp
                                        ),
                                        color = badgeColor
                                    )
                                    if (isCustomTrack) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = SoftViolet.copy(alpha = 0.2f),
                                            border = BorderStroke(0.6.dp, SoftViolet.copy(alpha = 0.6f))
                                        ) {
                                            Text(
                                                text = "Custom",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 9.sp
                                                ),
                                                color = SoftViolet,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            if (track.id.startsWith("ff_custom_")) {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            FfMusicDatabase.ensureSeeded(context).deleteCustomTrack(track.id)
                                            bannerFeedback = "Removed \"${track.title}\" from FF DB."
                                        }
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "Delete custom track ${track.title}",
                                        tint = ErrorCoral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    singlePickTargetTrackId = track.id
                                    singleAudioPicker.launch(arrayOf("audio/*"))
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = "Attach local file for ${track.title}",
                                    tint = if (!track.localAudioUri.isNullOrBlank()) VerifiedGreen else TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            IconButton(
                                onClick = { editingTrack = track },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit URL for ${track.title}",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    if (isPlayingThis) {
                                        FfMusicPlaybackService.sendAction(
                                            context,
                                            FfMusicPlaybackService.ACTION_TOGGLE_PLAY_PAUSE
                                        )
                                    } else {
                                        FfMusicPlaybackService.startMusic(context, trackId = track.id)
                                    }
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                if (isLoadingThis) {
                                    CircularProgressIndicator(
                                        color = catColor,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlayingThis) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlayingThis) "Pause ${track.title}" else "Play ${track.title}",
                                        tint = catColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        editingTrack?.let { target ->
            FfTrackLinkDialog(
                track = target,
                onSave = { newTitle, newArtist, streamUrl, artUrl, verified ->
                    scope.launch {
                        FfMusicDatabase.ensureSeeded(context).updateTrackManual(
                            trackId = target.id,
                            title = newTitle,
                            artist = newArtist,
                            streamUrl = streamUrl.ifBlank { null },
                            artworkUrl = artUrl.ifBlank { null },
                            isVerified = verified
                        )
                        bannerFeedback = "Updated \"${newTitle}\" in FF database."
                        editingTrack = null
                    }
                },
                onClearLinks = {
                    scope.launch {
                        FfMusicDatabase.ensureSeeded(context).clearTrackLinks(target.id)
                        bannerFeedback = "Reset \"${target.title}\" to auto online."
                        editingTrack = null
                    }
                },
                onDismiss = { editingTrack = null }
            )
        }
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }
    }.getOrNull()
}
