package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.HolidayFairyLightsStrip
import com.example.ui.components.SantaHatSticker
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.LuxuryHairline
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VerifiedGreen

enum class DeviceToolTab(val label: String) {
    SCAM_CHECKER("Live Link Check"),
    PHOTO_COMPRESSOR("Photo & PDF KB")
}

@Composable
fun ToolsScreen(
    initialTab: DeviceToolTab = DeviceToolTab.SCAM_CHECKER,
    sharedLinkText: String? = null,
    onConsumeSharedLink: () -> Unit = {},
    onOpenOfficialUrl: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var activeTool by rememberSaveable(initialTab) { mutableStateOf(initialTab) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HolidayFairyLightsStrip(bulbCount = 12, stripHeight = 12.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MidnightSurfaceElevated)
                                .border(0.8.dp, LuxuryHairline, RoundedCornerShape(12.dp))
                                .testTag("tools_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = TextPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "WebNexus Utility Suite",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp
                                ),
                                color = TextPrimary
                            )
                            Text(
                                text = "Live Network Link Audit • Photo & PDF KB Compression",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = VerifiedGreen,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SantaHatSticker(size = 24.dp, tiltDegrees = 14f)
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DeviceToolTab.entries.forEach { tab ->
                        val selected = activeTool == tab
                        val accent = when (tab) {
                            DeviceToolTab.SCAM_CHECKER -> ElectricCyan
                            DeviceToolTab.PHOTO_COMPRESSOR -> SoftViolet
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { activeTool = tab },
                            label = {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accent.copy(alpha = 0.16f),
                                selectedLabelColor = accent,
                                containerColor = MidnightSurfaceElevated,
                                labelColor = TextSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = LuxuryHairline,
                                selectedBorderColor = accent.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tool_tab_${tab.name.lowercase()}")
                        )
                    }
                }
            }

            when (activeTool) {
                DeviceToolTab.SCAM_CHECKER -> item {
                    LinkInspectorToolSection(
                        initialSharedText = sharedLinkText,
                        onConsumeSharedText = onConsumeSharedLink,
                        onOpenSafeUrl = onOpenOfficialUrl
                    )
                }

                DeviceToolTab.PHOTO_COMPRESSOR -> item {
                    MediaCompressorToolSection()
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}
