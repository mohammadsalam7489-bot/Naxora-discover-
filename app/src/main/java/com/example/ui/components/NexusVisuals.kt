package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Engineering
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HowToVote
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalPostOffice
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.DrawableRes
import com.example.R
import com.example.model.PricingTier
import com.example.model.TrustStatus
import com.example.model.WebsiteCategory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChristmasCrimson
import com.example.ui.theme.ChristmasFrostCyan
import com.example.ui.theme.ChristmasGold
import com.example.ui.theme.ChristmasPine
import com.example.ui.theme.ChristmasSnow
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightGlass
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.OfficialGold
import com.example.ui.theme.OfficialGoldBg
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.UnverifiedAmber
import com.example.ui.theme.UnverifiedAmberBg
import com.example.ui.theme.VerifiedGreen
import com.example.ui.theme.VerifiedGreenBg

private data class WindRibbonSpec(
    val baseYRatio: Float,
    val waveAmpRatio: Float,
    val phaseOffset: Float,
    val speedMultiplier: Float,
    val strokeDp: Float,
    val color: Color
)

private val WindRibbons = listOf(
    WindRibbonSpec(0.16f, 0.030f, 0.0f, 1.0f, 1.3f, ChristmasCrimson),
    WindRibbonSpec(0.36f, 0.038f, 0.35f, 1.25f, 1.1f, ChristmasPine),
    WindRibbonSpec(0.60f, 0.034f, 0.68f, 0.92f, 1.4f, ChristmasGold),
    WindRibbonSpec(0.84f, 0.032f, 0.25f, 1.15f, 1.1f, ChristmasFrostCyan)
)

@Composable
fun MidnightAtmosphereBackground(
    modifier: Modifier = Modifier,
    primaryAccent: Color = ElectricCyan,
    secondaryAccent: Color = SoftViolet,
    surfaceBase: Color = Color(0xFF06070B),
    content: @Composable BoxScope.() -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "ambient_breeze")
    val windPhase = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wind_phase"
    )
    val glowPulse = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7_000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_pulse"
    )
    val ribbonPath = remember { Path() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(surfaceBase)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val phase = windPhase.value
            val pulse = glowPulse.value
            val twoPi = (2.0 * PI).toFloat()

            // 1. Dark midnight ambient aurora glows (lightweight GPU radial gradients)
            val primaryCenter = Offset(
                x = w * (0.82f + 0.04f * sin(phase * twoPi)),
                y = h * (0.09f + 0.025f * cos(phase * twoPi))
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryAccent.copy(alpha = 0.14f + 0.05f * pulse),
                        Color.Transparent
                    ),
                    center = primaryCenter,
                    radius = w * 0.72f
                ),
                radius = w * 0.72f,
                center = primaryCenter
            )

            val secondaryCenter = Offset(
                x = w * (0.14f + 0.04f * cos(phase * twoPi)),
                y = h * (0.44f + 0.03f * sin(phase * twoPi))
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondaryAccent.copy(alpha = 0.12f + 0.04f * (1f - pulse)),
                        Color.Transparent
                    ),
                    center = secondaryCenter,
                    radius = w * 0.66f
                ),
                radius = w * 0.66f,
                center = secondaryCenter
            )

            // 2. Smooth single-pass ambient wind ribbons
            WindRibbons.forEach { spec ->
                val baseY = h * spec.baseYRatio
                val amp = h * spec.waveAmpRatio
                val angleShift = (phase * spec.speedMultiplier + spec.phaseOffset) * twoPi
                val y0 = baseY + amp * sin(angleShift)
                val y1 = baseY - amp * cos(angleShift + 1.1f)
                val y2 = baseY + amp * sin(angleShift + 2.3f)
                val y3 = baseY - amp * cos(angleShift + 3.4f)

                ribbonPath.reset()
                ribbonPath.moveTo(-w * 0.06f, y0)
                ribbonPath.cubicTo(
                    w * 0.28f, y1,
                    w * 0.66f, y2,
                    w * 1.06f, y3
                )

                val sweepX = (((phase * spec.speedMultiplier + spec.phaseOffset) % 1f) * 1.5f - 0.25f) * w
                val ribbonBrush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        spec.color.copy(alpha = 0.08f),
                        spec.color.copy(alpha = 0.22f + 0.06f * pulse),
                        spec.color.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    startX = (sweepX - w * 0.42f),
                    endX = (sweepX + w * 0.42f)
                )

                drawPath(
                    path = ribbonPath,
                    brush = ribbonBrush,
                    style = Stroke(width = spec.strokeDp.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // 3. Soft luminous motes (zero gradient allocations per mote for 60/120fps smoothness)
            for (i in 0 until 10) {
                val speed = 0.68f + (i % 4) * 0.22f
                val seedX = (i * 0.149f) % 1f
                val normX = (seedX + phase * speed) % 1f
                val edgeFade = sin(normX * PI).toFloat().coerceIn(0f, 1f)
                val baseY = h * (0.09f + ((i * 0.181f) % 0.82f))
                val driftY = h * 0.022f * sin(phase * twoPi + i * 0.9f)
                val motePos = Offset(normX * w, baseY + driftY)
                val moteColor = if (i % 2 == 0) primaryAccent else secondaryAccent
                val moteRadius = (1.6f + (i % 3) * 0.8f).dp.toPx()

                drawCircle(
                    color = moteColor.copy(alpha = 0.16f * edgeFade),
                    radius = moteRadius * 2.6f,
                    center = motePos
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.42f * edgeFade),
                    radius = moteRadius * 0.65f,
                    center = motePos
                )
            }
        }
        ChristmasSnowfallOverlay(snowflakeCount = 24)
        content()
    }
}

