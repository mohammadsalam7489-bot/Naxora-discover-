package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ffmusic.FfMusicTopButton
import com.example.data.local.CatalogSeedData
import com.example.data.network.AppUpdateInfo
import com.example.data.network.AppUpdateState
import com.example.data.network.OtaPatchState
import com.example.data.network.RemoteOtaPatch
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import com.example.ui.components.ChristmasCornerSticker
import com.example.ui.components.ChristmasFestiveBadgePill
import com.example.ui.components.ChristmasSnowCapRim
import com.example.ui.components.HolidayFairyLightsStrip
import com.example.ui.components.HollyMistletoeSticker
import com.example.ui.components.InAppOtaPatchBanner
import com.example.ui.components.InAppUpdateBanner
import com.example.ui.components.LiveNaxoraLogo
import com.example.ui.components.LiveWebsiteHeroCarousel
import com.example.ui.components.SnowflakeCrestSticker
import com.example.ui.components.WebsiteResultCard
import com.example.ui.components.categoryAccentColor
import com.example.ui.components.categoryIcon
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBg
import com.example.ui.theme.ChristmasCrimson
import com.example.ui.theme.ChristmasGold
import com.example.ui.theme.ChristmasPine
import com.example.ui.theme.ChristmasSnow
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.LuxuryHairline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.OfficialGold
import com.example.ui.theme.OfficialGoldBg
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VerifiedGreen
import kotlinx.coroutines.launch

