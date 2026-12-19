package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChristmasCrimson
import com.example.ui.theme.ChristmasGold
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class IconShardSpec(
    val p1x: Float,
    val p1y: Float,
    val p2x: Float,
    val p2y: Float,
    val dirX: Float,
    val dirY: Float,
    val spinDeg: Float,
    val glowColor: Color
)

private val IconShards = listOf(
    IconShardSpec(0.0f, 0.0f, 0.5f, 0.0f, -0.58f, -0.92f, -34f, ElectricCyan),
    IconShardSpec(0.5f, 0.0f, 1.0f, 0.0f, 0.56f, -0.94f, 38f, ChampagneGold),
    IconShardSpec(1.0f, 0.0f, 1.0f, 0.5f, 0.96f, -0.45f, 44f, ElectricCyan),
    IconShardSpec(1.0f, 0.5f, 1.0f, 1.0f, 0.92f, 0.54f, -36f, SoftViolet),
    IconShardSpec(1.0f, 1.0f, 0.5f, 1.0f, 0.52f, 0.95f, 40f, ChampagneGold),
    IconShardSpec(0.5f, 1.0f, 0.0f, 1.0f, -0.54f, 0.94f, -42f, SoftViolet),
    IconShardSpec(0.0f, 1.0f, 0.0f, 0.5f, -0.95f, 0.48f, 35f, ElectricCyan),
    IconShardSpec(0.0f, 0.5f, 0.0f, 0.0f, -0.92f, -0.50f, -38f, SoftViolet)
)