/**
 * Live continuously animated Naxora brand logo:
 * orbiting neon border rim, gentle crystal breathing pulse, and diagonal glass shimmer.
 * Reads animation values strictly inside graphicsLayer/drawWithContent to avoid recomposition lag.
 */
@Composable
fun LiveNaxoraLogo(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    cornerRadius: Dp = 12.dp,
    primaryAccent: Color = ElectricCyan,
    secondaryAccent: Color = SoftViolet,
    contentDescription: String = "Naxora"
) {
    val infinite = rememberInfiniteTransition(label = "live_naxora_logo")
    val orbitAngle = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "logo_orbit"
    )
    val breath = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logo_breath"
    )
    val sheen = infinite.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "logo_sheen"
    )

    val rimBrush = remember(primaryAccent, secondaryAccent) {
        Brush.sweepGradient(
            colors = listOf(
                primaryAccent,
                ChampagneGold,
                secondaryAccent,
                primaryAccent.copy(alpha = 0.45f),
                primaryAccent
            )
        )
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = 1f + 0.04f * breath.value
                    scaleX = s
                    scaleY = s
                }
                .drawWithContent {
                    val cornerPx = cornerRadius.toPx()
                    // Subtle live ambient aura behind logo
                    drawRoundRect(
                        color = primaryAccent.copy(alpha = 0.18f + 0.12f * breath.value),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = 4.dp.toPx())
                    )
                    drawContent()
                    // Diagonal glass light sweep gliding over the crystal prism
                    val sweep = sheen.value * this.size.width
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.28f),
                                Color.Transparent
                            ),
                            start = Offset(sweep - this.size.width * 0.45f, 0f),
                            end = Offset(sweep + this.size.width * 0.25f, this.size.height)
                        ),
                        cornerRadius = CornerRadius(cornerPx, cornerPx)
                    )
                    // Continuously orbiting neon rim highlight
                    rotate(degrees = orbitAngle.value, pivot = center) {
                        drawRoundRect(
                            brush = rimBrush,
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(width = 1.6.dp.toPx())
                        )
                    }
                }
                .clip(RoundedCornerShape(cornerRadius)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.noxora_icon_art),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        SantaHatSticker(
            size = (size * 0.48f).coerceAtLeast(15.dp),
            tiltDegrees = -18f,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(x = (-size * 0.12f), y = (-size * 0.18f))
        )
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = MidnightBorder,
    containerColor: Color = MidnightGlass,
    cornerRadius: Dp = 16.dp,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = BorderStroke(0.8.dp, borderColor),
        tonalElevation = 1.dp
    ) {
        content()
    }
}

