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
}
