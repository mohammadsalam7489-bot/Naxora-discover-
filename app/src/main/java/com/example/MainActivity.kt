package com.example

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.analytics.AnalyticsTracker
import com.example.data.network.AppUpdateInfo
import com.example.data.network.LiveOtaPatchService
import com.example.ffmusic.FfMonitorService
import com.example.ffmusic.FfMusicPreferencesStore
import com.example.ffmusic.FfMusicRuntimeBus
import com.example.ffmusic.FfMusicSettingsScreen
import com.example.ffmusic.FfPermissionHelper
import com.example.ffmusic.FfPreferencesState
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import com.example.security.configureAppCheck
import com.example.security.ensureFirebaseInitialized
import com.example.ui.WebNexusViewModel
import com.example.ui.components.AppUpdateDialog
import com.example.ui.components.GovPortalRedirectDialog
import com.example.ui.components.MidnightAtmosphereBackground
import com.example.ui.components.WebNexusSplashOverlay
import com.example.ui.components.WebsiteDetailSheet
import com.example.ui.screens.DirectoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SearchResultsScreen
import com.example.ui.screens.ToolsScreen
import com.example.ui.theme.WebNexusTheme
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var openFfMusicNonce by mutableIntStateOf(0)
    private var pendingSharedText by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ensure FirebaseApp is reliably initialized before any UI or Firebase operations
        ensureFirebaseInitialized(applicationContext)

        // Configure App Check with launch intent
        configureAppCheck(this, intent)

        handleLaunchIntentExtras(intent)

        enableEdgeToEdge()
        setContent {
            WebNexusTheme {
                WebNexusAppRoot(
                    openFfMusicNonce = openFfMusicNonce,
                    incomingSharedText = pendingSharedText,
                    onConsumeIncomingSharedText = { pendingSharedText = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntentExtras(intent)
    }

    override fun onResume() {
        super.onResume()
        if (FfPermissionHelper.hasUsageStatsPermission(applicationContext)) {
            lifecycleScope.launch {
                val enabled = runCatching { FfMusicPreferencesStore.getSnapshot(applicationContext).enabled }.getOrDefault(false)
                if (enabled) {
                    FfMonitorService.startSafely(applicationContext)
                }
            }
        }
    }

    private fun handleLaunchIntentExtras(intent: Intent?) {
        if (intent == null) return

        if (intent.getBooleanExtra(FfMusicRuntimeBus.EXTRA_OPEN_FF_MUSIC_SETTINGS, false)) {
            intent.removeExtra(FfMusicRuntimeBus.EXTRA_OPEN_FF_MUSIC_SETTINGS)
            openFfMusicNonce++
        }

        extractSharedText(intent)?.let {
            pendingSharedText = it
            intent.removeExtra(Intent.EXTRA_TEXT)
        }
    }

    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEND || intent.type != "text/plain") return null
        return intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotBlank() }
    }
}

