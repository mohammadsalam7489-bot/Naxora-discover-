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
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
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
 * sampling downscaled screen pixels on a background thread at ~12 fps:
 * 1. Center combat ROI -> red aim-lock, 360° damage crescent, Head/Body hit flashes & range (~m)
 * 2. Top-left circular minimap ROI -> directional gunshot radar alerts (⬅/⬆/➡/⬇)
 * 3. Bottom-center HP bar -> match verification & remaining HP % (Low-HP alert)
 * 4. Top-right active weapon box -> Gun class (1-TAP / SMG / AR / FIST) & live ammo-flux recoil coach
 * 5. Right-center CS Buy-Phase check & 1-tap Bottom-Right Fire Button auto-finder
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

    @Volatile
    private var capW = 0

    @Volatile
    private var capH = 0

    @Volatile
    private var capDpi = 0

    @Volatile
    private var currentPrefs: FfPreferencesState = FfPreferencesState()

    @Volatile
    private var pendingAutoLocateFireBtn = false

    @Volatile
    private var pendingManualSnapFireBtn = false

    @Volatile
    private var lastAnalyzedAtMs = 0L

    @Volatile
    private var lockLatchUntilMs = 0L

    @Volatile
    private var combatHoldUntilMs = 0L

    @Volatile
    private var radarHoldUntilMs = 0L

    @Volatile
    private var damageHoldUntilMs = 0L

    @Volatile
    private var hitHoldUntilMs = 0L

    @Volatile
    private var inMatchHoldUntilMs = 0L

    @Volatile
    private var matchConsecutiveHits = 0

    @Volatile
    private var lockConsecutiveHits = 0

    @Volatile
    private var radarConsecutiveHits = 0

    @Volatile
    private var matchStartedAtMs = 0L

    @Volatile
    private var combatStartedAtMs = 0L

    @Volatile
    private var firingStartedAtMs = 0L

    @Volatile
    private var lastAmmoFluxAtMs = 0L

    @Volatile
    private var lastHitRecordedAtMs = 0L

    @Volatile
    private var lastRadarRecordedAtMs = 0L

    @Volatile
    private var wasInCombatBout = false

    @Volatile
    private var wasInMatch = false

    @Volatile
    private var matchHeadHits = 0

    @Volatile
    private var matchBodyHits = 0

    @Volatile
    private var matchFightsCount = 0

    @Volatile
    private var matchRadarAlertsCount = 0

    @Volatile
    private var matchRecoilOvershoots = 0

    @Volatile
    private var lastRecoilOvershootAtMs = 0L

    @Volatile
    private var lastPrimaryWeaponClass: FfWeaponClass = FfWeaponClass.UNKNOWN

    @Volatile
    private var latchedMovement: FfTargetMovement = FfTargetMovement.CENTER_STILL

    @Volatile
    private var latchedRange: FfEngagementRange = FfEngagementRange.MID_35M

    @Volatile
    private var latchedMeters: Int? = null

    @Volatile
    private var latchedRadar: FfRadarAlert = FfRadarAlert.NONE

    @Volatile
    private var latchedDamageDir: FfRadarAlert = FfRadarAlert.NONE

    @Volatile
    private var latchedHitFeedback: FfHitFeedback = FfHitFeedback.NONE

    @Volatile
    private var latchedWeaponSlot: FfWeaponSlot = FfWeaponSlot.UNKNOWN

    @Volatile
    private var latchedWeaponClass: FfWeaponClass = FfWeaponClass.UNKNOWN

    @Volatile
    private var flankConsecutiveHits = 0

    @Volatile
    private var flankHoldUntilMs = 0L

    @Volatile
    private var latchedFlank: FfRadarAlert = FfRadarAlert.NONE

    @Volatile
    private var scopeConsecutiveHits = 0

    @Volatile
    private var scopeHoldUntilMs = 0L

    @Volatile
    private var consecutiveBodyHits = 0

    @Volatile
    private var lastAutoTuneAtMs = 0L

    @Volatile
    private var autoTuneAppliedCount = 0

    @Volatile
    private var hasAutoAlignedThisMatchSession = false

    @Volatile
    private var wasLockedForHaptic = false

    @Volatile
    private var wasHeadConfirmForHaptic = false

    @Volatile
    private var wasDangerForHaptic = false

    @Volatile
    private var lastLockHapticAtMs = 0L

    @Volatile
    private var lastHeadHapticAtMs = 0L

    @Volatile
    private var lastDangerHapticAtMs = 0L

    private var previousLuma: ByteArray? = null
    private var previousBandLuma: ByteArray? = null
    private var previousAmmoMask: ByteArray? = null
    private var baselineRedRatio = 0f
    private var minimapBaselineRedRatio = 0f
    private var reusableRoiPixels = IntArray(0)
    private var reusableMinimapPixels = IntArray(0)
    private var reusableHpPixels = IntArray(0)
    private var reusableWeaponPixels = IntArray(0)
    private var reusableBuyPixels = IntArray(0)
    private var reusableFireLocatePixels = IntArray(0)
    private var reusableFlankPixels = IntArray(0)

    private val vibrator: Vibrator? by lazy {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopVisionCleanly()
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                captureHandler?.post { ensureCaptureDimensionsCurrent() }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        FfMusicRuntimeBus.ensureNotificationChannels(this)
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        scope.launch {
            FfMusicPreferencesStore.observe(applicationContext).collectLatest { prefs ->
                currentPrefs = prefs
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        captureHandler?.post { ensureCaptureDimensionsCurrent() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_VISION -> {
                stopVisionCleanly()
                return START_NOT_STICKY
            }
            ACTION_AUTO_LOCATE_FIRE_BUTTON -> {
                if (mediaProjection != null) {
                    if (intent.getBooleanExtra(EXTRA_MANUAL_SNAP, false)) {
                        pendingManualSnapFireBtn = true
                    } else {
                        pendingAutoLocateFireBtn = true
                    }
                }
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
                    stopVisionCleanly()
                    return START_NOT_STICKY
                }

                promoteToMediaProjectionForeground()
                startProjectionPipeline(resultCode, resultData)
                return START_NOT_STICKY
            }
            else -> {
                stopVisionCleanly()
                return START_NOT_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        tearDownProjection()
        FfLiveVisionBus.reset()
        scope.cancel()
        super.onDestroy()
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

        val stopIntent = Intent(this, FfLiveVisionService::class.java).apply {
            action = ACTION_STOP_VISION
        }
        val stopPi = PendingIntent.getService(
            this,
            7402,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val hasOverlay = FfPermissionHelper.hasOverlayPermission(this)
        val builder = NotificationCompat.Builder(this, FfMusicRuntimeBus.CHANNEL_VISION_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(
                if (hasOverlay) "Naxora Live Aim & Radar Vision" else "Live Vision: Allow Overlay"
            )
            .setContentText(
                if (hasOverlay) {
                    "Tracking aim lock, gun class, recoil cadence & match score"
                } else {
                    "Turn on Display over other apps so N icon & Pro HUD can appear"
                }
            )
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "Stop Live Vision", stopPi)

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
                    it.copy(statusMessage = "Live Vision failed to start: ${err.javaClass.simpleName}")
                }
            }
            .getOrNull()
        if (projection == null) {
            stopVisionCleanly()
            return
        }
        mediaProjection = projection

        val thread = HandlerThread("NaxoraLiveVision").apply { start() }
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
                "NaxoraFfLiveVision",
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
            stopVisionCleanly()
            return
        }

        FfLiveVisionBus.update(
            FfLiveVisionState(
                isActive = true,
                enemyLocked = false,
                suggestedMovement = currentPrefs.targetMovement,
                detectedRange = currentPrefs.activeRange,
                qtePrompt = if (initW > initH) "SCANNING AIM" else "ROTATE LANDSCAPE",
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
        minimapBaselineRedRatio = 0f
        imageReader = newReader
        runCatching {
            vd.resize(newW, newH, newDpi)
            vd.setSurface(newReader.surface)
        }.onFailure { err ->
            FfMusicRuntimeBus.update {
                it.copy(statusMessage = "Live Vision rotation resize error: ${err.javaClass.simpleName}")
            }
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
        val plane = image.planes.firstOrNull() ?: return
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val isLandscape = capW > capH
        val prefs = currentPrefs

        // 0. Optional 1-shot Auto-Find Fire Button scan in bottom-right quadrant
        if ((pendingAutoLocateFireBtn || pendingManualSnapFireBtn) && isLandscape) {
            val isManualRequest = pendingManualSnapFireBtn
            pendingAutoLocateFireBtn = false
            pendingManualSnapFireBtn = false
            val fStartXFrac = 0.66f
            val fStartYFrac = 0.46f
            val fWFrac = 0.32f
            val fHFrac = 0.48f
            val fW = (capW * fWFrac).roundToInt().coerceIn(28, capW / 2)
            val fH = (capH * fHFrac).roundToInt().coerceIn(28, capH / 2)
            val fStartX = (capW * fStartXFrac).roundToInt().coerceIn(0, (capW - fW).coerceAtLeast(0))
            val fStartY = (capH * fStartYFrac).roundToInt().coerceIn(0, (capH - fH).coerceAtLeast(0))
            if (reusableFireLocatePixels.size != fW * fH) {
                reusableFireLocatePixels = IntArray(fW * fH)
            }
            extractArgbCrop(buffer, pixelStride, rowStride, fStartX, fStartY, fW, fH, reusableFireLocatePixels)
            val located = FfLiveVisionAnalyzer.autoLocateFireButtonNormalized(
                argbPixels = reusableFireLocatePixels,
                cropW = fW,
                cropH = fH,
                cropStartXFrac = fStartXFrac,
                cropStartYFrac = fStartYFrac,
                cropWFrac = fWFrac,
                cropHFrac = fHFrac
            )
            if (located.found) {
                scope.launch {
                    FfMusicPreferencesStore.saveAutoLocatedFireButton(
                        context = applicationContext,
                        xFraction = located.xFraction,
                        yFraction = located.yFraction,
                        pctSize = located.recommendedSizePct
                    )
                    FfLiveVisionBus.emitFireSnapFeedback(
                        "🎯 Fire Ring snapped (${located.recommendedSizePct}%)!"
                    )
                }
            } else if (isManualRequest) {
                scope.launch {
                    FfMusicPreferencesStore.setDragArcUnlocked(applicationContext, true)
                    FfLiveVisionBus.emitFireSnapFeedback(
                        "Fire Btn not spotted — drag green ring onto it"
                    )
                }
            }
        }

        // 1. Tight center combat ROI (~24% width x ~28% height centered strictly on crosshair)
        val roiW = (capW * 0.24f).roundToInt().coerceIn(24, capW)
        val roiH = (capH * 0.28f).roundToInt().coerceIn(24, capH)
        val startX = ((capW - roiW) / 2).coerceAtLeast(0)
        val startY = ((capH - roiH) / 2).coerceAtLeast(0)

        if (reusableRoiPixels.size != roiW * roiH) {
            reusableRoiPixels = IntArray(roiW * roiH)
        }
        extractArgbCrop(buffer, pixelStride, rowStride, startX, startY, roiW, roiH, reusableRoiPixels)

        val hasRedSelfDot = prefs.crosshairEnabled &&
            (prefs.crosshairAccent == FfIconAccent.CRIMSON_RED || prefs.crosshairAccent == FfIconAccent.FIRE_ORANGE)

        val centerRes = FfLiveVisionAnalyzer.analyzeCenterRoi(
            argbPixels = reusableRoiPixels,
            width = roiW,
            height = roiH,
            previousLuma = previousLuma,
            baselineRedRatio = baselineRedRatio,
            ignoreInnerRedDot = hasRedSelfDot
        )
        previousLuma = centerRes.nextLuma
        baselineRedRatio = centerRes.nextBaselineRedRatio

        // 1b. ADS Scope-In (2x / 4x / Sniper) detection from center ROI
        val scopedNow = isLandscape && FfLiveVisionAnalyzer.analyzeScopeInState(
            argbPixels = reusableRoiPixels,
            width = roiW,
            height = roiH
        )

        // 1c. Sixth-Sense Peripheral Flank Motion (mid-screen panoramic band sampled at stride=3)
        val flankRes = if (isLandscape && prefs.sixthSenseFlankEnabled) {
            val stride = 3
            val bandY0 = (capH * 0.26f).roundToInt()
            val bandY1 = (capH * 0.66f).roundToInt().coerceAtMost(capH - 1)
            val fw = ((capW - 1) / stride + 1).coerceAtLeast(1)
            val fh = (((bandY1 - bandY0).coerceAtLeast(1) - 1) / stride + 1).coerceAtLeast(1)
            if (reusableFlankPixels.size != fw * fh) {
                reusableFlankPixels = IntArray(fw * fh)
            }
            extractDownsampledCrop(
                buffer = buffer,
                pixelStride = pixelStride,
                rowStride = rowStride,
                startX = 0,
                startY = bandY0,
                outW = fw,
                outH = fh,
                stride = stride,
                outPixels = reusableFlankPixels
            )
            FfLiveVisionAnalyzer.analyzeFlankMotion(
                argbPixels = reusableFlankPixels,
                width = fw,
                height = fh,
                previousBandLuma = previousBandLuma
            ).also { previousBandLuma = it.nextBandLuma }
        } else {
            previousBandLuma = null
            FfLiveVisionAnalyzer.FlankMotionResult(FfRadarAlert.NONE, 0f, 0f, 0f, ByteArray(0))
        }

        // 2. Top-left minimap radar ROI (active in landscape gameplay)
        val minimapRes = if (isLandscape) {
            val mW = (capW * 0.145f).roundToInt().coerceIn(16, capW / 3)
            val mH = (capH * 0.25f).roundToInt().coerceIn(16, capH / 2)
            val mStartX = (capW * 0.018f).roundToInt().coerceAtLeast(0)
            val mStartY = (capH * 0.025f).roundToInt().coerceAtLeast(0)
            if (reusableMinimapPixels.size != mW * mH) {
                reusableMinimapPixels = IntArray(mW * mH)
            }
            extractArgbCrop(buffer, pixelStride, rowStride, mStartX, mStartY, mW, mH, reusableMinimapPixels)
            FfLiveVisionAnalyzer.analyzeMinimapRadar(
                argbPixels = reusableMinimapPixels,
                width = mW,
                height = mH,
                baselineRedRatio = minimapBaselineRedRatio
            ).also { minimapBaselineRedRatio = it.nextBaselineRedRatio }
        } else {
            FfLiveVisionAnalyzer.MinimapRadarResult(FfRadarAlert.NONE, 0f, minimapBaselineRedRatio, false)
        }

        // 3. Bottom-center HP bar + fill %, Top-right active weapon box, & CS Buy-phase button
        var buyButtonDetected = false
        val (hpStatus, weaponRes) = if (isLandscape) {
            val hpW = (capW * 0.28f).roundToInt().coerceIn(16, capW / 2)
            val hpH = (capH * 0.14f).roundToInt().coerceIn(8, capH / 4)
            val hpStartX = ((capW - hpW) / 2).coerceAtLeast(0)
            val hpStartY = (capH * 0.78f).roundToInt().coerceIn(0, (capH - hpH).coerceAtLeast(0))
            if (reusableHpPixels.size != hpW * hpH) {
                reusableHpPixels = IntArray(hpW * hpH)
            }
            extractArgbCrop(buffer, pixelStride, rowStride, hpStartX, hpStartY, hpW, hpH, reusableHpPixels)
            val hp = FfLiveVisionAnalyzer.analyzeBottomHpBarStatus(reusableHpPixels, hpW, hpH)

            val wW = (capW * 0.19f).roundToInt().coerceIn(20, capW / 3)
            val wH = (capH * 0.11f).roundToInt().coerceIn(10, capH / 4)
            val wStartX = (capW * 0.80f).roundToInt().coerceIn(0, (capW - wW).coerceAtLeast(0))
            val wStartY = (capH * 0.02f).roundToInt().coerceIn(0, (capH - wH).coerceAtLeast(0))
            if (reusableWeaponPixels.size != wW * wH) {
                reusableWeaponPixels = IntArray(wW * wH)
            }
            extractArgbCrop(buffer, pixelStride, rowStride, wStartX, wStartY, wW, wH, reusableWeaponPixels)
            val wRes = FfLiveVisionAnalyzer.analyzeTopActiveWeapon(
                argbPixels = reusableWeaponPixels,
                width = wW,
                height = wH,
                previousAmmoMask = previousAmmoMask
            )
            previousAmmoMask = wRes.nextAmmoMask

            val bW = (capW * 0.09f).roundToInt().coerceIn(12, capW / 5)
            val bH = (capH * 0.14f).roundToInt().coerceIn(12, capH / 4)
            val bStartX = (capW * 0.57f).roundToInt().coerceIn(0, (capW - bW).coerceAtLeast(0))
            val bStartY = (capH * 0.48f).roundToInt().coerceIn(0, (capH - bH).coerceAtLeast(0))
            if (reusableBuyPixels.size != bW * bH) {
                reusableBuyPixels = IntArray(bW * bH)
            }
            extractArgbCrop(buffer, pixelStride, rowStride, bStartX, bStartY, bW, bH, reusableBuyPixels)
            buyButtonDetected = FfLiveVisionAnalyzer.analyzeBuyPhaseHud(reusableBuyPixels, bW, bH)

            hp to wRes
        } else {
            FfLiveVisionAnalyzer.HpBarStatus(false, 1.0f) to
                FfLiveVisionAnalyzer.WeaponBarAnalysisResult(FfWeaponSlot.UNKNOWN, false)
        }

        val hpBarDetected = hpStatus.hasHpBar
        val matchPositiveFrame = FfLiveVisionAnalyzer.isMatchPositiveFrame(
            hpBarDetected = hpBarDetected,
            hasMinimapStructure = minimapRes.hasMinimapStructure,
            hasWeaponHud = weaponRes.hasWeaponHud,
            wasInMatch = wasInMatch
        )
        if (matchPositiveFrame) {
            matchConsecutiveHits = (matchConsecutiveHits + 1).coerceAtMost(10)
            if (hpBarDetected || wasInMatch || matchConsecutiveHits >= 2) {
                inMatchHoldUntilMs = nowMs + MATCH_HOLD_MS
            }
        } else {
            matchConsecutiveHits = 0
        }

        val inMatch = isLandscape && nowMs <= inMatchHoldUntilMs

        // Detect end-of-match transition (inMatch true -> false) and emit real Post-Match Report!
        if (wasInMatch && !inMatch) {
            val prevElapsed = if (matchStartedAtMs > 0L) {
                ((nowMs - matchStartedAtMs) / 1_000L).toInt().coerceAtLeast(1)
            } else 0
            val totalHits = matchHeadHits + matchBodyHits
            if (prevElapsed >= 10 || totalHits >= 1 || matchRecoilOvershoots >= 2) {
                emitEndOfMatchReport(
                    nowMs = nowMs,
                    matchDurationSec = prevElapsed,
                    headHits = matchHeadHits,
                    bodyHits = matchBodyHits,
                    fightsCount = matchFightsCount,
                    radarCount = matchRadarAlertsCount,
                    weaponLabel = lastPrimaryWeaponClass.takeIf { it != FfWeaponClass.UNKNOWN }?.shortLabel
                        ?: latchedWeaponSlot.takeIf { it != FfWeaponSlot.UNKNOWN }?.shortLabel
                        ?: "GUN",
                    prefs = prefs,
                    recoilOvershoots = matchRecoilOvershoots
                )
            }
        }
        wasInMatch = inMatch

        if (inMatch) {
            if (matchStartedAtMs == 0L) {
                matchStartedAtMs = nowMs
                matchHeadHits = 0
                matchBodyHits = 0
                matchFightsCount = 0
                matchRadarAlertsCount = 0
                matchRecoilOvershoots = 0
                lastRecoilOvershootAtMs = 0L
                consecutiveBodyHits = 0
                autoTuneAppliedCount = 0
                lastPrimaryWeaponClass = FfWeaponClass.UNKNOWN
            }
            if (weaponRes.activeSlot != FfWeaponSlot.UNKNOWN) {
                latchedWeaponSlot = weaponRes.activeSlot
                latchedWeaponClass = weaponRes.weaponClass
                if (weaponRes.weaponClass != FfWeaponClass.MELEE_FIST &&
                    weaponRes.weaponClass != FfWeaponClass.UNKNOWN
                ) {
                    lastPrimaryWeaponClass = weaponRes.weaponClass
                }
            }
        } else {
            matchStartedAtMs = 0L
            combatStartedAtMs = 0L
            firingStartedAtMs = 0L
            lastAmmoFluxAtMs = 0L
            lockConsecutiveHits = 0
            radarConsecutiveHits = 0
            flankConsecutiveHits = 0
            scopeConsecutiveHits = 0
            lockLatchUntilMs = 0L
            radarHoldUntilMs = 0L
            damageHoldUntilMs = 0L
            hitHoldUntilMs = 0L
            combatHoldUntilMs = 0L
            flankHoldUntilMs = 0L
            scopeHoldUntilMs = 0L
            wasInCombatBout = false
            hasAutoAlignedThisMatchSession = false
            wasLockedForHaptic = false
            wasHeadConfirmForHaptic = false
            wasDangerForHaptic = false
            latchedWeaponSlot = FfWeaponSlot.UNKNOWN
            latchedWeaponClass = FfWeaponClass.UNKNOWN
            latchedRadar = FfRadarAlert.NONE
            latchedDamageDir = FfRadarAlert.NONE
            latchedFlank = FfRadarAlert.NONE
            latchedHitFeedback = FfHitFeedback.NONE
            latchedMeters = null
        }

        val inBuyPhase = FfLiveVisionAnalyzer.isEffectiveBuyPhase(
            inMatch = inMatch,
            buyButtonDetected = buyButtonDetected,
            enemyLocked = centerRes.enemyLocked,
            ammoChanged = weaponRes.ammoChanged,
            damageDirection = centerRes.damageDirection,
            hasHpBar = hpStatus.hasHpBar,
            hpFraction = hpStatus.hpFraction
        )

        // Enemy Lock (2 consecutive frames required)
        if (inMatch && !inBuyPhase && centerRes.enemyLocked) {
            lockConsecutiveHits = (lockConsecutiveHits + 1).coerceAtMost(10)
            if (lockConsecutiveHits >= 2) {
                lockLatchUntilMs = nowMs + LOCK_HOLD_MS
                latchedMovement = centerRes.suggestedMovement
                latchedRange = centerRes.detectedRange
                latchedMeters = centerRes.estimatedMeters
            }
        } else {
            lockConsecutiveHits = 0
        }

        // Minimap Radar Alert (2 consecutive frames required, suppressed during CS Buy Phase)
        if (inMatch && !inBuyPhase && minimapRes.alert != FfRadarAlert.NONE) {
            radarConsecutiveHits = (radarConsecutiveHits + 1).coerceAtMost(10)
            if (radarConsecutiveHits >= 2) {
                radarHoldUntilMs = nowMs + RADAR_HOLD_MS
                latchedRadar = minimapRes.alert
                if (nowMs - lastRadarRecordedAtMs >= 1_500L) {
                    lastRadarRecordedAtMs = nowMs
                    matchRadarAlertsCount++
                }
            }
        } else {
            radarConsecutiveHits = 0
        }

        // 360° Off-Screen Damage Crescent
        if (inMatch && !inBuyPhase && centerRes.damageDirection != FfRadarAlert.NONE) {
            damageHoldUntilMs = nowMs + DAMAGE_HOLD_MS
            latchedDamageDir = centerRes.damageDirection
        }

        // Auto Fire-Button Alignment on first clean combat entry (once per install unless user re-snaps)
        if (inMatch &&
            !inBuyPhase &&
            isLandscape &&
            !prefs.autoFireAlignDone &&
            !hasAutoAlignedThisMatchSession &&
            (nowMs - matchStartedAtMs) >= 1_400L
        ) {
            hasAutoAlignedThisMatchSession = true
            pendingAutoLocateFireBtn = true
        }

        // ADS Scope-In (2 consecutive frames required)
        if (inMatch && !inBuyPhase && scopedNow) {
            scopeConsecutiveHits = (scopeConsecutiveHits + 1).coerceAtMost(10)
            if (scopeConsecutiveHits >= 2) {
                scopeHoldUntilMs = nowMs + SCOPE_HOLD_MS
            }
        } else {
            scopeConsecutiveHits = 0
        }

        // Sixth-Sense Peripheral Flank Alert (2 consecutive frames, suppressed when aim is locked or buy phase)
        if (inMatch && !inBuyPhase && !centerRes.enemyLocked && flankRes.flankAlert != FfRadarAlert.NONE) {
            flankConsecutiveHits = (flankConsecutiveHits + 1).coerceAtMost(10)
            if (flankConsecutiveHits >= 2) {
                flankHoldUntilMs = nowMs + FLANK_HOLD_MS
                latchedFlank = flankRes.flankAlert
            }
        } else {
            flankConsecutiveHits = 0
        }

        // Hit-Confirm Popup Tally (Head Red vs Body White) + Auto Headshot Drag Tuner
        if (inMatch && !inBuyPhase && centerRes.hitFeedback != FfHitFeedback.NONE) {
            hitHoldUntilMs = nowMs + HIT_HOLD_MS
            latchedHitFeedback = centerRes.hitFeedback
            if (nowMs - lastHitRecordedAtMs >= 550L) {
                lastHitRecordedAtMs = nowMs
                when (centerRes.hitFeedback) {
                    FfHitFeedback.HEADSHOT_CONFIRMED -> {
                        matchHeadHits++
                        consecutiveBodyHits = 0
                    }
                    FfHitFeedback.BODY_CHEST_HIT -> {
                        matchBodyHits++
                        consecutiveBodyHits++
                        if (prefs.autoAdaptiveTuning &&
                            consecutiveBodyHits >= 2 &&
                            (nowMs - lastAutoTuneAtMs) >= 6_000L &&
                            prefs.matchTuningLevel < 4
                        ) {
                            consecutiveBodyHits = 0
                            lastAutoTuneAtMs = nowMs
                            autoTuneAppliedCount++
                            applyAutoHeadshotTuneStep(prefs)
                        }
                    }
                    FfHitFeedback.NONE -> Unit
                }
            }
        }

        // Recoil Bloom & Fire-Tap Cadence Coach (via real top-right ammo counter pixel flux)
        if (inMatch && !inBuyPhase && weaponRes.ammoChanged) {
            lastAmmoFluxAtMs = nowMs
            if (firingStartedAtMs == 0L) {
                firingStartedAtMs = nowMs
            }
        } else if (nowMs - lastAmmoFluxAtMs > 300L) {
            firingStartedAtMs = 0L
        }

        val activeStyleForWeapon = if (prefs.selectedPlayStyle == FfPlayStyle.ALL_ROUNDER &&
            latchedWeaponClass != FfWeaponClass.UNKNOWN
        ) {
            latchedWeaponClass.suggestedStyle
        } else {
            prefs.selectedPlayStyle
        }

        val recoilState = when {
            !inMatch || inBuyPhase || firingStartedAtMs == 0L -> FfRecoilCoachState.READY
            activeStyleForWeapon == FfPlayStyle.ONE_TAP || activeStyleForWeapon == FfPlayStyle.SNIPER ->
                FfRecoilCoachState.SWAP_GLOO
            (nowMs - firingStartedAtMs) >= 340L -> FfRecoilCoachState.RESET_NOW
            else -> FfRecoilCoachState.BURST_FIRING
        }
        if (recoilState == FfRecoilCoachState.RESET_NOW && (nowMs - lastRecoilOvershootAtMs) >= 1_600L) {
            lastRecoilOvershootAtMs = nowMs
            matchRecoilOvershoots++
        }

        val lowHpAlert = inMatch && hpStatus.hasHpBar && hpStatus.hpFraction < 0.36f
        val confirmedLockNow = inMatch && !inBuyPhase && centerRes.enemyLocked && lockConsecutiveHits >= 2
        val confirmedRadarNow = inMatch && !inBuyPhase && minimapRes.alert != FfRadarAlert.NONE && radarConsecutiveHits >= 2
        val confirmedDmgNow = inMatch && !inBuyPhase && centerRes.damageDirection != FfRadarAlert.NONE

        if (confirmedLockNow || confirmedRadarNow || confirmedDmgNow || lowHpAlert) {
            combatHoldUntilMs = nowMs + COMBAT_DUCK_HOLD_MS
        }

        val effectiveLocked = inMatch && !inBuyPhase && (confirmedLockNow || nowMs <= lockLatchUntilMs)
        val effectiveMovement = if (confirmedLockNow) {
            centerRes.suggestedMovement
        } else if (inMatch && nowMs <= lockLatchUntilMs) {
            latchedMovement
        } else {
            centerRes.suggestedMovement
        }
        val effectiveRange = if (confirmedLockNow) {
            centerRes.detectedRange
        } else if (inMatch && nowMs <= lockLatchUntilMs) {
            latchedRange
        } else {
            prefs.activeRange
        }
        val effectiveMeters = if (confirmedLockNow) {
            centerRes.estimatedMeters
        } else if (inMatch && nowMs <= lockLatchUntilMs) {
            latchedMeters
        } else {
            null
        }
        val effectiveRadar = if (confirmedRadarNow) {
            minimapRes.alert
        } else if (inMatch && !inBuyPhase && nowMs <= radarHoldUntilMs) {
            latchedRadar
        } else {
            FfRadarAlert.NONE
        }
        val effectiveDamageDir = if (confirmedDmgNow) {
            centerRes.damageDirection
        } else if (inMatch && !inBuyPhase && nowMs <= damageHoldUntilMs) {
            latchedDamageDir
        } else {
            FfRadarAlert.NONE
        }
        val effectiveHitFeedback = if (inMatch && nowMs <= hitHoldUntilMs) {
            latchedHitFeedback
        } else {
            FfHitFeedback.NONE
        }

        val effectiveFlank = if (inMatch && !inBuyPhase && !effectiveLocked && nowMs <= flankHoldUntilMs) {
            latchedFlank
        } else {
            FfRadarAlert.NONE
        }
        val effectiveScoped = inMatch && !inBuyPhase && ((scopedNow && scopeConsecutiveHits >= 2) || nowMs <= scopeHoldUntilMs)

        // Tactile Micro-Haptic Lock Pulses (100% Fair-Play thumb feedback on lock / headshot / flank)
        if (prefs.hapticLockEnabled && inMatch && !inBuyPhase) {
            val isLockedNow = confirmedLockNow
            if (isLockedNow && !wasLockedForHaptic && (nowMs - lastLockHapticAtMs) >= 420L) {
                lastLockHapticAtMs = nowMs
                vibrateSafe(16L, 125)
            }
            wasLockedForHaptic = isLockedNow

            val isHeadNow = effectiveHitFeedback == FfHitFeedback.HEADSHOT_CONFIRMED
            if (isHeadNow && !wasHeadConfirmForHaptic && (nowMs - lastHeadHapticAtMs) >= 750L) {
                lastHeadHapticAtMs = nowMs
                vibrateDoubleSafe()
            }
            wasHeadConfirmForHaptic = isHeadNow

            val isDangerNow = effectiveDamageDir != FfRadarAlert.NONE || effectiveFlank != FfRadarAlert.NONE || lowHpAlert
            if (isDangerNow && !wasDangerForHaptic && (nowMs - lastDangerHapticAtMs) >= 1_400L) {
                lastDangerHapticAtMs = nowMs
                vibrateSafe(28L, 175)
            }
            wasDangerForHaptic = isDangerNow
        } else {
            wasLockedForHaptic = false
            wasHeadConfirmForHaptic = false
            wasDangerForHaptic = false
        }

        val combatActive = inMatch && (effectiveLocked || effectiveRadar != FfRadarAlert.NONE || effectiveDamageDir != FfRadarAlert.NONE || effectiveFlank != FfRadarAlert.NONE || lowHpAlert || nowMs <= combatHoldUntilMs)
        if (combatActive) {
            if (combatStartedAtMs == 0L) combatStartedAtMs = nowMs
            if (!wasInCombatBout) {
                wasInCombatBout = true
                matchFightsCount++
            }
        } else {
            combatStartedAtMs = 0L
            wasInCombatBout = false
        }

        val matchElapsedSec = if (inMatch && matchStartedAtMs > 0L) {
            ((nowMs - matchStartedAtMs) / 1_000L).toInt().coerceAtLeast(0)
        } else {
            0
        }
        val combatElapsedSec = if (combatActive && combatStartedAtMs > 0L) {
            ((nowMs - combatStartedAtMs) / 1_000L).toInt().coerceAtLeast(0)
        } else {
            0
        }

        val totalRecordedHits = matchHeadHits + matchBodyHits
        val liveTuningHint = when {
            autoTuneAppliedCount > 0 && (nowMs - lastAutoTuneAtMs) <= 4_500L ->
                "⚡ AUTO +1 DRAG (LVL ${prefs.matchTuningLevel})"
            totalRecordedHits >= 3 && (matchHeadHits * 100 / totalRecordedHits) <= 35 ->
                "BODY LOCK • DRAG ↑ FASTER"
            else -> null
        }

        val prompt = FfLiveVisionAnalyzer.buildQteActionPrompt(
            enemyLocked = effectiveLocked,
            movement = effectiveMovement,
            playStyle = activeStyleForWeapon,
            inMatch = inMatch,
            activeWeaponSlot = latchedWeaponSlot,
            recoilState = recoilState
        )

        FfLiveVisionBus.update(
            FfLiveVisionState(
                isActive = true,
                inMatch = inMatch,
                enemyLocked = effectiveLocked,
                suggestedMovement = effectiveMovement,
                detectedRange = effectiveRange,
                estimatedMeters = effectiveMeters,
                radarAlert = effectiveRadar,
                combatActive = combatActive,
                activeWeaponSlot = latchedWeaponSlot,
                weaponClass = latchedWeaponClass,
                hitFeedback = effectiveHitFeedback,
                recoilState = recoilState,
                damageDirection = effectiveDamageDir,
                hpFraction = hpStatus.hpFraction,
                lowHpAlert = lowHpAlert,
                inBuyPhase = inBuyPhase,
                matchHeadHits = matchHeadHits,
                matchBodyHits = matchBodyHits,
                liveTuningHint = liveTuningHint,
                flankAlert = effectiveFlank,
                isScopedIn = effectiveScoped,
                autoTuningAppliedStep = autoTuneAppliedCount,
                autoFireAligned = prefs.autoFireAlignDone,
                matchElapsedSec = matchElapsedSec,
                combatElapsedSec = combatElapsedSec,
                confidence = if (inMatch) centerRes.confidence else 0f,
                qtePrompt = prompt,
                redCrosshairScore = centerRes.redRatio,
                cxBias = centerRes.cxBias,
                lastUpdatedMs = nowMs
            )
        )
    }

    private fun applyAutoHeadshotTuneStep(prefs: FfPreferencesState) {
        scope.launch {
            val newLevel = FfMusicPreferencesStore.adjustMatchTuningLevel(applicationContext, +1)
            val metrics = FfHardwareInspector.readHardwareMetrics(applicationContext)
            val saved = FfSensitivityCalculator.deserializeProfile(prefs.savedSensitivityJson)
            val resolvedStyle = saved?.playStyle ?: prefs.selectedPlayStyle
            val updated = FfSensitivityCalculator.calculateProfile(
                metrics = metrics,
                swipes = emptyList(),
                playStyle = resolvedStyle,
                clawMode = saved?.clawMode ?: prefs.selectedClawMode,
                activeRange = prefs.activeRange,
                matchTuningLevel = newLevel,
                customFireButtonPct = prefs.customFireButtonPct
            )
            FfMusicPreferencesStore.saveSensitivityProfile(applicationContext, updated)
        }
    }

    private fun vibrateSafe(durationMs: Long, amplitude: Int) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs)
            }
        }
    }

    private fun vibrateDoubleSafe() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val timings = longArrayOf(0L, 16L, 38L, 24L)
                val amps = intArrayOf(0, 150, 0, 220)
                vib.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(longArrayOf(0L, 16L, 38L, 24L), -1)
            }
        }
    }

    private fun emitEndOfMatchReport(
        nowMs: Long,
        matchDurationSec: Int,
        headHits: Int,
        bodyHits: Int,
        fightsCount: Int,
        radarCount: Int,
        weaponLabel: String,
        prefs: FfPreferencesState,
        recoilOvershoots: Int = 0
    ) {
        val metrics = FfHardwareInspector.readHardwareMetrics(applicationContext)
        val currentProfile = FfSensitivityCalculator.deserializeProfile(prefs.savedSensitivityJson)
            ?: FfSensitivityCalculator.calculateProfile(
                metrics = metrics,
                swipes = emptyList(),
                playStyle = prefs.selectedPlayStyle,
                clawMode = prefs.selectedClawMode,
                activeRange = prefs.activeRange,
                matchTuningLevel = prefs.matchTuningLevel,
                customFireButtonPct = prefs.customFireButtonPct
            )
        val report = FfMatchReportAdvisor.buildReport(
            nowMs = nowMs,
            matchDurationSec = matchDurationSec,
            headHits = headHits,
            bodyHits = bodyHits,
            fightsCount = fightsCount,
            radarAlertsCount = radarCount,
            primaryWeaponLabel = weaponLabel,
            currentProfile = currentProfile,
            recoilOvershoots = recoilOvershoots
        )
        FfLiveVisionBus.emitMatchReport(report)
        scope.launch {
            FfMusicPreferencesStore.saveLastMatchReport(applicationContext, report)
        }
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
        previousLuma = null
        previousBandLuma = null
        previousAmmoMask = null
        baselineRedRatio = 0f
        minimapBaselineRedRatio = 0f
        matchConsecutiveHits = 0
        lockConsecutiveHits = 0
        radarConsecutiveHits = 0
        flankConsecutiveHits = 0
        scopeConsecutiveHits = 0
        inMatchHoldUntilMs = 0L
        lockLatchUntilMs = 0L
        radarHoldUntilMs = 0L
        damageHoldUntilMs = 0L
        hitHoldUntilMs = 0L
        combatHoldUntilMs = 0L
        flankHoldUntilMs = 0L
        scopeHoldUntilMs = 0L
        matchStartedAtMs = 0L
        combatStartedAtMs = 0L
        firingStartedAtMs = 0L
        lastAmmoFluxAtMs = 0L
        matchRecoilOvershoots = 0
        lastRecoilOvershootAtMs = 0L
        consecutiveBodyHits = 0
        lastAutoTuneAtMs = 0L
        autoTuneAppliedCount = 0
        hasAutoAlignedThisMatchSession = false
        wasInMatch = false
        wasInCombatBout = false
        wasLockedForHaptic = false
        wasHeadConfirmForHaptic = false
        wasDangerForHaptic = false
        latchedWeaponSlot = FfWeaponSlot.UNKNOWN
        latchedWeaponClass = FfWeaponClass.UNKNOWN
        latchedRadar = FfRadarAlert.NONE
        latchedDamageDir = FfRadarAlert.NONE
        latchedFlank = FfRadarAlert.NONE
        latchedHitFeedback = FfHitFeedback.NONE
        latchedMeters = null
    }

    private fun stopVisionCleanly() {
        val nowMs = System.currentTimeMillis()
        if (wasInMatch && matchStartedAtMs > 0L) {
            val prevElapsed = ((nowMs - matchStartedAtMs) / 1_000L).toInt().coerceAtLeast(1)
            val totalHits = matchHeadHits + matchBodyHits
            if (prevElapsed >= 10 || totalHits >= 1 || matchRecoilOvershoots >= 2) {
                emitEndOfMatchReport(
                    nowMs = nowMs,
                    matchDurationSec = prevElapsed,
                    headHits = matchHeadHits,
                    bodyHits = matchBodyHits,
                    fightsCount = matchFightsCount,
                    radarCount = matchRadarAlertsCount,
                    weaponLabel = lastPrimaryWeaponClass.takeIf { it != FfWeaponClass.UNKNOWN }?.shortLabel
                        ?: latchedWeaponSlot.takeIf { it != FfWeaponSlot.UNKNOWN }?.shortLabel
                        ?: "GUN",
                    prefs = currentPrefs,
                    recoilOvershoots = matchRecoilOvershoots
                )
            }
        }
        tearDownProjection()
        FfLiveVisionBus.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val ACTION_START_VISION = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_START_VISION"
        const val ACTION_STOP_VISION = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_STOP_VISION"
        const val ACTION_AUTO_LOCATE_FIRE_BUTTON = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_AUTO_LOCATE_FIRE_BUTTON"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_MANUAL_SNAP = "extra_manual_snap"

        private const val FRAME_INTERVAL_MS = 85L
        private const val LOCK_HOLD_MS = 450L
        private const val RADAR_HOLD_MS = 900L
        private const val DAMAGE_HOLD_MS = 800L
        private const val FLANK_HOLD_MS = 850L
        private const val SCOPE_HOLD_MS = 420L
        private const val HIT_HOLD_MS = 700L
        private const val COMBAT_DUCK_HOLD_MS = 1_500L
        private const val MATCH_HOLD_MS = 5_500L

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

        fun requestAutoLocateFireButton(context: Context, manual: Boolean = true) {
            runCatching {
                context.startService(
                    Intent(context, FfLiveVisionService::class.java).apply {
                        action = ACTION_AUTO_LOCATE_FIRE_BUTTON
                        putExtra(EXTRA_MANUAL_SNAP, manual)
                    }
                )
            }.onFailure { err ->
                FfMusicRuntimeBus.update {
                    it.copy(statusMessage = "Auto-Locate failed: ${err.javaClass.simpleName}")
                }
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
                    it.copy(statusMessage = "Screen Vision FGS blocked: ${err.javaClass.simpleName}")
                }
                false
            }
        }
    }
}
