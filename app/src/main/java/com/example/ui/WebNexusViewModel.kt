package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.SearchOutcome
import com.example.data.WebsiteDiscoveryRepository
import com.example.data.local.WebNexusDatabase
import com.example.data.network.AppUpdateChecker
import com.example.data.network.AppUpdateState
import com.example.data.network.LinkCheckResult
import com.example.data.network.LiveOtaPatchService
import com.example.data.network.OtaPatchState
import com.example.data.network.RemoteOtaPatch
import com.example.data.network.WebsitePreviewLookupService
import com.example.model.DiscoverySearchResult
import com.example.model.PricingFilter
import com.example.model.PricingTier
import com.example.model.SortOption
import com.example.model.TrustStatus
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import com.example.ui.screens.AppNavTab
import com.example.ui.screens.DeviceToolTab
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SearchUiState {
    data object Idle : SearchUiState
    data class Loading(
        val query: String,
        val instantLocalPreview: List<WebsiteEntry> = emptyList()
    ) : SearchUiState

    data class Results(
        val data: DiscoverySearchResult,
        val warningBanner: String? = null
    ) : SearchUiState

    data class Error(
        val query: String,
        val message: String
    ) : SearchUiState
}

sealed interface GovtSearchUiState {
    data object Idle : GovtSearchUiState
    data class Searching(
        val query: String,
        val instantLocalMatches: List<WebsiteEntry> = emptyList()
    ) : GovtSearchUiState

    data class Results(
        val query: String,
        val understoodIntent: String,
        val matches: List<WebsiteEntry>,
        val usedAiMatcher: Boolean
    ) : GovtSearchUiState

    data class Empty(val query: String) : GovtSearchUiState
}

class WebNexusViewModel(application: Application) : AndroidViewModel(application) {

    private val database = WebNexusDatabase.getInstance(application)
    private val repository = WebsiteDiscoveryRepository(
        dao = database.dao(),
        appContext = application
    )
    private val appUpdateChecker = AppUpdateChecker()
    private val websitePreviewLookupService = WebsitePreviewLookupService(application)

    val currentAppVersion: String = BuildConfig.VERSION_NAME
    val appliedPatchVersion: Int
        get() = LiveOtaPatchService.getAppliedPatchVersion(getApplication())

    private val _otaAnnouncementBanner = MutableStateFlow(
        LiveOtaPatchService.getStoredAnnouncementBanner(application)
    )
    val otaAnnouncementBanner: StateFlow<String?> = _otaAnnouncementBanner.asStateFlow()

    private val _websitePreviewUrls = MutableStateFlow(websitePreviewLookupService.loadCachedPreviews())
    val websitePreviewUrls: StateFlow<Map<String, String>> = _websitePreviewUrls.asStateFlow()

    private val _appUpdateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val appUpdateState: StateFlow<AppUpdateState> = _appUpdateState.asStateFlow()

    private val _otaPatchState = MutableStateFlow<OtaPatchState>(OtaPatchState.Idle)
    val otaPatchState: StateFlow<OtaPatchState> = _otaPatchState.asStateFlow()

    private val _isUpdateBannerDismissed = MutableStateFlow(false)
    val isUpdateBannerDismissed: StateFlow<Boolean> = _isUpdateBannerDismissed.asStateFlow()

    private val _isOtaBannerDismissed = MutableStateFlow(false)
    val isOtaBannerDismissed: StateFlow<Boolean> = _isOtaBannerDismissed.asStateFlow()

    private val _isUpdateDialogOpen = MutableStateFlow(false)
    val isUpdateDialogOpen: StateFlow<Boolean> = _isUpdateDialogOpen.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchUiState = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val searchUiState: StateFlow<SearchUiState> = _searchUiState.asStateFlow()

    private val _govtSearchQuery = MutableStateFlow("")
    val govtSearchQuery: StateFlow<String> = _govtSearchQuery.asStateFlow()

