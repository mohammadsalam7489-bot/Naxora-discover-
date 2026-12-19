package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.network.LinkCheckResult
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.UnverifiedAmber
import com.example.ui.theme.VerifiedGreen

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WebsiteDetailSheet(
    website: WebsiteEntry,
    liveCheckResult: LinkCheckResult?,
    isCheckingLink: Boolean,
    onDismiss: () -> Unit,
    onOpenWebsite: (WebsiteEntry) -> Unit,
    onVerifyLinkLive: (WebsiteEntry) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MidnightSurface,
        contentColor = TextPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Identity Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                WebsiteMonogramBadge(
                    name = website.name,
                    accentHex = website.accentHex,
                    trustStatus = website.trustStatus,
                    size = 54.dp,
                    iconKey = website.iconKey,
                    category = website.category,
                    subcategory = website.subcategory
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = website.name,
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "${website.category.displayName} • ${website.subcategory}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ElectricCyan
                    )
                    if (website.departmentOrAgency.isNotBlank()) {
                        Text(
                            text = website.departmentOrAgency,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Status & Pricing Pills
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TrustStatusPill(status = website.trustStatus)
                PricingPill(pricing = website.pricing)
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MidnightSurfaceHigh,
                    border = BorderStroke(0.75.dp, MidnightBorder)
                ) {
                    Text(
                        text = "Checked: ${website.lastVerifiedDate}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Official URL & Live Link Checker Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MidnightSurfaceElevated,
                border = BorderStroke(1.dp, MidnightBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column {
                        Text(
                            text = "Official URL",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = website.officialUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (liveCheckResult != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (liveCheckResult.isReachable) {
                                        Icons.Rounded.VerifiedUser
                                    } else {
                                        Icons.Rounded.WarningAmber
                                    },
                                    contentDescription = null,
                                    tint = if (liveCheckResult.isReachable) VerifiedGreen else UnverifiedAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = when {
                                        liveCheckResult.unexpectedRedirect ->
                                            "Unexpected redirect to ${liveCheckResult.finalHost}"
                                        liveCheckResult.isReachable ->
                                            "Live & Reachable (HTTP ${liveCheckResult.httpCode})"
                                        else ->
                                            "Could not verify reachability"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (liveCheckResult.isReachable) VerifiedGreen else UnverifiedAmber
                                )
                            }
                        } else {
                            Text(
                                text = "Test live connection before opening",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }

                        OutlinedButton(
                            onClick = { onVerifyLinkLive(website) },
                            enabled = !isCheckingLink,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MidnightBorder),
                            modifier = Modifier
                                .height(38.dp)
                                .testTag("sheet_verify_link_button")
                        ) {
                            if (isCheckingLink) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = ElectricCyan
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.verify_link),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            // Description
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "About this website",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Text(
                    text = website.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            // Capabilities
            if (website.features.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Key capabilities",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    website.features.forEach { feat ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = VerifiedGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = feat,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MidnightBorder)

            // Pricing & Languages
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Pricing Details",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted
                    )
                    Text(
                        text = website.pricingNote.ifBlank { website.pricing.label },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Languages",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    }
                    Text(
                        text = website.languages.joinToString(", ").ifBlank { "English" },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }

            // Verification Source & Reviewer Metadata
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MidnightSurfaceElevated,
                border = BorderStroke(1.dp, MidnightBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Verification Record",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted
                    )
                    Text(
                        text = "Source: ${website.verificationSource} • Reviewer: ${website.reviewer}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "Status: ${website.trustStatus.label} • Last checked: ${website.lastVerifiedDate}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            // Primary Open Website CTA
            val isGov = website.category == WebsiteCategory.GOVERNMENT_SERVICES
            Button(
                onClick = { onOpenWebsite(website) },
                enabled = website.isEnabled,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    contentColor = TextOnAccent,
                    disabledContainerColor = MidnightSurfaceHigh,
                    disabledContentColor = TextMuted
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (website.isEnabled) {
                            Brush.linearGradient(listOf(ElectricCyan, SoftViolet))
                        } else {
                            Brush.linearGradient(listOf(MidnightSurfaceHigh, MidnightSurfaceHigh))
                        }
                    )
                    .testTag("sheet_open_website_button")
            ) {
                Text(
                    text = if (!website.isEnabled) {
                        "Link Temporarily Disabled"
                    } else if (isGov) {
                        stringResource(R.string.open_official_website)
                    } else {
                        stringResource(R.string.open_website)
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (website.isEnabled) TextOnAccent else TextMuted
                )
                if (website.isEnabled) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = TextOnAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