@Composable
fun WebNexusAppRoot(
    viewModel: WebNexusViewModel = viewModel(),
    openFfMusicNonce: Int = 0,
    incomingSharedText: String? = null,
    onConsumeIncomingSharedText: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchUiState by viewModel.searchUiState.collectAsStateWithLifecycle()
    val isShowingResults by viewModel.isShowingResultsScreen.collectAsStateWithLifecycle()
    val isShowingDirectory by viewModel.isShowingDirectoryOverlay.collectAsStateWithLifecycle()
    val isShowingTools by viewModel.isShowingToolsOverlay.collectAsStateWithLifecycle()
    val selectedToolTab by viewModel.selectedToolTab.collectAsStateWithLifecycle()
    val sharedToolText by viewModel.sharedToolText.collectAsStateWithLifecycle()
    val sortOption by viewModel.sortOption.collectAsStateWithLifecycle()
    val pricingFilter by viewModel.pricingFilter.collectAsStateWithLifecycle()
    val catalogWebsites by viewModel.catalogWebsites.collectAsStateWithLifecycle()
    val filteredDirectory by viewModel.filteredCatalogWebsites.collectAsStateWithLifecycle()
    val selectedDirCategory by viewModel.selectedDirectoryCategory.collectAsStateWithLifecycle()
    val directoryFilterQuery by viewModel.directorySearchFilter.collectAsStateWithLifecycle()
    val selectedDetail by viewModel.selectedWebsiteDetail.collectAsStateWithLifecycle()
    val linkCheckResults by viewModel.linkCheckResults.collectAsStateWithLifecycle()
    val checkingLinkIds by viewModel.checkingLinkIds.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val isUpdateBannerDismissed by viewModel.isUpdateBannerDismissed.collectAsStateWithLifecycle()
    val isUpdateDialogOpen by viewModel.isUpdateDialogOpen.collectAsStateWithLifecycle()
    val otaPatchState by viewModel.otaPatchState.collectAsStateWithLifecycle()
    val isOtaBannerDismissed by viewModel.isOtaBannerDismissed.collectAsStateWithLifecycle()
    val otaAnnouncementBanner by viewModel.otaAnnouncementBanner.collectAsStateWithLifecycle()
    val pendingGovPortalRedirect by viewModel.pendingGovPortalRedirect.collectAsStateWithLifecycle()
    val websitePreviewUrls by viewModel.websitePreviewUrls.collectAsStateWithLifecycle()

    val ffPrefs by FfMusicPreferencesStore.observe(context).collectAsStateWithLifecycle(
        initialValue = FfPreferencesState()
    )
    var showFfMusicScreen by rememberSaveable { mutableStateOf(false) }

    var splashFinished by rememberSaveable { mutableStateOf(false) }
    var revealProgress by remember { mutableFloatStateOf(if (splashFinished) 1f else 0f) }

    LaunchedEffect(Unit) {
        AnalyticsTracker.logScreenView(context, "DISCOVER")
    }

    LaunchedEffect(ffPrefs.enabled) {
        if (ffPrefs.enabled && FfPermissionHelper.hasUsageStatsPermission(context)) {
            FfMonitorService.startSafely(context)
        }
    }

    LaunchedEffect(openFfMusicNonce) {
        if (openFfMusicNonce > 0) {
            splashFinished = true
            revealProgress = 1f
            showFfMusicScreen = true
        }
    }

    LaunchedEffect(incomingSharedText) {
        val text = incomingSharedText?.trim().orEmpty()
        if (text.isNotBlank()) {
            onConsumeIncomingSharedText()
            viewModel.openLinkInspectorWithText(text)
        }
    }

    val voiceUnavailableMsg = stringResource(R.string.voice_unavailable)
    val browserUnavailableMsg = stringResource(R.string.browser_unavailable)

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                viewModel.submitSearch(spoken)
            }
        }
    }

    val launchVoiceSearch: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Describe the task you want to do")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            scope.launch {
                snackbarHostState.showSnackbar(voiceUnavailableMsg)
            }
        }
    }

    val launchUrlDirectly: (WebsiteEntry) -> Unit = { website ->
        if (!openExternalUrl(context, website.officialUrl)) {
            scope.launch {
                snackbarHostState.showSnackbar(browserUnavailableMsg)
            }
        }
    }

    val openWebsiteInBrowser: (WebsiteEntry) -> Unit = { website ->
        if (!website.isEnabled) {
            scope.launch {
                snackbarHostState.showSnackbar("This service link is currently disabled pending verification.")
            }
        } else if (website.category == WebsiteCategory.GOVERNMENT_SERVICES) {
            viewModel.requestGovPortalRedirect(website)
        } else {
            launchUrlDirectly(website)
        }
    }

    val openUpdateDownload: (AppUpdateInfo, Boolean) -> Unit = { update, forceReleasePage ->
        val targetUrl = if (forceReleasePage) {
            update.releasePageUrl.ifBlank { update.apkDownloadUrl.orEmpty() }
        } else {
            update.apkDownloadUrl ?: update.releasePageUrl
        }
        if (targetUrl.isBlank() || !openExternalUrl(context, targetUrl)) {
            scope.launch {
                snackbarHostState.showSnackbar(browserUnavailableMsg)
            }
        }
    }

    val contentScale = if (splashFinished) 1f else 0.94f + 0.06f * revealProgress
    val contentAlpha = if (splashFinished) 1f else revealProgress.coerceIn(0f, 1f)

    Box(modifier = Modifier.fillMaxSize()) {
        MidnightAtmosphereBackground(
            modifier = Modifier.graphicsLayer {
                scaleX = contentScale
                scaleY = contentScale
                alpha = contentAlpha
            }
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWideScreen = maxWidth >= 640.dp

                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        HomeScreen(
                            searchQuery = searchQuery,
                            catalogSites = catalogWebsites,
                            websitePreviewUrls = websitePreviewUrls,
                            isWideScreen = isWideScreen,
                            currentAppVersion = viewModel.currentAppVersion,
                            appUpdateState = appUpdateState,
                            isUpdateBannerDismissed = isUpdateBannerDismissed,
                            otaPatchState = otaPatchState,
                            isOtaBannerDismissed = isOtaBannerDismissed,
                            otaAnnouncementBanner = otaAnnouncementBanner,
                            onCheckUpdatesClick = viewModel::openUpdateDialog,
                            onUpdateNowClick = { update -> openUpdateDownload(update, false) },
                            onOpenUpdateDetailsClick = viewModel::openUpdateDialog,
                            onDismissUpdateBanner = viewModel::dismissUpdateBanner,
                            onDownloadOtaPatch = viewModel::downloadAndApplyOtaPatch,
                            onRestartAppForPatch = { LiveOtaPatchService.restartAppInPlace(context) },
                            onDismissOtaBanner = viewModel::dismissOtaBanner,
                            onQueryChange = viewModel::onSearchQueryChanged,
                            onSubmitSearch = { q -> viewModel.submitSearch(q) },
                            onVoiceSearchClick = launchVoiceSearch,
                            onCategoryClick = {},
                            onOpenAllDirectory = {
                                viewModel.openDirectoryForCategory(null)
                            },
                            onOpenTools = { toolTab ->
                                viewModel.openToolsOverlay(toolTab)
                            },
                            onOpenWebsite = openWebsiteInBrowser,
                            onShowDetails = viewModel::openWebsiteDetails,
                            isFfMusicEnabled = ffPrefs.enabled,
                            onOpenFfMusic = { showFfMusicScreen = true }
                        )

                        // Fullscreen Overlays (Results, Full Directory, Safety Tools)
                        AnimatedContent(
                            targetState = Triple(isShowingResults, isShowingDirectory, isShowingTools),
                            transitionSpec = {
                                fadeIn(animationSpec = tween(220)) togetherWith
                                    fadeOut(animationSpec = tween(180))
                            },
                            label = "overlay_navigation"
                        ) { (showingResults, showingDirectory, showingTools) ->
                            when {
                                showingResults -> SearchResultsScreen(
                                    searchQuery = searchQuery,
                                    uiState = searchUiState,
                                    sortOption = sortOption,
                                    pricingFilter = pricingFilter,
                                    applySortAndFilter = viewModel::applySortAndFilter,
                                    onQueryChange = viewModel::onSearchQueryChanged,
                                    onSubmitSearch = { q, force -> viewModel.submitSearch(q, force) },
                                    onSortChange = viewModel::onSortOptionSelected,
                                    onPricingFilterChange = viewModel::onPricingFilterSelected,
                                    onOpenWebsite = openWebsiteInBrowser,
                                    onShowDetails = viewModel::openWebsiteDetails,
                                    onBack = viewModel::returnToHomeSearch,
                                    onBrowseDirectory = {
                                        viewModel.returnToHomeSearch()
                                        viewModel.openDirectoryForCategory(null)
                                    }
                                )

                                showingDirectory -> DirectoryScreen(
                                    websites = filteredDirectory,
                                    selectedCategory = selectedDirCategory,
                                    filterQuery = directoryFilterQuery,
                                    onSelectCategory = viewModel::selectDirectoryCategory,
                                    onFilterQueryChange = viewModel::updateDirectoryFilter,
                                    onOpenWebsite = openWebsiteInBrowser,
                                    onShowDetails = viewModel::openWebsiteDetails,
                                    onBack = viewModel::closeDirectoryOverlay
                                )

                                showingTools -> ToolsScreen(
                                    initialTab = selectedToolTab,
                                    sharedLinkText = sharedToolText,
                                    onConsumeSharedLink = viewModel::consumeSharedToolText,
                                    onOpenOfficialUrl = { url ->
                                        if (!openExternalUrl(context, url)) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(browserUnavailableMsg)
                                            }
                                        }
                                    },
                                    onBack = viewModel::closeToolsOverlay
                                )
                            }
                        }
                    }
                }
            }
        }

        selectedDetail?.let { website ->
            WebsiteDetailSheet(
                website = website,
                liveCheckResult = linkCheckResults[website.id],
                isCheckingLink = website.id in checkingLinkIds,
                onDismiss = viewModel::closeWebsiteDetails,
                onOpenWebsite = openWebsiteInBrowser,
                onVerifyLinkLive = viewModel::verifyWebsiteLinkLive
            )
        }

        pendingGovPortalRedirect?.let { govWebsite ->
            GovPortalRedirectDialog(
                website = govWebsite,
                onConfirmOpen = {
                    viewModel.dismissGovRedirectDialog()
                    viewModel.closeWebsiteDetails()
                    launchUrlDirectly(govWebsite)
                },
                onDismiss = viewModel::dismissGovRedirectDialog
            )
        }

        if (isUpdateDialogOpen) {
            AppUpdateDialog(
                currentVersion = viewModel.currentAppVersion,
                appliedPatchVersion = viewModel.appliedPatchVersion,
                updateState = appUpdateState,
                otaPatchState = otaPatchState,
                onDownloadPatch = viewModel::downloadAndApplyOtaPatch,
                onRestartApp = { LiveOtaPatchService.restartAppInPlace(context) },
                onDownloadApk = { update -> openUpdateDownload(update, false) },
                onOpenReleasePage = { update -> openUpdateDownload(update, true) },
                onRetryCheck = { viewModel.checkForUpdates(manual = true) },
                onDismiss = viewModel::dismissUpdateDialog
            )
        }

        if (showFfMusicScreen) {
            FfMusicSettingsScreen(
                onBack = { showFfMusicScreen = false }
            )
        }

        if (!splashFinished) {
            WebNexusSplashOverlay(
                onRevealProgressChanged = { progress -> revealProgress = progress },
                onFinished = {
                    revealProgress = 1f
                    splashFinished = true
                }
            )
        }
    }
}

private fun openExternalUrl(context: Context, url: String): Boolean {
    return try {
        val customTabExtras = Bundle().apply {
            putBinder("android.support.customtabs.extra.SESSION", null)
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            putExtras(customTabExtras)
            putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", 0xFF06070A.toInt())
            putExtra("android.support.customtabs.extra.ENABLE_URLBAR_HIDING", true)
            putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 0)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}
