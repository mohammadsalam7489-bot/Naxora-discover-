package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.HolidayFairyLightsStrip
import com.example.ui.components.SantaHatSticker
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.VerifiedGreen

enum class AppNavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DISCOVER(
        route = "tab_discover",
        label = "Discover",
        selectedIcon = Icons.Rounded.Explore,
        unselectedIcon = Icons.Outlined.Explore
    ),
    FF_MUSIC(
        route = "tab_ff_music",
        label = "FF Music",
        selectedIcon = Icons.Rounded.SportsEsports,
        unselectedIcon = Icons.Outlined.SportsEsports
    ),
    SCAN_LINK(
        route = "tab_scan_link",
        label = "Scan Link",
        selectedIcon = Icons.Rounded.Shield,
        unselectedIcon = Icons.Outlined.Shield
    ),
    IMAGE_SIZE(
        route = "tab_image_size",
        label = "Image Size",
        selectedIcon = Icons.Rounded.PhotoSizeSelectLarge,
        unselectedIcon = Icons.Outlined.PhotoSizeSelectLarge
    )
}

@Composable
fun ScanLinkTabScreen(
    sharedLinkText: String? = null,
    onConsumeSharedLink: () -> Unit = {},
    onOpenOfficialUrl: (String) -> Unit,
    onBackToDiscover: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBackToDiscover)

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("scan_link_tab_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "scan_link_header") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HolidayFairyLightsStrip(bulbCount = 12, stripHeight = 9.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ElectricCyanContainer,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Security,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Scan Link & SMS",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Black,
                                    fontSize = 17.sp
                                ),
                                color = TextPrimary,
                                maxLines = 1
                            )
                            Text(
                                text = "Live DNS, Redirect Unshortener & SSL Inspector",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = VerifiedGreen,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SantaHatSticker(size = 22.dp, tiltDegrees = 14f)
                    }
                }
            }

            item(key = "scan_link_body") {
                LinkInspectorToolSection(
                    initialSharedText = sharedLinkText,
                    onConsumeSharedText = onConsumeSharedLink,
                    onOpenSafeUrl = onOpenOfficialUrl
                )
            }

            item(key = "scan_link_spacer") {
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}

@Composable
fun ImageSizeTabScreen(
    onBackToDiscover: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBackToDiscover)

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("image_size_tab_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "image_size_header") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HolidayFairyLightsStrip(bulbCount = 12, stripHeight = 9.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SoftViolet.copy(alpha = 0.16f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Compress,
                                    contentDescription = null,
                                    tint = SoftViolet,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Image & PDF Size",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Black,
                                    fontSize = 17.sp
                                ),
                                color = TextPrimary,
                                maxLines = 1
                            )
                            Text(
                                text = "Resize Photo KB, Passport/Sign & Compress PDF",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = SoftViolet,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SantaHatSticker(size = 22.dp, tiltDegrees = 14f)
                    }
                }
            }

            item(key = "image_size_body") {
                MediaCompressorToolSection()
            }

            item(key = "image_size_spacer") {
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}
