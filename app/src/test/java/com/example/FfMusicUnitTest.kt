package com.example

import com.example.ffmusic.FfAudioMatcher
import com.example.ffmusic.FfDetectionEvent
import com.example.ffmusic.FfDetectionLogic
import com.example.ffmusic.FfDetectionStateMachine
import com.example.ffmusic.FfMusicCatalog
import com.example.ffmusic.FfMusicCategory
import com.example.ffmusic.FfTrackOverride
import com.example.ffmusic.FfTrackSourceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FfMusicUnitTest {

    @Test
    fun catalog_hasExactly50UniqueTracksAcross5CategoriesOf10() {
        val tracks = FfMusicCatalog.candidateTracks
        assertEquals(50, tracks.size)
        assertEquals(50, tracks.map { it.id }.toSet().size)
        assertEquals((1..50).toList(), tracks.map { it.number })
        assertTrue(tracks.all { it.title.isNotBlank() })

        FfMusicCategory.entries.forEach { category ->
            assertEquals(
                "Category ${category.code} must have 10 tracks",
                10,
                tracks.count { it.category == category }
            )
        }
        // Unlinked candidate tracks report pending verification, never fabricated streams
        assertTrue(tracks.all { !it.isPlayable && it.sourceStatus == FfTrackSourceStatus.PENDING_VERIFICATION })
    }

    @Test
    fun catalog_resolveLibraryAppliesOverridesWithoutMutatingCandidateOrder() {
        val overrides = mapOf(
            "ff_01" to FfTrackOverride(
                licensedStreamUrl = "https://cdn.example-licensed.com/ff01.mp3",
                isVerified = true
            ),
            "ff_31" to FfTrackOverride(
                localAudioUri = "content://com.android.providers.media.documents/document/audio%3A123",
                artist = "Mashuq Haque",
                isVerified = true
            )
        )
        val resolved = FfMusicCatalog.resolveLibrary(overrides)
        assertEquals(50, resolved.size)
        assertEquals(FfTrackSourceStatus.LICENSED_STREAM_READY, resolved.first { it.id == "ff_01" }.sourceStatus)
        assertTrue(resolved.first { it.id == "ff_01" }.isPlayable)
        assertEquals(FfTrackSourceStatus.LOCAL_AUDIO_LINKED, resolved.first { it.id == "ff_31" }.sourceStatus)
        assertTrue(resolved.first { it.id == "ff_31" }.isPlayable)
        assertFalse(resolved.first { it.id == "ff_02" }.isPlayable)
    }

    @Test
    fun detectionLogic_recognizesAllSupportedFreeFirePackages() {
        assertTrue(FfDetectionLogic.isFreeFirePackage("com.dts.freefireth"))
        assertTrue(FfDetectionLogic.isFreeFirePackage("com.dts.freefiremax"))
        assertTrue(FfDetectionLogic.isFreeFirePackage("com.dts.freefireadv"))
        assertFalse(FfDetectionLogic.isFreeFirePackage("com.android.chrome"))
        assertFalse(FfDetectionLogic.isFreeFirePackage(null))
    }

    @Test
    fun detectionStateMachine_handlesOpenTransientCloseReopenAndDisable() {
        val sm = FfDetectionStateMachine(closeGraceMs = 3_500L)

        // 1. FF opens -> show notification once
        assertEquals(
            FfDetectionEvent.ShowDetectedNotification("com.dts.freefiremax"),
            sm.onForegroundPackage(true, "com.dts.freefiremax", 1_000L)
        )
        assertTrue(sm.isCurrentlyInFreeFire)

        // 2. Repeated foreground polling -> NoOp
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.dts.freefiremax", 2_800L)
        )

        // 3. Transient system UI & own package -> ignored
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.android.systemui", 4_000L)
        )
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.aistudio.naxoraweb.znkmtp", 8_000L)
        )
        assertTrue(sm.isCurrentlyInFreeFire)

        // 4. Brief exit inside grace window -> NoOp, then return cancels exit
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.google.android.apps.nexuslauncher", 10_000L)
        )
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.google.android.apps.nexuslauncher", 12_000L)
        )
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.dts.freefiremax", 12_500L)
        )
        assertTrue(sm.isCurrentlyInFreeFire)

        // 5. Real exit past grace window -> StopSessionAndPause
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.android.chrome", 20_000L)
        )
        assertEquals(
            FfDetectionEvent.StopSessionAndPause,
            sm.onForegroundPackage(true, "com.android.chrome", 23_600L)
        )
        assertFalse(sm.isCurrentlyInFreeFire)

        // 6. Reopening FF -> notify again
        assertEquals(
            FfDetectionEvent.ShowDetectedNotification("com.dts.freefireth"),
            sm.onForegroundPackage(true, "com.dts.freefireth", 30_000L)
        )

        // 7. Disabling FF Mode while active -> StopSessionAndPause, then NoOp
        assertEquals(
            FfDetectionEvent.StopSessionAndPause,
            sm.onForegroundPackage(false, "com.dts.freefireth", 31_000L)
        )
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(false, "com.dts.freefireth", 35_000L)
        )
    }

    @Test
    fun audioMatcher_enforcesHttpsAndBlocksYoutubeExtractionUrls() {
        assertTrue(FfAudioMatcher.isAllowedStreamUrl("https://cdn.my-authorized-audio.com/track.mp3"))
        assertTrue(FfAudioMatcher.isAllowedStreamUrl("https://stream.example.org/hls/master.m3u8"))

        assertFalse(FfAudioMatcher.isAllowedStreamUrl("http://cdn.example.com/track.mp3"))
        assertFalse(FfAudioMatcher.isAllowedStreamUrl("webyt://videoId123"))
        assertFalse(FfAudioMatcher.isAllowedStreamUrl("https://www.youtube.com/watch?v=abc"))
        assertFalse(FfAudioMatcher.isAllowedStreamUrl("https://youtu.be/abc"))
        assertFalse(FfAudioMatcher.isAllowedStreamUrl("https://rr1---sn.googlevideo.com/videoplayback"))
        assertFalse(FfAudioMatcher.isAllowedStreamUrl("https://music.youtube.com/watch?v=abc"))
        assertFalse(FfAudioMatcher.isAllowedStreamUrl("   "))
    }

    @Test
    fun audioMatcher_matchesLocalFilenamesToCandidateTracks() {
        val tracks = FfMusicCatalog.candidateTracks
        assertEquals("ff_01", FfAudioMatcher.findBestMatchingTrackId("NO BATIDAO - ZXKAI.mp3", tracks))
        assertEquals("ff_03", FfAudioMatcher.findBestMatchingTrackId("03_passo_bem_solto.m4a", tracks))
        assertEquals("ff_31", FfAudioMatcher.findBestMatchingTrackId("FREE FIRE PHONK Mashuq.mp3", tracks))
        assertEquals("ff_41", FfAudioMatcher.findBestMatchingTrackId("Mortals Funk Remix.wav", tracks))
        assertNull(FfAudioMatcher.findBestMatchingTrackId("random_voice_note_2026.m4a", tracks))
    }

    @Test
    fun audioMatcher_parsesAuthorizedManifestAndRoundTripsOverrides() {
        val json = """
            {
              "tracks": [
                {
                  "id": "ff_01",
                  "title": "NO BATIDÃO",
                  "artist": "ZXKAI, slxughter",
                  "streamUrl": "https://cdn.licensed.example/no-batidao.mp3",
                  "artworkUrl": "https://cdn.licensed.example/no-batidao.jpg",
                  "verified": true
                },
                {
                  "id": "ff_02",
                  "title": "MONTAGEM TOMADA",
                  "streamUrl": "https://www.youtube.com/watch?v=blocked123",
                  "verified": false
                },
                {
                  "title": "PASSO BEM SOLTO",
                  "streamUrl": "https://cdn.licensed.example/passo.mp3",
                  "verified": true
                }
              ]
            }
        """.trimIndent()

        val parsed = FfAudioMatcher.parseAuthorizedManifestJson(json, FfMusicCatalog.candidateTracks)
        assertEquals(3, parsed.size)
        assertEquals("https://cdn.licensed.example/no-batidao.mp3", parsed["ff_01"]?.licensedStreamUrl)
        assertNull("YouTube URL must be stripped", parsed["ff_02"]?.licensedStreamUrl)
        assertNotNull(parsed["ff_03"]?.licensedStreamUrl)

        val serialized = FfAudioMatcher.serializeOverrides(parsed)
        val restored = FfAudioMatcher.deserializeOverrides(serialized)
        assertEquals(parsed, restored)
    }

    @Test
    fun databaseEntity_roundTripsDomainTrackLosslessly() {
        val original = com.example.ffmusic.FfMusicCatalog.candidateTracks.first().copy(
            albumArtworkUrl = "https://cdn.example/art.jpg",
            licensedStreamUrl = "https://cdn.example/track.mp3",
            durationMillis = 148_000L,
            sourceLabel = "Audius"
        )
        val entity = com.example.ffmusic.FfTrackEntity.fromDomain(original)
        val back = entity.toDomain()
        assertEquals(original, back)
        assertEquals("Audius", back.sourceLabel)
        assertTrue(back.isPlayable)
    }

    @Test
    fun onlineResolver_scoresPhonkSlowedAndGamingMatchesAccurately() {
        val exactBatidao = com.example.ffmusic.FfOnlineMusicResolver.scoreCandidate(
            targetTitle = "NO BATIDÃO",
            targetArtist = "ZXKAI, slxughter",
            candidateTitle = "NO BATIDAO",
            candidateArtist = "ZXKAI",
            durationMs = 135_000L
        )
        val unrelated = com.example.ffmusic.FfOnlineMusicResolver.scoreCandidate(
            targetTitle = "NO BATIDÃO",
            targetArtist = "ZXKAI, slxughter",
            candidateTitle = "Happy Birthday Piano",
            candidateArtist = "Kids Band",
            durationMs = 120_000L
        )
        val ringtone = com.example.ffmusic.FfOnlineMusicResolver.scoreCandidate(
            targetTitle = "PASSO BEM SOLTO",
            targetArtist = "ATLXS",
            candidateTitle = "Passo Bem Solto Ringtone",
            candidateArtist = "ATLXS",
            durationMs = 20_000L
        )
        val slowedHit = com.example.ffmusic.FfOnlineMusicResolver.scoreCandidate(
            targetTitle = "AVANGARD – Slowed",
            targetArtist = "",
            candidateTitle = "AVANGARD (Slowed)",
            candidateArtist = "LONOWN",
            durationMs = 180_000L
        )
        val nonSlowedHit = com.example.ffmusic.FfOnlineMusicResolver.scoreCandidate(
            targetTitle = "AVANGARD – Slowed",
            targetArtist = "",
            candidateTitle = "AVANGARD",
            candidateArtist = "LONOWN",
            durationMs = 150_000L
        )

        assertTrue("Expected high score for exact accented phonk match, got $exactBatidao", exactBatidao >= 80)
        assertTrue("Unrelated track must score negative, got $unrelated", unrelated < 0)
        assertTrue("Short ringtone must score negative, got $ringtone", ringtone < 0)
        assertTrue("Slowed candidate should outrank non-slowed ($slowedHit vs $nonSlowedHit)", slowedHit > nonSlowedHit)
    }

    @Test
    fun foregroundTracker_preservesFreeFireAcrossOemGameToolsAndSilentGameplay() {
        val tracker = com.example.ffmusic.FfForegroundTracker("com.aistudio.naxoraweb.znkmtp")
        val sm = com.example.ffmusic.FfDetectionStateMachine(closeGraceMs = 8_000L)

        // 1. Free Fire launches
        tracker.onResumed("com.dts.freefiremax", 1_000L)
        assertEquals(
            FfDetectionEvent.ShowDetectedNotification("com.dts.freefiremax"),
            sm.onForegroundPackage(true, tracker.resolveActivePackage(), 1_200L)
        )

        // 2. Game Turbo / Keyboard / SystemUI / Play Billing pop over Free Fire -> IGNORED!
        tracker.onResumed("com.oplus.games", 5_000L)
        tracker.onResumed("com.coloros.gamespace", 6_000L)
        tracker.onResumed("com.google.android.inputmethod.latin", 7_000L)
        tracker.onResumed("com.miui.securitycenter", 8_000L)
        tracker.onResumed("com.android.vending", 9_000L)
        assertEquals("com.dts.freefiremax", tracker.resolveActivePackage())
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, tracker.resolveActivePackage(), 60_000L)
        )
        assertTrue(sm.isCurrentlyInFreeFire)

        // 3. Free Fire actually stops -> enters 8s grace window, then exits cleanly
        tracker.onStopped("com.dts.freefiremax", 70_000L)
        assertEquals(
            com.example.ffmusic.FfForegroundTracker.STOPPED_SENTINEL,
            tracker.resolveActivePackage()
        )
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, tracker.resolveActivePackage(), 70_500L)
        )
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, tracker.resolveActivePackage(), 75_000L)
        )
        assertEquals(
            FfDetectionEvent.StopSessionAndPause,
            sm.onForegroundPackage(true, tracker.resolveActivePackage(), 79_000L)
        )
        assertFalse(sm.isCurrentlyInFreeFire)
    }

    @Test
    fun detectionStateMachine_ignoresGameSpaceAndStopsOnRealAppSwitch() {
        val sm = FfDetectionStateMachine(closeGraceMs = 8_000L)
        assertEquals(
            FfDetectionEvent.ShowDetectedNotification("com.dts.freefireth"),
            sm.onForegroundPackage(true, "com.dts.freefireth", 1_000L)
        )
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.samsung.android.game.gametools", 20_000L)
        )
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.vivo.gamecube", 25_000L)
        )
        assertTrue(sm.isCurrentlyInFreeFire)

        // User switches to WhatsApp -> stops cleanly after 8s grace
        assertEquals(
            FfDetectionEvent.NoOp,
            sm.onForegroundPackage(true, "com.whatsapp", 30_000L)
        )
        assertEquals(
            FfDetectionEvent.StopSessionAndPause,
            sm.onForegroundPackage(true, "com.whatsapp", 38_500L)
        )
        assertFalse(sm.isCurrentlyInFreeFire)
    }

    @Test
    fun onlineResolver_rankSearchResultsFiltersDeduplicatesAndRanksExactMatch() {
        val candidates = listOf(
            com.example.ffmusic.FfOnlineCandidate(
                title = "Murder In My Mind",
                artist = "Kordhell",
                streamUrl = "http://insecure.example/track.mp3",
                artworkUrl = null,
                durationMs = 150_000L,
                sourceLabel = "Audius"
            ),
            com.example.ffmusic.FfOnlineCandidate(
                title = "Murder In My Mind",
                artist = "Kordhell",
                streamUrl = "https://www.youtube.com/watch?v=blocked",
                artworkUrl = null,
                durationMs = 150_000L,
                sourceLabel = "Web"
            ),
            com.example.ffmusic.FfOnlineCandidate(
                title = "Murder In My Mind (Remix Edit)",
                artist = "DJ Test",
                streamUrl = "https://cdn.example/remix.mp3",
                artworkUrl = null,
                durationMs = 180_000L,
                sourceLabel = "Saavn"
            ),
            com.example.ffmusic.FfOnlineCandidate(
                title = "Murder In My Mind",
                artist = "Kordhell",
                streamUrl = "https://cdn.example/exact.mp3",
                artworkUrl = "https://cdn.example/art.jpg",
                durationMs = 145_000L,
                sourceLabel = "Audius"
            ),
            com.example.ffmusic.FfOnlineCandidate(
                title = "Murder In My Mind",
                artist = "Kordhell",
                streamUrl = "https://cdn.example/dup.mp3",
                artworkUrl = null,
                durationMs = 145_000L,
                sourceLabel = "Archive"
            ),
            com.example.ffmusic.FfOnlineCandidate(
                title = "Random Track 3",
                artist = "Other",
                streamUrl = "https://cdn.example/other.mp3",
                artworkUrl = null,
                durationMs = 120_000L,
                sourceLabel = "Archive"
            )
        )

        val ranked = com.example.ffmusic.FfOnlineMusicResolver.rankSearchResults(
            query = "murder in my mind",
            candidates = candidates,
            limit = 2
        )

        assertEquals(2, ranked.size)
        assertEquals("https://cdn.example/exact.mp3", ranked[0].streamUrl)
        assertEquals("https://cdn.example/remix.mp3", ranked[1].streamUrl)
    }

    @Test
    fun onlineResolver_buildCustomTrackIdIsDeterministicAndPrefixed() {
        val a = com.example.ffmusic.FfOnlineCandidate(
            title = "NO BATIDÃO",
            artist = "ZXKAI",
            streamUrl = "https://cdn.example/a.mp3",
            artworkUrl = null,
            durationMs = 140_000L,
            sourceLabel = "Audius"
        )
        val b = a.copy(title = "no batidao", streamUrl = "https://cdn.example/b.mp3")
        val idA = com.example.ffmusic.FfOnlineMusicResolver.buildCustomTrackId(a)
        val idB = com.example.ffmusic.FfOnlineMusicResolver.buildCustomTrackId(b)

        assertTrue("Custom track ID must start with ff_custom_, got $idA", idA.startsWith("ff_custom_"))
        assertEquals(idA, idB)
    }

    @Test
    fun sensitivityCalculator_gradesSwipesAndCalibratesHardwarePlusThumbSpeed() {
        val metrics120Hz = com.example.ffmusic.FfHardwareMetrics(
            refreshRateHz = 120f,
            densityDpi = 440,
            xdpi = 440f,
            ydpi = 440f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.6f,
            smallestWidthDp = 392,
            totalRamGb = 8f,
            availRamGb = 4f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = com.example.ffmusic.FfHardwareTier.PRO_120HZ
        )
        // ~20mm upward swipe at ~13 deg tilt in 135ms (~152 mm/s) -> HEADSHOT_LOCK
        val pxPerMm = 440f / 25.4f
        val idealSwipe = com.example.ffmusic.FfSwipeSample(
            dxPx = 4.6f * pxPerMm,
            dyPx = -19.5f * pxPerMm,
            durationMs = 135L
        )
        val slowSwipe = com.example.ffmusic.FfSwipeSample(
            dxPx = 1.0f * pxPerMm,
            dyPx = -18.0f * pxPerMm,
            durationMs = 340L
        )
        val shortSwipe = com.example.ffmusic.FfSwipeSample(
            dxPx = 0f,
            dyPx = -6.0f * pxPerMm,
            durationMs = 90L
        )
        val wideSwipe = com.example.ffmusic.FfSwipeSample(
            dxPx = 18.0f * pxPerMm,
            dyPx = -14.0f * pxPerMm,
            durationMs = 130L
        )

        assertEquals(
            com.example.ffmusic.FfSwipeVerdict.HEADSHOT_LOCK,
            com.example.ffmusic.FfSensitivityCalculator.evaluateSingleSwipe(idealSwipe, metrics120Hz, 19.5f).verdict
        )
        assertEquals(
            com.example.ffmusic.FfSwipeVerdict.TOO_SLOW,
            com.example.ffmusic.FfSensitivityCalculator.evaluateSingleSwipe(slowSwipe, metrics120Hz, 19.5f).verdict
        )
        assertEquals(
            com.example.ffmusic.FfSwipeVerdict.UNDERSHOOT_CHEST,
            com.example.ffmusic.FfSensitivityCalculator.evaluateSingleSwipe(shortSwipe, metrics120Hz, 19.5f).verdict
        )
        assertEquals(
            com.example.ffmusic.FfSwipeVerdict.TOO_CROOKED,
            com.example.ffmusic.FfSensitivityCalculator.evaluateSingleSwipe(wideSwipe, metrics120Hz, 19.5f).verdict
        )

        val uncalibrated = com.example.ffmusic.FfSensitivityCalculator.calculateProfile(
            metrics = metrics120Hz,
            swipes = emptyList(),
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            clawMode = com.example.ffmusic.FfClawMode.TWO_THUMB
        )
        val calibrated = com.example.ffmusic.FfSensitivityCalculator.calculateProfile(
            metrics = metrics120Hz,
            swipes = listOf(idealSwipe, idealSwipe, idealSwipe),
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            clawMode = com.example.ffmusic.FfClawMode.TWO_THUMB
        )
        assertTrue(calibrated.confidencePct >= 95)
        assertTrue(calibrated.confidencePct > uncalibrated.confidencePct)
        assertTrue(calibrated.general in 110..200)
        assertTrue(calibrated.recommendedFireButtonPct in 42..64)

        val json = com.example.ffmusic.FfSensitivityCalculator.serializeProfile(calibrated)
        val restored = com.example.ffmusic.FfSensitivityCalculator.deserializeProfile(json)
        assertNotNull(restored)
        assertEquals(calibrated.general, restored?.general)
        assertEquals(calibrated.redDot, restored?.redDot)
        assertEquals(calibrated.confidencePct, restored?.confidencePct)
        assertEquals(calibrated.closeDragMm, restored?.closeDragMm ?: 0f, 0.01f)
        assertEquals(calibrated.midDragMm, restored?.midDragMm ?: 0f, 0.01f)
        assertEquals(calibrated.longDragMm, restored?.longDragMm ?: 0f, 0.01f)
        assertEquals(calibrated.pitchDegPerMm, restored?.pitchDegPerMm ?: 0f, 0.01f)
    }

    @Test
    fun rangeBallistics_computesConsistentCloseMidLongPhysicsAndCrosshairStyles() {
        val metrics = com.example.ffmusic.FfHardwareMetrics(
            refreshRateHz = 90f,
            densityDpi = 420,
            xdpi = 420f,
            ydpi = 420f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.5f,
            smallestWidthDp = 390,
            totalRamGb = 6f,
            availRamGb = 3f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = com.example.ffmusic.FfHardwareTier.SMOOTH_90HZ
        )

        val close = com.example.ffmusic.FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = 180,
            redDotSensitivity = 165,
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            metrics = metrics,
            range = com.example.ffmusic.FfEngagementRange.CLOSE_10M
        )
        val mid = com.example.ffmusic.FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = 180,
            redDotSensitivity = 165,
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            metrics = metrics,
            range = com.example.ffmusic.FfEngagementRange.MID_35M
        )
        val long = com.example.ffmusic.FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = 180,
            redDotSensitivity = 165,
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            metrics = metrics,
            range = com.example.ffmusic.FfEngagementRange.LONG_80M
        )

        assertTrue(close.requiredDragMm > mid.requiredDragMm)
        assertTrue(mid.requiredDragMm > long.requiredDragMm)
        assertTrue(close.targetSpeedMmPerSec > mid.targetSpeedMmPerSec)
        assertTrue(mid.targetSpeedMmPerSec > long.targetSpeedMmPerSec)
        assertTrue(close.requiredDragPx > mid.requiredDragPx)
        assertTrue(mid.estimatedPitchDegPerMm > 1.0f)

        assertEquals(
            com.example.ffmusic.FfEngagementRange.MID_35M,
            com.example.ffmusic.FfEngagementRange.CLOSE_10M.next()
        )
        assertEquals(
            com.example.ffmusic.FfEngagementRange.LONG_80M,
            com.example.ffmusic.FfEngagementRange.MID_35M.next()
        )
        assertEquals(
            com.example.ffmusic.FfEngagementRange.CLOSE_10M,
            com.example.ffmusic.FfEngagementRange.LONG_80M.next()
        )
        assertEquals(
            com.example.ffmusic.FfCrosshairStyle.RANGEFINDER_MIL,
            com.example.ffmusic.FfCrosshairStyle.fromId("mil_range")
        )
    }

    @Test
    fun realtimeCompensationAndTiltMath_workAcrossOrientationAndWhipFlick() {
        val portraitMetrics = com.example.ffmusic.FfHardwareMetrics(
            refreshRateHz = 120f,
            densityDpi = 440,
            xdpi = 440f,
            ydpi = 440f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.6f,
            smallestWidthDp = 392,
            totalRamGb = 8f,
            availRamGb = 4f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = com.example.ffmusic.FfHardwareTier.PRO_120HZ
        )
        val landscapeMetrics = portraitMetrics.copy(widthPx = 2400, heightPx = 1080)

        // Portrait and Landscape must preserve exact same game span & °/mm pitch
        assertEquals(
            com.example.ffmusic.FfSensitivityCalculator.computeGameVerticalSpanMm(portraitMetrics),
            com.example.ffmusic.FfSensitivityCalculator.computeGameVerticalSpanMm(landscapeMetrics),
            0.01f
        )

        // Steady FPS & cool battery -> no artificial inflation (1.0f)
        val steady = com.example.ffmusic.FfSensitivityCalculator.computeRealtimeCompensation(
            liveFps = 120,
            targetRefreshHz = 120f,
            batteryTempTenthsC = 340,
            previousEma = 1.0f
        )
        assertEquals(1.0f, steady, 0.001f)

        // FPS drop (120Hz -> 60fps) + thermal 42.5°C -> smooth positive compensation (>1.0f)
        val throttled = com.example.ffmusic.FfSensitivityCalculator.computeRealtimeCompensation(
            liveFps = 60,
            targetRefreshHz = 120f,
            batteryTempTenthsC = 425,
            previousEma = 1.0f
        )
        assertTrue("Expected compensation > 1.05 on 50% FPS drop + heat, got $throttled", throttled > 1.05f && throttled <= 1.26f)

        // Gravity wrist-tilt: deadzone ignores micro-jitter <1.8 deg, real lean clamps within ±10°
        assertEquals(
            0f,
            com.example.ffmusic.FfSensitivityCalculator.computeGravityTiltBiasDeg(0.1f, 9.8f, isLandscape = true, previousTiltDeg = 0f),
            0.001f
        )
        val tilted = com.example.ffmusic.FfSensitivityCalculator.computeGravityTiltBiasDeg(
            gx = 3.2f,
            gy = 9.2f,
            isLandscape = true,
            previousTiltDeg = 0f
        )
        assertTrue("Expected positive clamped tilt bias, got $tilted", tilted > 1.0f && tilted <= 10f)

        // Whip-flick calibration lowers General slightly vs slow-finish fade
        val pxPerMm = 440f / 25.4f
        val whipSwipe = com.example.ffmusic.FfSwipeSample(
            dxPx = 2f * pxPerMm,
            dyPx = -19f * pxPerMm,
            durationMs = 130L,
            lateHalfAccelRatio = 1.55f
        )
        val fadeSwipe = whipSwipe.copy(lateHalfAccelRatio = 0.65f)
        val whipProfile = com.example.ffmusic.FfSensitivityCalculator.calculateProfile(
            metrics = portraitMetrics,
            swipes = listOf(whipSwipe, whipSwipe, whipSwipe),
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            clawMode = com.example.ffmusic.FfClawMode.TWO_THUMB
        )
        val fadeProfile = com.example.ffmusic.FfSensitivityCalculator.calculateProfile(
            metrics = portraitMetrics,
            swipes = listOf(fadeSwipe, fadeSwipe, fadeSwipe),
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            clawMode = com.example.ffmusic.FfClawMode.TWO_THUMB
        )
        assertTrue(fadeProfile.general > whipProfile.general)
    }

    @Test
    fun directionalRotationJHook_validatesLeftRightLeadAndVerdicts() {
        assertEquals(
            com.example.ffmusic.FfTargetMovement.CENTER_STILL,
            com.example.ffmusic.FfTargetMovement.LEFT_RUN.next()
        )
        assertEquals(
            com.example.ffmusic.FfTargetMovement.RIGHT_RUN,
            com.example.ffmusic.FfTargetMovement.CENTER_STILL.next()
        )
        assertEquals(
            com.example.ffmusic.FfTargetMovement.LEFT_RUN,
            com.example.ffmusic.FfTargetMovement.RIGHT_RUN.next()
        )

        val closeLeftLead = com.example.ffmusic.FfSensitivityCalculator.computeDirectionalDragLeadDeg(
            range = com.example.ffmusic.FfEngagementRange.CLOSE_10M,
            movement = com.example.ffmusic.FfTargetMovement.LEFT_RUN
        )
        val longLeftLead = com.example.ffmusic.FfSensitivityCalculator.computeDirectionalDragLeadDeg(
            range = com.example.ffmusic.FfEngagementRange.LONG_80M,
            movement = com.example.ffmusic.FfTargetMovement.LEFT_RUN
        )
        val midRightLead = com.example.ffmusic.FfSensitivityCalculator.computeDirectionalDragLeadDeg(
            range = com.example.ffmusic.FfEngagementRange.MID_35M,
            movement = com.example.ffmusic.FfTargetMovement.RIGHT_RUN
        )
        assertTrue(closeLeftLead < longLeftLead && longLeftLead < 0f)
        assertTrue(midRightLead > 0f)

        val metrics = com.example.ffmusic.FfHardwareMetrics(
            refreshRateHz = 120f,
            densityDpi = 440,
            xdpi = 440f,
            ydpi = 440f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.6f,
            smallestWidthDp = 392,
            totalRamGb = 8f,
            availRamGb = 4f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = com.example.ffmusic.FfHardwareTier.PRO_120HZ
        )
        val pxPerMm = 440f / 25.4f

        // Straight upward drag when enemy runs LEFT must warn TOO_CROOKED (body hit)
        val straightUpSwipe = com.example.ffmusic.FfSwipeSample(
            dxPx = 0f,
            dyPx = -14.5f * pxPerMm,
            durationMs = 130L
        )
        val wrongDirEval = com.example.ffmusic.FfSensitivityCalculator.evaluateSingleSwipe(
            sample = straightUpSwipe,
            metrics = metrics,
            targetDragMm = 14.5f,
            range = com.example.ffmusic.FfEngagementRange.MID_35M,
            movement = com.example.ffmusic.FfTargetMovement.LEFT_RUN
        )
        assertEquals(com.example.ffmusic.FfSwipeVerdict.TOO_CROOKED, wrongDirEval.verdict)

        // ~-14 deg Left J-Hook drag when enemy runs LEFT locks in HEADSHOT_LOCK
        val leftHookSwipe = com.example.ffmusic.FfSwipeSample(
            dxPx = -3.6f * pxPerMm,
            dyPx = -14.5f * pxPerMm,
            durationMs = 130L
        )
        val goodLeftEval = com.example.ffmusic.FfSensitivityCalculator.evaluateSingleSwipe(
            sample = leftHookSwipe,
            metrics = metrics,
            targetDragMm = 14.5f,
            range = com.example.ffmusic.FfEngagementRange.MID_35M,
            movement = com.example.ffmusic.FfTargetMovement.LEFT_RUN
        )
        assertEquals(com.example.ffmusic.FfSwipeVerdict.HEADSHOT_LOCK, goodLeftEval.verdict)
    }

    @Test
    fun matchOutcomeTuner_scalesSensitivityAndDragArcCleanly() {
        val metrics = com.example.ffmusic.FfHardwareMetrics(
            refreshRateHz = 120f,
            densityDpi = 440,
            xdpi = 440f,
            ydpi = 440f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.6f,
            smallestWidthDp = 392,
            totalRamGb = 8f,
            availRamGb = 4f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = com.example.ffmusic.FfHardwareTier.PRO_120HZ
        )
        val base = com.example.ffmusic.FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            clawMode = com.example.ffmusic.FfClawMode.TWO_THUMB,
            matchTuningLevel = 0,
            customFireButtonPct = 0
        )
        val chestFixed = com.example.ffmusic.FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            clawMode = com.example.ffmusic.FfClawMode.TWO_THUMB,
            matchTuningLevel = 2,
            customFireButtonPct = 58
        )
        val overFixed = com.example.ffmusic.FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            clawMode = com.example.ffmusic.FfClawMode.TWO_THUMB,
            matchTuningLevel = -2,
            customFireButtonPct = 42
        )

        assertTrue(chestFixed.general > base.general)
        assertTrue(overFixed.general < base.general)
        assertEquals(58, chestFixed.recommendedFireButtonPct)
        assertEquals(42, overFixed.recommendedFireButtonPct)

        assertTrue(com.example.ffmusic.FfSensitivityCalculator.computeMatchDragScale(2) > 1.0f)
        assertTrue(com.example.ffmusic.FfSensitivityCalculator.computeMatchDragScale(-2) < 1.0f)
        assertTrue(
            com.example.ffmusic.FfSensitivityCalculator.computeFireRingRadiusDp(60) >
                com.example.ffmusic.FfSensitivityCalculator.computeFireRingRadiusDp(40)
        )
    }

    @Test
    fun perWeaponPhysics_cycleAndDragSpeedDifferAcrossGuns() {
        val start = com.example.ffmusic.FfPlayStyle.ALL_ROUNDER
        var cursor = start.next()
        val visited = mutableListOf<com.example.ffmusic.FfPlayStyle>()
        while (cursor != start) {
            visited += cursor
            cursor = cursor.next()
        }
        visited += cursor
        assertEquals(com.example.ffmusic.FfPlayStyle.entries.size, visited.size)
        assertEquals(com.example.ffmusic.FfPlayStyle.entries.toSet(), visited.toSet())

        val metrics = com.example.ffmusic.FfHardwareMetrics(
            refreshRateHz = 120f,
            densityDpi = 440,
            xdpi = 440f,
            ydpi = 440f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.6f,
            smallestWidthDp = 392,
            totalRamGb = 8f,
            availRamGb = 4f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = com.example.ffmusic.FfHardwareTier.PRO_120HZ
        )
        val oneTapBallistics = com.example.ffmusic.FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = 180,
            redDotSensitivity = 165,
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            metrics = metrics,
            range = com.example.ffmusic.FfEngagementRange.MID_35M
        )
        val smgBallistics = com.example.ffmusic.FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = 180,
            redDotSensitivity = 165,
            playStyle = com.example.ffmusic.FfPlayStyle.SMG_RUSH,
            metrics = metrics,
            range = com.example.ffmusic.FfEngagementRange.MID_35M
        )
        val arBallistics = com.example.ffmusic.FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = 180,
            redDotSensitivity = 165,
            playStyle = com.example.ffmusic.FfPlayStyle.AR_SPRAY,
            metrics = metrics,
            range = com.example.ffmusic.FfEngagementRange.MID_35M
        )
        val sniperBallistics = com.example.ffmusic.FfSensitivityCalculator.computeRangeBallistics(
            generalSensitivity = 180,
            redDotSensitivity = 165,
            playStyle = com.example.ffmusic.FfPlayStyle.SNIPER,
            metrics = metrics,
            range = com.example.ffmusic.FfEngagementRange.MID_35M
        )

        assertTrue(oneTapBallistics.targetSpeedMmPerSec > smgBallistics.targetSpeedMmPerSec)
        assertTrue(smgBallistics.targetSpeedMmPerSec > arBallistics.targetSpeedMmPerSec)
        assertTrue(arBallistics.targetSpeedMmPerSec > sniperBallistics.targetSpeedMmPerSec)
    }

    @Test
    fun liveVisionAnalyzer_detectsRedLockAndLeftRightTargetMovement() {
        val w = 64
        val h = 48
        val neutralBg = 0xFF5A6570.toInt()
        val redEnemy = 0xFFE62424.toInt()

        // 1. Neutral ground + only a tiny 2px self-crosshair red dot at exact center -> MUST NOT false trigger!
        val selfDotOnlyFrame = IntArray(w * h) { neutralBg }
        for (dy in -2..2) {
            for (dx in -2..2) {
                selfDotOnlyFrame[(h / 2 + dy) * w + (w / 2 + dx)] = redEnemy
            }
        }
        val scan1 = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = selfDotOnlyFrame,
            width = w,
            height = h,
            previousLuma = null,
            baselineRedRatio = 0f,
            ignoreInnerRedDot = true
        )
        assertFalse("Tiny center overlay dot must not false-trigger enemy lock", scan1.enemyLocked)

        // 2. Enemy turns Free Fire aim cone red & moves on the LEFT side -> MUST lock & suggest LEFT_RUN
        val enemyLeftFrame = IntArray(w * h) { neutralBg }
        for (y in (h / 2 - 8)..(h / 2 + 8)) {
            for (x in 8..22) {
                enemyLeftFrame[y * w + x] = redEnemy
            }
        }
        for (dy in -6..6) {
            for (dx in -6..6) {
                if (dx * dx + dy * dy > 10) {
                    enemyLeftFrame[(h / 2 + dy) * w + (w / 2 + dx)] = redEnemy
                }
            }
        }
        val scanLeft = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = enemyLeftFrame,
            width = w,
            height = h,
            previousLuma = scan1.nextLuma,
            baselineRedRatio = scan1.nextBaselineRedRatio,
            ignoreInnerRedDot = true
        )
        assertTrue("Red reticle surge must trigger enemy lock", scanLeft.enemyLocked)
        assertEquals(com.example.ffmusic.FfTargetMovement.LEFT_RUN, scanLeft.suggestedMovement)
        assertEquals(
            "WHIP ↖ → GLOO",
            com.example.ffmusic.FfLiveVisionAnalyzer.buildQteActionPrompt(
                enemyLocked = true,
                movement = com.example.ffmusic.FfTargetMovement.LEFT_RUN,
                playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP
            )
        )

        // 3. Enemy target shifts onto RIGHT column -> MUST lock & suggest RIGHT_RUN
        val enemyRightFrame = IntArray(w * h) { neutralBg }
        for (y in (h / 2 - 8)..(h / 2 + 8)) {
            for (x in 42..56) {
                enemyRightFrame[y * w + x] = redEnemy
            }
        }
        for (dy in -6..6) {
            for (dx in -6..6) {
                if (dx * dx + dy * dy > 10) {
                    enemyRightFrame[(h / 2 + dy) * w + (w / 2 + dx)] = redEnemy
                }
            }
        }
        val scanRight = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = enemyRightFrame,
            width = w,
            height = h,
            previousLuma = scanLeft.nextLuma,
            baselineRedRatio = scan1.nextBaselineRedRatio,
            ignoreInnerRedDot = true
        )
        assertTrue(scanRight.enemyLocked)
        assertEquals(com.example.ffmusic.FfTargetMovement.RIGHT_RUN, scanRight.suggestedMovement)
        assertNotNull(scanRight.estimatedMeters)
    }

    @Test
    fun liveVisionAnalyzer_estimatesDistanceAndMinimapRadarDirections() {
        val (closeBracket, closeM) = com.example.ffmusic.FfLiveVisionAnalyzer.estimateDistanceFromSpanRatio(0.55f)
        val (midBracket, midM) = com.example.ffmusic.FfLiveVisionAnalyzer.estimateDistanceFromSpanRatio(0.22f)
        val (longBracket, longM) = com.example.ffmusic.FfLiveVisionAnalyzer.estimateDistanceFromSpanRatio(0.09f)

        assertEquals(com.example.ffmusic.FfEngagementRange.CLOSE_10M, closeBracket)
        assertEquals(com.example.ffmusic.FfEngagementRange.MID_35M, midBracket)
        assertEquals(com.example.ffmusic.FfEngagementRange.LONG_80M, longBracket)
        assertTrue(closeM < midM && midM < longM)

        // Tall close-range red target cluster -> CLOSE_10M
        val w = 64
        val h = 48
        val neutralBg = 0xFF5A6570.toInt()
        val redEnemy = 0xFFE62424.toInt()
        val closeFrame = IntArray(w * h) { neutralBg }
        for (y in 8..32) {
            for (x in 26..38) {
                closeFrame[y * w + x] = redEnemy
            }
        }
        val closeScan = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = closeFrame,
            width = w,
            height = h,
            previousLuma = null,
            baselineRedRatio = 0f,
            ignoreInnerRedDot = true
        )
        assertTrue(closeScan.enemyLocked)
        assertEquals(com.example.ffmusic.FfEngagementRange.CLOSE_10M, closeScan.detectedRange)
        assertTrue((closeScan.estimatedMeters ?: 99) <= 20)

        // Minimap radar scanning: center arrow ignored, LEFT / RIGHT / FRONT / BACK detected
        val mw = 48
        val mh = 48
        val mapBg = 0xFF3A443E.toInt()
        val centerOnlyMap = IntArray(mw * mh) { mapBg }
        for (dy in -2..2) {
            for (dx in -2..2) {
                centerOnlyMap[(mh / 2 + dy) * mw + (mw / 2 + dx)] = redEnemy
            }
        }
        val clearRadar = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeMinimapRadar(
            argbPixels = centerOnlyMap,
            width = mw,
            height = mh,
            baselineRedRatio = 0f
        )
        assertEquals(com.example.ffmusic.FfRadarAlert.NONE, clearRadar.alert)

        val leftPingMap = IntArray(mw * mh) { mapBg }
        for (y in 18..28) {
            for (x in 4..12) {
                leftPingMap[y * mw + x] = redEnemy
            }
        }
        val leftRadar = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeMinimapRadar(
            argbPixels = leftPingMap,
            width = mw,
            height = mh,
            baselineRedRatio = 0f
        )
        assertEquals(com.example.ffmusic.FfRadarAlert.LEFT, leftRadar.alert)

        val backPingMap = IntArray(mw * mh) { mapBg }
        for (y in 35..44) {
            for (x in 19..29) {
                backPingMap[y * mw + x] = redEnemy
            }
        }
        val backRadar = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeMinimapRadar(
            argbPixels = backPingMap,
            width = mw,
            height = mh,
            baselineRedRatio = 0f
        )
        assertEquals(com.example.ffmusic.FfRadarAlert.BACK, backRadar.alert)
    }

    @Test
    fun inMatchDetector_distinguishesMatchHpAndWeaponSlotsFromLobby() {
        val hpW = 60
        val hpH = 20
        val darkArena = 0xFF283038.toInt()
        val whiteBar = 0xFFF4F6F8.toInt()

        // 1. Dark Lobby / empty crop -> NO HP bar
        val lobbyCrop = IntArray(hpW * hpH) { darkArena }
        assertFalse(com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBottomHpBar(lobbyCrop, hpW, hpH))

        // 2. Uniformly bright white sky/loading screen -> minRowRatio > 0.22 -> NO HP bar (anti-false-positive!)
        val brightScreen = IntArray(hpW * hpH) { whiteBar }
        assertFalse(com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBottomHpBar(brightScreen, hpW, hpH))

        // 3. Crisp horizontal white HP bar in rows 9..11 across center-left -> TRUE!
        val matchHpCrop = IntArray(hpW * hpH) { darkArena }
        for (y in 9..11) {
            for (x in 12..46) {
                matchHpCrop[y * hpW + x] = whiteBar
            }
        }
        assertTrue(com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBottomHpBar(matchHpCrop, hpW, hpH))

        // 4. Weapon slot bar: Highlighted Slot 1 (Primary), Slot 2 (Secondary), Slot 3 (Fist/Melee)
        val wW = 90
        val wH = 30
        val slotBg = 0xFF1A2028.toInt()
        val activeRedBorder = 0xFFE62020.toInt()
        val activeWhite = 0xFFFFFFFF.toInt()

        val slot1Crop = IntArray(wW * wH) { slotBg }
        for (y in 4..25) {
            for (x in 2..28) slot1Crop[y * wW + x] = activeWhite
        }
        val res1 = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeWeaponSlotBar(slot1Crop, wW, wH)
        assertTrue(res1.hasWeaponHud)
        assertEquals(com.example.ffmusic.FfWeaponSlot.SLOT_1_PRIMARY, res1.activeSlot)

        val slot2Crop = IntArray(wW * wH) { slotBg }
        for (y in 3..26) {
            for (x in 32..57) slot2Crop[y * wW + x] = activeRedBorder
        }
        val res2 = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeWeaponSlotBar(slot2Crop, wW, wH)
        assertTrue(res2.hasWeaponHud)
        assertEquals(com.example.ffmusic.FfWeaponSlot.SLOT_2_SECONDARY, res2.activeSlot)

        val slot3Crop = IntArray(wW * wH) { slotBg }
        for (y in 4..25) {
            for (x in 62..87) slot3Crop[y * wW + x] = activeWhite
        }
        val res3 = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeWeaponSlotBar(slot3Crop, wW, wH)
        assertTrue(res3.hasWeaponHud)
        assertEquals(com.example.ffmusic.FfWeaponSlot.SLOT_3_MELEE, res3.activeSlot)

        // Melee equipped must warn player to swap gun when enemy locks
        assertEquals(
            "SWAP GUN / GLOO",
            com.example.ffmusic.FfLiveVisionAnalyzer.buildQteActionPrompt(
                enemyLocked = true,
                movement = com.example.ffmusic.FfTargetMovement.CENTER_STILL,
                playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
                inMatch = true,
                activeWeaponSlot = com.example.ffmusic.FfWeaponSlot.SLOT_3_MELEE
            )
        )
        assertEquals(
            "LOBBY • STANDBY",
            com.example.ffmusic.FfLiveVisionAnalyzer.buildQteActionPrompt(
                enemyLocked = true,
                movement = com.example.ffmusic.FfTargetMovement.CENTER_STILL,
                playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
                inMatch = false,
                activeWeaponSlot = com.example.ffmusic.FfWeaponSlot.UNKNOWN
            )
        )
    }

    @Test
    fun preferencesDefaults_autoEnableAllProHudFeaturesByDefault() {
        val defaults = com.example.ffmusic.FfPreferencesState()
        assertTrue(defaults.autoStartOnFfLaunch)
        assertTrue(defaults.crosshairEnabled)
        assertEquals(com.example.ffmusic.FfIconAccent.NEON_CYAN, defaults.crosshairAccent)
        assertTrue(defaults.telemetryHudEnabled)
        assertTrue(defaults.dragArcGuideEnabled)
        assertTrue(defaults.footstepFocusActive)
        assertTrue(defaults.cooldownHudEnabled)
        assertTrue(defaults.matchOnlyHud)
        assertTrue(defaults.autoVisionOnFfLaunch)
        assertFalse(defaults.dragArcUnlocked)
    }

    @Test
    fun liveVisionAnalyzer_rejectsOrangeBackpackWingsGoldBannersAndYellowRadarMarkers() {
        val w = 64
        val h = 48
        val arenaBg = 0xFF3A444E.toInt()
        val fieryOrangeWing = 0xFFFF7A18.toInt()
        val goldBooyah = 0xFFFFC125.toInt()

        // 1. Fiery orange backpack wings in bottom-left + gold top banner -> MUST NOT lock or invent 7m
        val wingAndBannerFrame = IntArray(w * h) { arenaBg }
        for (y in (h / 2 + 3) until h) {
            for (x in 0 until (w / 2 - 2)) {
                wingAndBannerFrame[y * w + x] = fieryOrangeWing
            }
        }
        for (y in 0..8) {
            for (x in 8..56) {
                wingAndBannerFrame[y * w + x] = goldBooyah
            }
        }
        val wingScan = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = wingAndBannerFrame,
            width = w,
            height = h,
            previousLuma = null,
            baselineRedRatio = 0f,
            ignoreInnerRedDot = true
        )
        assertFalse("Orange wings & gold banners must never trigger enemy lock", wingScan.enemyLocked)
        assertNull("No enemy lock must never emit fake meter distance", wingScan.estimatedMeters)

        // 2. Minimap yellow/orange teammate markers & square corners -> MUST stay Radar NONE
        val mw = 48
        val mh = 48
        val mapBg = 0xFF3A443E.toInt()
        val yellowMarker = 0xFFFFC820.toInt()
        val cyanSelf = 0xFF28D8FF.toInt()
        val redEdgeOutsideCircle = 0xFFE61818.toInt()
        val radarTestMap = IntArray(mw * mh) { mapBg }
        // Center cyan/yellow self arrow -> sets hasMinimapStructure
        for (dy in -2..2) {
            for (dx in -2..2) {
                radarTestMap[(mh / 2 + dy) * mw + (mw / 2 + dx)] = cyanSelf
            }
        }
        // Yellow teammate ping on left inside minimap -> must NOT trigger crimson radar alert
        for (y in 20..26) {
            for (x in 8..13) {
                radarTestMap[y * mw + x] = yellowMarker
            }
        }
        // Red corner pixel outside circular minimap boundary -> must be ignored
        for (y in 0..3) {
            for (x in 0..3) {
                radarTestMap[y * mw + x] = redEdgeOutsideCircle
            }
        }
        val safeRadar = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeMinimapRadar(
            argbPixels = radarTestMap,
            width = mw,
            height = mh,
            baselineRedRatio = 0f
        )
        assertTrue(safeRadar.hasMinimapStructure)
        assertEquals(com.example.ffmusic.FfRadarAlert.NONE, safeRadar.alert)
    }

    @Test
    fun topActiveWeaponDetector_distinguishesGunCqcAndMeleeFist() {
        val w = 72
        val h = 36
        val bg = 0xFF1B2028.toInt()
        val white = 0xFFF2F4F8.toInt()

        // 1. Equipped Primary Rifle (ammo digits upper-left + wide horizontal barrel silhouette)
        val gunFrame = IntArray(w * h) { bg }
        for (y in 5..18) {
            for (x in 4..20) gunFrame[y * w + x] = white // bright "42/210" ammo block
        }
        for (y in 10..22) {
            for (x in 34..68) gunFrame[y * w + x] = white // wide rifle silhouette (> 56% gun span)
        }
        val gunRes = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeTopActiveWeapon(gunFrame, w, h)
        assertTrue(gunRes.hasWeaponHud)
        assertEquals(com.example.ffmusic.FfWeaponSlot.SLOT_1_PRIMARY, gunRes.activeSlot)

        // 2. Equipped Secondary / CQC pistol (ammo digits upper-left + compact gun silhouette)
        val cqcFrame = IntArray(w * h) { bg }
        for (y in 5..18) {
            for (x in 4..20) cqcFrame[y * w + x] = white
        }
        for (y in 10..22) {
            for (x in 42..54) cqcFrame[y * w + x] = white // compact silhouette (< 56% gun span)
        }
        val cqcRes = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeTopActiveWeapon(cqcFrame, w, h)
        assertTrue(cqcRes.hasWeaponHud)
        assertEquals(com.example.ffmusic.FfWeaponSlot.SLOT_2_SECONDARY, cqcRes.activeSlot)

        // 3. Equipped Scythe / Melee / Fist (no upper bullet numbers, only melee/∞ art on right)
        val fistFrame = IntArray(w * h) { bg }
        for (y in 25..31) {
            for (x in 6..14) fistFrame[y * w + x] = white // bottom ∞ icon (below upper ammo zone)
        }
        for (y in 6..26) {
            for (x in 44..62) fistFrame[y * w + x] = white // scythe/fist icon
        }
        val fistRes = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeTopActiveWeapon(fistFrame, w, h)
        assertTrue(fistRes.hasWeaponHud)
        assertEquals(com.example.ffmusic.FfWeaponSlot.SLOT_3_MELEE, fistRes.activeSlot)
        assertEquals(com.example.ffmusic.FfWeaponClass.MELEE_FIST, fistRes.weaponClass)
    }

    @Test
    fun matchReportAdvisor_computesRecommendedDeltaAppliesAndRoundTrips() {
        val metrics = com.example.ffmusic.FfHardwareMetrics(
            refreshRateHz = 120f,
            densityDpi = 440,
            xdpi = 440f,
            ydpi = 440f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.6f,
            smallestWidthDp = 392,
            totalRamGb = 8f,
            availRamGb = 4f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = com.example.ffmusic.FfHardwareTier.PRO_120HZ
        )
        val profile = com.example.ffmusic.FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = com.example.ffmusic.FfPlayStyle.ONE_TAP,
            clawMode = com.example.ffmusic.FfClawMode.TWO_THUMB
        )

        // Heavy body hits (1 head vs 6 body -> ~14% HS) must recommend boosting General by +8
        val bodyHeavyReport = com.example.ffmusic.FfMatchReportAdvisor.buildReport(
            nowMs = 1_700_000_000_000L,
            matchDurationSec = 185,
            headHits = 1,
            bodyHits = 6,
            fightsCount = 4,
            radarAlertsCount = 5,
            primaryWeaponLabel = "SMG",
            currentProfile = profile,
            avgMatchFps = 60
        )
        assertEquals(14, bodyHeavyReport.headshotRatePct)
        assertEquals(8, bodyHeavyReport.recommendedDelta)
        assertEquals((profile.general + 8).coerceIn(90, 200), bodyHeavyReport.suggestedGeneral)

        // Crisp headshots (7 head vs 2 body -> ~78% HS) keeps delta 0
        val headLockReport = com.example.ffmusic.FfMatchReportAdvisor.buildReport(
            nowMs = 1_700_000_010_000L,
            matchDurationSec = 210,
            headHits = 7,
            bodyHits = 2,
            fightsCount = 5,
            radarAlertsCount = 3,
            primaryWeaponLabel = "1-TAP",
            currentProfile = profile,
            avgMatchFps = 90
        )
        assertEquals(78, headLockReport.headshotRatePct)
        assertEquals(0, headLockReport.recommendedDelta)

        // Applying delta scales General, RedDot, 2x, 4x cleanly & JSON round-trips losslessly
        val adjusted = com.example.ffmusic.FfMatchReportAdvisor.applyDeltaToProfile(profile, +6)
        assertEquals((profile.general + 6).coerceIn(90, 200), adjusted.general)
        assertTrue(adjusted.redDot >= profile.redDot)

        val json = com.example.ffmusic.FfMatchReportAdvisor.serializeReport(bodyHeavyReport)
        val restored = com.example.ffmusic.FfMatchReportAdvisor.deserializeReport(json)
        assertNotNull(restored)
        assertEquals(bodyHeavyReport.headHits, restored?.headHits)
        assertEquals(bodyHeavyReport.bodyHits, restored?.bodyHits)
        assertEquals(bodyHeavyReport.recommendedDelta, restored?.recommendedDelta)
        assertEquals(bodyHeavyReport.suggestedGeneral, restored?.suggestedGeneral)
    }

    @Test
    fun advancedCombatDetectors_detectLowHpBuyPhaseAmmoFluxDamageArcHitsAndFireBtn() {
        // 1. HP bar fraction: full width vs partial low-HP bar
        val hpW = 100
        val hpH = 20
        val darkArena = 0xFF283038.toInt()
        val whiteBar = 0xFFF4F6F8.toInt()

        val fullHpCrop = IntArray(hpW * hpH) { darkArena }
        for (y in 9..11) {
            for (x in 15..70) fullHpCrop[y * hpW + x] = whiteBar // 56% width -> full (~1.0)
        }
        val fullHp = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBottomHpBarStatus(fullHpCrop, hpW, hpH)
        assertTrue(fullHp.hasHpBar)
        assertTrue("Full bar should be >= 0.85, got ${fullHp.hpFraction}", fullHp.hpFraction >= 0.85f)

        val lowHpCrop = IntArray(hpW * hpH) { darkArena }
        for (y in 9..11) {
            for (x in 15..36) lowHpCrop[y * hpW + x] = whiteBar // 22% width -> < 0.45 low HP
        }
        val lowHp = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBottomHpBarStatus(lowHpCrop, hpW, hpH)
        assertTrue(lowHp.hasHpBar)
        assertTrue("Partial bar must be < 0.45, got ${lowHp.hpFraction}", lowHp.hpFraction < 0.45f)

        // 2. CS BUY phase cart icon detector (crisp white strokes pass, solid white wall fails)
        val bW = 30
        val bH = 30
        val buyCrop = IntArray(bW * bH) { darkArena }
        for (y in 5..24) {
            for (x in 5..24 step 3) {
                buyCrop[y * bW + x] = whiteBar // alternating crisp white vertical strokes (~23% fill, high edge transitions)
            }
        }
        assertTrue(com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBuyPhaseHud(buyCrop, bW, bH))
        val flatWhiteWall = IntArray(bW * bH) { whiteBar }
        assertFalse("Flat white wall must NOT trigger BUY button", com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBuyPhaseHud(flatWhiteWall, bW, bH))

        // 3. Top active weapon ammo-flux detector (Shotgun 1-TAP + ammo digit diff triggers ammoChanged)
        val awW = 72
        val awH = 36
        val shotgunFrame1 = IntArray(awW * awH) { darkArena }
        for (y in 5..11) {
            for (x in 4..11) shotgunFrame1[y * awW + x] = whiteBar // low ammo density (< 11% -> Shotgun 1-TAP)
        }
        for (y in 10..20) {
            for (x in 34..68) shotgunFrame1[y * awW + x] = whiteBar // long shotgun barrel
        }
        val shotgunRes1 = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeTopActiveWeapon(shotgunFrame1, awW, awH)
        assertEquals(com.example.ffmusic.FfWeaponClass.SHOTGUN_ONETAP, shotgunRes1.weaponClass)
        assertFalse(shotgunRes1.ammoChanged)

        val shotgunFrame2 = shotgunFrame1.copyOf()
        for (y in 6..13) {
            for (x in 12..19) shotgunFrame2[y * awW + x] = whiteBar // ammo digit changed from 2 to 1
        }
        val shotgunRes2 = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeTopActiveWeapon(
            argbPixels = shotgunFrame2,
            width = awW,
            height = awH,
            previousAmmoMask = shotgunRes1.nextAmmoMask
        )
        assertTrue("Ammo pixel change must trigger ammoChanged", shotgunRes2.ammoChanged)

        // 4. Hit-confirm (Red Headshot vs Contrast White Body Hit, rejecting static white wall) + 360° Damage Arc
        val cw = 64
        val ch = 48
        val neutralBg = 0xFF424C56.toInt()
        val redEnemy = 0xFFE62020.toInt()
        val brightRedDamage = 0xFFF21010.toInt()

        val prevNeutral = IntArray(cw * ch) { neutralBg }
        val baseScan = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = prevNeutral,
            width = cw,
            height = ch,
            previousLuma = null,
            baselineRedRatio = 0f,
            ignoreInnerRedDot = true
        )

        // Headshot flash + LEFT perimeter red damage crescent
        val headPlusDamage = IntArray(cw * ch) { neutralBg }
        for (dy in -4..4) {
            for (dx in -4..4) {
                if (dx * dx + dy * dy > 6) {
                    headPlusDamage[(ch / 2 + dy) * cw + (cw / 2 + dx)] = redEnemy
                }
            }
        }
        for (y in 10..15) {
            for (x in 28..35) headPlusDamage[y * cw + x] = brightRedDamage // bright red headshot number above crosshair
        }
        for (y in 18..28) {
            for (x in 2..4) headPlusDamage[y * cw + x] = brightRedDamage // outer-left damage crescent
        }
        val headScan = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = headPlusDamage,
            width = cw,
            height = ch,
            previousLuma = baseScan.nextLuma,
            baselineRedRatio = 0f,
            ignoreInnerRedDot = true
        )
        assertTrue(headScan.enemyLocked)
        assertEquals(com.example.ffmusic.FfHitFeedback.HEADSHOT_CONFIRMED, headScan.hitFeedback)
        assertEquals(com.example.ffmusic.FfRadarAlert.LEFT, headScan.damageDirection)

        // Sudden crisp white body-hit digits above enemy -> BODY_CHEST_HIT
        val bodyHitFrame = IntArray(cw * ch) { neutralBg }
        for (dy in -4..4) {
            for (dx in -4..4) {
                if (dx * dx + dy * dy > 6) {
                    bodyHitFrame[(ch / 2 + dy) * cw + (cw / 2 + dx)] = redEnemy
                }
            }
        }
        for (y in 10..14) {
            for (x in 28..36 step 2) bodyHitFrame[y * cw + x] = 0xFFFAFAFA.toInt()
        }
        val bodyScan = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = bodyHitFrame,
            width = cw,
            height = ch,
            previousLuma = baseScan.nextLuma,
            baselineRedRatio = 0f,
            ignoreInnerRedDot = true
        )
        assertEquals(com.example.ffmusic.FfHitFeedback.BODY_CHEST_HIT, bodyScan.hitFeedback)

        // 5. Auto-locate circular Fire Button in bottom-right crop
        val fcW = 60
        val fcH = 60
        val fireCrop = IntArray(fcW * fcH) { darkArena }
        val targetCx = 36
        val targetCy = 34
        val ringR = 11
        for (y in 0 until fcH) {
            for (x in 0 until fcW) {
                val d = kotlin.math.hypot((x - targetCx).toDouble(), (y - targetCy).toDouble())
                if (d in (ringR - 1.5)..(ringR + 1.5) || d <= 3.5) {
                    fireCrop[y * fcW + x] = whiteBar
                }
            }
        }
        val fireBtn = com.example.ffmusic.FfLiveVisionAnalyzer.autoLocateFireButtonNormalized(
            argbPixels = fireCrop,
            cropW = fcW,
            cropH = fcH,
            cropStartXFrac = 0.68f,
            cropStartYFrac = 0.50f,
            cropWFrac = 0.30f,
            cropHFrac = 0.44f
        )
        assertTrue("Fire button ring must be detected", fireBtn.found)
        val expectedX = 0.68f + (36f / 60f) * 0.30f
        val expectedY = 0.50f + (34f / 60f) * 0.44f
        assertEquals(expectedX, fireBtn.xFraction, 0.04f)
        assertEquals(expectedY, fireBtn.yFraction, 0.04f)
    }

    @Test
    fun trainingGroundAndOverlayRecovery_detectsBrightGroundHpCornerRadarAndHudVisibility() {
        // 1. HP bar over bright Training Ground asphalt/stripes (minRowRatio > 0.24f, crisp bar contrast)
        val hpW = 100
        val hpH = 20
        val darkStripe = 0xFF3A3F45.toInt()
        val brightPavement = 0xFFDADCE0.toInt()
        val whiteHpBar = 0xFFF8FAFC.toInt()
        val brightGroundCrop = IntArray(hpW * hpH) { idx ->
            val x = idx % hpW
            if (x < 30) brightPavement else darkStripe // background rows = 0.30 bright ratio
        }
        for (y in 9..11) {
            for (x in 30..62) brightGroundCrop[y * hpW + x] = whiteHpBar // HP row jumps to 0.63
        }
        val tgHp = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBottomHpBarStatus(brightGroundCrop, hpW, hpH)
        assertTrue("HP bar over bright Training Ground pavement must be detected", tgHp.hasHpBar)

        // Uniform bright screen must still be rejected
        val uniformWhite = IntArray(hpW * hpH) { whiteHpBar }
        assertFalse(com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBottomHpBarStatus(uniformWhite, hpW, hpH).hasHpBar)

        // 2. Corner/offset Training Ground minimap self-arrow (~0.30 * minDim from center)
        val mw = 50
        val mh = 50
        val mapBg = 0xFF424844.toInt()
        val cyanSelf = 0xFF28D8FF.toInt()
        val tgMinimap = IntArray(mw * mh) { mapBg }
        // Place cyan self-arrow 15px above center (offset = 0.30 * 50)
        for (dy in 8..11) {
            for (dx in 23..27) tgMinimap[dy * mw + dx] = cyanSelf
        }
        val tgRadar = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeMinimapRadar(
            argbPixels = tgMinimap,
            width = mw,
            height = mh,
            baselineRedRatio = 0f
        )
        assertTrue("Offset Training Ground self arrow must detect minimap structure", tgRadar.hasMinimapStructure)

        // 3. Match latch stays alive on weapon HUD alone after match already started (survives respawn)
        assertTrue(
            com.example.ffmusic.FfLiveVisionAnalyzer.isMatchPositiveFrame(
                hpBarDetected = false,
                hasMinimapStructure = false,
                hasWeaponHud = true,
                wasInMatch = true
            )
        )
        assertFalse(
            com.example.ffmusic.FfLiveVisionAnalyzer.isMatchPositiveFrame(
                hpBarDetected = false,
                hasMinimapStructure = false,
                hasWeaponHud = true,
                wasInMatch = false
            )
        )

        // 4. False Training Ground STORE cart suppressed when injured/firing/damaged/locked
        assertTrue(
            com.example.ffmusic.FfLiveVisionAnalyzer.isEffectiveBuyPhase(
                inMatch = true,
                buyButtonDetected = true,
                enemyLocked = false,
                ammoChanged = false,
                damageDirection = com.example.ffmusic.FfRadarAlert.NONE,
                hasHpBar = true,
                hpFraction = 1.0f
            )
        )
        assertFalse(
            com.example.ffmusic.FfLiveVisionAnalyzer.isEffectiveBuyPhase(
                inMatch = true,
                buyButtonDetected = true,
                enemyLocked = false,
                ammoChanged = false,
                damageDirection = com.example.ffmusic.FfRadarAlert.NONE,
                hasHpBar = true,
                hpFraction = 0.55f
            )
        )
        assertFalse(
            com.example.ffmusic.FfLiveVisionAnalyzer.isEffectiveBuyPhase(
                inMatch = true,
                buyButtonDetected = true,
                enemyLocked = false,
                ammoChanged = true,
                damageDirection = com.example.ffmusic.FfRadarAlert.NONE,
                hasHpBar = false,
                hpFraction = 1.0f
            )
        )

        // 5. Pro HUD overlays show in landscape Free Fire / active session even without declined Vision consent
        assertTrue(
            com.example.ffmusic.FfProHudOverlays.shouldShowCombatOverlays(
                matchOnlyHud = true,
                isLandscape = true,
                visionActive = false,
                visionInMatch = false,
                freeFireDetected = true,
                sessionActive = false
            )
        )
        assertTrue(
            com.example.ffmusic.FfProHudOverlays.shouldShowCombatOverlays(
                matchOnlyHud = true,
                isLandscape = true,
                visionActive = false,
                visionInMatch = false,
                freeFireDetected = false,
                sessionActive = true
            )
        )
        // Turning Cast (Vision) ON in landscape must keep overlays visible even in Lobby / Custom HUD
        assertTrue(
            com.example.ffmusic.FfProHudOverlays.shouldShowCombatOverlays(
                matchOnlyHud = true,
                isLandscape = true,
                visionActive = true,
                visionInMatch = false,
                freeFireDetected = true,
                sessionActive = true
            )
        )
        assertFalse(
            com.example.ffmusic.FfProHudOverlays.shouldShowCombatOverlays(
                matchOnlyHud = true,
                isLandscape = false,
                visionActive = false,
                visionInMatch = false,
                freeFireDetected = true,
                sessionActive = true
            )
        )

        // 6. Realme/ColorOS sidebar packages ignored as transient
        assertTrue(
            com.example.ffmusic.FfDetectionStateMachine.isIgnoredPackage(
                "com.oplus.smartsidebar",
                "com.aistudio.naxoraweb.znkmtp"
            )
        )
        assertTrue(
            com.example.ffmusic.FfDetectionStateMachine.isIgnoredPackage(
                "com.coloros.smartsidebar",
                "com.aistudio.naxoraweb.znkmtp"
            )
        )
        assertTrue(
            com.example.ffmusic.FfDetectionStateMachine.isIgnoredPackage(
                "com.oplus.floatassistant",
                "com.aistudio.naxoraweb.znkmtp"
            )
        )
    }

    @Test
    fun liveVisionCalibrationAndPreview_preventsFalseRadarHandlesRotationAndPreviewHud() {
        // 1. Dynamic capture dimensions preserve orientation with even pixel bounds around 640px maxDim
        val (pW, pH, pDpi) = com.example.ffmusic.FfLiveVisionService.computeCaptureDimensions(1080, 2400, 440)
        assertTrue("Portrait capture must satisfy pH > pW", pH > pW)
        assertEquals(0, pW % 2)
        assertEquals(0, pH % 2)
        assertEquals(440, pDpi)

        val (lW, lH, _) = com.example.ffmusic.FfLiveVisionService.computeCaptureDimensions(2400, 1080, 440)
        assertTrue("Landscape capture must satisfy lW > lH", lW > lH)
        assertTrue("Landscape capture width must scale up >= 600px for crisp reticle/minimap", lW >= 600)
        assertEquals(0, lW % 2)
        assertEquals(0, lH % 2)

        // 2. Package detector handles standard + regional Free Fire package variants
        assertTrue(com.example.ffmusic.FfDetectionLogic.isFreeFirePackage("com.dts.freefiremax"))
        assertTrue(com.example.ffmusic.FfDetectionLogic.isFreeFirePackage("com.dts.freefireth"))
        assertTrue(com.example.ffmusic.FfDetectionLogic.isFreeFirePackage("com.dts.freefireindia"))
        assertFalse(com.example.ffmusic.FfDetectionLogic.isFreeFirePackage("com.dts.othergame"))

        // 3. Timed Overlay Self-Test preview shows overlays even in portrait & before Free Fire opens
        assertTrue(
            com.example.ffmusic.FfProHudOverlays.shouldShowCombatOverlays(
                matchOnlyHud = true,
                isLandscape = false,
                visionActive = false,
                visionInMatch = false,
                freeFireDetected = false,
                sessionActive = false,
                previewActive = true
            )
        )

        // 4. Tightened minimap radar rejects Frost Castle warm reddish-brown roof tiles while detecting pure crimson pings
        val mw = 80
        val mh = 80
        val snowTileBg = 0xFFD0D8E0.toInt()
        val warmBrownRoof = 0xFFC45C38.toInt()
        val frostCastleMap = IntArray(mw * mh) { snowTileBg }
        for (y in 20..50) {
            for (x in 8..22) {
                frostCastleMap[y * mw + x] = warmBrownRoof
            }
        }
        val frostRadar = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeMinimapRadar(
            argbPixels = frostCastleMap,
            width = mw,
            height = mh,
            baselineRedRatio = 0f
        )
        assertEquals("Warm brown roofs must NOT trigger radar alert", com.example.ffmusic.FfRadarAlert.NONE, frostRadar.alert)

        // 5. Tightened center reticle ignores peripheral red outfit/prop at 18% off-center on 160x100 ROI
        val rw = 160
        val rh = 100
        val neutralBg = 0xFF424C56.toInt()
        val brightRed = 0xFFE62020.toInt()
        val peripheralRedFrame = IntArray(rw * rh) { neutralBg }
        for (y in 10..28) {
            for (x in 126..146) {
                peripheralRedFrame[y * rw + x] = brightRed // >18% off center right
            }
        }
        val outerScan = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = peripheralRedFrame,
            width = rw,
            height = rh,
            previousLuma = null,
            baselineRedRatio = 0f,
            ignoreInnerRedDot = true
        )
        assertFalse("Peripheral red prop outside inner reticle must NOT lock enemy", outerScan.enemyLocked)

        // 6. Translucent CS BUY cart with crisp stroke (~11% fill density) passes analyzeBuyPhaseHud
        val bW = 40
        val bH = 36
        val csFreezeBg = 0xFF3E4B58.toInt()
        val crispWhite = 0xFFF2F5F8.toInt()
        val csBuyCrop = IntArray(bW * bH) { csFreezeBg }
        for (y in 8..26) {
            for (x in 8..30 step 3) {
                csBuyCrop[y * bW + x] = crispWhite
            }
        }
        assertTrue(com.example.ffmusic.FfLiveVisionAnalyzer.analyzeBuyPhaseHud(csBuyCrop, bW, bH))
    }

    @Test
    fun smartAutoAssist_flankMotionAndScopeInDetectors() {
        // 1. Default preferences turn Smart Auto-Assist features ON automatically
        val defaults = com.example.ffmusic.FfPreferencesState()
        assertTrue(defaults.hapticLockEnabled)
        assertTrue(defaults.autoAdaptiveTuning)
        assertTrue(defaults.sixthSenseFlankEnabled)

        // 2. Sixth-Sense Flank Detector: primes on frame 1, detects Left & Right flanks when camera steady, rejects camera pan
        val fw = 120
        val fh = 32
        val stillGray = 0xFF5A6470.toInt()
        val flashWhite = 0xFFE6EDF5.toInt()
        val baseBand = IntArray(fw * fh) { stillGray }
        val primeRes = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeFlankMotion(baseBand, fw, fh, null)
        assertEquals(com.example.ffmusic.FfRadarAlert.NONE, primeRes.flankAlert)

        // Localized Left flank movement with steady center -> LEFT
        val leftBand = baseBand.copyOf()
        for (y in 4 until fh - 4) {
            for (x in 8..22) {
                leftBand[y * fw + x] = flashWhite
            }
        }
        val leftRes = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeFlankMotion(leftBand, fw, fh, primeRes.nextBandLuma)
        assertEquals(com.example.ffmusic.FfRadarAlert.LEFT, leftRes.flankAlert)

        // Localized Right flank movement with steady center -> RIGHT
        val rightBand = baseBand.copyOf()
        for (y in 4 until fh - 4) {
            for (x in 96..110) {
                rightBand[y * fw + x] = flashWhite
            }
        }
        val rightRes = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeFlankMotion(rightBand, fw, fh, primeRes.nextBandLuma)
        assertEquals(com.example.ffmusic.FfRadarAlert.RIGHT, rightRes.flankAlert)

        // Camera pan (entire band including center moves) -> NONE
        val panBand = IntArray(fw * fh) { flashWhite }
        val panRes = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeFlankMotion(panBand, fw, fh, primeRes.nextBandLuma)
        assertEquals(com.example.ffmusic.FfRadarAlert.NONE, panRes.flankAlert)

        // 3. ADS Scope-In Detector: rejects hip-fire open scene, detects Sniper vignette & 2x/4x reticle cross-axes
        val sw = 80
        val sh = 60
        val openFrame = IntArray(sw * sh) { 0xFF708090.toInt() }
        assertFalse(com.example.ffmusic.FfLiveVisionAnalyzer.analyzeScopeInState(openFrame, sw, sh))

        // Sniper dark outer vignette corners with bright center bore -> true
        val sniperVignette = IntArray(sw * sh) { 0xFF14181E.toInt() }
        val cx = sw / 2
        val cy = sh / 2
        for (y in (cy - 14)..(cy + 14)) {
            for (x in (cx - 18)..(cx + 18)) {
                sniperVignette[y * sw + x] = 0xFF98AAB8.toInt()
            }
        }
        assertTrue(com.example.ffmusic.FfLiveVisionAnalyzer.analyzeScopeInState(sniperVignette, sw, sh))

        // Crisp 2x/4x dark cross-axis reticle lines -> true
        val scopedCross = openFrame.copyOf()
        val darkReticle = 0xFF181C22.toInt()
        for (x in 8 until sw - 8) {
            scopedCross[cy * sw + x] = darkReticle
        }
        for (y in 6 until sh - 6) {
            scopedCross[y * sw + cx] = darkReticle
        }
        assertTrue(com.example.ffmusic.FfLiveVisionAnalyzer.analyzeScopeInState(scopedCross, sw, sh))
    }

    @Test
    fun castOverlayResponseAndSnap_verifiesBusTranslucentSnapAndCleanRadar() {
        // 1. Live fire-snap feedback bus emits event and clears on reset
        com.example.ffmusic.FfLiveVisionBus.reset()
        assertEquals(null, com.example.ffmusic.FfLiveVisionBus.fireSnapEvent.value)
        com.example.ffmusic.FfLiveVisionBus.emitFireSnapFeedback("Fire Ring snapped (52%)!")
        assertEquals("Fire Ring snapped (52%)!", com.example.ffmusic.FfLiveVisionBus.fireSnapEvent.value?.second)
        com.example.ffmusic.FfLiveVisionBus.reset()
        assertEquals(null, com.example.ffmusic.FfLiveVisionBus.fireSnapEvent.value)

        // 2. Translucent custom-HUD fire button (~RGB 168) is detected by relaxed snap thresholds
        val fcW = 60
        val fcH = 60
        val darkArena = 0xFF1A222C.toInt()
        val translucentBtn = 0xFFA8B0B8.toInt()
        val fireCrop = IntArray(fcW * fcH) { darkArena }
        val targetCx = 35
        val targetCy = 32
        val ringR = 11
        for (y in 0 until fcH) {
            for (x in 0 until fcW) {
                val d = kotlin.math.hypot((x - targetCx).toDouble(), (y - targetCy).toDouble())
                if (d in (ringR - 1.5)..(ringR + 1.5) || d <= 3.5) {
                    fireCrop[y * fcW + x] = translucentBtn
                }
            }
        }
        val fireBtn = com.example.ffmusic.FfLiveVisionAnalyzer.autoLocateFireButtonNormalized(
            argbPixels = fireCrop,
            cropW = fcW,
            cropH = fcH,
            cropStartXFrac = 0.68f,
            cropStartYFrac = 0.50f,
            cropWFrac = 0.30f,
            cropHFrac = 0.44f
        )
        assertTrue("Translucent custom HUD fire button must be detected", fireBtn.found)

        // 3. Small 10-pixel crimson speck on 80x80 CS minimap must NOT trigger false radar ping
        val mw = 80
        val mh = 80
        val csMapBg = 0xFF3E4A56.toInt()
        val crimsonSpec = 0xFFDC2626.toInt()
        val csMap = IntArray(mw * mh) { csMapBg }
        for (y in 20..21) {
            for (x in 10..14) {
                csMap[y * mw + x] = crimsonSpec // 10 pixels < minRedCount(13)
            }
        }
        val quietRadar = com.example.ffmusic.FfLiveVisionAnalyzer.analyzeMinimapRadar(
            argbPixels = csMap,
            width = mw,
            height = mh,
            baselineRedRatio = 0f
        )
        assertEquals("Tiny CS UI specks must not trigger false radar ping", com.example.ffmusic.FfRadarAlert.NONE, quietRadar.alert)
    }

    @Test
    fun fullMatchReport_calculatesAllSixSlidersOvershootSoftenAndRecalculatesBallistics() {
        val metrics = com.example.ffmusic.FfHardwareMetrics(
            refreshRateHz = 120f,
            densityDpi = 440,
            xdpi = 420f,
            ydpi = 420f,
            widthPx = 2400,
            heightPx = 1080,
            diagonalInches = 6.7f,
            smallestWidthDp = 392,
            totalRamGb = 8.0f,
            availRamGb = 4.2f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = com.example.ffmusic.FfHardwareTier.PRO_120HZ
        )
        val baseProfile = com.example.ffmusic.FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = com.example.ffmusic.FfPlayStyle.SMG_RUSH,
            clawMode = com.example.ffmusic.FfClawMode.TWO_THUMB
        )

        // 1. Chest-heavy match -> positive boost across ALL 6 sliders + high confidence
        val chestReport = com.example.ffmusic.FfMatchReportAdvisor.buildReport(
            nowMs = 1_700_000_000_000L,
            matchDurationSec = 95,
            headHits = 1,
            bodyHits = 5,
            fightsCount = 4,
            radarAlertsCount = 3,
            primaryWeaponLabel = "SMG",
            currentProfile = baseProfile
        )
        assertEquals(8, chestReport.recommendedDelta)
        assertEquals(baseProfile.general + 8, chestReport.suggestedGeneral)
        assertTrue(chestReport.suggestedSniperScope > baseProfile.sniperScope)
        assertTrue(chestReport.suggestedFreeLook > baseProfile.freeLook)
        assertTrue(chestReport.confidencePct >= 85)

        // 2. Recoil-overshoot match -> negative delta recommendation
        val overshootReport = com.example.ffmusic.FfMatchReportAdvisor.buildReport(
            nowMs = 1_700_000_010_000L,
            matchDurationSec = 70,
            headHits = 0,
            bodyHits = 0,
            fightsCount = 3,
            radarAlertsCount = 1,
            primaryWeaponLabel = "AR",
            currentProfile = baseProfile,
            recoilOvershoots = 4
        )
        assertEquals(-5, overshootReport.recommendedDelta)
        assertTrue(overshootReport.suggestedGeneral < baseProfile.general)

        // 3. Serialization round-trip + Clipboard formatting + full Drag-Arc ballistics recalculation
        val roundTrip = com.example.ffmusic.FfMatchReportAdvisor.deserializeReport(
            com.example.ffmusic.FfMatchReportAdvisor.serializeReport(chestReport)
        )
        assertEquals(chestReport.suggestedSniperScope, roundTrip?.suggestedSniperScope)
        assertEquals(chestReport.suggestedFreeLook, roundTrip?.suggestedFreeLook)
        assertEquals(chestReport.confidencePct, roundTrip?.confidencePct)

        val clipText = com.example.ffmusic.FfMatchReportAdvisor.formatReportForClipboard(chestReport)
        assertTrue(clipText.contains("Sniper(AWM)="))
        assertTrue(clipText.contains("Free Look="))

        val applied = com.example.ffmusic.FfMatchReportAdvisor.applyDeltaToProfile(
            profile = baseProfile,
            generalDelta = chestReport.recommendedDelta,
            metrics = metrics,
            activeRange = com.example.ffmusic.FfEngagementRange.CLOSE_10M
        )
        assertEquals(baseProfile.general + 8, applied.general)
        assertTrue(applied.closeDragMm < baseProfile.closeDragMm)
        assertTrue(applied.pitchDegPerMm > baseProfile.pitchDegPerMm)
    }
}
