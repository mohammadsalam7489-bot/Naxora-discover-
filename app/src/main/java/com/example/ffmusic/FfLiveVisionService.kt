package com.example.ffmusic

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.view.Display
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Dedicated [MediaProjection] Foreground Service (`foregroundServiceType = "mediaProjection"`)
 * powering the 5-Mission Guided Cast Sensitivity Coach:
 * - Observes Free Fire Training Ground or Matches cleanly via screen cast pixels
 * - Drives [FfMissionTracker] through 5 isolated calibration missions (Turns -> Close Hipfire ->
 *   2x Scope -> 4x Scope -> AWM Quick-Shot)
 * - Auto-unlocks the final Verified 6-Slider + Fire Button % result card on completion without
 *   any manual +/- adjustment guesswork
 */
class FfLiveVisionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var displayManager: DisplayManager? = null
    private var isDisplayListenerRegistered = false

    private var overlayPill: FfCastOverlayPill? = null
    private val missionTracker = FfMissionTracker()

    @Volatile private var capW = 0
    @Volatile private var capH = 0
    @Volatile private var capDpi = 0
    @Volatile private var currentPrefs: FfPreferencesState = FfPreferencesState()
    @Volatile private var isCapturingActive = false
    @Volatile private var autoCompletionTriggered = false

    // Session timing & FPS measurement
    @Volatile private var lastAnalyzedAtMs = 0L
    @Volatile private var prevFrameAtMs = 0L
    @Volatile private var fpsSamplesSum = 0
    @Volatile private var fpsSamplesCount = 0
    @Volatile private var fpsDropCount = 0
    @Volatile private var currentSmoothedFps = 60

    // Match / Training state latches
    @Volatile private var inMatchHoldUntilMs = 0L
    @Volatile private var matchConsecutiveHits = 0
    @Volatile private var matchStartedAtMs = 0L
    @Volatile private var wasInMatch = false
    @Volatile private var trainingShapeHits = 0
    @Volatile private var regularMapHits = 0

    // Combat & Burst cadence latches
    @Volatile private var firingStartedAtMs = 0L
    @Volatile private var lastAmmoFluxAtMs = 0L
    @Volatile private var burstCountedOverrun = false
    @Volatile private var lastHitRecordedAtMs = 0L
    @Volatile private var scopeConsecutiveHits = 0
    @Volatile private var scopeHoldUntilMs = 0L

    // Summary counters for live HUD & telemetry fallback
    @Volatile private var sessionHeadHits = 0
    @Volatile private var sessionBodyHits = 0
    @Volatile private var panScoreSum = 0f
    @Volatile private var panSamplesCount = 0
    @Volatile private var latchedWeaponClass: FfWeaponClass = FfWeaponClass.UNKNOWN
    @Volatile private var lastPrimaryWeaponClass: FfWeaponClass = FfWeaponClass.UNKNOWN
    @Volatile private var lastSessionMode: FfSessionMode = FfSessionMode.STANDBY

    private var previousLuma: ByteArray? = null
    private var previousBandLuma: ByteArray? = null
    private var previousAmmoMask: ByteArray? = null
    private var baselineRedRatio = 0f
    private var prevCenterMeanLuma = -1f
    @Volatile private var validHudFrames = 0
    @Volatile private var fallbackHudFrames = 0
    private var reusableRoiPixels = IntArray(0)
    private var reusableMinimapPixels = IntArray(0)
    private var reusableHpPixels = IntArray(0)
    private var reusableWeaponPixels = IntArray(0)
    private var reusableBuyPixels = IntArray(0)
    private var reusablePanPixels = IntArray(0)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            handleManualStopOrLoss()
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && isCapturingActive) {
                captureHandler?.post { ensureCaptureDimensionsCurrent() }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        FfMusicRuntimeBus.ensureNotificationChannels(this)
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

        overlayPill = FfCastOverlayPill(
            context = applicationContext,
            onNextMission = { advanceCurrentMission() },
            onFinishAndAnalyze = { finishSessionAndShowReportOverlay() },
            onStopCast = { stopVisionCleanly(emitReportIfEligible = true) },
            onPillPositionSaved = { xf, yf ->
                scope.launch { FfMusicPreferencesStore.setPillPosition(applicationContext, xf, yf) }
            },
            onSaveRecommendedProfile = {
                scope.launch {
                    val pending = FfLiveVisionBus.lastMatchReport.value
                    if (pending != null) {
                        FfMusicPreferencesStore.saveMissionConfirmedResult(applicationContext, pending)
                        val updated = FfMusicPreferencesStore.getSnapshot(applicationContext)
                        FfMatchReportAdvisor.deserializeReport(updated.lastMatchReportJson)?.let { rep ->
                            FfLiveVisionBus.emitMatchReport(rep)
                        }
                    } else {
                        FfMusicPreferencesStore.applyReportRecommendations(applicationContext)
                    }
                }
            },
            onDismissReport = {
                FfLiveVisionBus.dismissMatchReport()
                if (!isCapturingActive) {
                    stopVisionCleanly(emitReportIfEligible = false)
                } else {
                    syncOverlayUi()
                }
            }
        )

        scope.launch {
            FfMusicPreferencesStore.observe(applicationContext).collectLatest { prefs ->
                currentPrefs = prefs
                syncOverlayUi()
            }
        }
        scope.launch {
            FfLiveVisionBus.state.collectLatest { syncOverlayUi() }
        }
        scope.launch {
            FfLiveVisionBus.lastMatchReport.collectLatest { syncOverlayUi() }
        }
    }

    private fun syncOverlayUi() {
        overlayPill?.syncState(
            prefs = currentPrefs,
            vision = FfLiveVisionBus.state.value,
            pendingReport = FfLiveVisionBus.lastMatchReport.value
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isCapturingActive) {
            captureHandler?.post { ensureCaptureDimensionsCurrent() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_VISION -> {
                stopVisionCleanly(emitReportIfEligible = true)
                return START_NOT_STICKY
            }
            ACTION_NEXT_MISSION -> {
                advanceCurrentMission()
                return START_NOT_STICKY
            }
            ACTION_FINISH_AND_ANALYZE -> {
                finishSessionAndShowReportOverlay()
                return START_NOT_STICKY
            }
            ACTION_START_VISION -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    stopVisionCleanly(emitReportIfEligible = false)
                    return START_NOT_STICKY
                }

                FfLiveVisionBus.dismissMatchReport()
                promoteToMediaProjectionForeground()
                startProjectionPipeline(resultCode, resultData)
                return START_NOT_STICKY
            }
            else -> {
                stopVisionCleanly(emitReportIfEligible = false)
                return START_NOT_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        tearDownProjection()
        overlayPill?.detachAll()
        FfLiveVisionBus.reset()
        scope.cancel()
        super.onDestroy()
    }

    private fun advanceCurrentMission() {
        if (!isCapturingActive || autoCompletionTriggered) return
        val completedAll = synchronized(missionTracker) {
            missionTracker.forceCompleteCurrentMission()
        }
        if (completedAll) {
            autoCompletionTriggered = true
            finishSessionAndShowReportOverlay()
        } else {
            val cur = FfLiveVisionBus.state.value
            synchronized(missionTracker) {
                FfLiveVisionBus.update(
                    cur.copy(
                        currentMission = missionTracker.currentMission,
                        currentMissionProgress = missionTracker.currentStepProgress,
                        currentMissionTarget = missionTracker.currentMission.targetUnits,
                        completedMissionsCount = missionTracker.completedMissionsCount,
                        skippedMissionsCount = missionTracker.skippedMissionsCount,
                        overallProgressPct = missionTracker.overallProgressPct(),
                        statusNote = "Skipped previous step (axis frozen). Now: ${missionTracker.currentMission.pillInstruction}",
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private fun promoteToMediaProjectionForeground() {
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                FfMusicRuntimeBus.NOTIF_VISION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(FfMusicRuntimeBus.NOTIF_VISION_ID, notif)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(FfMusicRuntimeBus.EXTRA_OPEN_FF_MUSIC_SETTINGS, true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            7401,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val finishIntent = Intent(this, FfLiveVisionService::class.java).apply {
            action = ACTION_FINISH_AND_ANALYZE
        }
        val finishPi = PendingIntent.getService(
            this,
            7402,
            finishIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FfLiveVisionService::class.java).apply {
            action = ACTION_STOP_VISION
        }
        val stopPi = PendingIntent.getService(
            this,
            7404,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val hasOverlay = FfPermissionHelper.hasOverlayPermission(this)
        val builder = NotificationCompat.Builder(this, FfMusicRuntimeBus.CHANNEL_VISION_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(
                if (hasOverlay) "5-Mission Cast Calibration Active" else "Cast Active: Allow Overlay"
            )
            .setContentText(
                if (hasOverlay) {
                    "Follow M1–M5 instructions inside Free Fire Training Ground"
                } else {
                    "Enable Display over other apps to see the Mission pill & Verified Result"
                }
            )
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "Finish & Result", finishPi)
            .addAction(0, "Stop Cast", stopPi)

        if (!hasOverlay) {
            val allowIntent = FfPermissionHelper.buildOverlayPermissionIntent(this)
            val allowPi = PendingIntent.getActivity(
                this,
                7403,
                allowIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Allow Overlay", allowPi)
        }
        return builder.build()
    }

    private fun startProjectionPipeline(resultCode: Int, resultData: Intent) {
        tearDownProjection()

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val projection = runCatching { mgr?.getMediaProjection(resultCode, resultData) }
            .onFailure { err ->
                FfMusicRuntimeBus.update {
                    it.copy(statusMessage = "Cast failed to start: ${err.javaClass.simpleName}")
                }
            }
            .getOrNull()
        if (projection == null) {
            stopVisionCleanly(emitReportIfEligible = false)
            return
        }
        mediaProjection = projection

        val thread = HandlerThread("NaxoraCastCoach").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        projection.registerCallback(projectionCallback, handler)
        runCatching {
            displayManager?.registerDisplayListener(displayListener, handler)
            isDisplayListenerRegistered = true
        }

        val (screenW, screenH, densityDpi) = readDisplayDimensions()
        val (initW, initH, initDpi) = computeCaptureDimensions(screenW, screenH, densityDpi)
        capW = initW
        capH = initH
        capDpi = initDpi

        val reader = createConfiguredReader(initW, initH, handler)
        imageReader = reader

        virtualDisplay = runCatching {
            projection.createVirtualDisplay(
                "NaxoraCastSensCoach",
                initW,
                initH,
                initDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
        }.onFailure { err ->
            FfMusicRuntimeBus.update {
                it.copy(statusMessage = "VirtualDisplay blocked: ${err.javaClass.simpleName}")
            }
        }.getOrNull()

        if (virtualDisplay == null) {
            stopVisionCleanly(emitReportIfEligible = false)
            return
        }

        synchronized(missionTracker) {
            missionTracker.reset()
        }
        autoCompletionTriggered = false
        isCapturingActive = true
        FfLiveVisionBus.update(
            FfLiveVisionState(
                isActive = true,
                currentMission = FfCalibrationMission.M1_CAMERA_PAN,
                currentMissionProgress = 0,
                currentMissionTarget = FfCalibrationMission.M1_CAMERA_PAN.targetUnits,
                completedMissionsCount = 0,
                overallProgressPct = 0,
                statusNote = if (initW > initH) {
                    FfCalibrationMission.M1_CAMERA_PAN.pillInstruction
                } else {
                    "Enter Free Fire Training Ground to start Mission 1"
                },
                lastUpdatedMs = System.currentTimeMillis()
            )
        )
    }

    private fun createConfiguredReader(width: Int, height: Int, handler: Handler): ImageReader {
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                val imgW = image.width.coerceAtLeast(1)
                val imgH = image.height.coerceAtLeast(1)
                try {
                    val now = System.currentTimeMillis()
                    if (prevFrameAtMs > 0L) {
                        val delta = now - prevFrameAtMs
                        if (delta in 8L..250L && wasInMatch) {
                            val instantFps = (1000f / delta.toFloat()).roundToInt().coerceIn(15, 144)
                            currentSmoothedFps = ((currentSmoothedFps * 0.80f) + (instantFps * 0.20f)).roundToInt()
                            fpsSamplesSum += instantFps
                            fpsSamplesCount++
                            if (instantFps < 45) fpsDropCount++
                        }
                    }
                    prevFrameAtMs = now

                    if (now - lastAnalyzedAtMs < FRAME_INTERVAL_MS) return@setOnImageAvailableListener
                    lastAnalyzedAtMs = now
                    processCapturedFrame(image, imgW, imgH, now)
                } finally {
                    image.close()
                }
                val (curScreenW, curScreenH, _) = readDisplayDimensions()
                if ((curScreenW > curScreenH) != (imgW > imgH)) {
                    ensureCaptureDimensionsCurrent()
                }
            }, handler)
        }
    }

    private fun ensureCaptureDimensionsCurrent() {
        val handler = captureHandler ?: return
        val vd = virtualDisplay ?: return
        val (screenW, screenH, densityDpi) = readDisplayDimensions()
        val (newW, newH, newDpi) = computeCaptureDimensions(screenW, screenH, densityDpi)
        if (newW == capW && newH == capH && newDpi == capDpi) return

        val oldReader = imageReader
        val newReader = runCatching { createConfiguredReader(newW, newH, handler) }.getOrNull() ?: return
        capW = newW
        capH = newH
        capDpi = newDpi
        previousLuma = null
        previousBandLuma = null
        previousAmmoMask = null
        baselineRedRatio = 0f
        prevCenterMeanLuma = -1f
        imageReader = newReader
        runCatching {
            vd.resize(newW, newH, newDpi)
            vd.setSurface(newReader.surface)
        }
        runCatching {
            oldReader?.setOnImageAvailableListener(null, null)
            oldReader?.close()
        }
    }

    private fun processCapturedFrame(
        image: android.media.Image,
        capW: Int,
        capH: Int,
        nowMs: Long
    ) {
        if (!isCapturingActive || autoCompletionTriggered) return
        val plane = image.planes.firstOrNull() ?: return
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val isLandscape = capW > capH

        // 1. Center ROI -> enemy target presence, hit outcome popups & vignette scope state
        val roiW = (capW * 0.24f).roundToInt().coerceIn(24, capW)
        val roiH = (capH * 0.28f).roundToInt().coerceIn(24, capH)
        val startX = ((capW - roiW) / 2).coerceAtLeast(0)
        val startY = ((capH - roiH) / 2).coerceAtLeast(0)

        if (reusableRoiPixels.size != roiW * roiH) reusableRoiPixels = IntArray(roiW * roiH)
        extractArgbCrop(buffer, pixelStride, rowStride, startX, startY, roiW, roiH, reusableRoiPixels)

        val centerRes = FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = reusableRoiPixels,
            width = roiW,
            height = roiH,
            previousLuma = previousLuma,
            baselineRedRatio = baselineRedRatio
        )
        previousLuma = centerRes.nextLuma
        baselineRedRatio = centerRes.nextBaselineRedRatio

        // Compute sampled center-ROI mean luma for custom-HUD muzzle-flash fallback
        val centerLumaNow = computeSampledMeanLuma(centerRes.nextLuma)
        val muzzleSpikeNow = prevCenterMeanLuma >= 0f &&
            (centerLumaNow - prevCenterMeanLuma) >= MUZZLE_FLASH_LUMA_JUMP
        prevCenterMeanLuma = centerLumaNow

        val scopedNow = isLandscape && FfLiveVisionAnalyzer.analyzeScopeInState(
            argbPixels = reusableRoiPixels,
            width = roiW,
            height = roiH
        )

        // 2. Mid panorama band -> horizontal camera turning pace
        val panRes = if (isLandscape) {
            val stride = 3
            val bandY0 = (capH * 0.26f).roundToInt()
            val bandY1 = (capH * 0.66f).roundToInt().coerceAtMost(capH - 1)
            val fw = ((capW - 1) / stride + 1).coerceAtLeast(1)
            val fh = (((bandY1 - bandY0).coerceAtLeast(1) - 1) / stride + 1).coerceAtLeast(1)
            if (reusablePanPixels.size != fw * fh) reusablePanPixels = IntArray(fw * fh)
            extractDownsampledCrop(
                buffer = buffer,
                pixelStride = pixelStride,
                rowStride = rowStride,
                startX = 0,
                startY = bandY0,
                outW = fw,
                outH = fh,
                stride = stride,
                outPixels = reusablePanPixels
            )
            FfLiveVisionAnalyzer.analyzeCameraPanSpeed(
                argbPixels = reusablePanPixels,
                width = fw,
                height = fh,
                previousBandLuma = previousBandLuma
            ).also { previousBandLuma = it.nextBandLuma }
        } else {
            previousBandLuma = null
            FfLiveVisionAnalyzer.CameraPanResult(0f, false, ByteArray(0))
        }

        // 3. Top-left minimap / Training radar structure + bottom HP bar + weapon slot + CS buy phase
        var buyButtonDetected = false
        val minimapStruct: FfLiveVisionAnalyzer.MinimapStructureResult
        val hpStatus: FfLiveVisionAnalyzer.HpBarStatus
        val weaponRes: FfLiveVisionAnalyzer.WeaponBarAnalysisResult

        if (isLandscape) {
            val mW = (capW * 0.145f).roundToInt().coerceIn(16, capW / 3)
            val mH = (capH * 0.25f).roundToInt().coerceIn(16, capH / 2)
            val mStartX = (capW * 0.018f).roundToInt().coerceAtLeast(0)
            val mStartY = (capH * 0.025f).roundToInt().coerceAtLeast(0)
            if (reusableMinimapPixels.size != mW * mH) reusableMinimapPixels = IntArray(mW * mH)
            extractArgbCrop(buffer, pixelStride, rowStride, mStartX, mStartY, mW, mH, reusableMinimapPixels)
            minimapStruct = FfLiveVisionAnalyzer.analyzeMinimapStructure(reusableMinimapPixels, mW, mH)

            val hpW = (capW * 0.28f).roundToInt().coerceIn(16, capW / 2)
            val hpH = (capH * 0.14f).roundToInt().coerceIn(8, capH / 4)
            val hpStartX = ((capW - hpW) / 2).coerceAtLeast(0)
            val hpStartY = (capH * 0.78f).roundToInt().coerceIn(0, (capH - hpH).coerceAtLeast(0))
            if (reusableHpPixels.size != hpW * hpH) reusableHpPixels = IntArray(hpW * hpH)
            extractArgbCrop(buffer, pixelStride, rowStride, hpStartX, hpStartY, hpW, hpH, reusableHpPixels)
            hpStatus = FfLiveVisionAnalyzer.analyzeBottomHpBarStatus(reusableHpPixels, hpW, hpH)

            val wW = (capW * 0.19f).roundToInt().coerceIn(20, capW / 3)
            val wH = (capH * 0.11f).roundToInt().coerceIn(10, capH / 4)
            val wStartX = (capW * 0.80f).roundToInt().coerceIn(0, (capW - wW).coerceAtLeast(0))
            val wStartY = (capH * 0.02f).roundToInt().coerceIn(0, (capH - wH).coerceAtLeast(0))
            if (reusableWeaponPixels.size != wW * wH) reusableWeaponPixels = IntArray(wW * wH)
            extractArgbCrop(buffer, pixelStride, rowStride, wStartX, wStartY, wW, wH, reusableWeaponPixels)
            weaponRes = FfLiveVisionAnalyzer.analyzeTopActiveWeapon(
                argbPixels = reusableWeaponPixels,
                width = wW,
                height = wH,
                previousAmmoMask = previousAmmoMask
            )
            previousAmmoMask = weaponRes.nextAmmoMask

            val bW = (capW * 0.09f).roundToInt().coerceIn(12, capW / 5)
            val bH = (capH * 0.14f).roundToInt().coerceIn(12, capH / 4)
            val bStartX = (capW * 0.57f).roundToInt().coerceIn(0, (capW - bW).coerceAtLeast(0))
            val bStartY = (capH * 0.48f).roundToInt().coerceIn(0, (capH - bH).coerceAtLeast(0))
            if (reusableBuyPixels.size != bW * bH) reusableBuyPixels = IntArray(bW * bH)
            extractArgbCrop(buffer, pixelStride, rowStride, bStartX, bStartY, bW, bH, reusableBuyPixels)
            buyButtonDetected = FfLiveVisionAnalyzer.analyzeBuyPhaseHud(reusableBuyPixels, bW, bH)
        } else {
            minimapStruct = FfLiveVisionAnalyzer.MinimapStructureResult(false, false)
            hpStatus = FfLiveVisionAnalyzer.HpBarStatus(false, 1.0f)
            weaponRes = FfLiveVisionAnalyzer.WeaponBarAnalysisResult(FfWeaponSlot.UNKNOWN, false, FfWeaponClass.UNKNOWN)
        }

        val matchPositive = FfLiveVisionAnalyzer.isMatchPositiveFrame(
            hpBarDetected = hpStatus.hasHpBar,
            hasMinimapStructure = minimapStruct.hasMinimapStructure,
            hasWeaponHud = weaponRes.hasWeaponHud,
            wasInMatch = wasInMatch
        )
        if (matchPositive) {
            matchConsecutiveHits = (matchConsecutiveHits + 1).coerceAtMost(10)
            if (hpStatus.hasHpBar || wasInMatch || matchConsecutiveHits >= 2) {
                inMatchHoldUntilMs = nowMs + MATCH_HOLD_MS
            }
        } else {
            matchConsecutiveHits = 0
        }

        val inMatch = isLandscape && nowMs <= inMatchHoldUntilMs

        if (wasInMatch && !inMatch) {
            val prevElapsed = if (matchStartedAtMs > 0L) ((nowMs - matchStartedAtMs) / 1_000L).toInt() else 0
            val completedAny = synchronized(missionTracker) {
                missionTracker.completedMissionsCount > 0 || missionTracker.currentStepProgress >= 2
            }
            if (prevElapsed >= 8 || completedAny || (sessionHeadHits + sessionBodyHits) >= 1) {
                emitMissionReport(nowMs, prevElapsed)
            }
        }
        wasInMatch = inMatch

        if (inMatch) {
            if (matchStartedAtMs == 0L) {
                resetSessionAccumulators(nowMs)
            }
            if (minimapStruct.isTrainingCornerShape) trainingShapeHits++ else if (minimapStruct.hasMinimapStructure) regularMapHits++
            if (weaponRes.hasWeaponHud) validHudFrames++ else fallbackHudFrames++

            if (weaponRes.activeSlot != FfWeaponSlot.UNKNOWN) {
                latchedWeaponClass = weaponRes.weaponClass
                if (weaponRes.weaponClass != FfWeaponClass.MELEE_FIST && weaponRes.weaponClass != FfWeaponClass.UNKNOWN) {
                    lastPrimaryWeaponClass = weaponRes.weaponClass
                }
            }
        } else {
            matchStartedAtMs = 0L
            firingStartedAtMs = 0L
            lastAmmoFluxAtMs = 0L
            burstCountedOverrun = false
            scopeConsecutiveHits = 0
            scopeHoldUntilMs = 0L
            latchedWeaponClass = FfWeaponClass.UNKNOWN
        }

        val effectiveAmmoChanged = weaponRes.ammoChanged ||
            (!weaponRes.hasWeaponHud && inMatch && muzzleSpikeNow)

        val hudHealthLabel = when {
            !inMatch -> "No HUD seen"
            weaponRes.hasWeaponHud -> "HUD OK"
            else -> "Custom HUD (fallback)"
        }

        val inBuyPhase = FfLiveVisionAnalyzer.isEffectiveBuyPhase(
            inMatch = inMatch,
            buyButtonDetected = buyButtonDetected,
            enemyPresent = centerRes.enemyPresent,
            ammoChanged = effectiveAmmoChanged,
            damageFlashActive = centerRes.damageFlashActive,
            hasHpBar = hpStatus.hasHpBar,
            hpFraction = hpStatus.hpFraction
        )

        val effectiveScoped = inMatch && !inBuyPhase && run {
            if (scopedNow) {
                scopeConsecutiveHits = (scopeConsecutiveHits + 1).coerceAtMost(10)
                if (scopeConsecutiveHits >= 2) scopeHoldUntilMs = nowMs + SCOPE_HOLD_MS
            } else {
                scopeConsecutiveHits = 0
            }
            (scopedNow && scopeConsecutiveHits >= 2) || nowMs <= scopeHoldUntilMs
        }

        var shotFiredNow = false
        var shotDurationMs = 0L
        var recoilOverrunNow = false
        var recordedHitNow = FfHitFeedback.NONE

        if (inMatch && !inBuyPhase) {
            if (panRes.isCameraTurning || effectiveAmmoChanged || centerRes.enemyPresent) {
                panScoreSum += panRes.panMotionScore
                panSamplesCount++
            }

            if (centerRes.hitFeedback != FfHitFeedback.NONE && nowMs - lastHitRecordedAtMs >= 500L) {
                lastHitRecordedAtMs = nowMs
                recordedHitNow = centerRes.hitFeedback
                when (centerRes.hitFeedback) {
                    FfHitFeedback.HEADSHOT_CONFIRMED -> sessionHeadHits++
                    FfHitFeedback.BODY_CHEST_HIT -> sessionBodyHits++
                    FfHitFeedback.NONE -> Unit
                }
            }

            // Detect burst start / completion + recoil overrun via ammo flux (or custom-HUD muzzle spike fallback)
            if (effectiveAmmoChanged) {
                lastAmmoFluxAtMs = nowMs
                if (firingStartedAtMs == 0L) {
                    firingStartedAtMs = nowMs
                    burstCountedOverrun = false
                } else if (!burstCountedOverrun && (nowMs - firingStartedAtMs) >= 340L) {
                    burstCountedOverrun = true
                    recoilOverrunNow = true
                }
            } else if (firingStartedAtMs > 0L && (nowMs - lastAmmoFluxAtMs) >= 240L) {
                shotDurationMs = (lastAmmoFluxAtMs - firingStartedAtMs).coerceAtLeast(50L)
                shotFiredNow = true
                firingStartedAtMs = 0L
                burstCountedOverrun = false
            }
        }

        val allMissionsCompleted = if (inMatch && !inBuyPhase) {
            synchronized(missionTracker) {
                missionTracker.recordFrame(
                    nowMs = nowMs,
                    inActiveGameplay = true,
                    isTurning = panRes.isCameraTurning,
                    panScore = panRes.panMotionScore,
                    isScopedIn = effectiveScoped,
                    weaponClass = latchedWeaponClass,
                    shotFiredNow = shotFiredNow,
                    shotDurationMs = shotDurationMs,
                    recoilOverrunNow = recoilOverrunNow,
                    hitFeedback = recordedHitNow
                )
            }
        } else {
            false
        }

        val elapsedSec = if (inMatch && matchStartedAtMs > 0L) {
            ((nowMs - matchStartedAtMs) / 1_000L).toInt().coerceAtLeast(0)
        } else 0

        val sessionMode = when {
            !inMatch -> FfSessionMode.STANDBY
            trainingShapeHits > regularMapHits + 3 -> FfSessionMode.TRAINING
            else -> FfSessionMode.MATCH
        }
        lastSessionMode = sessionMode

        val avgPan = if (panSamplesCount > 0) (panScoreSum / panSamplesCount).coerceIn(0f, 1f) else 0.35f
        val panPaceLabel = when {
            avgPan >= 0.56f -> "Fast Whip"
            avgPan <= 0.24f -> "Steady"
            else -> "Balanced"
        }
        val avgFps = if (fpsSamplesCount > 0) (fpsSamplesSum / fpsSamplesCount).coerceIn(18, 144) else currentSmoothedFps

        val activeMission: FfCalibrationMission
        val stepProgress: Int
        val completedCount: Int
        val skippedCount: Int
        val overallPct: Int
        synchronized(missionTracker) {
            activeMission = missionTracker.currentMission
            stepProgress = missionTracker.currentStepProgress
            completedCount = missionTracker.completedMissionsCount
            skippedCount = missionTracker.skippedMissionsCount
            overallPct = missionTracker.overallProgressPct()
        }

        FfLiveVisionBus.update(
            FfLiveVisionState(
                isActive = isCapturingActive,
                inMatch = inMatch,
                inBuyPhase = inBuyPhase,
                sessionMode = sessionMode,
                currentMission = activeMission,
                currentMissionProgress = stepProgress,
                currentMissionTarget = activeMission.targetUnits,
                completedMissionsCount = completedCount,
                skippedMissionsCount = skippedCount,
                hudHealthLabel = hudHealthLabel,
                matchElapsedSec = elapsedSec,
                headHits = sessionHeadHits,
                bodyHits = sessionBodyHits,
                activeWeaponClass = latchedWeaponClass,
                isScopedIn = effectiveScoped,
                avgMatchFps = avgFps,
                cameraPanPaceLabel = panPaceLabel,
                overallProgressPct = overallPct,
                statusNote = if (inMatch) {
                    activeMission.cardInstruction
                } else {
                    "Enter Free Fire Training Ground (or Match) to begin ${activeMission.shortTitle}"
                },
                lastUpdatedMs = nowMs
            )
        )

        if (allMissionsCompleted && !autoCompletionTriggered) {
            autoCompletionTriggered = true
            scope.launch { finishSessionAndShowReportOverlay() }
        }
    }

    private fun resetSessionAccumulators(nowMs: Long) {
        matchStartedAtMs = nowMs
        trainingShapeHits = 0
        regularMapHits = 0
        sessionHeadHits = 0
        sessionBodyHits = 0
        panScoreSum = 0f
        panSamplesCount = 0
        fpsSamplesSum = 0
        fpsSamplesCount = 0
        fpsDropCount = 0
        validHudFrames = 0
        fallbackHudFrames = 0
        prevCenterMeanLuma = -1f
        lastPrimaryWeaponClass = FfWeaponClass.UNKNOWN
        synchronized(missionTracker) {
            missionTracker.reset()
        }
        autoCompletionTriggered = false
    }

    private fun emitMissionReport(nowMs: Long, durationSec: Int) {
        val prefs = currentPrefs
        val metrics = FfHardwareInspector.readHardwareMetrics(applicationContext)
        val swipes = FfSensitivityCalculator.deserializeSwipes(prefs.savedSwipesJson)
        val currentProfile = FfSensitivityCalculator.deserializeProfile(prefs.savedSensitivityJson)
            ?: FfSensitivityCalculator.calculateProfile(
                metrics = metrics,
                swipes = swipes,
                playStyle = prefs.selectedPlayStyle,
                clawMode = prefs.selectedClawMode,
                activeRange = prefs.activeRange,
                customFireButtonPct = prefs.customFireButtonPct
            )

        val avgFps = if (fpsSamplesCount > 0) (fpsSamplesSum / fpsSamplesCount).coerceIn(18, 144) else currentSmoothedFps
        val fpsDropPct = if (fpsSamplesCount > 0) ((fpsDropCount * 100f) / fpsSamplesCount.toFloat()).roundToInt().coerceIn(0, 100) else 0
        val modeLabel = if (trainingShapeHits > regularMapHits + 3 || lastSessionMode == FfSessionMode.TRAINING) "Training" else "Match"
        val primaryWeapon = lastPrimaryWeaponClass.takeIf { it != FfWeaponClass.UNKNOWN }?.shortLabel
            ?: latchedWeaponClass.takeIf { it != FfWeaponClass.UNKNOWN }?.shortLabel
            ?: "GUN"

        val sessionHudNote = when {
            validHudFrames == 0 && fallbackHudFrames == 0 -> "No HUD seen"
            fallbackHudFrames > validHudFrames -> "Custom HUD (fallback active)"
            else -> "HUD OK"
        }

        val missionSnapshot = synchronized(missionTracker) {
            missionTracker.buildTelemetrySnapshot(
                durationSec = durationSec,
                sessionModeLabel = modeLabel,
                avgMatchFps = avgFps,
                fpsDropPct = fpsDropPct,
                primaryWeaponLabel = primaryWeapon,
                hudHealthNote = sessionHudNote
            )
        }

        val userBaseline = if (prefs.useCurrentFfBaseline) {
            FfVerifyEngine.deserializeCurrentBaseline(prefs.currentFfSensJson)
        } else null

        val report = FfMissionSensitivitySolver.solveFromMissionTelemetry(
            nowMs = nowMs,
            m = missionSnapshot,
            baseProfile = currentProfile,
            metrics = metrics,
            swipes = swipes,
            clawMode = prefs.selectedClawMode,
            customFireButtonPct = prefs.customFireButtonPct,
            userCurrentBaseline = userBaseline
        )

        val baselineReport = if (prefs.nextCastIsVerifyRound) {
            FfMatchReportAdvisor.deserializeReport(prefs.baselineReportJson)
        } else null

        if (baselineReport != null) {
            val comparison = FfVerifyEngine.compareBaselineVsVerify(
                nowMs = nowMs,
                baseline = baselineReport,
                verify = report
            )
            val taggedReport = report.copy(
                verdictTitle = "VERIFY: ${comparison.verdict.label} (HS ${comparison.baselineHeadshotPct}% → ${comparison.verifyHeadshotPct}%)",
                verdictTip = comparison.summaryMessage
            )
            FfLiveVisionBus.emitMatchReport(taggedReport)
            scope.launch {
                FfMusicPreferencesStore.saveMissionConfirmedResult(applicationContext, taggedReport)
                FfMusicPreferencesStore.saveVerifyComparison(applicationContext, comparison)
            }
        } else {
            FfLiveVisionBus.emitMatchReport(report)
            scope.launch {
                FfMusicPreferencesStore.saveMissionConfirmedResult(applicationContext, report)
                FfMusicPreferencesStore.saveBaselineReport(applicationContext, report)
            }
        }
    }

    private fun finishSessionAndShowReportOverlay() {
        val nowMs = System.currentTimeMillis()
        val elapsed = if (matchStartedAtMs > 0L) ((nowMs - matchStartedAtMs) / 1_000L).toInt().coerceAtLeast(1) else 5
        emitMissionReport(nowMs, elapsed)
        tearDownProjection()
        FfLiveVisionBus.reset()
        syncOverlayUi()
        if (!FfPermissionHelper.hasOverlayPermission(applicationContext)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun handleManualStopOrLoss() {
        val nowMs = System.currentTimeMillis()
        val completedAny = synchronized(missionTracker) {
            missionTracker.completedMissionsCount > 0 || missionTracker.currentStepProgress >= 2
        }
        if (wasInMatch && matchStartedAtMs > 0L) {
            val prevElapsed = ((nowMs - matchStartedAtMs) / 1_000L).toInt().coerceAtLeast(1)
            if (prevElapsed >= 8 || completedAny || (sessionHeadHits + sessionBodyHits) >= 1) {
                emitMissionReport(nowMs, prevElapsed)
            }
        }
        tearDownProjection()
        FfLiveVisionBus.reset()
        if (FfLiveVisionBus.lastMatchReport.value != null && FfPermissionHelper.hasOverlayPermission(applicationContext)) {
            syncOverlayUi()
        } else {
            overlayPill?.detachAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopVisionCleanly(emitReportIfEligible: Boolean) {
        val nowMs = System.currentTimeMillis()
        val completedAny = synchronized(missionTracker) {
            missionTracker.completedMissionsCount > 0 || missionTracker.currentStepProgress >= 2
        }
        if (emitReportIfEligible && wasInMatch && matchStartedAtMs > 0L) {
            val prevElapsed = ((nowMs - matchStartedAtMs) / 1_000L).toInt().coerceAtLeast(1)
            if (prevElapsed >= 8 || completedAny || (sessionHeadHits + sessionBodyHits) >= 1) {
                emitMissionReport(nowMs, prevElapsed)
            }
        }
        tearDownProjection()
        FfLiveVisionBus.reset()
        overlayPill?.detachAll()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun extractArgbCrop(
        buffer: java.nio.ByteBuffer,
        pixelStride: Int,
        rowStride: Int,
        startX: Int,
        startY: Int,
        cropW: Int,
        cropH: Int,
        outPixels: IntArray
    ) {
        val limit = buffer.limit()
        var outIdx = 0
        for (y in 0 until cropH) {
            val rowBase = (startY + y) * rowStride
            for (x in 0 until cropW) {
                val pIdx = rowBase + (startX + x) * pixelStride
                if (pIdx + 3 < limit) {
                    val r = buffer.get(pIdx).toInt() and 0xFF
                    val g = buffer.get(pIdx + 1).toInt() and 0xFF
                    val b = buffer.get(pIdx + 2).toInt() and 0xFF
                    outPixels[outIdx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                } else {
                    outPixels[outIdx] = 0
                }
                outIdx++
            }
        }
    }

    private fun extractDownsampledCrop(
        buffer: java.nio.ByteBuffer,
        pixelStride: Int,
        rowStride: Int,
        startX: Int,
        startY: Int,
        outW: Int,
        outH: Int,
        stride: Int,
        outPixels: IntArray
    ) {
        val limit = buffer.limit()
        var outIdx = 0
        for (oy in 0 until outH) {
            val rowBase = (startY + oy * stride) * rowStride
            for (ox in 0 until outW) {
                val pIdx = rowBase + (startX + ox * stride) * pixelStride
                if (pIdx + 3 < limit && outIdx < outPixels.size) {
                    val r = buffer.get(pIdx).toInt() and 0xFF
                    val g = buffer.get(pIdx + 1).toInt() and 0xFF
                    val b = buffer.get(pIdx + 2).toInt() and 0xFF
                    outPixels[outIdx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                } else if (outIdx < outPixels.size) {
                    outPixels[outIdx] = 0
                }
                outIdx++
            }
        }
    }

    private fun readDisplayDimensions(): Triple<Int, Int, Int> {
        val dm = resources.displayMetrics
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching { wm.maximumWindowMetrics.bounds }.getOrNull()
                ?: runCatching { wm.currentWindowMetrics.bounds }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return Triple(bounds.width(), bounds.height(), dm.densityDpi.coerceAtLeast(160))
            }
        }
        return Triple(dm.widthPixels.coerceAtLeast(360), dm.heightPixels.coerceAtLeast(360), dm.densityDpi.coerceAtLeast(160))
    }

    private fun tearDownProjection() {
        isCapturingActive = false
        if (isDisplayListenerRegistered) {
            runCatching { displayManager?.unregisterDisplayListener(displayListener) }
            isDisplayListenerRegistered = false
        }
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null
        capW = 0
        capH = 0
        capDpi = 0
        prevFrameAtMs = 0L
        previousLuma = null
        previousBandLuma = null
        previousAmmoMask = null
        baselineRedRatio = 0f
        prevCenterMeanLuma = -1f
        validHudFrames = 0
        fallbackHudFrames = 0
        matchConsecutiveHits = 0
        inMatchHoldUntilMs = 0L
        scopeConsecutiveHits = 0
        scopeHoldUntilMs = 0L
        wasInMatch = false
        matchStartedAtMs = 0L
        firingStartedAtMs = 0L
        lastAmmoFluxAtMs = 0L
        burstCountedOverrun = false
        latchedWeaponClass = FfWeaponClass.UNKNOWN
        autoCompletionTriggered = false
    }

    companion object {
        const val ACTION_START_VISION = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_START_VISION"
        const val ACTION_STOP_VISION = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_STOP_VISION"
        const val ACTION_NEXT_MISSION = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_NEXT_MISSION"
        const val ACTION_FINISH_AND_ANALYZE = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_FINISH_AND_ANALYZE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val FRAME_INTERVAL_MS = 85L
        private const val SCOPE_HOLD_MS = 420L
        private const val MATCH_HOLD_MS = 5_500L
        private const val MUZZLE_FLASH_LUMA_JUMP = 22f

        private fun computeSampledMeanLuma(lumaBytes: ByteArray): Float {
            if (lumaBytes.isEmpty()) return 0f
            var sum = 0L
            var count = 0
            var i = 0
            while (i < lumaBytes.size) {
                sum += (lumaBytes[i].toInt() and 0xFF)
                count++
                i += 4
            }
            return if (count > 0) sum.toFloat() / count.toFloat() else 0f
        }

        fun computeCaptureDimensions(
            screenW: Int,
            screenH: Int,
            densityDpi: Int
        ): Triple<Int, Int, Int> {
            val safeW = screenW.coerceAtLeast(320)
            val safeH = screenH.coerceAtLeast(320)
            val maxDim = 640f
            val scale = (maxDim / maxOf(safeW, safeH).toFloat()).coerceIn(0.18f, 0.60f)
            val rawW = (safeW * scale).roundToInt().coerceIn(160, 720)
            val rawH = (safeH * scale).roundToInt().coerceIn(160, 720)
            val evenW = if (rawW % 2 == 0) rawW else rawW + 1
            val evenH = if (rawH % 2 == 0) rawH else rawH + 1
            return Triple(evenW, evenH, densityDpi.coerceAtLeast(160))
        }

        fun stop(context: Context) {
            runCatching {
                context.startService(
                    Intent(context, FfLiveVisionService::class.java).apply {
                        action = ACTION_STOP_VISION
                    }
                )
            }
            FfLiveVisionBus.reset()
        }

        fun advanceMission(context: Context) {
            runCatching {
                context.startService(
                    Intent(context, FfLiveVisionService::class.java).apply {
                        action = ACTION_NEXT_MISSION
                    }
                )
            }
        }

        fun finishAndAnalyze(context: Context) {
            runCatching {
                context.startService(
                    Intent(context, FfLiveVisionService::class.java).apply {
                        action = ACTION_FINISH_AND_ANALYZE
                    }
                )
            }
        }

        fun startWithResult(context: Context, resultCode: Int, data: Intent): Boolean {
            return runCatching {
                val intent = Intent(context, FfLiveVisionService::class.java).apply {
                    action = ACTION_START_VISION
                    putExtra(EXTRA_RESULT_CODE, resultCode)
                    putExtra(EXTRA_RESULT_DATA, data)
                }
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { err ->
                FfMusicRuntimeBus.update {
                    it.copy(statusMessage = "Cast FGS blocked: ${err.javaClass.simpleName}")
                }
                false
            }
        }
    }
}
