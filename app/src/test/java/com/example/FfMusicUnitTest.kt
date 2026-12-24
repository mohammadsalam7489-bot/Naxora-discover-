package com.example

import com.example.ffmusic.FfCastPlaystyleClassifier
import com.example.ffmusic.FfClawMode
import com.example.ffmusic.FfDetectionEvent
import com.example.ffmusic.FfDetectionLogic
import com.example.ffmusic.FfDetectionStateMachine
import com.example.ffmusic.FfEngagementRange
import com.example.ffmusic.FfForegroundTracker
import com.example.ffmusic.FfHardwareInspector
import com.example.ffmusic.FfHardwareMetrics
import com.example.ffmusic.FfHardwareTier
import com.example.ffmusic.FfHitFeedback
import com.example.ffmusic.FfLiveVisionAnalyzer
import com.example.ffmusic.FfLiveVisionBus
import com.example.ffmusic.FfLiveVisionService
import com.example.ffmusic.FfMatchReportAdvisor
import com.example.ffmusic.FfAxisQuality
import com.example.ffmusic.FfCalibrationMission
import com.example.ffmusic.FfCurrentFfBaseline
import com.example.ffmusic.FfMissionSensitivitySolver
import com.example.ffmusic.FfMissionTelemetry
import com.example.ffmusic.FfMissionTracker
import com.example.ffmusic.FfVerifyEngine
import com.example.ffmusic.FfVerifyVerdict
import com.example.ffmusic.FfPlayStyle
import com.example.ffmusic.FfPlaystyleSessionTelemetry
import com.example.ffmusic.FfPreferencesState
import com.example.ffmusic.FfSensitivityCalculator
import com.example.ffmusic.FfSwipeSample
import com.example.ffmusic.FfSwipeVerdict
import com.example.ffmusic.FfWeaponClass
import com.example.ffmusic.FfWeaponSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FfMusicUnitTest {

    @Test
    fun detectionStateMachineAndTrackerBehaveProperly() {
        val sm = FfDetectionStateMachine(closeGraceMs = 8_000L)
        assertTrue(FfDetectionLogic.isFreeFirePackage("com.dts.freefiremax"))
        assertTrue(FfDetectionLogic.isFreeFirePackage("com.dts.freefireth"))
        assertFalse(FfDetectionLogic.isFreeFirePackage("com.dts.othergame"))

        val ev1 = sm.onForegroundPackage(true, "com.dts.freefiremax", 1_000L)
        assertTrue(ev1 is FfDetectionEvent.ShowDetectedNotification)

        // System overlay should NOT stop session
        val evTransient = sm.onForegroundPackage(true, "com.android.systemui", 3_000L)
        assertEquals(FfDetectionEvent.NoOp, evTransient)
        assertTrue(sm.isCurrentlyInFreeFire)

        // Non-FF app stops only after grace
        assertEquals(FfDetectionEvent.NoOp, sm.onForegroundPackage(true, "com.android.chrome", 5_000L))
        assertEquals(FfDetectionEvent.StopSessionAndPause, sm.onForegroundPackage(true, "com.android.chrome", 14_000L))
        assertFalse(sm.isCurrentlyInFreeFire)

        val tracker = FfForegroundTracker("com.aistudio.naxoraweb.znkmtp")
        tracker.onResumed("com.dts.freefireth", 1_000L)
        tracker.onResumed("com.oplus.games", 2_000L) // ignored transient overlay
        assertEquals("com.dts.freefireth", tracker.resolveActivePackage())
        tracker.onStopped("com.dts.freefireth", 3_000L)
        assertEquals(FfForegroundTracker.STOPPED_SENTINEL, tracker.resolveActivePackage())
    }

    @Test
    fun liveVisionDetectsMatchHudScopePanSpeedAndCaptureDims() {
        val (pW, pH, _) = FfLiveVisionService.computeCaptureDimensions(1080, 2400, 440)
        assertTrue(pH > pW)
        val (lW, lH, _) = FfLiveVisionService.computeCaptureDimensions(2400, 1080, 440)
        assertTrue(lW > lH)

        // Scope vignette frame
        val sw = 48
        val sh = 36
        val scopeFrame = IntArray(sw * sh) { idx ->
            val x = idx % sw
            val y = idx / sw
            val isCenter = kotlin.math.abs(x - sw / 2) <= 10 && kotlin.math.abs(y - sh / 2) <= 8
            if (isCenter) 0xFFCCDDEE.toInt() else 0xFF0A0A0C.toInt()
        }
        assertTrue(FfLiveVisionAnalyzer.analyzeScopeInState(scopeFrame, sw, sh))

        // Open bright landscape without vignette is NOT scoped
        val openFrame = IntArray(sw * sh) { 0xFF90B0D0.toInt() }
        assertFalse(FfLiveVisionAnalyzer.analyzeScopeInState(openFrame, sw, sh))

        // Camera pan detector distinguishes motion shift vs static frame
        val fw = 60
        val fh = 24
        val frameA = IntArray(fw * fh) { idx ->
            val x = idx % fw
            val shade = if (x % 8 < 4) 0x40 else 0xC0
            (0xFF shl 24) or (shade shl 16) or (shade shl 8) or shade
        }
        val frameB = IntArray(fw * fh) { idx ->
            val x = (idx % fw) + 3
            val shade = if (x % 8 < 4) 0x40 else 0xC0
            (0xFF shl 24) or (shade shl 16) or (shade shl 8) or shade
        }
        val prime = FfLiveVisionAnalyzer.analyzeCameraPanSpeed(frameA, fw, fh, null)
        assertFalse(prime.isCameraTurning)
        val moved = FfLiveVisionAnalyzer.analyzeCameraPanSpeed(frameB, fw, fh, prime.nextBandLuma)
        assertTrue(moved.isCameraTurning)
        assertTrue(moved.panMotionScore > 0.25f)
    }

    @Test
    fun fiveMissionStateMachineProgressesAndSolvesPerAxisSensitivity() {
        val tracker = FfMissionTracker()
        assertEquals(FfCalibrationMission.M1_CAMERA_PAN, tracker.currentMission)
        var t = 1_000L

        // Mission 1: 15 turns completes M1 -> M2
        repeat(15) {
            t += 100L
            val done = tracker.recordFrame(
                nowMs = t,
                inActiveGameplay = true,
                isTurning = true,
                panScore = 0.20f, // slow pan
                isScopedIn = false,
                weaponClass = FfWeaponClass.UNKNOWN,
                shotFiredNow = false,
                shotDurationMs = 0L,
                recoilOverrunNow = false,
                hitFeedback = FfHitFeedback.NONE
            )
            assertFalse(done)
        }
        assertEquals(FfCalibrationMission.M2_CLOSE_HIPFIRE, tracker.currentMission)
        assertEquals(1, tracker.completedMissionsCount)

        // Scoped shots MUST NOT count toward M2_CLOSE_HIPFIRE
        t += 600L
        tracker.recordFrame(
            nowMs = t,
            inActiveGameplay = true,
            isTurning = false,
            panScore = 0f,
            isScopedIn = true,
            weaponClass = FfWeaponClass.SMG_RUSH,
            shotFiredNow = true,
            shotDurationMs = 150L,
            recoilOverrunNow = false,
            hitFeedback = FfHitFeedback.BODY_CHEST_HIT
        )
        assertEquals(0, tracker.currentStepProgress)

        // 8 unscoped close SMG shots/hits complete M2 -> M3
        repeat(8) {
            t += 600L
            tracker.recordFrame(
                nowMs = t,
                inActiveGameplay = true,
                isTurning = false,
                panScore = 0.22f,
                isScopedIn = false,
                weaponClass = FfWeaponClass.SMG_RUSH,
                shotFiredNow = true,
                shotDurationMs = 190L,
                recoilOverrunNow = false,
                hitFeedback = FfHitFeedback.BODY_CHEST_HIT
            )
        }
        assertEquals(FfCalibrationMission.M3_SCOPE_2X, tracker.currentMission)
        assertEquals(2, tracker.completedMissionsCount)

        // Unscoped shots MUST NOT count toward M3_SCOPE_2X
        t += 600L
        tracker.recordFrame(
            nowMs = t,
            inActiveGameplay = true,
            isTurning = false,
            panScore = 0f,
            isScopedIn = false,
            weaponClass = FfWeaponClass.AR_RIFLE,
            shotFiredNow = true,
            shotDurationMs = 280L,
            recoilOverrunNow = false,
            hitFeedback = FfHitFeedback.NONE
        )
        assertEquals(0, tracker.currentStepProgress)

        // 6 scoped bursts complete M3 -> M4
        repeat(6) {
            t += 600L
            tracker.recordFrame(
                nowMs = t,
                inActiveGameplay = true,
                isTurning = false,
                panScore = 0.30f,
                isScopedIn = true,
                weaponClass = FfWeaponClass.AR_RIFLE,
                shotFiredNow = true,
                shotDurationMs = 380L,
                recoilOverrunNow = true,
                hitFeedback = FfHitFeedback.HEADSHOT_CONFIRMED
            )
        }
        assertEquals(FfCalibrationMission.M4_SCOPE_4X, tracker.currentMission)

        // 6 scoped bursts complete M4 -> M5
        repeat(6) {
            t += 600L
            tracker.recordFrame(
                nowMs = t,
                inActiveGameplay = true,
                isTurning = false,
                panScore = 0.30f,
                isScopedIn = true,
                weaponClass = FfWeaponClass.AR_RIFLE,
                shotFiredNow = true,
                shotDurationMs = 300L,
                recoilOverrunNow = false,
                hitFeedback = FfHitFeedback.BODY_CHEST_HIT
            )
        }
        assertEquals(FfCalibrationMission.M5_AWM_VERIFY, tracker.currentMission)

        // 5 AWM scoped shots finish all 5 missions
        repeat(4) {
            t += 600L
            assertFalse(
                tracker.recordFrame(
                    nowMs = t,
                    inActiveGameplay = true,
                    isTurning = true,
                    panScore = 0.22f,
                    isScopedIn = true,
                    weaponClass = FfWeaponClass.SNIPER_MR,
                    shotFiredNow = true,
                    shotDurationMs = 110L,
                    recoilOverrunNow = false,
                    hitFeedback = FfHitFeedback.HEADSHOT_CONFIRMED
                )
            )
        }
        t += 600L
        assertTrue(
            tracker.recordFrame(
                nowMs = t,
                inActiveGameplay = true,
                isTurning = true,
                panScore = 0.22f,
                isScopedIn = true,
                weaponClass = FfWeaponClass.SNIPER_MR,
                shotFiredNow = true,
                shotDurationMs = 110L,
                recoilOverrunNow = false,
                hitFeedback = FfHitFeedback.HEADSHOT_CONFIRMED
            )
        )
        assertEquals(FfCalibrationMission.COMPLETED, tracker.currentMission)
        assertEquals(5, tracker.completedMissionsCount)
        assertEquals(100, tracker.overallProgressPct())

        val metrics = FfHardwareMetrics(
            refreshRateHz = 120f,
            densityDpi = 440,
            xdpi = 440f,
            ydpi = 440f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.7f,
            smallestWidthDp = 392,
            totalRamGb = 8.0f,
            availRamGb = 4.0f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = FfHardwareTier.PRO_120HZ
        )
        val baseProfile = FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = FfPlayStyle.ALL_ROUNDER,
            clawMode = FfClawMode.TWO_THUMB
        )
        val snap = tracker.buildTelemetrySnapshot(
            durationSec = 70,
            sessionModeLabel = "Training",
            avgMatchFps = 60,
            fpsDropPct = 0,
            primaryWeaponLabel = "SMG"
        )
        val report = FfMissionSensitivitySolver.solveFromMissionTelemetry(
            nowMs = t,
            m = snap,
            baseProfile = baseProfile,
            metrics = metrics
        )
        assertTrue(report.isMissionConfirmed)
        assertEquals(5, report.missionsCompleted)
        assertEquals(0, report.skippedMissionsCount)
        assertTrue(report.confidencePct in 65..86)
        // Slow pan + body lock in M2 boosts General/RedDot, while recoil overruns in M3 trim 2x Scope
        assertTrue(report.suggestedGeneral > baseProfile.general)
        assertTrue(report.suggestedSniperScope > baseProfile.sniperScope)

        // Independent axis isolation check: changing M3 overruns moves 2x without moving General
        val cleanM3 = FfMissionSensitivitySolver.solveFromMissionTelemetry(
            nowMs = t,
            m = FfMissionTelemetry(completedMissions = 5, m3Bursts = 6, m3RecoilOverruns = 0),
            baseProfile = baseProfile,
            metrics = metrics
        )
        val messyM3 = FfMissionSensitivitySolver.solveFromMissionTelemetry(
            nowMs = t,
            m = FfMissionTelemetry(completedMissions = 5, m3Bursts = 6, m3RecoilOverruns = 3),
            baseProfile = baseProfile,
            metrics = metrics
        )
        assertEquals(cleanM3.suggestedGeneral, messyM3.suggestedGeneral)
        assertTrue(messyM3.suggestedScope2x < cleanM3.suggestedScope2x)
    }

    @Test
    fun baselineAnchoringAndVerifyComparisonWorkProperly() {
        val metrics = FfHardwareMetrics(
            refreshRateHz = 90f,
            densityDpi = 420,
            xdpi = 420f,
            ydpi = 420f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.6f,
            smallestWidthDp = 411,
            totalRamGb = 6.0f,
            availRamGb = 3.0f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = FfHardwareTier.SMOOTH_90HZ
        )
        val baseProfile = FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = FfPlayStyle.ALL_ROUNDER,
            clawMode = FfClawMode.TWO_THUMB
        )
        val userSens = FfCurrentFfBaseline(
            general = 132,
            redDot = 120,
            scope2x = 110,
            scope4x = 92,
            sniperScope = 68,
            freeLook = 125,
            fireButtonPct = 56
        )
        val ser = FfVerifyEngine.serializeCurrentBaseline(userSens)
        val decoded = FfVerifyEngine.deserializeCurrentBaseline(ser)
        assertEquals(userSens, decoded)

        val baselineRun = FfMissionSensitivitySolver.solveFromMissionTelemetry(
            nowMs = 1_000L,
            m = FfMissionTelemetry(
                completedMissions = 5,
                m1AvgPanScore = 0.20f, // slow -> +7
                m1TurnSamples = 15,
                m2Shots = 8,
                m2HeadHits = 2,
                m2BodyHits = 6, // 25% HS -> +10
                m3Bursts = 6,
                m3RecoilOverruns = 4
            ),
            baseProfile = baseProfile,
            metrics = metrics,
            userCurrentBaseline = decoded
        )
        // Must anchor directly to 132 (NOT default 172+)
        assertEquals(132, baselineRun.currentGeneral)
        assertEquals(149, baselineRun.suggestedGeneral)
        assertEquals(103, baselineRun.suggestedScope2x) // 110 - 7 recoil

        val improvedVerifyRun = baselineRun.copy(
            headHits = 6,
            bodyHits = 2,
            recoilOvershoots = 1
        )
        val improvedCmp = FfVerifyEngine.compareBaselineVsVerify(2_000L, baselineRun, improvedVerifyRun)
        assertEquals(FfVerifyVerdict.IMPROVED, improvedCmp.verdict)
        assertEquals(50, improvedCmp.headshotDeltaPct)
        assertEquals(-3, improvedCmp.recoilDelta)

        val cmpRoundTrip = FfVerifyEngine.deserializeComparison(FfVerifyEngine.serializeComparison(improvedCmp))
        assertEquals(improvedCmp.verdict, cmpRoundTrip?.verdict)
        assertEquals(improvedCmp.verifyHeadshotPct, cmpRoundTrip?.verifyHeadshotPct)

        val regressedVerifyRun = baselineRun.copy(
            headHits = 0,
            bodyHits = 8,
            recoilOvershoots = 6
        )
        val regressedCmp = FfVerifyEngine.compareBaselineVsVerify(3_000L, baselineRun, regressedVerifyRun)
        assertEquals(FfVerifyVerdict.REGRESSED, regressedCmp.verdict)
    }

    @Test
    fun playstyleClassifierAndReportSynthesizeTailoredSensitivity() {
        val metrics = FfHardwareMetrics(
            refreshRateHz = 120f,
            densityDpi = 440,
            xdpi = 440f,
            ydpi = 440f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.7f,
            smallestWidthDp = 392,
            totalRamGb = 8.0f,
            availRamGb = 4.0f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = FfHardwareTier.PRO_120HZ
        )
        val baseProfile = FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = FfPlayStyle.ALL_ROUNDER,
            clawMode = FfClawMode.TWO_THUMB
        )

        // 1) Body-lock heavy SMG close rusher on lagging 38 FPS -> must recommend higher General/RedDot
        val smgBodyTelemetry = FfPlaystyleSessionTelemetry(
            durationSec = 75,
            sessionModeLabel = "Training",
            fightsCount = 5,
            headHits = 2,
            bodyHits = 9,
            shortTapBursts = 2,
            longSprayBursts = 6,
            recoilOverruns = 1,
            smgSharePct = 78,
            arSharePct = 15,
            scopedInPct = 10,
            closeRangePct = 70,
            midRangePct = 25,
            longRangePct = 5,
            avgCameraPanScore = 0.26f,
            avgMatchFps = 38,
            fpsDropPct = 40,
            primaryWeaponLabel = "SMG"
        )
        val smgReport = FfMatchReportAdvisor.buildCastPlaystyleReport(
            nowMs = 1_700_000_000_000L,
            telemetry = smgBodyTelemetry,
            currentProfile = baseProfile,
            metrics = metrics
        )
        assertEquals(FfPlayStyle.SMG_RUSH.id, smgReport.resolvedPlayStyleId)
        assertTrue(smgReport.suggestedGeneral > baseProfile.general)
        assertTrue(smgReport.confidencePct in 30..65)

        // 2) Fast camera AR controller with recoil overruns -> trims General/2x compared to slow SMG rusher
        val arOvershootTelemetry = FfPlaystyleSessionTelemetry(
            durationSec = 85,
            sessionModeLabel = "Match",
            fightsCount = 4,
            headHits = 3,
            bodyHits = 2,
            shortTapBursts = 1,
            longSprayBursts = 7,
            recoilOverruns = 5,
            arSharePct = 75,
            scopedInPct = 42,
            closeRangePct = 10,
            midRangePct = 60,
            longRangePct = 30,
            avgCameraPanScore = 0.65f,
            avgMatchFps = 60,
            fpsDropPct = 0,
            primaryWeaponLabel = "AR"
        )
        val arReport = FfMatchReportAdvisor.buildCastPlaystyleReport(
            nowMs = 1_700_000_005_000L,
            telemetry = arOvershootTelemetry,
            currentProfile = baseProfile,
            metrics = metrics
        )
        assertEquals(FfPlayStyle.AR_SPRAY.id, arReport.resolvedPlayStyleId)
        assertTrue(arReport.suggestedGeneral < smgReport.suggestedGeneral)

        // 3) Serialization round-trip & clipboard output
        val roundTrip = FfMatchReportAdvisor.deserializeReport(FfMatchReportAdvisor.serializeReport(smgReport))
        assertNotNull(roundTrip)
        assertEquals(smgReport.suggestedGeneral, roundTrip?.suggestedGeneral)
        assertEquals(smgReport.isMissionConfirmed, roundTrip?.isMissionConfirmed)
        assertEquals(smgReport.missionsCompleted, roundTrip?.missionsCompleted)

        val clip = FfMatchReportAdvisor.formatReportForClipboard(smgReport)
        assertTrue(clip.contains("General=${smgReport.suggestedGeneral}"))
        assertTrue(clip.contains("Sniper(AWM)=${smgReport.suggestedSniperScope}"))

        // 4) Swipe calibration evaluation & serialization round-trip
        val swipe = FfSwipeSample(dxPx = 10f, dyPx = -280f, durationMs = 120L, lateHalfAccelRatio = 1.2f)
        val eval = FfSensitivityCalculator.evaluateSingleSwipe(swipe, metrics, 19.5f, FfEngagementRange.MID_35M)
        assertEquals(FfSwipeVerdict.HEADSHOT_LOCK, eval.verdict)

        val swipeRoundTrip = FfSensitivityCalculator.deserializeSwipes(FfSensitivityCalculator.serializeSwipes(listOf(swipe)))
        assertEquals(1, swipeRoundTrip.size)
        assertEquals(-280f, swipeRoundTrip.first().dyPx, 0.5f)
    }

    @Test
    fun skippedMissionsNeverInflateConfidenceAndFreezeUnmeasuredAxes() {
        val tracker = FfMissionTracker()
        repeat(4) {
            assertFalse(tracker.forceCompleteCurrentMission())
        }
        assertTrue(tracker.forceCompleteCurrentMission())
        assertEquals(FfCalibrationMission.COMPLETED, tracker.currentMission)
        assertEquals(0, tracker.completedMissionsCount)
        assertEquals(5, tracker.skippedMissionsCount)
        assertEquals(100, tracker.overallProgressPct())

        val metrics = FfHardwareMetrics(
            refreshRateHz = 90f,
            densityDpi = 420,
            xdpi = 420f,
            ydpi = 420f,
            widthPx = 1080,
            heightPx = 2400,
            diagonalInches = 6.6f,
            smallestWidthDp = 411,
            totalRamGb = 6.0f,
            availRamGb = 3.0f,
            cpuCores = 8,
            touchSlopPx = 24,
            tier = FfHardwareTier.SMOOTH_90HZ
        )
        val baseProfile = FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = FfPlayStyle.ALL_ROUNDER,
            clawMode = FfClawMode.TWO_THUMB
        )
        val userSens = FfCurrentFfBaseline(
            general = 140,
            redDot = 128,
            scope2x = 112,
            scope4x = 96,
            sniperScope = 70,
            freeLook = 130,
            fireButtonPct = 54
        )
        val snap = tracker.buildTelemetrySnapshot(
            durationSec = 10,
            sessionModeLabel = "Training",
            avgMatchFps = 40,
            fpsDropPct = 15,
            primaryWeaponLabel = "HUD",
            hudHealthNote = "Custom HUD (fallback active)"
        )
        val report = FfMissionSensitivitySolver.solveFromMissionTelemetry(
            nowMs = 9_000L,
            m = snap,
            baseProfile = baseProfile,
            metrics = metrics,
            userCurrentBaseline = userSens
        )
        assertFalse(report.isMissionConfirmed)
        assertEquals(0, report.missionsCompleted)
        assertEquals(5, report.skippedMissionsCount)
        assertEquals(0, report.confidencePct)
        assertEquals("NO REAL DATA", report.dataQualityLabel)
        // Every single axis must stay strictly frozen at user baseline
        assertEquals(userSens.general, report.suggestedGeneral)
        assertEquals(userSens.redDot, report.suggestedRedDot)
        assertEquals(userSens.scope2x, report.suggestedScope2x)
        assertEquals(userSens.scope4x, report.suggestedScope4x)
        assertEquals(userSens.sniperScope, report.suggestedSniperScope)
        assertEquals(userSens.freeLook, report.suggestedFreeLook)
        assertEquals(FfAxisQuality.SKIPPED, report.generalStatus)
        assertEquals(FfAxisQuality.SKIPPED, report.redDotStatus)
        assertEquals(FfAxisQuality.SKIPPED, report.scope2xStatus)
        assertEquals(FfAxisQuality.SKIPPED, report.scope4xStatus)
        assertEquals(FfAxisQuality.SKIPPED, report.sniperStatus)
        assertEquals(FfAxisQuality.SKIPPED, report.freeLookStatus)

        // Round-trip serialization preserves honest telemetry fields
        val decoded = FfMatchReportAdvisor.deserializeReport(FfMatchReportAdvisor.serializeReport(report))
        assertNotNull(decoded)
        assertEquals(5, decoded?.skippedMissionsCount)
        assertEquals("NO REAL DATA", decoded?.dataQualityLabel)
        assertEquals(report.rawEvidenceSummary, decoded?.rawEvidenceSummary)
        assertEquals(FfAxisQuality.SKIPPED, decoded?.generalStatus)
        assertEquals(FfAxisQuality.SKIPPED, decoded?.scope2xStatus)
        assertEquals(FfAxisQuality.SKIPPED, decoded?.freeLookStatus)
    }

    @Test
    fun preferencesDefaultsContainZeroMusicOrHackState() {
        val defaults = FfPreferencesState()
        assertFalse(defaults.autoPromptOnFfLaunch)
        assertTrue(defaults.showFloatingPill)
    }
}