@Suppress("UNUSED_PARAMETER")
@Composable
fun HomeScreen(
    searchQuery: String,
    catalogSites: List<WebsiteEntry>,
    websitePreviewUrls: Map<String, String> = emptyMap(),
    isWideScreen: Boolean,
    currentAppVersion: String,
    appUpdateState: AppUpdateState,
    isUpdateBannerDismissed: Boolean,
    otaPatchState: OtaPatchState = OtaPatchState.Idle,
    isOtaBannerDismissed: Boolean = false,
    otaAnnouncementBanner: String? = null,
    onCheckUpdatesClick: () -> Unit,
    onUpdateNowClick: (AppUpdateInfo) -> Unit,
    onOpenUpdateDetailsClick: () -> Unit,
    onDismissUpdateBanner: () -> Unit,
    onDownloadOtaPatch: (RemoteOtaPatch) -> Unit = {},
    onRestartAppForPatch: () -> Unit = {},
    onDismissOtaBanner: () -> Unit = {},
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String?) -> Unit,
    onVoiceSearchClick: () -> Unit,
    onCategoryClick: (WebsiteCategory) -> Unit,
    onOpenAllDirectory: () -> Unit,
    onOpenTools: (DeviceToolTab) -> Unit = {},
    onOpenWebsite: (WebsiteEntry) -> Unit = {},
    onShowDetails: (WebsiteEntry) -> Unit = {},
    isFfMusicEnabled: Boolean = false,
    onOpenFfMusic: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    var selectedSiteCategory by rememberSaveable { mutableStateOf<WebsiteCategory?>(null) }
    var inlineSiteFilter by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val allDiscoverSites = remember(catalogSites) {
        catalogSites.ifEmpty { CatalogSeedData.curatedWebsites }
    }

    val countsByCategory = remember(allDiscoverSites) {
        allDiscoverSites.groupingBy { it.category }.eachCount()
    }

    val orderedChipCategories = remember {
        val primary = listOf(
            WebsiteCategory.ENTERTAINMENT,
            WebsiteCategory.GOVERNMENT_SERVICES,
            WebsiteCategory.SHOPPING,
            WebsiteCategory.EDUCATION,
            WebsiteCategory.GAMING
        )
        primary + WebsiteCategory.entries.filterNot { it in primary }
    }

    val displayedDiscoverSites = remember(allDiscoverSites, selectedSiteCategory, inlineSiteFilter) {
        val q = inlineSiteFilter.trim().lowercase()
        allDiscoverSites.filter { site ->
            val catOk = selectedSiteCategory == null || site.category == selectedSiteCategory
            val qOk = q.isBlank() ||
                site.name.lowercase().contains(q) ||
                site.subcategory.lowercase().contains(q) ||
                site.category.displayName.lowercase().contains(q) ||
                site.description.lowercase().contains(q) ||
                site.keywords.any { it.lowercase().contains(q) }
            catOk && qOk
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .widthIn(max = 900.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Sleek Luxury Masthead with Live Animated Naxora Web Logo & Christmas Garland
            item(key = "discover_masthead") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HolidayFairyLightsStrip(bulbCount = 12, stripHeight = 9.dp)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            LiveNaxoraLogo(
                                size = 33.dp,
                                cornerRadius = 10.dp,
                                contentDescription = stringResource(R.string.app_name),
                                modifier = Modifier.testTag("naxora_live_logo")
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Black,
                                            fontSize = 16.5.sp,
                                            letterSpacing = (-0.25).sp
                                        ),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    ChristmasFestiveBadgePill(label = "XMAS • ${allDiscoverSites.size}")
                                }
                                Text(
                                    text = "Merry Christmas • Media, Govt & Verified Hub",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = ChristmasGold.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Surface(
                            onClick = { onOpenTools(DeviceToolTab.SCAM_CHECKER) },
                            shape = RoundedCornerShape(99.dp),
                            color = ChristmasCrimson.copy(alpha = 0.16f),
                            border = BorderStroke(0.75.dp, ChristmasGold.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("home_header_tools_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                HollyMistletoeSticker(size = 13.dp)
                                Icon(
                                    imageVector = Icons.Rounded.Security,
                                    contentDescription = stringResource(R.string.nav_tools),
                                    tint = ChristmasGold,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = stringResource(R.string.nav_tools),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    ),
                                    color = ChristmasGold
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FfMusicTopButton(
                            isEnabled = isFfMusicEnabled,
                            onClick = onOpenFfMusic
                        )
                        Text(
                            text = if (isFfMusicEnabled) {
                                "Active • Auto-detects Free Fire"
                            } else {
                                "Gaming music mode • 50 tracks"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (isFfMusicEnabled) VerifiedGreen else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 2. Unified Frosted Search Capsule + Voice + AI CTA
            item(key = "discover_search_dock") {
                val borderBrush = if (isFocused) {
                    Brush.linearGradient(listOf(ChristmasCrimson, ChristmasGold, ChristmasPine))
                } else {
                    Brush.linearGradient(
                        listOf(
                            ChristmasSnow.copy(alpha = 0.35f),
                            ChristmasCrimson.copy(alpha = 0.40f),
                            ChristmasGold.copy(alpha = 0.35f)
                        )
                    )
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xE010131C),
                    border = BorderStroke(if (isFocused) 1.25.dp else 0.85.dp, borderBrush),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        ChristmasSnowCapRim(
                            height = 5.dp,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(ElectricCyan.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.search_placeholder),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = onQueryChange,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = TextPrimary,
                                        fontSize = 12.5.sp
                                    ),
                                    cursorBrush = SolidColor(ElectricCyan),
                                    maxLines = 2,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { onSubmitSearch(null) }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { isFocused = it.isFocused }
                                        .testTag("ai_search_input")
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onQueryChange("") },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("clear_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.clear_search_cd),
                                        tint = TextSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = onVoiceSearchClick,
                                shape = RoundedCornerShape(99.dp),
                                color = Color(0xFF171B28),
                                border = BorderStroke(0.7.dp, Color.White.copy(alpha = 0.09f)),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("voice_search_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Mic,
                                        contentDescription = stringResource(R.string.voice_search_cd),
                                        tint = SoftViolet,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Voice",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.5.sp),
                                        color = TextPrimary
                                    )
                                }
                            }

                            Button(
                                onClick = { onSubmitSearch(null) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCyan,
                                    contentColor = TextOnAccent
                                ),
                                shape = RoundedCornerShape(99.dp),
                                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .height(32.dp)
                                    .testTag("find_websites_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.search_button),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 11.sp
                                    )
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                SnowflakeCrestSticker(size = 11.dp, tint = TextOnAccent)
                            }
                        }
                        }
                    }
                }
            }

            // 3. Spotlight Website Showcase Carousel
            item(key = "discover_spotlight") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Featured Portals",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.5.sp
                                ),
                                color = TextPrimary
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = VerifiedGreen.copy(alpha = 0.14f),
                            border = BorderStroke(0.55.dp, VerifiedGreen.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = "LIVE PREVIEW",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 8.sp,
                                    letterSpacing = 0.5.sp
                                ),
                                color = VerifiedGreen,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    LiveWebsiteHeroCarousel(
                        sites = allDiscoverSites,
                        previewUrls = websitePreviewUrls,
                        onOpenWebsite = onOpenWebsite
                    )
                }
            }

            // 3b. OTA Patch Banner
            item(key = "discover_ota_banner") {
                val showOtaBanner = !isOtaBannerDismissed && (
                    otaPatchState is OtaPatchState.PatchAvailable ||
                        otaPatchState is OtaPatchState.Downloading ||
                        otaPatchState is OtaPatchState.ReadyToRestart
                    )
                AnimatedVisibility(
                    visible = showOtaBanner,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    InAppOtaPatchBanner(
                        otaState = otaPatchState,
                        onDownloadPatch = onDownloadOtaPatch,
                        onRestartApp = onRestartAppForPatch,
                        onDismiss = onDismissOtaBanner
                    )
                }
            }

            // 3c. Announcement Notice
            if (!otaAnnouncementBanner.isNullOrBlank()) {
                item(key = "discover_announcement") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF101522),
                        border = BorderStroke(0.75.dp, ElectricCyan.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ota_announcement_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = otaAnnouncementBanner,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            // 3d. App Update Notification Banner
            item(key = "discover_update_banner") {
                val updateAvailable = appUpdateState as? AppUpdateState.UpdateAvailable
                AnimatedVisibility(
                    visible = updateAvailable != null && !isUpdateBannerDismissed,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    if (updateAvailable != null) {
                        InAppUpdateBanner(
                            currentVersion = currentAppVersion,
                            update = updateAvailable.update,
                            onUpdateNow = { onUpdateNowClick(updateAvailable.update) },
                            onViewDetails = onOpenUpdateDetailsClick,
                            onDismiss = onDismissUpdateBanner
                        )
                    }
                }
            }

            // 4. Trending Tasks Strip
            item(key = "discover_trending_tasks") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TrendingUp,
                            contentDescription = null,
                            tint = ChampagneGold,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.popular_tasks_title),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            ),
                            color = TextPrimary
                        )
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(CatalogSeedData.popularTasks) { index, task ->
                            Surface(
                                onClick = {
                                    if (task.contains("Scan SMS", ignoreCase = true) || task.contains("Web Link", ignoreCase = true)) {
                                        onOpenTools(DeviceToolTab.SCAM_CHECKER)
                                    } else if (task.contains("Resize Photo", ignoreCase = true) || task.contains("PDF to KB", ignoreCase = true)) {
                                        onOpenTools(DeviceToolTab.PHOTO_COMPRESSOR)
                                    } else {
                                        onSubmitSearch(task)
                                    }
                                },
                                shape = RoundedCornerShape(99.dp),
                                color = Color(0xFF10131C),
                                border = BorderStroke(0.7.dp, Color.White.copy(alpha = 0.09f)),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("popular_task_$index")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = task,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 11.sp
                                        ),
                                        color = TextPrimary,
                                        maxLines = 1
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = null,
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Redesigned Explore Hubs Bento Grid
            item(key = "discover_categories_bento") {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GridView,
                                contentDescription = null,
                                tint = SoftViolet,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.categories_title),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                ),
                                color = TextPrimary
                            )
                        }
                        TextButton(
                            onClick = onOpenAllDirectory,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("view_all_directory_button")
                        ) {
                            Text(
                                text = "Full Directory",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                ),
                                color = ChampagneGold
                            )
                        }
                    }

                    val columns = if (isWideScreen) 3 else 2
                    val rows = WebsiteCategory.entries.chunked(columns)
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                rowItems.forEach { category ->
                                    val isSelected = selectedSiteCategory == category
                                    CategoryGridCard(
                                        category = category,
                                        count = countsByCategory[category] ?: 0,
                                        isSelected = isSelected,
                                        onClick = {
                                            selectedSiteCategory = if (isSelected) null else category
                                            coroutineScope.launch {
                                                val targetIdx = if (!otaAnnouncementBanner.isNullOrBlank()) 6 else 5
                                                listState.animateScrollToItem(targetIdx)
                                            }
                                            onCategoryClick(category)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                repeat(columns - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // 6. Consolidated Media & All Websites Directory directly in Discover
            item(key = "discover_websites_header") {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Explore,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Media & All Websites",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp
                                    ),
                                    color = TextPrimary
                                )
                            }
                            Text(
                                text = if (selectedSiteCategory == null) {
                                    "All ${displayedDiscoverSites.size} verified websites in one place"
                                } else {
                                    "${selectedSiteCategory?.displayName} • ${displayedDiscoverSites.size} verified links"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = TextSecondary
                            )
                        }
                        if (selectedSiteCategory != null || inlineSiteFilter.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    selectedSiteCategory = null
                                    inlineSiteFilter = ""
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("discover_reset_site_filter")
                            ) {
                                Text(
                                    text = "Show All",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    ),
                                    color = ElectricCyan
                                )
                            }
                        }
                    }

                    // Sleek Pill Website Filter
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = Color(0xFF10131C),
                        border = BorderStroke(0.7.dp, Color.White.copy(alpha = 0.09f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(14.5.dp)
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (inlineSiteFilter.isEmpty()) {
                                    Text(
                                        text = "Filter Media, Govt, Shopping, Gaming, Edu sites…",
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = inlineSiteFilter,
                                    onValueChange = { inlineSiteFilter = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(
                                        color = TextPrimary,
                                        fontSize = 11.5.sp
                                    ),
                                    cursorBrush = SolidColor(ElectricCyan),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("discover_inline_site_filter")
                                )
                            }
                            if (inlineSiteFilter.isNotEmpty()) {
                                IconButton(
                                    onClick = { inlineSiteFilter = "" },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("discover_clear_site_filter")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear website filter",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(14.5.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Category Filter Chips (All, Media, Govt, Shopping, Education, Gaming, etc.)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            val isAllSelected = selectedSiteCategory == null
                            FilterChip(
                                selected = isAllSelected,
                                onClick = { selectedSiteCategory = null },
                                label = {
                                    Text(
                                        text = "All (${allDiscoverSites.size})",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 10.5.sp
                                        )
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricCyanContainer,
                                    selectedLabelColor = ElectricCyan,
                                    containerColor = Color(0xFF10131C),
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isAllSelected,
                                    borderColor = Color.White.copy(alpha = 0.09f),
                                    selectedBorderColor = ElectricCyan.copy(alpha = 0.55f)
                                ),
                                modifier = Modifier.testTag("discover_chip_all")
                            )
                        }
                        items(orderedChipCategories) { category ->
                            val isSelected = selectedSiteCategory == category
                            val chipAccent = categoryAccentColor(category)
                            val count = countsByCategory[category] ?: 0
                            val labelTitle = if (category == WebsiteCategory.ENTERTAINMENT) {
                                "Media ($count)"
                            } else {
                                "${category.displayName} ($count)"
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedSiteCategory = if (isSelected) null else category
                                },
                                label = {
                                    Text(
                                        text = labelTitle,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 10.5.sp
                                        )
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = chipAccent.copy(alpha = 0.18f),
                                    selectedLabelColor = chipAccent,
                                    containerColor = Color(0xFF10131C),
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = Color.White.copy(alpha = 0.09f),
                                    selectedBorderColor = chipAccent.copy(alpha = 0.58f)
                                ),
                                modifier = Modifier.testTag("discover_chip_${category.id}")
                            )
                        }
                    }

                    if (selectedSiteCategory == WebsiteCategory.GOVERNMENT_SERVICES) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(OfficialGoldBg)
                                .border(0.7.dp, OfficialGold.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = OfficialGold,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Verify the official .gov.in domain before entering personal details.",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = OfficialGold
                            )
                        }
                    }
                }
            }

            items(displayedDiscoverSites, key = { "discover_site_${it.id}" }) { site ->
                WebsiteResultCard(
                    website = site,
                    onOpenWebsite = onOpenWebsite,
                    onShowDetails = onShowDetails
                )
            }

            item(key = "discover_bottom_spacer") { Spacer(modifier = Modifier.height(10.dp)) }
        }
    }
}

@Composable
private fun CategoryGridCard(
    category: WebsiteCategory,
    count: Int,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = categoryAccentColor(category)
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.09f),
        animationSpec = tween(240),
        label = "cat_border"
    )
    val title = if (category == WebsiteCategory.ENTERTAINMENT) "Media" else category.displayName

    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
            .testTag("category_card_${category.id}"),
        shape = RoundedCornerShape(13.dp),
        color = Color.Transparent,
        border = BorderStroke(if (isSelected) 1.15.dp else 0.75.dp, borderColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isSelected) 0.24f else 0.12f),
                            Color(0xFF0E111A)
                        )
                    )
                )
        ) {
            ChristmasSnowCapRim(
                height = 3.5.dp,
                modifier = Modifier.align(Alignment.TopCenter)
            )
            ChristmasCornerSticker(
                seedKey = category.id,
                size = 12.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 5.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp, vertical = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(accent.copy(alpha = 0.34f), accent.copy(alpha = 0.14f))
                            )
                        )
                        .border(0.65.dp, ChristmasSnow.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon(category),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(14.5.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp
                        ),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (count > 0) "$count verified sites" else category.shortDesc,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp
                        ),
                        color = if (isSelected) accent else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