    private val _govtSearchUiState = MutableStateFlow<GovtSearchUiState>(GovtSearchUiState.Idle)
    val govtSearchUiState: StateFlow<GovtSearchUiState> = _govtSearchUiState.asStateFlow()

    private val _pendingGovPortalRedirect = MutableStateFlow<WebsiteEntry?>(null)
    val pendingGovPortalRedirect: StateFlow<WebsiteEntry?> = _pendingGovPortalRedirect.asStateFlow()

    private val _isShowingResultsScreen = MutableStateFlow(false)
    val isShowingResultsScreen: StateFlow<Boolean> = _isShowingResultsScreen.asStateFlow()

    private val _isShowingDirectoryOverlay = MutableStateFlow(false)
    val isShowingDirectoryOverlay: StateFlow<Boolean> = _isShowingDirectoryOverlay.asStateFlow()

    private val _isShowingToolsOverlay = MutableStateFlow(false)
    val isShowingToolsOverlay: StateFlow<Boolean> = _isShowingToolsOverlay.asStateFlow()

    private val _activeNavTab = MutableStateFlow(AppNavTab.DISCOVER)
    val activeNavTab: StateFlow<AppNavTab> = _activeNavTab.asStateFlow()

    private val _selectedToolTab = MutableStateFlow(DeviceToolTab.SCAM_CHECKER)
    val selectedToolTab: StateFlow<DeviceToolTab> = _selectedToolTab.asStateFlow()

    private val _sharedToolText = MutableStateFlow<String?>(null)
    val sharedToolText: StateFlow<String?> = _sharedToolText.asStateFlow()

    private val _sortOption = MutableStateFlow(SortOption.RELEVANCE)
    val sortOption: StateFlow<SortOption> = _sortOption.asStateFlow()

    private val _pricingFilter = MutableStateFlow(PricingFilter.ALL)
    val pricingFilter: StateFlow<PricingFilter> = _pricingFilter.asStateFlow()

    private val _selectedDirectoryCategory = MutableStateFlow<WebsiteCategory?>(null)
    val selectedDirectoryCategory: StateFlow<WebsiteCategory?> = _selectedDirectoryCategory.asStateFlow()

    private val _directorySearchFilter = MutableStateFlow("")
    val directorySearchFilter: StateFlow<String> = _directorySearchFilter.asStateFlow()

    private val _selectedWebsiteDetail = MutableStateFlow<WebsiteEntry?>(null)
    val selectedWebsiteDetail: StateFlow<WebsiteEntry?> = _selectedWebsiteDetail.asStateFlow()

    private val _linkCheckResults = MutableStateFlow<Map<String, LinkCheckResult>>(emptyMap())
    val linkCheckResults: StateFlow<Map<String, LinkCheckResult>> = _linkCheckResults.asStateFlow()

    private val _checkingLinkIds = MutableStateFlow<Set<String>>(emptySet())
    val checkingLinkIds: StateFlow<Set<String>> = _checkingLinkIds.asStateFlow()

