package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.BuildConfig
import com.example.R
import com.example.data.network.AppUpdateInfo
import com.example.data.network.AppUpdateState
import com.example.data.network.OtaPatchState
import com.example.data.network.RemoteOtaPatch
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.SoftVioletContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.UnverifiedAmber
import com.example.ui.theme.VerifiedGreen
import java.util.Locale

@Composable
fun InAppUpdateBanner(
    currentVersion: String,
    update: AppUpdateInfo,
    onUpdateNow: () -> Unit,
    onViewDetails: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 0.9.dp,
                brush = Brush.linearGradient(listOf(ElectricCyan.copy(alpha = 0.65f), SoftViolet.copy(alpha = 0.6f))),
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("in_app_update_banner"),
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurfaceElevated
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ElectricCyanContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = stringResource(R.string.update_banner_title, update.tagName),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sizeLabel = update.apkSizeBytes?.let { " • ${formatBytes(it)}" }.orEmpty()
                        Text(
                            text = "v$currentVersion → ${update.tagName}$sizeLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(32.dp)
                        .testTag("dismiss_update_banner_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.dismiss_update_cd),
                        tint = TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (update.releaseNotes.isNotBlank()) {
                Text(
                    text = update.releaseNotes,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brush.linearGradient(listOf(ElectricCyan, SoftViolet)))
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onUpdateNow)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("in_app_update_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            tint = TextOnAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.update_now_button),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextOnAccent
                        )
                    }
                }

                OutlinedButton(
                    onClick = onViewDetails,
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(0.9.dp, MidnightBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("update_details_button")
                ) {
                    Text(
                        text = stringResource(R.string.update_details_button),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
fun InAppOtaPatchBanner(
    otaState: OtaPatchState,
    onDownloadPatch: (RemoteOtaPatch) -> Unit,
    onRestartApp: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 0.9.dp,
                brush = Brush.linearGradient(listOf(VerifiedGreen.copy(alpha = 0.7f), ElectricCyan.copy(alpha = 0.6f))),
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("in_app_ota_patch_banner"),
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurfaceElevated
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(VerifiedGreen.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (otaState) {
                                is OtaPatchState.ReadyToRestart -> Icons.Rounded.RestartAlt
                                else -> Icons.Rounded.AutoAwesome
                            },
                            contentDescription = null,
                            tint = VerifiedGreen,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        val title = when (otaState) {
                            is OtaPatchState.PatchAvailable -> "Live Content Update Ready (${formatBytes(otaState.patch.sizeBytes)})"
                            is OtaPatchState.Downloading -> "Updating Resources Inside App..."
                            is OtaPatchState.ReadyToRestart -> "Patch Applied • Restart Ready"
                            else -> "Live Resource Sync"
                        }
                        val sub = when (otaState) {
                            is OtaPatchState.PatchAvailable -> otaState.patch.releaseNotes.ifBlank {
                                "${otaState.patch.patchTitle} • No APK reinstall needed"
                            }
                            is OtaPatchState.Downloading -> "${(otaState.progress * 100).toInt()}% • Downloading small resource file..."
                            is OtaPatchState.ReadyToRestart -> "Tap Restart App to apply updated websites & links immediately."
                            else -> ""
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (sub.isNotBlank()) {
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (otaState !is OtaPatchState.Downloading) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(32.dp)
                            .testTag("dismiss_ota_banner_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.dismiss_update_cd),
                            tint = TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            when (otaState) {
                is OtaPatchState.PatchAvailable -> {
                    Button(
                        onClick = { onDownloadPatch(otaState.patch) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VerifiedGreen,
                            contentColor = TextOnAccent
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("ota_download_patch_button")
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Update Inside App (${formatBytes(otaState.patch.sizeBytes)})",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                is OtaPatchState.Downloading -> {
                    LinearProgressIndicator(
                        progress = { otaState.progress.coerceIn(0f, 1f) },
                        color = VerifiedGreen,
                        trackColor = MidnightSurfaceHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                }

                is OtaPatchState.ReadyToRestart -> {
                    Button(
                        onClick = onRestartApp,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan,
                            contentColor = TextOnAccent
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("ota_restart_app_button")
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Restart Naxora Web", fontWeight = FontWeight.Bold)
                    }
                }

                else -> Unit
            }
        }
    }
}

@Composable
fun AppUpdateDialog(
    currentVersion: String,
    appliedPatchVersion: Int = 1,
    updateState: AppUpdateState,
    otaPatchState: OtaPatchState = OtaPatchState.Idle,
    onDownloadPatch: (RemoteOtaPatch) -> Unit = {},
    onRestartApp: () -> Unit = {},
    onDownloadApk: (AppUpdateInfo) -> Unit,
    onOpenReleasePage: (AppUpdateInfo) -> Unit,
    onRetryCheck: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MidnightSurfaceElevated,
            border = BorderStroke(1.dp, MidnightBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("app_update_dialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SoftVioletContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = SoftViolet,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.app_update_dialog_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Installed: v$currentVersion • Patch v$appliedPatchVersion",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            Text(
                                text = "Repo: ${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.dismiss_update_cd),
                            tint = TextSecondary
                        )
                    }
                }

                // PUBG-Style In-App Live Resource Patch Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MidnightSurfaceHigh,
                    border = BorderStroke(1.dp, VerifiedGreen.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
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
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = VerifiedGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "In-App Resource Patch (Zero Reinstall)",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = VerifiedGreen
                            )
                        }
                        when (otaPatchState) {
                            OtaPatchState.Idle,
                            OtaPatchState.Checking -> {
                                Text(
                                    text = "Checking live content & catalog patch...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            is OtaPatchState.UpToDate -> {
                                Text(
                                    text = "Live catalog patch v${otaPatchState.appliedPatchVersion} is already synced inside your app.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            is OtaPatchState.PatchAvailable -> {
                                Text(
                                    text = "${otaPatchState.patch.patchTitle} (${formatBytes(otaPatchState.patch.sizeBytes)}): ${otaPatchState.patch.releaseNotes.ifBlank { "New movies, music & web directory entries ready." }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                                Button(
                                    onClick = { onDownloadPatch(otaPatchState.patch) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = VerifiedGreen,
                                        contentColor = TextOnAccent
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Download Inside App & Apply", fontWeight = FontWeight.Bold)
                                }
                            }
                            is OtaPatchState.Downloading -> {
                                Text(
                                    text = "Downloading live patch... ${(otaPatchState.progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ElectricCyan
                                )
                                LinearProgressIndicator(
                                    progress = { otaPatchState.progress.coerceIn(0f, 1f) },
                                    color = VerifiedGreen,
                                    trackColor = MidnightSurfaceElevated,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                            }
                            is OtaPatchState.ReadyToRestart -> {
                                Text(
                                    text = "Patch v${otaPatchState.patch.patchVersion} downloaded! Tap below to restart Naxora Web cleanly with updated data.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VerifiedGreen
                                )
                                Button(
                                    onClick = onRestartApp,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ElectricCyan,
                                        contentColor = TextOnAccent
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Apply & Restart App", fontWeight = FontWeight.Bold)
                                }
                            }
                            is OtaPatchState.Error -> {
                                Text(
                                    text = otaPatchState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = UnverifiedAmber
                                )
                            }
                        }
                    }
                }

                when (updateState) {
                    AppUpdateState.Idle,
                    AppUpdateState.Checking -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                color = ElectricCyan,
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.checking_updates_label),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }

                    is AppUpdateState.UpToDate -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MidnightSurfaceHigh,
                            border = BorderStroke(1.dp, VerifiedGreen.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = VerifiedGreen,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.up_to_date_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = stringResource(R.string.up_to_date_subtitle, currentVersion),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = onRetryCheck,
                                modifier = Modifier.testTag("recheck_update_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Check Again", color = ElectricCyan)
                            }
                            TextButton(onClick = onDismiss) {
                                Text("Close", color = TextSecondary)
                            }
                        }
                    }

                    is AppUpdateState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MidnightSurfaceHigh,
                            border = BorderStroke(1.dp, UnverifiedAmber.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = UnverifiedAmber,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = updateState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = onDismiss) {
                                Text("Close", color = TextSecondary)
                            }
                            Button(
                                onClick = onRetryCheck,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCyan,
                                    contentColor = TextOnAccent
                                )
                            ) {
                                Text("Retry")
                            }
                        }
                    }

                    is AppUpdateState.UpdateAvailable -> {
                        val update = updateState.update
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VersionPill(label = "v$currentVersion", highlight = false)
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            VersionPill(label = update.tagName, highlight = true)
                            update.apkSizeBytes?.let { bytes ->
                                Text(
                                    text = formatBytes(bytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MidnightSurfaceHigh)
                                .padding(12.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "What's New",
                                style = MaterialTheme.typography.labelLarge,
                                color = ElectricCyan
                            )
                            Text(
                                text = update.releaseNotes.ifBlank {
                                    "A newer version (${update.tagName}) is published on GitHub Releases."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onDownloadApk(update) },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCyan,
                                    contentColor = TextOnAccent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("dialog_download_update_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.download_update_apk_button),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                )
                            }

                            if (update.releasePageUrl.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { onOpenReleasePage(update) },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, MidnightBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = null,
                                        tint = TextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Open GitHub Release Page",
                                        color = TextPrimary
                                    )
                                }
                            }

                            Text(
                                text = "Tip: Agar purana app GitHub Release se installed hai toh bina uninstall kiye seedha 'Update' ho jata hai (data safe rahega). Sirf alag preview build se switch karne par ek baar reinstall chahiye hota hai.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionPill(
    label: String,
    highlight: Boolean
) {
    Surface(
        shape = CircleShape,
        color = if (highlight) ElectricCyanContainer else MidnightSurfaceHigh,
        border = BorderStroke(
            1.dp,
            if (highlight) ElectricCyan.copy(alpha = 0.5f) else MidnightBorder
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (highlight) ElectricCyan else TextSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

private fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        val kb = (bytes / 1024.0).coerceAtLeast(1.0)
        String.format(Locale.US, "%.0f KB", kb)
    }
}