@Composable
fun WebsiteMonogramBadge(
    name: String,
    accentHex: Long,
    trustStatus: TrustStatus,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconKey: String = "",
    category: WebsiteCategory = WebsiteCategory.OTHER_SERVICES,
    subcategory: String = ""
) {
    val accentColor = Color(accentHex)
    val resolvedIcon = serviceIconForKey(iconKey)
        ?: subcategoryIconFor(subcategory)
        ?: categoryIcon(category)

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(13.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.26f),
                            MidnightSurfaceHigh.copy(alpha = 0.92f)
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            ChristmasSnow.copy(alpha = 0.50f),
                            accentColor.copy(alpha = 0.60f),
                            ChristmasCrimson.copy(alpha = 0.42f)
                        )
                    ),
                    shape = RoundedCornerShape(13.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = resolvedIcon,
                contentDescription = name,
                tint = accentColor,
                modifier = Modifier.size(size * 0.54f)
            )
            if (trustStatus == TrustStatus.OFFICIAL || trustStatus == TrustStatus.VERIFIED) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (trustStatus == TrustStatus.OFFICIAL) OfficialGold else VerifiedGreen)
                )
            }
        }
        SnowflakeCrestSticker(
            size = (size * 0.34f).coerceAtLeast(11.dp),
            tint = ChristmasSnow,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 3.dp, y = (-3).dp)
        )
    }
}

fun subcategoryIconFor(subcategory: String): ImageVector? {
    val s = subcategory.trim().lowercase()
    return when {
        s.contains("music") || s.contains("audio") -> Icons.Rounded.MusicNote
        s.contains("radio") -> Icons.Rounded.Radio
        s.contains("movie") || s.contains("stream") || s.contains("cinema") -> Icons.Rounded.Movie
        s.contains("manga") || s.contains("comic") || s.contains("anime") -> Icons.Rounded.AutoStories
        s.contains("chess") || s.contains("board") || s.contains("puzzle") -> Icons.Rounded.Extension
        s.contains("game") || s.contains("esport") || s.contains("arcade") -> Icons.Rounded.SportsEsports
        s.contains("code") || s.contains("dev") || s.contains("program") -> Icons.Rounded.Code
        s.contains("physics") || s.contains("science") || s.contains("lab") -> Icons.Rounded.Science
        s.contains("math") || s.contains("calc") -> Icons.Rounded.Calculate
        s.contains("book") || s.contains("ncert") || s.contains("school") -> Icons.Rounded.MenuBook
        s.contains("mooc") || s.contains("college") || s.contains("learn") -> Icons.Rounded.School
        s.contains("pdf") || s.contains("doc") -> Icons.Rounded.Description
        s.contains("design") || s.contains("photo") || s.contains("image") -> Icons.Rounded.Palette
        s.contains("video") -> Icons.Rounded.Videocam
        else -> null
    }
}

@DrawableRes
fun categoryBannerDrawable(category: WebsiteCategory): Int = when (category) {
    WebsiteCategory.ENTERTAINMENT -> R.drawable.img_banner_entertainment_1796743948933
    WebsiteCategory.GAMING -> R.drawable.img_banner_gaming_1796743949639
    WebsiteCategory.EDUCATION -> R.drawable.img_banner_education_1796743951517
    WebsiteCategory.GOVERNMENT_SERVICES -> R.drawable.img_banner_govt_1796743950319
    WebsiteCategory.AI_TOOLS,
    WebsiteCategory.IMAGE_DESIGN,
    WebsiteCategory.AUDIO_MUSIC,
    WebsiteCategory.VIDEO_EDITING,
    WebsiteCategory.DOCUMENTS_PDF,
    WebsiteCategory.WEB_APP_DEV,
    WebsiteCategory.PRODUCTIVITY,
    WebsiteCategory.SHOPPING,
    WebsiteCategory.OTHER_SERVICES -> R.drawable.img_banner_tools_1796743950381
}

fun serviceIconForKey(iconKey: String): ImageVector? = when (iconKey.trim().lowercase()) {
    "govt_portal" -> Icons.Rounded.Public
    "umang" -> Icons.Rounded.Apps
    "aadhaar" -> Icons.Rounded.Badge
    "digilocker" -> Icons.Rounded.AccountBalanceWallet
    "pan_tax" -> Icons.Rounded.ReceiptLong
    "passport" -> Icons.Rounded.FlightTakeoff
    "voter" -> Icons.Rounded.HowToVote
    "parivahan" -> Icons.Rounded.DirectionsCar
    "epfo" -> Icons.Rounded.Savings
    "eshram" -> Icons.Rounded.Engineering
    "pmkisan" -> Icons.Rounded.Agriculture
    "scholarship" -> Icons.Rounded.School
    "grievance" -> Icons.Rounded.SupportAgent
    "consumer" -> Icons.Rounded.ShoppingBag
    "cyber" -> Icons.Rounded.Shield
    "rti" -> Icons.Rounded.FindInPage
    "gst" -> Icons.Rounded.Payments
    "post" -> Icons.Rounded.LocalPostOffice
    "irctc" -> Icons.Rounded.Train
    "scheme" -> Icons.Rounded.Explore
    else -> null
}