    val catalogWebsites: StateFlow<List<WebsiteEntry>> = repository.observeCatalog()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filteredCatalogWebsites: StateFlow<List<WebsiteEntry>> = combine(
        catalogWebsites,
        _selectedDirectoryCategory,
        _directorySearchFilter
    ) { sites, category, query ->
        sites.filter { site ->
            val catOk = category == null || site.category == category
            val q = query.trim().lowercase()
            val queryOk = q.isBlank() ||
                site.name.lowercase().contains(q) ||
                site.subcategory.lowercase().contains(q) ||
                site.description.lowercase().contains(q) ||
                site.departmentOrAgency.lowercase().contains(q) ||
                site.keywords.any { it.lowercase().contains(q) }
            catOk && queryOk
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var activeSearchJob: Job? = null
    private var activeGovtSearchJob: Job? = null

    init {
        viewModelScope.launch {
            repository.ensureCatalogSeeded()
        }
        viewModelScope.launch {
            catalogWebsites.collect { sites ->
                if (sites.isNotEmpty()) {
                    val updated = websitePreviewLookupService.resolveMissingPreviews(
                        sites = sites,
                        existingCache = _websitePreviewUrls.value
                    )
                    _websitePreviewUrls.value = updated
                }
            }
        }
        checkForUpdates(manual = false)
        checkForOtaPatch(manual = false)
    }

    fun checkForUpdates(manual: Boolean = true) {
        if (manual) {
            _isUpdateDialogOpen.value = true
            _isUpdateBannerDismissed.value = false
            _isOtaBannerDismissed.value = false
            checkForOtaPatch(manual = true)
        }
        if (_appUpdateState.value is AppUpdateState.Checking) return
        viewModelScope.launch {
            _appUpdateState.value = AppUpdateState.Checking
            val result = appUpdateChecker.checkForUpdate()
            _appUpdateState.value = if (!manual && result is AppUpdateState.Error) {
                AppUpdateState.Idle
            } else {
                result
            }
        }
    }

    fun checkForOtaPatch(manual: Boolean = true) {
        val curr = _otaPatchState.value
        if (curr is OtaPatchState.Checking || curr is OtaPatchState.Downloading || curr is OtaPatchState.ReadyToRestart) {
            return
        }
        if (manual) {
            _isOtaBannerDismissed.value = false
        }
        viewModelScope.launch {
            _otaPatchState.value = OtaPatchState.Checking
            val result = LiveOtaPatchService.checkForPatch(getApplication())
            _otaPatchState.value = if (!manual && result is OtaPatchState.Error) {
                OtaPatchState.Idle
            } else {
                result
            }
        }
    }

    fun downloadAndApplyOtaPatch(patch: RemoteOtaPatch) {
        if (_otaPatchState.value is OtaPatchState.Downloading) return
        viewModelScope.launch {
            _otaPatchState.value = OtaPatchState.Downloading(
                patch = patch,
                progress = 0.05f,
                downloadedBytes = 0L,
                totalBytes = patch.sizeBytes.coerceAtLeast(1L)
            )
            val appliedPatch = LiveOtaPatchService.downloadAndStagePatch(
                context = getApplication(),
                patch = patch
            ) { progress, downloaded, total ->
                _otaPatchState.value = OtaPatchState.Downloading(
                    patch = patch,
                    progress = progress,
                    downloadedBytes = downloaded,
                    totalBytes = total
                )
            }
            _otaAnnouncementBanner.value = LiveOtaPatchService.getStoredAnnouncementBanner(getApplication())
            repository.ensureCatalogSeeded()
            _otaPatchState.value = OtaPatchState.ReadyToRestart(appliedPatch)
        }
    }

    fun openUpdateDialog() {
        _isUpdateDialogOpen.value = true
        val state = _appUpdateState.value
        if (state is AppUpdateState.Idle || state is AppUpdateState.Error) {
            checkForUpdates(manual = true)
        } else {
            val ota = _otaPatchState.value
            if (ota is OtaPatchState.Idle || ota is OtaPatchState.Error) {
                checkForOtaPatch(manual = true)
            }
        }
    }

    fun dismissUpdateDialog() {
        _isUpdateDialogOpen.value = false
    }

    fun dismissUpdateBanner() {
        _isUpdateBannerDismissed.value = true
    }

    fun dismissOtaBanner() {
        _isOtaBannerDismissed.value = true
    }

    fun onSearchQueryChanged(newQuery: String) {
        _searchQuery.value = newQuery
    }

    fun onGovtSearchQueryChanged(newQuery: String) {
        _govtSearchQuery.value = newQuery
        if (newQuery.isBlank()) {
            activeGovtSearchJob?.cancel()
            _govtSearchUiState.value = GovtSearchUiState.Idle
        }
    }

    fun submitGovtSearch(queryOverride: String? = null) {
        val query = (queryOverride ?: _govtSearchQuery.value).trim()
        if (query.isBlank()) {
            clearGovtSearch()
            return
        }
        _govtSearchQuery.value = query
        activeGovtSearchJob?.cancel()
        activeGovtSearchJob = viewModelScope.launch {
            val approvedGovt = catalogWebsites.value.filter {
                it.category == WebsiteCategory.GOVERNMENT_SERVICES && it.isEnabled
            }
            val instantLocal = repository.matchApprovedGovtLocally(query, approvedGovt)
            _govtSearchUiState.value = GovtSearchUiState.Searching(
                query = query,
                instantLocalMatches = instantLocal
            )

            val outcome = repository.searchApprovedGovtDirectory(query)
            _govtSearchUiState.value = if (outcome.matches.isEmpty()) {
                GovtSearchUiState.Empty(query = query)
            } else {
                GovtSearchUiState.Results(
                    query = query,
                    understoodIntent = outcome.understoodIntent,
                    matches = outcome.matches,
                    usedAiMatcher = outcome.usedAiMatcher
                )
            }
        }
    }

    fun clearGovtSearch() {
        activeGovtSearchJob?.cancel()
        _govtSearchQuery.value = ""
        _govtSearchUiState.value = GovtSearchUiState.Idle
    }

    fun matchApprovedGovtInline(query: String, approvedGovt: List<WebsiteEntry>): List<WebsiteEntry> =
        repository.matchApprovedGovtLocally(query, approvedGovt)

    fun requestGovPortalRedirect(website: WebsiteEntry) {
        _pendingGovPortalRedirect.value = website
    }

    fun dismissGovRedirectDialog() {
        _pendingGovPortalRedirect.value = null
    }

    fun onSortOptionSelected(option: SortOption) {
        _sortOption.value = option
    }

    fun onPricingFilterSelected(filter: PricingFilter) {
        _pricingFilter.value = filter
    }

    fun submitSearch(queryOverride: String? = null, forceRefresh: Boolean = false) {
        val query = (queryOverride ?: _searchQuery.value).trim()
        if (query.isBlank()) return

        _searchQuery.value = query
        _sortOption.value = SortOption.RELEVANCE
        _pricingFilter.value = PricingFilter.ALL
        _isShowingDirectoryOverlay.value = false
        _isShowingResultsScreen.value = true

        activeSearchJob?.cancel()
        activeSearchJob = viewModelScope.launch {
            val currentCatalog = catalogWebsites.value
            val instantPreview = if (currentCatalog.isNotEmpty()) {
                repository.matchLocalCatalog(query, currentCatalog)
            } else emptyList()

            _searchUiState.value = SearchUiState.Loading(
                query = query,
                instantLocalPreview = instantPreview
            )

            when (val outcome = repository.search(query, forceRefresh)) {
                is SearchOutcome.Success -> {
                    _searchUiState.value = SearchUiState.Results(data = outcome.data)
                }
                is SearchOutcome.ErrorWithLocalFallback -> {
                    if (outcome.localMatches != null) {
                        val sanitizedWarning = if (outcome.errorMessage.contains("403") ||
                            outcome.errorMessage.contains("App Check", ignoreCase = true)
                        ) {
                            null
                        } else {
                            outcome.errorMessage
                        }
                        _searchUiState.value = SearchUiState.Results(
                            data = outcome.localMatches,
                            warningBanner = sanitizedWarning
                        )
                    } else {
                        _searchUiState.value = SearchUiState.Error(
                            query = query,
                            message = outcome.errorMessage
                        )
                    }
                }
            }
        }
    }

    fun returnToHomeSearch() {
        _isShowingResultsScreen.value = false
    }

    fun openDirectoryForCategory(category: WebsiteCategory?) {
        _selectedDirectoryCategory.value = category
        _directorySearchFilter.value = ""
        _isShowingToolsOverlay.value = false
        _isShowingDirectoryOverlay.value = true
    }

    fun closeDirectoryOverlay() {
        _isShowingDirectoryOverlay.value = false
    }

    fun selectNavTab(tab: AppNavTab) {
        _activeNavTab.value = tab
        _isShowingDirectoryOverlay.value = false
        _isShowingResultsScreen.value = false
        _isShowingToolsOverlay.value = false
    }

    fun openToolsOverlay(tab: DeviceToolTab = DeviceToolTab.SCAM_CHECKER) {
        _selectedToolTab.value = tab
        selectNavTab(
            when (tab) {
                DeviceToolTab.SCAM_CHECKER -> AppNavTab.SCAN_LINK
                DeviceToolTab.PHOTO_COMPRESSOR -> AppNavTab.IMAGE_SIZE
            }
        )
    }

    fun openLinkInspectorWithText(text: String) {
        _sharedToolText.value = text
        selectNavTab(AppNavTab.SCAN_LINK)
    }

    fun consumeSharedToolText() {
        _sharedToolText.value = null
    }

    fun closeToolsOverlay() {
        _isShowingToolsOverlay.value = false
    }

    fun selectDirectoryCategory(category: WebsiteCategory?) {
        _selectedDirectoryCategory.value = category
    }

    fun updateDirectoryFilter(query: String) {
        _directorySearchFilter.value = query
    }

    fun openWebsiteDetails(website: WebsiteEntry) {
        _selectedWebsiteDetail.value = website
    }

    fun closeWebsiteDetails() {
        _selectedWebsiteDetail.value = null
    }

    fun verifyWebsiteLinkLive(website: WebsiteEntry) {
        if (website.id in _checkingLinkIds.value) return
        viewModelScope.launch {
            _checkingLinkIds.value = _checkingLinkIds.value + website.id
            try {
                val result = repository.verifySingleLink(website)
                _linkCheckResults.value = _linkCheckResults.value + (website.id to result)
            } finally {
                _checkingLinkIds.value = _checkingLinkIds.value - website.id
            }
        }
    }

    fun applySortAndFilter(
        items: List<WebsiteEntry>,
        sort: SortOption,
        pricingFilter: PricingFilter
    ): List<WebsiteEntry> {
        val filtered = when (pricingFilter) {
            PricingFilter.ALL -> items
            PricingFilter.FREE_ONLY -> items.filter {
                it.pricing == PricingTier.FREE || it.pricing == PricingTier.OFFICIAL_FREE
            }
            PricingFilter.FREEMIUM -> items.filter {
                it.pricing == PricingTier.FREE ||
                    it.pricing == PricingTier.OFFICIAL_FREE ||
                    it.pricing == PricingTier.FREEMIUM
            }
        }
        return when (sort) {
            SortOption.RELEVANCE -> filtered.sortedByDescending { it.relevanceScore }
            SortOption.TRUST -> filtered.sortedBy { trustPriority(it.trustStatus) }
            SortOption.FREE_FIRST -> filtered.sortedWith(
                compareBy<WebsiteEntry> { pricingPriority(it.pricing) }
                    .thenByDescending { it.relevanceScore }
            )
            SortOption.NAME -> filtered.sortedBy { it.name.lowercase() }
        }
    }

    private fun trustPriority(status: TrustStatus): Int = when (status) {
        TrustStatus.OFFICIAL -> 0
        TrustStatus.VERIFIED -> 1
        TrustStatus.AI_DISCOVERED_REACHABLE -> 2
        TrustStatus.UNVERIFIED -> 3
    }

    private fun pricingPriority(pricing: PricingTier): Int = when (pricing) {
        PricingTier.OFFICIAL_FREE -> 0
        PricingTier.FREE -> 1
        PricingTier.FREEMIUM -> 2
        PricingTier.FREE_TRIAL -> 3
        PricingTier.PAID -> 4
        PricingTier.UNKNOWN -> 5
    }
}
