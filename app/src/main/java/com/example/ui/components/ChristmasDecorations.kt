package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ChristmasCrimson
import com.example.ui.theme.ChristmasDeepBerry
import com.example.ui.theme.ChristmasFrostCyan
import com.example.ui.theme.ChristmasGold
import com.example.ui.theme.ChristmasHollyGreen
import com.example.ui.theme.ChristmasPine
import com.example.ui.theme.ChristmasRedBright
import com.example.ui.theme.ChristmasSnow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private data class SnowflakeSeed(
    val xRatio: Float,
    val yOffset: Float,
    val speedFactor: Float,
    val radiusDp: Float,
    val swayAmplitudeDp: Float,
    val isCrystal: Boolean,
    val alpha: Float
)

@Composable
fun ChristmasSnowfallOverlay(
    modifier: Modifier = Modifier,
    snowflakeCount: Int = 24
) {
    val seeds = remember(snowflakeCount) {
        List(snowflakeCount) { idx ->
            SnowflakeSeed(
                xRatio = ((idx * 37 + 13) % 97) / 97f,
                yOffset = ((idx * 53 + 7) % 100) / 100f,
                speedFactor = 0.65f + (idx % 5) * 0.14f,
                radiusDp = 1.6f + (idx % 4) * 0.85f,
                swayAmplitudeDp = 6f + (idx % 3) * 4f,
                isCrystal = idx % 3 == 0,
                alpha = 0.24f + (idx % 4) * 0.11f
            )
        }
    }

    val infinite = rememberInfiniteTransition(label = "christmas_snowfall")
    val fallPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "snow_fall_phase"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val twoPi = (2.0 * PI).toFloat()

        seeds.forEachIndexed { idx, flake ->
            val progressY = (flake.yOffset + fallPhase * flake.speedFactor) % 1f
            val y = progressY * (h + 24.dp.toPx()) - 12.dp.toPx()
            val sway = sin(progressY * twoPi * 2f + idx * 0.85f) * flake.swayAmplitudeDp.dp.toPx()
            val x = (flake.xRatio * w + sway).coerceIn(4f, w - 4f)
            val center = Offset(x, y)
            val r = flake.radiusDp.dp.toPx()

            if (flake.isCrystal) {
                val crystalColor = ChristmasSnow.copy(alpha = (flake.alpha + 0.14f).coerceAtMost(0.65f))
                val arm = r * 2.0f
                val stroke = (r * 0.42f).coerceAtLeast(1.1f)
                for (branch in 0 until 3) {
                    val angle = branch * (PI / 3.0) + (fallPhase * 0.6f + idx)
                    val dx = (cos(angle) * arm).toFloat()
                    val dy = (sin(angle) * arm).toFloat()
                    drawLine(
                        color = crystalColor,
                        start = Offset(center.x - dx, center.y - dy),
                        end = Offset(center.x + dx, center.y + dy),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
            } else {
                val tint = if (idx % 7 == 0) ChristmasGold else ChristmasSnow
                drawCircle(
                    color = tint.copy(alpha = flake.alpha * 0.42f),
                    radius = r * 1.9f,
                    center = center
                )
                drawCircle(
                    color = tint.copy(alpha = flake.alpha),
                    radius = r,
                    center = center
                )
            }
        }
    }
}

@Composable
fun HolidayFairyLightsStrip(
    modifier: Modifier = Modifier,
    bulbCount: Int = 16,
    stripHeight: Dp = 16.dp
) {
    val infinite = rememberInfiniteTransition(label = "holiday_fairy_lights")
    val twinklePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "twinkle_phase"
    )

    val wirePath = remember { Path() }
    val bulbColors = remember {
        listOf(ChristmasRedBright, ChristmasGold, ChristmasHollyGreen, ChristmasFrostCyan)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(stripHeight)
    ) {
        val w = size.width
        val h = size.height
        val twoPi = (2.0 * PI).toFloat()
        val scallops = 4
        val segWidth = w / scallops

        wirePath.reset()
        wirePath.moveTo(0f, h * 0.18f)
        for (i in 0 until scallops) {
            val sx = i * segWidth
            val ex = sx + segWidth
            wirePath.quadraticTo(
                sx + segWidth * 0.5f,
                h * 0.52f,
                ex,
                h * 0.18f
            )
        }

        drawPath(
            path = wirePath,
            color = ChristmasPine.copy(alpha = 0.72f),
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
        )

        val step = w / (bulbCount + 1)
        for (i in 1..bulbCount) {
            val bx = i * step
            val localT = ((bx % segWidth) / segWidth)
            val sagY = h * (0.18f + 0.34f * (1f - 4f * (localT - 0.5f) * (localT - 0.5f)))
            val bulbColor = bulbColors[(i - 1) % bulbColors.size]
            val pulse = 0.55f + 0.45f * sin(twinklePhase * twoPi + i * 0.85f)
            val bulbCenter = Offset(bx, sagY + 3.8.dp.toPx())

            // Socket cap
            drawRect(
                color = Color(0xFF212B25),
                topLeft = Offset(bx - 1.7.dp.toPx(), sagY - 0.5.dp.toPx()),
                size = Size(3.4.dp.toPx(), 2.6.dp.toPx())
            )
            // Soft outer festive halo
            drawCircle(
                color = bulbColor.copy(alpha = 0.28f * pulse),
                radius = 6.2.dp.toPx(),
                center = bulbCenter
            )
            // Bulb glass
            drawCircle(
                color = bulbColor.copy(alpha = 0.82f + 0.18f * pulse),
                radius = 2.6.dp.toPx(),
                center = bulbCenter
            )
            // Bright specular highlight dot
            drawCircle(
                color = Color.White.copy(alpha = 0.75f * pulse),
                radius = 0.9.dp.toPx(),
                center = Offset(bulbCenter.x - 0.7.dp.toPx(), bulbCenter.y - 0.7.dp.toPx())
            )
        }
    }
}

