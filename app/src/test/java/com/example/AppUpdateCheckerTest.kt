package com.example

import com.example.data.network.AppUpdateChecker
import com.example.data.network.LiveOtaPatchService
import com.example.model.PricingTier
import com.example.model.TrustStatus
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun `normalizeVersion strips v prefix and prerelease suffixes`() {
        assertEquals("1.0.4", AppUpdateChecker.normalizeVersion("v1.0.4"))
        assertEquals("2.1.0", AppUpdateChecker.normalizeVersion(" V2.1.0-beta1 "))
        assertEquals("1.0.12", AppUpdateChecker.normalizeVersion("1.0.12+build5"))
    }

    @Test
    fun `isNewerVersion compares semantic version segments accurately`() {
        assertTrue(AppUpdateChecker.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("v1.0.10", "1.0.2"))
        assertTrue(AppUpdateChecker.isNewerVersion("1.1.0", "1.0.9"))
        assertTrue(AppUpdateChecker.isNewerVersion("V2.0.0", "1.9.9"))
        assertTrue(AppUpdateChecker.isNewerVersion("v1.2", "1.0.9"))

        assertFalse(AppUpdateChecker.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.0.2", "1.0.3"))
        assertFalse(AppUpdateChecker.isNewerVersion("v0.9.9", "1.0.0"))
    }

    @Test
    fun `mergeWebsites preserves defaults and applies OTA additions`() {
        val baseSite = WebsiteEntry(
            id = "base_1",
            name = "Base Site",
            officialUrl = "https://example.org",
            domain = "example.org",
            category = WebsiteCategory.EDUCATION,
            subcategory = "Learning",
            description = "Base",
            features = listOf("Free"),
            pricing = PricingTier.FREE,
            pricingNote = "Free",
            languages = listOf("English"),
            trustStatus = TrustStatus.VERIFIED,
            lastVerifiedDate = "2026-12-12",
            keywords = listOf("study")
        )
        val extraSite = baseSite.copy(id = "ota_new", name = "New OTA Portal")
        val merged = LiveOtaPatchService.mergeWebsites(listOf(baseSite), listOf(extraSite))
        assertEquals(2, merged.size)
        assertEquals("New OTA Portal", merged.last().name)
    }

    @Test
    fun `isRemotePatchNewer ignores empty v1 baseline and detects bumped version or changed dynamic content`() {
        val emptyV1 = com.example.data.network.RemoteOtaPatch(
            patchVersion = 1,
            patchTitle = "Baseline",
            releaseNotes = "",
            announcementBanner = "",
            sourceUrl = "",
            rawJson = "{}",
            contentHash = "hash_empty_v1",
            sizeBytes = 2L,
            extraWebsites = emptyList()
        )
        assertFalse(emptyV1.hasDynamicContent)
        assertFalse(LiveOtaPatchService.isRemotePatchNewer(emptyV1, stored = null))

        val dynamicV1 = emptyV1.copy(
            announcementBanner = "Hotfix notice!",
            contentHash = "hash_dynamic_v1"
        )
        assertTrue(dynamicV1.hasDynamicContent)
        assertTrue(LiveOtaPatchService.isRemotePatchNewer(dynamicV1, stored = null))
        assertFalse(LiveOtaPatchService.isRemotePatchNewer(dynamicV1, stored = dynamicV1))

        val bumpedV2 = emptyV1.copy(patchVersion = 2, contentHash = "hash_v2")
        assertTrue(LiveOtaPatchService.isRemotePatchNewer(bumpedV2, stored = dynamicV1))
    }

    @Test
    fun `navigation tabs include Discover, Cast Sens, Scan Link, and Image Size cleanly`() {
        val labels = com.example.ui.screens.AppNavTab.entries.map { it.label }
        assertEquals(listOf("Discover", "Cast Sens", "Scan Link", "Image Size"), labels)
        assertFalse(com.example.data.local.CatalogSeedData.popularTasks.contains("Scan SMS or Web Link"))
        assertFalse(com.example.data.local.CatalogSeedData.popularTasks.contains("Resize Photo & PDF to KB"))
    }
}
