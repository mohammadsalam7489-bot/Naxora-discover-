package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.TrustStatus
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.LuxuryGoldHairline
import com.example.ui.theme.LuxuryHairline
import com.example.ui.theme.MidnightBorderBright
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.UnverifiedAmber
import com.example.ui.theme.UnverifiedAmberBg

@Composable
fun WebsiteResultCard(
    website: WebsiteEntry,
    onOpenWebsite: (WebsiteEntry) -> Unit,
    onShowDetails: (WebsiteEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor = Color(website.accentHex)
    val borderColor = when (website.trustStatus) {
        TrustStatus.OFFICIAL -> LuxuryGoldHairline
        TrustStatus.VERIFIED -> MidnightBorderBright
        TrustStatus.AI_DISCOVERED_REACHABLE -> LuxuryHairline
        TrustStatus.UNVERIFIED -> UnverifiedAmber.copy(alpha = 0.42f)
    }
    val isGov = website.category == WebsiteCategory.GOVERNMENT_SERVICES

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .clickable { onShowDetails(website) }
            .testTag("website_card_${website.id}"),
        shape = RoundedCornerShape(13.dp),
        color = Color.Transparent,
        border = BorderStroke(0.75.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MidnightSurfaceElevated,
                            MidnightSurface.copy(alpha = 0.96f)
                        )
                    )
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Top Compact Identity Row: Monogram + Title/Domain + Trust Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WebsiteMonogramBadge(
                    name = website.name,
                    accentHex = website.accentHex,
                    trustStatus = website.trustStatus,
                    iconKey = website.iconKey,
                    category = website.category,
                    subcategory = website.subcategory,
                    size = 32.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = website.name,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp
                        ),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(website.domain)
                            if (website.subcategory.isNotBlank()) {
                                append(" • ")
                                append(website.subcategory)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (isGov) ChampagneGold.copy(alpha = 0.92f) else ElectricCyan.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TrustStatusPill(status = website.trustStatus)
            }

            // Concise match reason or summary
            if (website.matchReason.isNotBlank() && website.matchReason != website.description) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(accentColor.copy(alpha = 0.08f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = website.matchReason,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = ElectricCyan.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = website.description,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 14.5.sp
                ),
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (!website.isEnabled || website.trustStatus == TrustStatus.UNVERIFIED) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(UnverifiedAmberBg)
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = UnverifiedAmber,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (!website.isEnabled) {
                            "Link disabled pending verification."
                        } else {
                            "Check domain before sharing personal data."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = UnverifiedAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Sleek Compact Bottom Action Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    PricingPill(pricing = website.pricing)
                    HollyMistletoeSticker(size = 13.dp)
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedIconButton(
                        onClick = { onShowDetails(website) },
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(0.75.dp, LuxuryHairline),
                        colors = IconButtonDefaults.outlinedIconButtonColors(
                            containerColor = MidnightSurfaceHigh,
                            contentColor = TextSecondary
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(32.dp)
                            .testTag("details_button_${website.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Details for ${website.name}",
                            modifier = Modifier.size(14.dp)
                        )
                    }

                    Button(
                        onClick = { onOpenWebsite(website) },
                        enabled = website.isEnabled,
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.Transparent,
                            contentColor = TextOnAccent,
                            disabledContainerColor = MidnightSurfaceHigh,
                            disabledContentColor = TextMuted
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                when {
                                    !website.isEnabled -> Brush.linearGradient(
                                        listOf(MidnightSurfaceHigh, MidnightSurfaceHigh)
                                    )
                                    isGov -> Brush.linearGradient(
                                        listOf(ChampagneGold, Color(0xFFD4A64A))
                                    )
                                    else -> Brush.linearGradient(
                                        listOf(ElectricCyan, SoftViolet)
                                    )
                                }
                            )
                            .testTag("open_website_button_${website.id}")
                    ) {
                        Text(
                            text = if (!website.isEnabled) {
                                "Disabled"
                            } else if (isGov) {
                                "Open Official"
                            } else {
                                stringResource(R.string.open_website)
                            },
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            ),
                            color = if (website.isEnabled) TextOnAccent else TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (website.isEnabled) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = TextOnAccent,
                                modifier = Modifier.size(12.5.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