@Composable
fun WebNexusSplashOverlay(
    onRevealProgressChanged: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val iconBitmap = ImageBitmap.imageResource(id = R.drawable.noxora_icon_art)

    // Animation timelines
    val introScale = remember { Animatable(0.76f) }
    val crackGlow = remember { Animatable(0f) }
    val shatterProgress = remember { Animatable(0f) }
    val burstRing = remember { Animatable(0f) }
    val coreFlash = remember { Animatable(0f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleSlideY = remember { Animatable(22f) }
    val overlayAlpha = remember { Animatable(1f) }
    val overlayScale = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        // Phase 1: Icon lands & charges up with neon cracks
        coroutineScope {
            launch {
                introScale.animateTo(
                    targetValue = 1.05f,
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
                )
            }
            launch {
                crackGlow.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 260, easing = FastOutLinearInEasing)
                )
            }
        }

        // Phase 2: Shatter icon violently into glowing crystalline shards
        coroutineScope {
            launch {
                shatterProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing)
                )
            }
            launch {
                coreFlash.animateTo(
                    targetValue = 0.55f,
                    animationSpec = tween(durationMillis = 220)
                )
                coreFlash.animateTo(
                    targetValue = 0.12f,
                    animationSpec = tween(durationMillis = 260)
                )
            }
        }

        delay(80)

        // Phase 3: Powerful magnetic reassembly & luminous burst
        coroutineScope {
            launch {
                shatterProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.68f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
            launch {
                delay(240)
                crackGlow.animateTo(0f, animationSpec = tween(180))
                launch {
                    introScale.animateTo(1.14f, animationSpec = tween(140, easing = FastOutSlowInEasing))
                    introScale.animateTo(1.0f, animationSpec = tween(220, easing = FastOutSlowInEasing))
                }
                launch {
                    coreFlash.animateTo(1f, animationSpec = tween(140))
                    coreFlash.animateTo(0.28f, animationSpec = tween(420))
                }
                launch {
                    burstRing.animateTo(1f, animationSpec = tween(560, easing = FastOutSlowInEasing))
                }
                launch {
                    titleAlpha.animateTo(1f, animationSpec = tween(320))
                }
                launch {
                    titleSlideY.animateTo(0f, animationSpec = tween(360, easing = FastOutSlowInEasing))
                }
            }
        }

        delay(220)

        // Phase 4: Radiant dissolve into Discover Main Screen
        coroutineScope {
            launch {
                overlayAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing)
                )
            }
            launch {
                overlayScale.animateTo(
                    targetValue = 1.12f,
                    animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing)
                )
            }
            launch {
                // Notify MainActivity so Discover content scales & glows in smoothly beneath
                val steps = 16
                for (i in 1..steps) {
                    onRevealProgressChanged(i / steps.toFloat())
                    delay(26)
                }
            }
        }
        onFinished()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = overlayAlpha.value
                scaleX = overlayScale.value
                scaleY = overlayScale.value
            }
            .background(MidnightBg)
            .testTag("webnexus_splash_overlay"),
        contentAlignment = Alignment.Center
    ) {
        // Full-screen atmospheric glow, shockwave rings, particles & shattered icon Canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f - 42.dp.toPx())
            val iconDrawPx = 128.dp.toPx() * introScale.value
            val halfIcon = iconDrawPx / 2f
            val iconTopLeft = Offset(center.x - halfIcon, center.y - halfIcon)
            val scatterDistance = size.minDimension * 0.31f

            // Ambient deep cyan/violet energy core behind logo
            val glowRadius = size.minDimension * (0.36f + coreFlash.value * 0.45f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ElectricCyan.copy(alpha = 0.24f + coreFlash.value * 0.42f),
                        SoftViolet.copy(alpha = 0.14f + coreFlash.value * 0.26f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = glowRadius
                ),
                radius = glowRadius,
                center = center
            )

            // Expanding shockwave ring on reassembly impact
            if (burstRing.value > 0f && burstRing.value < 1f) {
                val ringProgress = burstRing.value
                val ringRadius = size.minDimension * (0.14f + ringProgress * 0.72f)
                val ringAlpha = (1f - ringProgress).coerceIn(0f, 1f)
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            ElectricCyan.copy(alpha = ringAlpha * 0.95f),
                            SoftViolet.copy(alpha = ringAlpha * 0.95f),
                            Color.White.copy(alpha = ringAlpha * 0.85f),
                            ElectricCyan.copy(alpha = ringAlpha * 0.95f)
                        ),
                        center = center
                    ),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = (10f * (1f - ringProgress) + 2f).dp.toPx() * 0.4f)
                )

                // Secondary trailing ring
                if (ringProgress > 0.14f) {
                    val secondProgress = ((ringProgress - 0.14f) / 0.86f).coerceIn(0f, 1f)
                    val secondRadius = size.minDimension * (0.12f + secondProgress * 0.56f)
                    drawCircle(
                        color = SoftViolet.copy(alpha = (1f - secondProgress) * 0.55f),
                        radius = secondRadius,
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            // Flying crystalline energy sparks during shatter/reassembly
            val shatter = shatterProgress.value
            if (shatter > 0.02f) {
                for (i in 0 until 18) {
                    val angle = (i * (360f / 18f)) * (PI / 180.0)
                    val dist = halfIcon * 0.75f + shatter * scatterDistance * (0.65f + (i % 3) * 0.28f)
                    val sparkCenter = Offset(
                        x = center.x + (cos(angle) * dist).toFloat(),
                        y = center.y + (sin(angle) * dist).toFloat()
                    )
                    val sparkColor = if (i % 2 == 0) ElectricCyan else SoftViolet
                    drawCircle(
                        color = sparkColor.copy(alpha = (shatter * 0.9f).coerceIn(0f, 1f)),
                        radius = (3.5f + (i % 3) * 1.5f).dp.toPx() * shatter,
                        center = sparkCenter
                    )
                }
            }

            // Render actual fractured icon triangles when shattered > 0.01f
            if (shatter > 0.01f) {
                IconShards.forEach { shard ->
                    val offsetX = shard.dirX * scatterDistance * shatter
                    val offsetY = shard.dirY * scatterDistance * shatter
                    val rot = shard.spinDeg * shatter
                    val shardScale = 1f + shatter * 0.08f

                    val shardPath = Path().apply {
                        moveTo(center.x, center.y)
                        lineTo(iconTopLeft.x + shard.p1x * iconDrawPx, iconTopLeft.y + shard.p1y * iconDrawPx)
                        lineTo(iconTopLeft.x + shard.p2x * iconDrawPx, iconTopLeft.y + shard.p2y * iconDrawPx)
                        close()
                    }

                    withTransform({
                        translate(left = offsetX, top = offsetY)
                        rotate(degrees = rot, pivot = center)
                        scale(scaleX = shardScale, scaleY = shardScale, pivot = center)
                    }) {
                        clipPath(shardPath) {
                            drawImage(
                                image = iconBitmap,
                                dstOffset = IntOffset(iconTopLeft.x.roundToInt(), iconTopLeft.y.roundToInt()),
                                dstSize = IntSize(iconDrawPx.roundToInt(), iconDrawPx.roundToInt())
                            )
                        }
                        // Glowing fracture seam around shard
                        drawPath(
                            path = shardPath,
                            color = shard.glowColor.copy(alpha = (0.45f + shatter * 0.55f).coerceIn(0f, 1f)),
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
            }

            // Neon fracture crack lines right before shattering
            if (crackGlow.value > 0.02f && shatter <= 0.01f) {
                val crackLen = halfIcon * crackGlow.value
                val crackAlpha = crackGlow.value.coerceIn(0f, 1f)
                IconShards.forEach { shard ->
                    val endX = center.x + (shard.p1x - 0.5f) * 2f * crackLen
                    val endY = center.y + (shard.p1y - 0.5f) * 2f * crackLen
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.White.copy(alpha = crackAlpha), shard.glowColor.copy(alpha = crackAlpha)),
                            start = center,
                            end = Offset(endX, endY)
                        ),
                        start = center,
                        end = Offset(endX, endY),
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        // Solid crisp rounded icon locked to the exact same center as Canvas shards
        val isIntactVisible = shatterProgress.value <= 0.015f
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = (-42).dp)
                .size(128.dp)
                .graphicsLayer {
                    scaleX = introScale.value
                    scaleY = introScale.value
                    alpha = if (isIntactVisible) 1f else 0f
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(30.dp))
                    .border(
                        width = (1.5f + coreFlash.value * 1.5f).dp,
                        brush = Brush.linearGradient(
                            listOf(
                                ChristmasCrimson.copy(alpha = 0.78f + coreFlash.value * 0.2f),
                                ChristmasGold.copy(alpha = 0.78f + coreFlash.value * 0.2f)
                            )
                        ),
                        shape = RoundedCornerShape(30.dp)
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.noxora_icon_art),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            SantaHatSticker(
                size = 54.dp,
                tiltDegrees = -18f,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-14).dp, y = (-22).dp)
            )
        }

        ChristmasSnowfallOverlay(snowflakeCount = 26)

        // Radiant brand reveal positioned cleanly beneath the reassembled icon
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = (68f + titleSlideY.value).dp)
                .alpha(titleAlpha.value)
                .padding(horizontal = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.4.sp
                ),
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            ChristmasFestiveBadgePill(label = "MERRY CHRISTMAS")
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = "DISCOVER • AI SEARCH • FF MUSIC",
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 2.4.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = ElectricCyan
            )
        }
    }
}
