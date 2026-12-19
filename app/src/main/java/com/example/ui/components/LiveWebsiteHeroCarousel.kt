package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.data.network.WebsitePreviewLookupService
import com.example.model.WebsiteEntry
import com.example.ui.theme.ChristmasGold
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlin.math.absoluteValue

@Composable
fun LiveWebsiteHeroCarousel(
    sites: List<WebsiteEntry>,
    previewUrls: Map<String, String> = emptyMap(),
    onOpenWebsite: (WebsiteEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val orderedSites = remember(sites) {
        interleaveSitesByCategory(sites.filter { it.isEnabled })
    }

    if (orderedSites.isEmpty()) return

    val totalSites = orderedSites.size

    key(totalSites) {
        val virtualPageCount = if (totalSites <= 1) totalSites else totalSites * 400
        val startPage = if (totalSites <= 1) 0 else (virtualPageCount / 2) - ((virtualPageCount / 2) % totalSites)
        val pagerState = rememberPagerState(
            initialPage = startPage,
            pageCount = { virtualPageCount }
        )
        val isDragged by pagerState.interactionSource.collectIsDraggedAsState()
        var pauseUntilMs by remember { mutableLongStateOf(0L) }

        LaunchedEffect(isDragged) {
            if (isDragged) {
                pauseUntilMs = System.currentTimeMillis() + 5000L
            }
        }

        // Auto-slide loop: glides smoothly forward, pauses cleanly when user swipes back/forward manually
        LaunchedEffect(totalSites) {
            if (totalSites <= 1) return@LaunchedEffect
            var elapsedSinceSlide = 0L
            while (true) {
                delay(250L)
                val now = System.currentTimeMillis()
                if (isDragged || pagerState.isScrollInProgress || now < pauseUntilMs) {
                    elapsedSinceSlide = if (now < pauseUntilMs) 1600L else 0L
                    continue
                }
                elapsedSinceSlide += 250L
                if (elapsedSinceSlide >= 2400L) {
                    elapsedSinceSlide = 0L
                    val nextPage = pagerState.currentPage + 1
                    if (nextPage >= virtualPageCount - 2) {
                        val realIdx = pagerState.currentPage.mod(totalSites)
                        pagerState.scrollToPage(startPage + realIdx)
                    } else {
                        pagerState.animateScrollToPage(
                            page = nextPage,
                            animationSpec = tween(durationMillis = 720, easing = FastOutSlowInEasing)
                        )
                    }
                }
            }
        }

        HorizontalPager(
            state = pagerState,
            userScrollEnabled = totalSites > 1,
            beyondViewportPageCount = 1,
            pageSpacing = 12.dp,
            modifier = modifier
                .fillMaxWidth()
                .testTag("hero_live_website_carousel")
        ) { page ->
            val site = orderedSites[page.mod(totalSites)]
            val pageOffset = (
                (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                ).absoluteValue.coerceIn(0f, 1f)
            val cardScale = 1f - (0.04f * pageOffset)
            val cardAlpha = 1f - (0.25f * pageOffset)

            val imageUrl = previewUrls[site.id]
                ?: WebsitePreviewLookupService.liveScreenshotUrl(site.officialUrl)

            LiveWebsiteImageSlide(
                site = site,
                previewImageUrl = imageUrl,
                onClick = { onOpenWebsite(site) },
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = cardScale
                        scaleY = cardScale
                        alpha = cardAlpha
                    }
            )
        }
    }
}

@Composable
private fun LiveWebsiteImageSlide(
    site: WebsiteEntry,
    previewImageUrl: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val accent = categoryAccentColor(site.category)
    val fallbackBanner = categoryBannerDrawable(site.category)

    val request = remember(previewImageUrl) {
        ImageRequest.Builder(context)
            .data(previewImageUrl)
            .addHeader(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .crossfade(350)
            .build()
    }

    Surface(
        modifier = modifier
            .height(110.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("hero_slide_card_${site.id}"),
        shape = RoundedCornerShape(14.dp),
        color = MidnightSurface,
        border = BorderStroke(
            0.9.dp,
            Brush.linearGradient(
                listOf(
                    ChristmasGold.copy(alpha = 0.6f),
                    accent.copy(alpha = 0.55f)
                )
            )
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Real Website Image (OG preview or live website screenshot) with favicon + banner fallback
            SubcomposeAsyncImage(
                model = request,
                contentDescription = site.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = {
                    WebsiteFallbackVisual(
                        site = site,
                        bannerRes = fallbackBanner,
                        accent = accent
                    )
                },
                error = {
                    WebsiteFallbackVisual(
                        site = site,
                        bannerRes = fallbackBanner,
                        accent = accent
                    )
                }
            )

            // Clean bottom-only gradient scrim so the real website image stays bright & clear above
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(54.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                MidnightBg.copy(alpha = 0.85f),
                                MidnightBg.copy(alpha = 0.97f)
                            )
                        )
                    )
            )

            // Snow top rim & corner sticker
            ChristmasSnowCapRim(
                height = 4.dp,
                modifier = Modifier.align(Alignment.TopCenter)
            )
            ChristmasCornerSticker(
                seedKey = site.id,
                size = 15.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
            )

            // Top-right trust pill
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                TrustStatusPill(status = site.trustStatus)
            }

            // Compact bottom bar: website badge + name + domain + open icon
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                WebsiteMonogramBadge(
                    name = site.name,
                    accentHex = site.accentHex,
                    trustStatus = site.trustStatus,
                    size = 27.dp,
                    iconKey = site.iconKey,
                    category = site.category,
                    subcategory = site.subcategory
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = site.name,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = site.domain,
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "Open ${site.name}",
                    tint = ElectricCyan,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun WebsiteFallbackVisual(
    site: WebsiteEntry,
    bannerRes: Int,
    accent: Color
) {
    val context = LocalContext.current
    val faviconRequest = remember(site.domain) {
        ImageRequest.Builder(context)
            .data(WebsitePreviewLookupService.highResFaviconUrl(site.domain))
            .crossfade(250)
            .build()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightSurface)
    ) {
        Image(
            painter = painterResource(id = bannerRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.35f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.25f),
                            MidnightBg.copy(alpha = 0.72f)
                        )
                    )
                )
        )
        // High-res real site favicon centered while full screenshot loads or if blocked
        AsyncImage(
            model = faviconRequest,
            contentDescription = site.name,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 22.dp)
                .size(42.dp)
                .clip(RoundedCornerShape(11.dp))
        )
    }
}

private fun interleaveSitesByCategory(sites: List<WebsiteEntry>): List<WebsiteEntry> {
    if (sites.isEmpty()) return emptyList()
    val queues = sites.groupBy { it.category }
        .values
        .map { ArrayDeque(it) }
    val result = ArrayList<WebsiteEntry>(sites.size)
    while (result.size < sites.size) {
        var addedInPass = false
        for (queue in queues) {
            if (queue.isNotEmpty()) {
                result.add(queue.removeFirst())
                addedInPass = true
            }
        }
        if (!addedInPass) break
    }
    return result
}
