package com.example.ffmusic

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.UnverifiedAmber
import com.example.ui.theme.VerifiedGreen
import kotlin.math.roundToInt

/**
 * Compact neon gaming "FF MUSIC" trigger button placed at the top of Naxora.
 */
@Composable
fun FfMusicTopButton(
    isEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (isEnabled) VerifiedGreen else ElectricCyan
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(99.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(
            1.dp,
            Brush.horizontalGradient(listOf(accent, Color(0xFFFF9F1C).copy(alpha = 0.85f)))
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("ff_music_top_button")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.noxora_icon_art),
                contentDescription = "Open FF Music Mode",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(15.dp)
                    .clip(CircleShape)
            )
            Text(
                text = "FF MUSIC",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Black,
                    fontSize = 10.sp,
                    letterSpacing = 0.5.sp
                ),
                color = accent,
                maxLines = 1,
                softWrap = false
            )
            if (isEnabled) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(VerifiedGreen)
                )
            }
        }
    }
}

@Composable
internal fun FfPermissionCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    val statusColor = if (granted) VerifiedGreen else UnverifiedAmber
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurfaceElevated,
        border = BorderStroke(0.9.dp, if (granted) VerifiedGreen.copy(alpha = 0.35f) else MidnightBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(statusColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                    contentDescription = title,
                    tint = statusColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            if (granted) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = VerifiedGreen.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "READY",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 10.sp
                        ),
                        color = VerifiedGreen,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            } else {
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(99.dp),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(testTag)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = actionLabel,
                        tint = statusColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = statusColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FfFloatingCustomizerCard(
    prefs: FfPreferencesState,
    hasOverlayPermission: Boolean,
    isSessionActive: Boolean,
    onSizeChange: (FfIconSize) -> Unit,
    onAccentChange: (FfIconAccent) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onToggleHidden: () -> Unit,
    onTestOverlay: () -> Unit
) {
    val accentColor = Color(prefs.iconAccent.colorHex)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MidnightSurfaceElevated,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MidnightBg)
                        .border(1.dp, MidnightBorder, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .alpha(if (prefs.isIconHidden) 0.25f else prefs.iconOpacity)
                            .size(prefs.iconSize.sizeDp.dp)
                            .clip(CircleShape)
                            .background(MidnightSurface)
                            .border(2.dp, accentColor, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (prefs.isIconHidden) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = "Floating Icon Hidden",
                                tint = accentColor,
                                modifier = Modifier.size((prefs.iconSize.sizeDp * 0.45f).dp)
                            )
                        } else {
                            Image(
                                painter = painterResource(id = R.drawable.noxora_icon_art),
                                contentDescription = "Naxora Floating Icon Preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size((prefs.iconSize.sizeDp - 6).dp)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Floating Gaming Icon",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = "Draggable neon icon • Doesn't block fire button",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${prefs.iconSize.label} • ${(prefs.iconOpacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = accentColor
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FfIconSize.entries.forEach { sz ->
                    val selected = prefs.iconSize == sz
                    FilterChip(
                        selected = selected,
                        onClick = { onSizeChange(sz) },
                        label = { Text("${sz.label} (${sz.sizeDp}dp)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accentColor.copy(alpha = 0.2f),
                            selectedLabelColor = accentColor
                        ),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FfIconAccent.entries.forEach { ac ->
                    val color = Color(ac.colorHex)
                    val selected = prefs.iconAccent == ac
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { onAccentChange(ac) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (selected) 30.dp else 24.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color.White else Color.Transparent,
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Icon Opacity", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Text("${(prefs.iconOpacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = accentColor)
                }
                Slider(
                    value = prefs.iconOpacity,
                    onValueChange = onOpacityChange,
                    valueRange = 0.45f..1.0f,
                    colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleHidden,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("ff_toggle_icon_visibility_btn")
                ) {
                    Icon(
                        imageVector = if (prefs.isIconHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (prefs.isIconHidden) "Show Icon" else "Hide Icon", maxLines = 1)
                }
                Button(
                    onClick = onTestOverlay,
                    enabled = hasOverlayPermission,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = TextOnAccent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("ff_test_overlay_btn")
                ) {
                    Text(if (isSessionActive) "Refresh Float" else "Preview Float", maxLines = 1, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun FfTrackLinkDialog(
    track: FfMusicTrack,
    onSave: (title: String, artist: String, streamUrl: String, artworkUrl: String, verified: Boolean) -> Unit,
    onClearLinks: () -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(track.id) { mutableStateOf(track.title) }
    var artist by remember(track.id) { mutableStateOf(track.artist) }
    var streamUrl by remember(track.id) { mutableStateOf(track.licensedStreamUrl.orEmpty()) }
    var artworkUrl by remember(track.id) { mutableStateOf(track.albumArtworkUrl.orEmpty()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Track #${track.number} • Link Audio",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Leave blank to auto-stream online, or paste a direct HTTPS audio URL (MP3/M4A/OGG/HLS).",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Track Title") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = MidnightBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = MidnightBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = streamUrl,
                    onValueChange = {
                        streamUrl = it
                        validationError = null
                    },
                    label = { Text("Direct HTTPS Audio URL (Optional)") },
                    placeholder = { Text("https://cdn.example.com/track.mp3") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = MidnightBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = artworkUrl,
                    onValueChange = { artworkUrl = it },
                    label = { Text("Artwork HTTPS URL (Optional)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = MidnightBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                validationError?.let { err ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ErrorCoral, modifier = Modifier.size(16.dp))
                        Text(err, style = MaterialTheme.typography.labelSmall, color = ErrorCoral)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanedUrl = streamUrl.trim()
                    if (cleanedUrl.isNotBlank() && !FfAudioMatcher.isAllowedStreamUrl(cleanedUrl)) {
                        validationError = "Use a valid HTTPS URL (YouTube URLs are not allowed)."
                        return@Button
                    }
                    onSave(
                        title.trim().ifBlank { track.title },
                        artist.trim(),
                        cleanedUrl,
                        artworkUrl.trim(),
                        cleanedUrl.isNotBlank()
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = TextOnAccent)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (track.isPlayable) {
                    TextButton(onClick = onClearLinks) {
                        Icon(Icons.Rounded.Close, contentDescription = null, tint = ErrorCoral, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Clear", color = ErrorCoral)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        }
    )
}
