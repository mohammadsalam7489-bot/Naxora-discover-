package com.example.ffmusic

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VerifiedGreen

@Composable
fun CurrentFfBaselineCard(
    savedBaseline: FfCurrentFfBaseline?,
    useBaseline: Boolean,
    onToggleUseBaseline: (Boolean) -> Unit,
    onSaveBaseline: (FfCurrentFfBaseline) -> Unit
) {
    val initial = savedBaseline ?: FfCurrentFfBaseline()
    var genText by remember(savedBaseline) { mutableStateOf(initial.general.toString()) }
    var rdText by remember(savedBaseline) { mutableStateOf(initial.redDot.toString()) }
    var s2xText by remember(savedBaseline) { mutableStateOf(initial.scope2x.toString()) }
    var s4xText by remember(savedBaseline) { mutableStateOf(initial.scope4x.toString()) }
    var awmText by remember(savedBaseline) { mutableStateOf(initial.sniperScope.toString()) }
    var lookText by remember(savedBaseline) { mutableStateOf(initial.freeLook.toString()) }
    var fireText by remember(savedBaseline) { mutableStateOf(initial.fireButtonPct.toString()) }
    var expanded by remember(savedBaseline) { mutableStateOf(savedBaseline == null) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MidnightSurface,
        border = BorderStroke(
            1.dp,
            if (useBaseline && savedBaseline != null) VerifiedGreen.copy(alpha = 0.55f) else MidnightBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = if (useBaseline && savedBaseline != null) VerifiedGreen else ChampagneGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "Your Current FF Sensitivity",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = if (savedBaseline != null && useBaseline) {
                                "Anchored: Gen ${savedBaseline.general} • RD ${savedBaseline.redDot} • 2x ${savedBaseline.scope2x} • 4x ${savedBaseline.scope4x}"
                            } else {
                                "Enter your current FF numbers so Cast adjusts from them directly"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
                Switch(
                    checked = useBaseline,
                    onCheckedChange = onToggleUseBaseline,
                    colors = SwitchDefaults.colors(checkedTrackColor = VerifiedGreen),
                    modifier = Modifier.testTag("toggle_use_current_ff_baseline")
                )
            }

            if (expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SmallNumField("General", genText, { genText = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f))
                    SmallNumField("Red Dot", rdText, { rdText = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f))
                    SmallNumField("2x", s2xText, { s2xText = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SmallNumField("4x", s4xText, { s4xText = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f))
                    SmallNumField("AWM", awmText, { awmText = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f))
                    SmallNumField("Look", lookText, { lookText = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f))
                    SmallNumField("Fire %", fireText, { fireText = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f))
                }
                Button(
                    onClick = {
                        val b = FfCurrentFfBaseline(
                            general = genText.toIntOrNull() ?: initial.general,
                            redDot = rdText.toIntOrNull() ?: initial.redDot,
                            scope2x = s2xText.toIntOrNull() ?: initial.scope2x,
                            scope4x = s4xText.toIntOrNull() ?: initial.scope4x,
                            sniperScope = awmText.toIntOrNull() ?: initial.sniperScope,
                            freeLook = lookText.toIntOrNull() ?: initial.freeLook,
                            fireButtonPct = fireText.toIntOrNull() ?: initial.fireButtonPct
                        ).clamped()
                        onSaveBaseline(b)
                        expanded = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ChampagneGold,
                        contentColor = TextOnAccent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("save_current_ff_baseline_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Current FF Numbers", fontWeight = FontWeight.Bold)
                }
            } else {
                OutlinedButton(
                    onClick = { expanded = true },
                    border = BorderStroke(1.dp, MidnightBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("edit_current_ff_baseline_button")
                ) {
                    Text("Edit My Current FF Numbers", color = TextPrimary)
                }
            }
        }
    }
}

@Composable
fun VerifyComparisonCard(
    comparison: FfVerifyComparison?,
    hasBaselineReport: Boolean,
    isVerifyArmed: Boolean,
    onRunVerifyRound: () -> Unit,
    onCancelVerifyMode: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MidnightSurface,
        border = BorderStroke(
            1.dp,
            when (comparison?.verdict) {
                FfVerifyVerdict.IMPROVED -> VerifiedGreen.copy(alpha = 0.7f)
                FfVerifyVerdict.REGRESSED -> ErrorCoral.copy(alpha = 0.65f)
                else -> ElectricCyan.copy(alpha = 0.45f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CompareArrows,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Before vs After Verify Test",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                }
                if (comparison != null) {
                    val accent = when (comparison.verdict) {
                        FfVerifyVerdict.IMPROVED -> VerifiedGreen
                        FfVerifyVerdict.REGRESSED -> ErrorCoral
                        FfVerifyVerdict.SIMILAR -> ChampagneGold
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = accent.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = comparison.verdict.label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (comparison != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MidnightSurfaceElevated,
                    border = BorderStroke(1.dp, MidnightBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val hsSign = if (comparison.headshotDeltaPct >= 0) "+" else ""
                        Text(
                            text = "Headshot %: ${comparison.baselineHeadshotPct}% → ${comparison.verifyHeadshotPct}% ($hsSign${comparison.headshotDeltaPct}%)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Recoil Overruns: ${comparison.baselineRecoilOverruns} → ${comparison.verifyRecoilOverruns} • General: ${comparison.baselineGeneral} → ${comparison.verifyGeneral} • Capture: ${comparison.baselineFps} → ${comparison.verifyFps} cap fps",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
                Text(
                    text = comparison.summaryMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary
                )
            } else {
                Text(
                    text = if (hasBaselineReport) {
                        "Suggested numbers ko Free Fire Settings me lagane ke baad ek Verify Round chalao — app Before vs After Headshot % aur Recoil directly compare karega."
                    } else {
                        "Pehle apni current FF sensitivity daal kar ek Baseline 5-Mission Cast round poora karein, phir Before vs After Verify Test unlock hoga."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }

            if (hasBaselineReport) {
                if (isVerifyArmed) {
                    OutlinedButton(
                        onClick = onCancelVerifyMode,
                        border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("cancel_verify_mode_button")
                    ) {
                        Text("Verify Mode Ready • Cancel", color = ChampagneGold, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = onRunVerifyRound,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan,
                            contentColor = TextOnAccent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("run_verify_round_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Apply in FF & Run Verify Round", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallNumField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = ElectricCyan,
            unfocusedBorderColor = MidnightBorder,
            focusedLabelColor = ElectricCyan,
            unfocusedLabelColor = TextMuted,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary
        ),
        modifier = modifier
    )
}
