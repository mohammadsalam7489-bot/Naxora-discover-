package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.PricingFilter
import com.example.model.SortOption
import com.example.model.WebsiteEntry
import com.example.ui.SearchUiState
import androidx.compose.ui.graphics.Brush
import com.example.ui.components.GlassCard
import com.example.ui.components.HolidayFairyLightsStrip
import com.example.ui.components.SkeletonWebsiteCard
import com.example.ui.components.SnowflakeCrestSticker
import com.example.ui.components.WebsiteResultCard
import com.example.ui.theme.ChristmasCrimson
import com.example.ui.theme.ChristmasGold
import com.example.ui.theme.ChristmasPine
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.ErrorCoralBg
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightBorderBright
import com.example.ui.theme.MidnightSurfaceElevated
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.SoftVioletContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.UnverifiedAmber
import com.example.ui.theme.UnverifiedAmberBg

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchResultsScreen(
    searchQuery: String,
    uiState: SearchUiState,
    sortOption: SortOption,
    pricingFilter: PricingFilter,
    applySortAndFilter: (List<WebsiteEntry>, SortOption, PricingFilter) -> List<WebsiteEntry>,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String?, Boolean) -> Unit,
    onSortChange: (SortOption) -> Unit,
    onPricingFilterChange: (PricingFilter) -> Unit,
    onOpenWebsite: (WebsiteEntry) -> Unit,
    onShowDetails: (WebsiteEntry) -> Unit,
    onBack: () -> Unit,
    onBrowseDirectory: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxSize()
        ) {
            HolidayFairyLightsStrip(
                bulbCount = 18,
                stripHeight = 14.dp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )

            // Top Compact Search Bar Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MidnightSurfaceElevated)
                        .border(0.8.dp, ChristmasGold.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .testTag("results_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back_cd),
                        tint = TextPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = MidnightSurfaceElevated,
                    border = BorderStroke(
                        1.dp,
                        Brush.linearGradient(
                            listOf(
                                ChristmasCrimson.copy(alpha = 0.7f),
                                ChristmasGold.copy(alpha = 0.65f),
                                ChristmasPine.copy(alpha = 0.7f)
                            )
                        )
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = TextPrimary,
                                fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp)
                            ),
                            cursorBrush = SolidColor(ElectricCyan),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(null, false) }),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("results_search_input")
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        SnowflakeCrestSticker(size = 14.dp)
                    }
                }

                IconButton(
                    onClick = { onSubmitSearch(searchQuery, true) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MidnightSurfaceElevated)
                        .border(0.8.dp, MidnightBorder, RoundedCornerShape(12.dp))
                        .testTag("refresh_ai_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh AI search",
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Results Body
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (uiState) {
                    is SearchUiState.Idle -> Unit

                    is SearchUiState.Loading -> {
                        item {
                            GlassCard(
                                borderColor = ElectricCyan.copy(alpha = 0.35f),
                                cornerRadius = 18.dp
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.ai_discovering_label),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }

                        items(3) {
                            SkeletonWebsiteCard()
                        }

                        if (uiState.instantLocalPreview.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Instant Catalog Matches",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            items(uiState.instantLocalPreview.take(2), key = { "preview_${it.id}" }) { site ->
                                WebsiteResultCard(
                                    website = site,
                                    onOpenWebsite = onOpenWebsite,
                                    onShowDetails = onShowDetails
                                )
                            }
                        }
                    }

                    is SearchUiState.Error -> {
                        item {
                            GlassCard(
                                borderColor = ErrorCoral.copy(alpha = 0.4f),
                                containerColor = ErrorCoralBg,
                                cornerRadius = 20.dp
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = ErrorCoral
                                        )
                                        Text(
                                            text = "Search couldn't complete",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary
                                        )
                                    }
                                    Text(
                                        text = uiState.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(
                                            onClick = { onSubmitSearch(uiState.query, true) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = ElectricCyan,
                                                contentColor = TextOnAccent
                                            ),
                                            modifier = Modifier.height(44.dp)
                                        ) {
                                            Text("Try Again")
                                        }
                                        OutlinedButton(
                                            onClick = onBrowseDirectory,
                                            border = BorderStroke(1.dp, MidnightBorder),
                                            modifier = Modifier.height(44.dp)
                                        ) {
                                            Text("Browse Directory", color = TextPrimary)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is SearchUiState.Results -> {
                        val result = uiState.data
                        val filteredItems = applySortAndFilter(
                            result.results,
                            sortOption,
                            pricingFilter
                        )

                        // AI Intent Understanding Summary Banner
                        item {
                            GlassCard(
                                borderColor = ElectricCyan.copy(alpha = 0.3f),
                                cornerRadius = 18.dp
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (result.fromCache) Icons.Rounded.Bolt else Icons.Rounded.AutoAwesome,
                                                contentDescription = null,
                                                tint = ElectricCyan,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = result.primaryCategory.displayName,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = ElectricCyan
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = SoftVioletContainer
                                        ) {
                                            Text(
                                                text = when {
                                                    result.fromCache -> "Instant Session"
                                                    result.usedAiSearch -> "${result.detectedLanguage} • AI"
                                                    else -> result.detectedLanguage
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SoftViolet,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = result.understoodIntent,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }

                        // Warning Banner if AI failed & fell back to local catalog
                        if (uiState.warningBanner != null) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = UnverifiedAmberBg,
                                    border = BorderStroke(1.dp, UnverifiedAmber.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = UnverifiedAmber,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = uiState.warningBanner,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = UnverifiedAmber,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }

                        // Sort & Filter Controls
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(SortOption.entries) { option ->
                                    FilterChip(
                                        selected = sortOption == option,
                                        onClick = { onSortChange(option) },
                                        label = { Text(option.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ElectricCyanContainer,
                                            selectedLabelColor = ElectricCyan,
                                            containerColor = MidnightSurfaceElevated,
                                            labelColor = TextSecondary
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = sortOption == option,
                                            borderColor = MidnightBorder,
                                            selectedBorderColor = ElectricCyan.copy(alpha = 0.5f)
                                        )
                                    )
                                }
                                items(PricingFilter.entries.drop(1)) { filter ->
                                    val isSelected = pricingFilter == filter
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            onPricingFilterChange(
                                                if (isSelected) PricingFilter.ALL else filter
                                            )
                                        },
                                        label = { Text(filter.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SoftVioletContainer,
                                            selectedLabelColor = SoftViolet,
                                            containerColor = MidnightSurfaceElevated,
                                            labelColor = TextSecondary
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = isSelected,
                                            borderColor = MidnightBorder,
                                            selectedBorderColor = SoftViolet.copy(alpha = 0.5f)
                                        )
                                    )
                                }
                            }
                        }

                        if (filteredItems.isEmpty()) {
                            item {
                                GlassCard(cornerRadius = 20.dp) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SearchOff,
                                            contentDescription = null,
                                            tint = TextMuted,
                                            modifier = Modifier.size(36.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.no_results_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = stringResource(R.string.no_results_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                        if (pricingFilter != PricingFilter.ALL) {
                                            OutlinedButton(
                                                onClick = { onPricingFilterChange(PricingFilter.ALL) },
                                                border = BorderStroke(1.dp, MidnightBorder)
                                            ) {
                                                Text("Reset Pricing Filter", color = ElectricCyan)
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            items(filteredItems, key = { it.id }) { site ->
                                WebsiteResultCard(
                                    website = site,
                                    onOpenWebsite = onOpenWebsite,
                                    onShowDetails = onShowDetails
                                )
                            }
                        }

                        // Related Tasks
                        if (result.relatedSearches.isNotEmpty()) {
                            item {
                                Column(
                                    modifier = Modifier.padding(top = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.related_searches_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        result.relatedSearches.forEach { suggestion ->
                                            Surface(
                                                onClick = { onSubmitSearch(suggestion, false) },
                                                shape = RoundedCornerShape(12.dp),
                                                color = MidnightSurfaceHigh,
                                                border = BorderStroke(1.dp, MidnightBorder),
                                                modifier = Modifier.minimumInteractiveComponentSize()
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(
                                                        horizontal = 12.dp,
                                                        vertical = 9.dp
                                                    ),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = suggestion,
                                                        style = MaterialTheme.typography.bodySmall.copy(
                                                            fontWeight = FontWeight.Medium
                                                        ),
                                                        color = TextPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                                        contentDescription = null,
                                                        tint = ElectricCyan,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}