@Composable
fun SantaHatSticker(
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    tiltDegrees: Float = -14f
) {
    val hatBody = remember { Path() }
    val hatShadow = remember { Path() }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        rotate(degrees = tiltDegrees, pivot = Offset(w * 0.5f, h * 0.55f)) {
            // Crimson conical cap
            hatBody.reset()
            hatBody.moveTo(w * 0.16f, h * 0.74f)
            hatBody.quadraticTo(w * 0.42f, h * 0.14f, w * 0.84f, h * 0.28f)
            hatBody.quadraticTo(w * 0.74f, h * 0.54f, w * 0.78f, h * 0.74f)
            hatBody.close()

            drawPath(
                path = hatBody,
                brush = Brush.linearGradient(
                    colors = listOf(ChristmasRedBright, ChristmasCrimson, ChristmasDeepBerry)
                )
            )

            // Subtle fold shade
            hatShadow.reset()
            hatShadow.moveTo(w * 0.50f, h * 0.74f)
            hatShadow.quadraticTo(w * 0.56f, h * 0.42f, w * 0.84f, h * 0.28f)
            hatShadow.quadraticTo(w * 0.74f, h * 0.54f, w * 0.78f, h * 0.74f)
            hatShadow.close()
            drawPath(
                path = hatShadow,
                color = ChristmasDeepBerry.copy(alpha = 0.45f)
            )

            // White fluffy brim cuff
            drawRoundRect(
                color = ChristmasSnow,
                topLeft = Offset(w * 0.10f, h * 0.67f),
                size = Size(w * 0.74f, h * 0.22f),
                cornerRadius = CornerRadius(h * 0.11f, h * 0.11f)
            )
            // Soft icy outline on cuff
            drawRoundRect(
                color = ChristmasFrostCyan.copy(alpha = 0.35f),
                topLeft = Offset(w * 0.10f, h * 0.67f),
                size = Size(w * 0.74f, h * 0.22f),
                cornerRadius = CornerRadius(h * 0.11f, h * 0.11f),
                style = Stroke(width = 0.7.dp.toPx())
            )

            // Fluffy round white pom-pom at hat tip
            drawCircle(
                color = ChristmasSnow,
                radius = w * 0.135f,
                center = Offset(w * 0.84f, h * 0.31f)
            )
        }
    }
}

