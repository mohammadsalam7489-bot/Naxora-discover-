package com.example.ffmusic

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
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
 * 1. Center combat ROI -> red aim-lock reticle, Left/Right target drift, and visual stadia range (~m)
 * 2. Top-left unobstructed minimap ROI -> directional gunshot/footstep radar alerts (⬅/⬆/➡/⬇)
 */
class FfLiveVisionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    @Volatile
    private var currentPrefs: FfPreferencesState = FfPreferencesState()

    @Volatile
    private var lastAnalyzedAtMs = 0L

    @Volatile
    private var lockLatchUntilMs = 0L

    @Volatile
    private var combatHoldUntilMs = 0L

    @Volatile
    private var radarHoldUntilMs = 0L

    @Volatile
    private var inMatchHoldUntilMs = 0L

    @Volatile
    private var matchConsecutiveHits = 0

    @Volatile
    private var matchStartedAtMs = 0L

    @Volatile
    private var combatStartedAtMs = 0L

    @Volatile
    private var latchedMovement: FfTargetMovement = FfTargetMovement.CENTER_STILL

    @Volatile
    private var latchedRange: FfEngagementRange = FfEngagementRange.MID_35M

    @Volatile
    private var latchedMeters: Int? = null

    @Volatile
    private var latchedRadar: FfRadarAlert = FfRadarAlert.NONE

    @Volatile
    private var latchedWeaponSlot: FfWeaponSlot = FfWeaponSlot.UNKNOWN

    private var previousLuma: ByteArray? = null
    private var baselineRedRatio = 0f
    private var minimapBaselineRedRatio = 0f
    private var reusableRoiPixels = IntArray(0)
    private var reusableMinimapPixels = IntArray(0)
    private var reusableHpPixels = IntArray(0)
    private var reusableWeaponPixels = IntArray(0)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopVisionCleanly()
        }
    }

    override fun onCreate() {
        super.onCreate()
        FfMusicRuntimeBus.ensureNotificationChannels(this)
        scope.launch {
            FfMusicPreferencesStore.observe(applicationContext).collectLatest { prefs ->
                currentPrefs = prefs
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_VISION -> {
                stopVisionCleanly()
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

        return NotificationCompat.Builder(this, FfMusicRuntimeBus.CHANNEL_VISION_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Naxora Live Aim & Radar Vision")
            .setContentText("Tracking center reticle, visual range & minimap alerts")
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "Stop Live Vision", stopPi)
            .build()
    }

    private fun startProjectionPipeline(resultCode: Int, resultData: Intent) {
        tearDownProjection()

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val projection = runCatching { mgr?.getMediaProjection(resultCode, resultData) }.getOrNull()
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

        val (screenW, screenH, densityDpi) = readDisplayDimensions()
        val maxDim = 360f
        val scale = (maxDim / maxOf(screenW, screenH).toFloat()).coerceIn(0.12f, 0.45f)
        val capW = (screenW * scale).roundToInt().coerceIn(120, 420)
        val capH = (screenH * scale).roundToInt().coerceIn(120, 420)

        val reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastAnalyzedAtMs < FRAME_INTERVAL_MS) return@setOnImageAvailableListener
                lastAnalyzedAtMs = now
                processCapturedFrame(image, capW, capH, now)
            } finally {
                image.close()
            }
        }, handler)

        virtualDisplay = runCatching {
            projection.createVirtualDisplay(
                "NaxoraFfLiveVision",
                capW,
                capH,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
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
                qtePrompt = "SCANNING AIM",
                lastUpdatedMs = System.currentTimeMillis()
            )
        )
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

        // 1. Center combat ROI (~36% width x ~44% height around crosshair)
        val roiW = (capW * 0.36f).roundToInt().coerceIn(32, capW)
        val roiH = (capH * 0.44f).roundToInt().coerceIn(32, capH)
        val startX = ((capW - roiW) / 2).coerceAtLeast(0)
        val startY = ((capH - roiH) / 2).coerceAtLeast(0)

        if (reusableRoiPixels.size != roiW * roiH) {
            reusableRoiPixels = IntArray(roiW * roiH)
        }
        extractArgbCrop(buffer, pixelStride, rowStride, startX, startY, roiW, roiH, reusableRoiPixels)

        val prefs = currentPrefs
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

        val isLandscape = capW > capH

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

        // 3. Bottom-center HP bar ROI & Top-right weapon slot HUD (landscape in-match verification)
        val (hpBarDetected, weaponRes) = if (isLandscape) {
            val hpW = (capW * 0.26f).roundToInt().coerceIn(16, capW / 2)
            val hpH = (capH * 0.11f).roundToInt().coerceIn(8, capH / 4)
            val hpStartX = ((capW - hpW) / 2).coerceAtLeast(0)
            val hpStartY = (capH * 0.81f).roundToInt().coerceIn(0, (capH - hpH).coerceAtLeast(0))
            if (reusableHpPixels.size != hpW * hpH) {
                reusableHpPixels = IntArray(hpW * hpH)
            }
            extractArgbCrop(buffer, pixelStride, rowStride, hpStartX, hpStartY, hpW, hpH, reusableHpPixels)
            val hasHp = FfLiveVisionAnalyzer.analyzeBottomHpBar(reusableHpPixels, hpW, hpH)

            val wW = (capW * 0.22f).roundToInt().coerceIn(18, capW / 3)
            val wH = (capH * 0.15f).roundToInt().coerceIn(10, capH / 4)
            val wStartX = (capW - wW - (capW * 0.01f).roundToInt()).coerceAtLeast(0)
            val wStartY = (capH * 0.13f).roundToInt().coerceIn(0, (capH - wH).coerceAtLeast(0))
            if (reusableWeaponPixels.size != wW * wH) {
                reusableWeaponPixels = IntArray(wW * wH)
            }
            extractArgbCrop(buffer, pixelStride, rowStride, wStartX, wStartY, wW, wH, reusableWeaponPixels)
            val wRes = FfLiveVisionAnalyzer.analyzeWeaponSlotBar(reusableWeaponPixels, wW, wH)
            hasHp to wRes
        } else {
            false to FfLiveVisionAnalyzer.WeaponBarAnalysisResult(FfWeaponSlot.UNKNOWN, false)
        }

        val matchPositiveFrame = hpBarDetected || (minimapRes.hasMinimapStructure && weaponRes.hasWeaponHud)
        if (matchPositiveFrame) {
            matchConsecutiveHits = (matchConsecutiveHits + 1).coerceAtMost(10)
            if (hpBarDetected || matchConsecutiveHits >= 2) {
                inMatchHoldUntilMs = nowMs + MATCH_HOLD_MS
            }
        } else {
            matchConsecutiveHits = 0
        }

        val inMatch = isLandscape && nowMs <= inMatchHoldUntilMs
        if (inMatch) {
            if (matchStartedAtMs == 0L) matchStartedAtMs = nowMs
            if (weaponRes.activeSlot != FfWeaponSlot.UNKNOWN) {
                latchedWeaponSlot = weaponRes.activeSlot
            }
        } else {
            matchStartedAtMs = 0L
            combatStartedAtMs = 0L
            lockLatchUntilMs = 0L
            radarHoldUntilMs = 0L
            combatHoldUntilMs = 0L
            latchedWeaponSlot = FfWeaponSlot.UNKNOWN
            latchedRadar = FfRadarAlert.NONE
        }

        if (inMatch && centerRes.enemyLocked) {
            lockLatchUntilMs = nowMs + LOCK_HOLD_MS
            latchedMovement = centerRes.suggestedMovement
            latchedRange = centerRes.detectedRange
            latchedMeters = centerRes.estimatedMeters
        }
        if (inMatch && minimapRes.alert != FfRadarAlert.NONE) {
            radarHoldUntilMs = nowMs + RADAR_HOLD_MS
            latchedRadar = minimapRes.alert
        }
        if (inMatch && (centerRes.enemyLocked || minimapRes.alert != FfRadarAlert.NONE)) {
            combatHoldUntilMs = nowMs + COMBAT_DUCK_HOLD_MS
        }

        val effectiveLocked = inMatch && (centerRes.enemyLocked || nowMs <= lockLatchUntilMs)
        val effectiveMovement = if (inMatch && centerRes.enemyLocked) {
            centerRes.suggestedMovement
        } else if (inMatch && nowMs <= lockLatchUntilMs) {
            latchedMovement
        } else {
            centerRes.suggestedMovement
        }
        val effectiveRange = if (inMatch && centerRes.enemyLocked) {
            centerRes.detectedRange
        } else if (inMatch && nowMs <= lockLatchUntilMs) {
            latchedRange
        } else {
            prefs.activeRange
        }
        val effectiveMeters = if (inMatch && centerRes.enemyLocked) {
            centerRes.estimatedMeters
        } else if (inMatch && nowMs <= lockLatchUntilMs) {
            latchedMeters
        } else {
            null
        }
        val effectiveRadar = if (inMatch && minimapRes.alert != FfRadarAlert.NONE) {
            minimapRes.alert
        } else if (inMatch && nowMs <= radarHoldUntilMs) {
            latchedRadar
        } else {
            FfRadarAlert.NONE
        }
        val combatActive = inMatch && (effectiveLocked || effectiveRadar != FfRadarAlert.NONE || nowMs <= combatHoldUntilMs)
        if (combatActive) {
            if (combatStartedAtMs == 0L) combatStartedAtMs = nowMs
        } else {
            combatStartedAtMs = 0L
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

        val prompt = FfLiveVisionAnalyzer.buildQteActionPrompt(
            enemyLocked = effectiveLocked,
            movement = effectiveMovement,
            playStyle = prefs.selectedPlayStyle,
            inMatch = inMatch,
            activeWeaponSlot = latchedWeaponSlot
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

    private fun readDisplayDimensions(): Triple<Int, Int, Int> {
        val dm = resources.displayMetrics
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching { wm.currentWindowMetrics.bounds }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return Triple(bounds.width(), bounds.height(), dm.densityDpi.coerceAtLeast(160))
            }
        }
        return Triple(dm.widthPixels.coerceAtLeast(360), dm.heightPixels.coerceAtLeast(360), dm.densityDpi.coerceAtLeast(160))
    }

    private fun tearDownProjection() {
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
        previousLuma = null
        baselineRedRatio = 0f
        minimapBaselineRedRatio = 0f
    }

    private fun stopVisionCleanly() {
        tearDownProjection()
        FfLiveVisionBus.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val ACTION_START_VISION = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_START_VISION"
        const val ACTION_STOP_VISION = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_STOP_VISION"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val FRAME_INTERVAL_MS = 85L
        private const val LOCK_HOLD_MS = 480L
        private const val RADAR_HOLD_MS = 1_200L
        private const val COMBAT_DUCK_HOLD_MS = 3_800L
        private const val MATCH_HOLD_MS = 3_500L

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

        fun startWithResult(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, FfLiveVisionService::class.java).apply {
                action = ACTION_START_VISION
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
