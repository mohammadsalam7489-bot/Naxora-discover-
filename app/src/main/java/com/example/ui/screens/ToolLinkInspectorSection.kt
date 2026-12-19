package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Dangerous
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.network.LiveLinkInspectionReport
import com.example.data.network.LiveLinkInspector
import com.example.ui.components.GlassCard
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.ErrorCoralBg
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightBorderBright
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.OfficialGold
import com.example.ui.theme.OfficialGoldBg
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VerifiedGreen
import com.example.ui.theme.VerifiedGreenBg
import com.example.util.LinkSafetyVerdict
import com.example.util.ScamLinkAnalyzer
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkInspectorToolSection(
    initialSharedText: String? = null,
    onConsumeSharedText: () -> Unit = {},
    onOpenSafeUrl: (String) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var rawInput by rememberSaveable { mutableStateOf("") }
    var extractedLinks by remember(rawInput) { mutableStateOf(ScamLinkAnalyzer.extractLinksFromText(rawInput)) }
    var selectedLink by remember(rawInput) { mutableStateOf<String?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var liveReport by remember { mutableStateOf<LiveLinkInspectionReport?>(null) }

    val runLiveScan: (String) -> Unit = { target ->
        if (!isScanning && target.isNotBlank()) {
            focusManager.clearFocus()
            scope.launch {
                isScanning = true
                liveReport = runCatching {
                    LiveLinkInspector.inspectLive(target)
                }.getOrNull()
                isScanning = false
            }
        }
    }

    LaunchedEffect(initialSharedText) {
        val shared = initialSharedText?.trim().orEmpty()
        if (shared.isNotBlank()) {
            rawInput = shared
            val links = ScamLinkAnalyzer.extractLinksFromText(shared)
            extractedLinks = links
            val target = links.firstOrNull() ?: shared
            selectedLink = target
            onConsumeSharedText()
            isScanning = true
            liveReport = runCatching { LiveLinkInspector.inspectLive(target) }.getOrNull()
            isScanning = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassCard(borderColor = ElectricCyan.copy(alpha = 0.35f)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ElectricCyanContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = ElectricCyan
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Live Link, SMS & SSL Inspector",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Unshortens redirects, verifies live DNS, checks Cloudflare Threat DNS & inspects SSL certificate.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MidnightSurfaceHigh,
                    border = BorderStroke(1.dp, MidnightBorderBright),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            if (rawInput.isEmpty()) {
                                Text(
                                    text = "Paste full SMS, WhatsApp forward, or link to inspect live",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                            BasicTextField(
                                value = rawInput,
                                onValueChange = { text ->
                                    rawInput = text
                                    val found = ScamLinkAnalyzer.extractLinksFromText(text)
                                    extractedLinks = found
                                    selectedLink = found.firstOrNull()
                                    liveReport = null
                                },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                                cursorBrush = SolidColor(ElectricCyan),
                                maxLines = 4,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        val target = selectedLink ?: extractedLinks.firstOrNull() ?: rawInput
                                        runLiveScan(target)
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("scam_link_input")
                            )
                        }
                        if (rawInput.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    rawInput = ""
                                    extractedLinks = emptyList()
                                    selectedLink = null
                                    liveReport = null
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val pasted = cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty().trim()
                                    if (pasted.isNotBlank()) {
                                        rawInput = pasted
                                        val found = ScamLinkAnalyzer.extractLinksFromText(pasted)
                                        extractedLinks = found
                                        val target = found.firstOrNull() ?: pasted
                                        selectedLink = target
                                        runLiveScan(target)
                                    } else {
                                        Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = "Paste copied SMS or URL",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                if (extractedLinks.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Extracted ${extractedLinks.size} links from your text:",
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricCyan
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            extractedLinks.forEach { link ->
                                val isSelected = (selectedLink ?: extractedLinks.first()) == link
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        selectedLink = link
                                        runLiveScan(link)
                                    },
                                    label = {
                                        Text(
                                            text = link.take(36),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ElectricCyanContainer,
                                        selectedLabelColor = ElectricCyan
                                    )
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val target = selectedLink ?: extractedLinks.firstOrNull() ?: rawInput
                        runLiveScan(target)
                    },
                    enabled = rawInput.isNotBlank() && !isScanning,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = TextOnAccent
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("scam_link_scan_button")
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            color = TextOnAccent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Checking DNS, Redirects & SSL...",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Scan & Verify Link Live",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }

        liveReport?.let { live ->
            val res = live.finalReport
            val (bg, fg, icon) = when (res.verdict) {
                LinkSafetyVerdict.OFFICIAL_SAFE -> Triple(VerifiedGreenBg, VerifiedGreen, Icons.Rounded.VerifiedUser)
                LinkSafetyVerdict.LIKELY_SAFE -> Triple(ElectricCyanContainer, ElectricCyan, Icons.Rounded.CheckCircle)
                LinkSafetyVerdict.CAUTION -> Triple(OfficialGoldBg, OfficialGold, Icons.Rounded.Warning)
                LinkSafetyVerdict.HIGH_RISK -> Triple(ErrorCoralBg, ErrorCoral, Icons.Rounded.Dangerous)
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = bg,
                border = BorderStroke(1.dp, fg.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scam_link_result_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(imageVector = icon, contentDescription = null, tint = fg)
                        Column {
                            Text(
                                text = res.verdict.label,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = fg
                            )
                            Text(
                                text = "Final Destination: ${live.finalHost.ifBlank { res.host }}",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }

                    Text(
                        text = res.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )

                    // Real Live Network Telemetry Box
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MidnightSurfaceHigh,
                        border = BorderStroke(1.dp, MidnightBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Dns, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "Live Network & Threat Telemetry",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = ElectricCyan
                                )
                            }
                            Text(
                                text = "DNS IP: ${live.resolvedIps.firstOrNull() ?: "Not resolved"} ${live.dnsLatencyMs?.let { "(${it}ms)" }.orEmpty()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "Threat Intelligence: ${live.securityDnsStatus}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (live.blockedBySecurityDns) ErrorCoral else VerifiedGreen
                            )
                            Text(
                                text = "HTTP Response: ${live.httpStatusCode?.let { "HTTP $it" } ?: "No response / blocked"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            if (live.redirectHops.size > 1) {
                                Text(
                                    text = "Redirects (${live.redirectHops.size} hops): ${live.redirectHops.joinToString(" -> ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OfficialGold
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Lock, contentDescription = null, tint = if (live.sslIssuer != null) VerifiedGreen else OfficialGold, modifier = Modifier.size(14.dp))
                                Text(
                                    text = if (live.sslIssuer != null) {
                                        "${live.tlsVersion ?: "TLS"} • ${live.sslIssuer} (Exp: ${live.sslExpiresOn ?: "N/A"})"
                                    } else {
                                        "No verified HTTPS SSL certificate detected"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    if (res.checks.isNotEmpty()) {
                        HorizontalDivider(color = fg.copy(alpha = 0.25f))
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            res.checks.forEach { check ->
                                Text(
                                    text = "• $check",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    if (res.verdict != LinkSafetyVerdict.HIGH_RISK && live.finalUrl.startsWith("https://")) {
                        Button(
                            onClick = { onOpenSafeUrl(live.finalUrl) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (res.verdict == LinkSafetyVerdict.OFFICIAL_SAFE) VerifiedGreen else ElectricCyan,
                                contentColor = TextOnAccent
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text(
                                text = if (res.verdict == LinkSafetyVerdict.OFFICIAL_SAFE) {
                                    "Open Verified Official Site"
                                } else {
                                    "Open Destination in Browser"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