@Composable
fun HollyMistletoeSticker(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    val leftLeaf = remember { Path() }
    val rightLeaf = remember { Path() }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Left holly leaf
        leftLeaf.reset()
        leftLeaf.moveTo(w * 0.50f, h * 0.52f)
        leftLeaf.quadraticTo(w * 0.18f, h * 0.48f, w * 0.08f, h * 0.20f)
        leftLeaf.quadraticTo(w * 0.38f, h * 0.16f, w * 0.50f, h * 0.52f)
        leftLeaf.close()
        drawPath(path = leftLeaf, color = ChristmasPine)

        // Right holly leaf
        rightLeaf.reset()
        rightLeaf.moveTo(w * 0.50f, h * 0.52f)
        rightLeaf.quadraticTo(w * 0.84f, h * 0.46f, w * 0.92f, h * 0.18f)
        rightLeaf.quadraticTo(w * 0.62f, h * 0.14f, w * 0.50f, h * 0.52f)
        rightLeaf.close()
        drawPath(path = rightLeaf, color = ChristmasHollyGreen)

        // Leaf midribs
        drawLine(
            color = Color.White.copy(alpha = 0.32f),
            start = Offset(w * 0.48f, h * 0.49f),
            end = Offset(w * 0.16f, h * 0.25f),
            strokeWidth = 0.8.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = 0.32f),
            start = Offset(w * 0.52f, h * 0.49f),
            end = Offset(w * 0.84f, h * 0.24f),
            strokeWidth = 0.8.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Cluster of 3 glossy red berries
        val berryRadius = w * 0.135f
        val berries = listOf(
            Offset(w * 0.39f, h * 0.66f),
            Offset(w * 0.61f, h * 0.66f),
            Offset(w * 0.50f, h * 0.53f)
        )
        berries.forEach { b ->
            drawCircle(color = ChristmasCrimson, radius = berryRadius, center = b)
            drawCircle(
                color = Color.White.copy(alpha = 0.72f),
                radius = berryRadius * 0.28f,
                center = Offset(b.x - berryRadius * 0.3f, b.y - berryRadius * 0.3f)
            )
        }
    }
}

@Composable
fun SnowflakeCrestSticker(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = ChristmasSnow
) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
        val r = this.size.minDimension * 0.42f
        val stroke = (this.size.minDimension * 0.09f).coerceAtLeast(1.2f)

        for (i in 0 until 6) {
            val angle = i * (PI / 3.0)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            val tip = Offset(c.x + cosA * r, c.y + sinA * r)
            drawLine(color = tint, start = c, end = tip, strokeWidth = stroke, cap = StrokeCap.Round)

            // Side crystal chevrons
            val mid = Offset(c.x + cosA * r * 0.58f, c.y + sinA * r * 0.58f)
            val spurLen = r * 0.28f
            val leftAng = angle + PI / 4.2
            val rightAng = angle - PI / 4.2
            drawLine(
                color = tint,
                start = mid,
                end = Offset(mid.x + cos(leftAng).toFloat() * spurLen, mid.y + sin(leftAng).toFloat() * spurLen),
                strokeWidth = stroke * 0.85f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = tint,
                start = mid,
                end = Offset(mid.x + cos(rightAng).toFloat() * spurLen, mid.y + sin(rightAng).toFloat() * spurLen),
                strokeWidth = stroke * 0.85f,
                cap = StrokeCap.Round
            )
        }
        drawCircle(color = ChristmasFrostCyan, radius = r * 0.16f, center = c)
    }
}

@Composable
fun ChristmasJingleBellsSticker(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val bellR = w * 0.23f

        // Left & right golden bells
        val leftCenter = Offset(w * 0.34f, h * 0.62f)
        val rightCenter = Offset(w * 0.66f, h * 0.62f)

        listOf(leftCenter, rightCenter).forEach { bc ->
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFF3B0), ChristmasGold, Color(0xFFB67E1C)),
                    center = Offset(bc.x - bellR * 0.28f, bc.y - bellR * 0.28f),
                    radius = bellR * 1.4f
                ),
                radius = bellR,
                center = bc
            )
            // Bell bottom slit & clapper
            drawLine(
                color = Color(0xFF6B4206),
                start = Offset(bc.x - bellR * 0.55f, bc.y + bellR * 0.35f),
                end = Offset(bc.x + bellR * 0.55f, bc.y + bellR * 0.35f),
                strokeWidth = 1.2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Crimson ribbon bow on top
        drawCircle(color = ChristmasCrimson, radius = w * 0.12f, center = Offset(w * 0.36f, h * 0.28f))
        drawCircle(color = ChristmasCrimson, radius = w * 0.12f, center = Offset(w * 0.64f, h * 0.28f))
        drawCircle(color = ChristmasRedBright, radius = w * 0.095f, center = Offset(w * 0.50f, h * 0.32f))
    }
}