@Composable
fun TrustStatusPill(
    status: TrustStatus,
    modifier: Modifier = Modifier
) {
    val (bg, fg, icon) = when (status) {
        TrustStatus.OFFICIAL -> Triple(OfficialGoldBg, OfficialGold, Icons.Rounded.Security)
        TrustStatus.VERIFIED -> Triple(VerifiedGreenBg, VerifiedGreen, Icons.Rounded.Verified)
        TrustStatus.AI_DISCOVERED_REACHABLE -> Triple(
            ElectricCyan.copy(alpha = 0.14f),
            ElectricCyan,
            Icons.Rounded.Public
        )
        TrustStatus.UNVERIFIED -> Triple(UnverifiedAmberBg, UnverifiedAmber, Icons.Rounded.WarningAmber)
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(0.6.dp, fg.copy(alpha = 0.36f), RoundedCornerShape(50))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(10.dp)
        )
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PricingPill(
    pricing: PricingTier,
    modifier: Modifier = Modifier
) {
    val (fg, bg) = when (pricing) {
        PricingTier.FREE, PricingTier.OFFICIAL_FREE ->
            VerifiedGreen to VerifiedGreen.copy(alpha = 0.11f)
        PricingTier.FREEMIUM ->
            ElectricCyan to ElectricCyan.copy(alpha = 0.11f)
        PricingTier.FREE_TRIAL ->
            SoftViolet to SoftViolet.copy(alpha = 0.13f)
        PricingTier.PAID, PricingTier.UNKNOWN ->
            TextSecondary to MidnightSurfaceHigh
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(0.55.dp, fg.copy(alpha = 0.26f), RoundedCornerShape(50))
            .padding(horizontal = 6.5.dp, vertical = 2.dp)
    ) {
        Text(
            text = pricing.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
fun SkeletonWebsiteCard(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmer_alpha"
    )
    val barColor = MidnightSurfaceHigh.copy(alpha = alpha)

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        borderColor = MidnightBorder
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(barColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.52f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(barColor)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.32f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(barColor)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(11.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(barColor)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(barColor)
            )
        }
    }
}

fun categoryIcon(category: WebsiteCategory): ImageVector = when (category) {
    WebsiteCategory.AI_TOOLS -> Icons.Rounded.AutoAwesome
    WebsiteCategory.ENTERTAINMENT -> Icons.Rounded.Movie
    WebsiteCategory.GOVERNMENT_SERVICES -> Icons.Rounded.AccountBalance
    WebsiteCategory.GAMING -> Icons.Rounded.SportsEsports
    WebsiteCategory.EDUCATION -> Icons.Rounded.School
    WebsiteCategory.IMAGE_DESIGN -> Icons.Rounded.Palette
    WebsiteCategory.AUDIO_MUSIC -> Icons.Rounded.GraphicEq
    WebsiteCategory.VIDEO_EDITING -> Icons.Rounded.Videocam
    WebsiteCategory.DOCUMENTS_PDF -> Icons.Rounded.Description
    WebsiteCategory.WEB_APP_DEV -> Icons.Rounded.Code
    WebsiteCategory.PRODUCTIVITY -> Icons.Rounded.Bolt
    WebsiteCategory.SHOPPING -> Icons.Rounded.ShoppingBag
    WebsiteCategory.OTHER_SERVICES -> Icons.Rounded.Language
}

fun categoryAccentColor(category: WebsiteCategory): Color = when (category) {
    WebsiteCategory.AI_TOOLS -> ElectricCyan
    WebsiteCategory.ENTERTAINMENT -> Color(0xFFFF4D6D)
    WebsiteCategory.GOVERNMENT_SERVICES -> OfficialGold
    WebsiteCategory.GAMING -> Color(0xFF9D6BFF)
    WebsiteCategory.EDUCATION -> VerifiedGreen
    WebsiteCategory.IMAGE_DESIGN -> SoftViolet
    WebsiteCategory.AUDIO_MUSIC -> Color(0xFFB388FF)
    WebsiteCategory.VIDEO_EDITING -> Color(0xFFFF6E87)
    WebsiteCategory.DOCUMENTS_PDF -> Color(0xFFFF7043)
    WebsiteCategory.WEB_APP_DEV -> Color(0xFF38BDF8)
    WebsiteCategory.PRODUCTIVITY -> Color(0xFFA78BFA)
    WebsiteCategory.SHOPPING -> Color(0xFFFF9900)
    WebsiteCategory.OTHER_SERVICES -> TextMuted
}