@Composable
fun ChristmasGiftSticker(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Box body
        drawRoundRect(
            brush = Brush.linearGradient(listOf(ChristmasRedBright, ChristmasCrimson)),
            topLeft = Offset(w * 0.16f, h * 0.36f),
            size = Size(w * 0.68f, h * 0.52f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
        )
        // Box lid
        drawRoundRect(
            color = ChristmasCrimson,
            topLeft = Offset(w * 0.12f, h * 0.28f),
            size = Size(w * 0.76f, h * 0.16f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
        )
        // Vertical & horizontal gold ribbon
        drawRect(
            color = ChristmasGold,
            topLeft = Offset(w * 0.44f, h * 0.28f),
            size = Size(w * 0.12f, h * 0.60f)
        )
        drawRect(
            color = ChristmasGold,
            topLeft = Offset(w * 0.16f, h * 0.56f),
            size = Size(w * 0.68f, h * 0.10f)
        )
        // Gold bow loops
        drawCircle(
            color = ChristmasGold,
            radius = w * 0.11f,
            center = Offset(w * 0.38f, h * 0.20f),
            style = Stroke(width = 1.6.dp.toPx())
        )
        drawCircle(
            color = ChristmasGold,
            radius = w * 0.11f,
            center = Offset(w * 0.62f, h * 0.20f),
            style = Stroke(width = 1.6.dp.toPx())
        )
    }
}

@Composable
fun ChristmasTreeSticker(
    modifier: Modifier = Modifier,
    size: Dp = 22.dp
) {
    val tierPath = remember { Path() }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Trunk
        drawRect(
            color = Color(0xFF7B4B2A),
            topLeft = Offset(w * 0.42f, h * 0.78f),
            size = Size(w * 0.16f, h * 0.16f)
        )

        // Bottom, middle, top pine tiers
        val tiers = listOf(
            Triple(0.36f, 0.80f, 0.82f),
            Triple(0.22f, 0.62f, 0.68f),
            Triple(0.12f, 0.44f, 0.52f)
        )
        tiers.forEach { (topY, bottomY, widthRatio) ->
            val halfW = w * widthRatio * 0.5f
            tierPath.reset()
            tierPath.moveTo(w * 0.5f, h * topY)
            tierPath.lineTo(w * 0.5f - halfW, h * bottomY)
            tierPath.lineTo(w * 0.5f + halfW, h * bottomY)
            tierPath.close()
            drawPath(
                path = tierPath,
                brush = Brush.verticalGradient(listOf(ChristmasHollyGreen, ChristmasPine))
            )
        }

        // Topper star & baubles
        drawCircle(color = ChristmasGold, radius = w * 0.085f, center = Offset(w * 0.5f, h * 0.12f))
        drawCircle(color = ChristmasRedBright, radius = w * 0.055f, center = Offset(w * 0.42f, h * 0.50f))
        drawCircle(color = ChristmasGold, radius = w * 0.055f, center = Offset(w * 0.58f, h * 0.68f))
        drawCircle(color = ChristmasFrostCyan, radius = w * 0.05f, center = Offset(w * 0.36f, h * 0.72f))
    }
}

/**
 * Deterministic festive corner sticker for Movie posters & Music album thumbnails.
 */
@Composable
fun ChristmasCornerSticker(
    seedKey: String,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp
) {
    val variant = remember(seedKey) { abs(seedKey.hashCode()) % 5 }
    when (variant) {
        0 -> SantaHatSticker(modifier = modifier, size = size, tiltDegrees = 14f)
        1 -> HollyMistletoeSticker(modifier = modifier, size = size)
        2 -> SnowflakeCrestSticker(modifier = modifier, size = size * 0.9f, tint = ChristmasFrostCyan)
        3 -> ChristmasJingleBellsSticker(modifier = modifier, size = size)
        else -> ChristmasGiftSticker(modifier = modifier, size = size * 0.92f)
    }
}

@Composable
fun ChristmasFestiveBadgePill(
    label: String = "MERRY CHRISTMAS",
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(99.dp),
        color = ChristmasCrimson.copy(alpha = 0.22f),
        border = BorderStroke(0.75.dp, ChristmasGold.copy(alpha = 0.65f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            HollyMistletoeSticker(size = 11.dp)
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 8.5.sp,
                    letterSpacing = 0.5.sp
                ),
                color = ChristmasGold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            SnowflakeCrestSticker(size = 10.dp, tint = ChristmasSnow)
        }
    }
}

@Composable
fun ChristmasSnowCapRim(
    modifier: Modifier = Modifier,
    height: Dp = 6.dp
) {
    Box(modifier = modifier.fillMaxWidth().height(height)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        ChristmasSnow.copy(alpha = 0.34f),
                        ChristmasFrostCyan.copy(alpha = 0.14f),
                        Color.Transparent
                    )
                )
            )
        }
    }
}
