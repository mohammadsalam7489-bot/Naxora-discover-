package com.example.ffmusic

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Lightweight native-View Pro Gaming HUD overlays managed cleanly alongside [FfFloatingController]:
 * 1) Custom Sniper & MIL-Rangefinder Crosshair (click-through, zero touch interference)
 * 2) Live FPS + Ping + Battery Temperature HUD pill (draggable)
 * 3) Multi-Zone Mathematical Fire-Button Drag-Arc Guide (80m / 35m / 10m calibrated in real mm/px)
 * 4) 1-Tap Skill / Safe-Zone Cooldown Countdown Pill (draggable)
 * 5) 1-Tap Enemy Direction Mini-Pill (↖ Left | ↑ Straight | ↗ Right) for instant Rotation J-Hook switching
 *
 * 100% Fair-Play safe: never reads game memory, never captures screen, never auto-taps.
 */
class FfProHudOverlays(
    private val context: Context,
    private val onDragArcPositionSaved: (Float, Float) -> Unit,
    private val onTargetMovementSelected: (FfTargetMovement) -> Unit = {}
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    // 1. Crosshair window
    private var crosshairView: CrosshairCanvasView? = null
    private var crosshairParams: WindowManager.LayoutParams? = null
    private var isCrosshairAttached = false

    // 2. Telemetry & real-time FPS/Thermal probe state
    private var telemetryView: TextView? = null
    private var telemetryParams: WindowManager.LayoutParams? = null
    private var isTelemetryAttached = false
    private var lastTelemetryScreenW = 0
    private var lastTelemetryScreenH = 0
    private var telemetryScope: CoroutineScope? = null
    private var telemetryJob: Job? = null
    private var choreographerRunning = false
    private var frameCount = 0
    private var lastFpsSampleNs = 0L
    private var currentFps = 60
    private var currentPingMs: Int? = null
    private var lastTempTenthsC = 340
    private var realtimeCompEma = 1.0f
    private var latestPrefs: FfPreferencesState = FfPreferencesState()

    private val fpsCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!choreographerRunning) return
            if (lastFpsSampleNs == 0L) {
                lastFpsSampleNs = frameTimeNanos
            } else {
                frameCount++
                val elapsedNs = frameTimeNanos - lastFpsSampleNs
                if (elapsedNs >= 1_000_000_000L) {
                    currentFps = ((frameCount * 1_000_000_000.0) / elapsedNs).roundToInt().coerceIn(1, 240)
                    frameCount = 0
                    lastFpsSampleNs = frameTimeNanos
                    val metrics = FfHardwareInspector.readHardwareMetrics(context)
                    realtimeCompEma = FfSensitivityCalculator.computeRealtimeCompensation(
                        liveFps = currentFps,
                        targetRefreshHz = metrics.refreshRateHz,
                        batteryTempTenthsC = lastTempTenthsC,
                        previousEma = realtimeCompEma
                    )
                    if (isTelemetryAttached) refreshTelemetryText()
                    if (isDragArcAttached) showOrUpdateDragArc(latestPrefs)
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    // 3. Drag-Arc Guide window + Gravity wrist-tilt listener
    private var dragArcView: DragArcCanvasView? = null
    private var dragArcParams: WindowManager.LayoutParams? = null
    private var isDragArcAttached = false
    private var lastDragArcUnlocked: Boolean? = null
    private var lastDragScreenW = 0
    private var lastDragScreenH = 0
    private var wristTiltBiasDeg = 0f
    private var lastDrawnTiltBiasDeg = 0f
    private var isSensorRegistered = false
    private val sensorManager by lazy {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    private val gravityListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val ev = event ?: return
            val (screenW, screenH) = readFullscreenBounds()
            val isLandscape = screenW > screenH
            val nextTilt = FfSensitivityCalculator.computeGravityTiltBiasDeg(
                gx = ev.values.getOrElse(0) { 0f },
                gy = ev.values.getOrElse(1) { 9.8f },
                isLandscape = isLandscape,
                previousTiltDeg = wristTiltBiasDeg
            )
            wristTiltBiasDeg = nextTilt
            if (isDragArcAttached && abs(nextTilt - lastDrawnTiltBiasDeg) >= 0.45f) {
                lastDrawnTiltBiasDeg = nextTilt
                dragArcView?.updateTiltBias(nextTilt)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    // 4. Cooldown Timer pill window
    private var cooldownView: TextView? = null
    private var cooldownParams: WindowManager.LayoutParams? = null
    private var isCooldownAttached = false
    private var lastCooldownScreenW = 0
    private var lastCooldownScreenH = 0
    private var cooldownPresetSec = 45
    private var cooldownRemainingSec = 0
    private var isCooldownRunning = false
    private var cooldownScope: CoroutineScope? = null
    private var cooldownJob: Job? = null

    // 5. 1-Tap Quick-Direction Mini-Pill (Left ↖ | Straight ↑ | Right ↗)
    private var dirPillView: LinearLayout? = null
    private var dirPillButtons: Map<FfTargetMovement, TextView> = emptyMap()
    private var dirPillParams: WindowManager.LayoutParams? = null
    private var isDirPillAttached = false
    private var lastDirScreenW = 0
    private var lastDirScreenH = 0

    fun showOrUpdate(prefs: FfPreferencesState) {
        latestPrefs = prefs
        if (!FfPermissionHelper.hasOverlayPermission(context)) {
            hideAll()
            return
        }

        if (prefs.crosshairEnabled) showOrUpdateCrosshair(prefs) else hideCrosshair()
        if (prefs.telemetryHudEnabled) showOrUpdateTelemetry(prefs) else hideTelemetryOnly()
        if (prefs.dragArcGuideEnabled) {
            showOrUpdateDragArc(prefs)
            showOrUpdateDirPill(prefs)
        } else {
            hideDragArc()
            hideDirPill()
        }
        if (prefs.cooldownHudEnabled) showOrUpdateCooldown(prefs) else hideCooldown()

        syncFpsProbeState(prefs.telemetryHudEnabled || prefs.dragArcGuideEnabled)
        syncTiltSensorState(prefs.dragArcGuideEnabled)
    }

    fun hideAll() {
        syncFpsProbeState(false)
        syncTiltSensorState(false)
        hideCrosshair()
        hideTelemetryOnly()
        hideDragArc()
        hideDirPill()
        hideCooldown()
    }

    private fun overlayWindowType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
    }

    private fun readFullscreenBounds(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching { windowManager.currentWindowMetrics.bounds }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val dm = context.resources.displayMetrics
        return dm.widthPixels.coerceAtLeast(320) to dm.heightPixels.coerceAtLeast(320)
    }

    private fun WindowManager.LayoutParams.applyCutoutShortEdges() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    // -------------------------------------------------------------------------
    // 1. Custom Sniper & MIL-Rangefinder Crosshair
    // -------------------------------------------------------------------------
    private fun showOrUpdateCrosshair(prefs: FfPreferencesState) {
        val baseBox = if (prefs.crosshairStyle == FfCrosshairStyle.RANGEFINDER_MIL) {
            (prefs.crosshairSizeDp + 34).coerceIn(48, 76)
        } else {
            (prefs.crosshairSizeDp + 18).coerceIn(28, 56)
        }
        val boxPx = dp(baseBox)
        if (!isCrosshairAttached || crosshairView == null) {
            val view = CrosshairCanvasView(context).apply {
                updateStyle(prefs.crosshairStyle, prefs.crosshairAccent.colorHex.toInt(), prefs.crosshairSizeDp)
            }
            val params = WindowManager.LayoutParams(
                boxPx,
                boxPx,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
                applyCutoutShortEdges()
            }
            val ok = runCatching {
                windowManager.addView(view, params)
                true
            }.getOrDefault(false)
            if (ok) {
                crosshairView = view
                crosshairParams = params
                isCrosshairAttached = true
            }
        } else {
            crosshairView?.updateStyle(
                prefs.crosshairStyle,
                prefs.crosshairAccent.colorHex.toInt(),
                prefs.crosshairSizeDp
            )
            crosshairParams?.let { p ->
                if (p.width != boxPx || p.height != boxPx) {
                    p.width = boxPx
                    p.height = boxPx
                    crosshairView?.let { v -> runCatching { windowManager.updateViewLayout(v, p) } }
                }
            }
        }
    }

    private fun hideCrosshair() {
        if (!isCrosshairAttached) return
        runCatching { crosshairView?.let { windowManager.removeView(it) } }
        crosshairView = null
        crosshairParams = null
        isCrosshairAttached = false
    }

    // -------------------------------------------------------------------------
    // 2. Live FPS + Ping + Temp HUD Pill
    // -------------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility")
    private fun showOrUpdateTelemetry(prefs: FfPreferencesState) {
        val accent = prefs.iconAccent.colorHex.toInt()
        if (!isTelemetryAttached || telemetryView == null) {
            val pill = TextView(context).apply {
                textSize = 10.5f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                elevation = dp(8).toFloat()
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(99).toFloat()
                    setColor(Color.parseColor("#CC080C17"))
                    setStroke(dp(1), accent)
                }
                text = "FPS -- • --ms • --°C"
            }

            val (screenW, screenH) = readFullscreenBounds()
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(14)
                y = (screenH * 0.055f).roundToInt().coerceAtLeast(dp(24))
                applyCutoutShortEdges()
            }

            var initX = 0
            var initY = 0
            var downX = 0f
            var downY = 0f
            pill.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x
                        initY = params.y
                        downX = ev.rawX
                        downY = ev.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val (liveW, liveH) = readFullscreenBounds()
                        val maxX = (liveW - v.width.coerceAtLeast(dp(80))).coerceAtLeast(0)
                        val maxY = (liveH - v.height.coerceAtLeast(dp(28)) - dp(12)).coerceAtLeast(dp(16))
                        params.x = (initX + (ev.rawX - downX).roundToInt()).coerceIn(0, maxX)
                        params.y = (initY + (ev.rawY - downY).roundToInt()).coerceIn(dp(12), maxY)
                        runCatching { windowManager.updateViewLayout(v, params) }
                        true
                    }
                    else -> false
                }
            }

            val ok = runCatching {
                windowManager.addView(pill, params)
                true
            }.getOrDefault(false)

            if (ok) {
                telemetryView = pill
                telemetryParams = params
                isTelemetryAttached = true
                lastTelemetryScreenW = screenW
                lastTelemetryScreenH = screenH
                startPingProbe()
                refreshTelemetryText()
            }
        } else {
            val (screenW, screenH) = readFullscreenBounds()
            if (screenW != lastTelemetryScreenW || screenH != lastTelemetryScreenH) {
                lastTelemetryScreenW = screenW
                lastTelemetryScreenH = screenH
                telemetryParams?.let { p ->
                    p.x = dp(14)
                    p.y = (screenH * 0.055f).roundToInt().coerceAtLeast(dp(24))
                    telemetryView?.let { v -> runCatching { windowManager.updateViewLayout(v, p) } }
                }
            }
            telemetryView?.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(99).toFloat()
                setColor(Color.parseColor("#CC080C17"))
                setStroke(dp(1), accent)
            }
            refreshTelemetryText()
        }
    }

    private fun syncFpsProbeState(shouldRun: Boolean) {
        if (shouldRun && !choreographerRunning) {
            choreographerRunning = true
            frameCount = 0
            lastFpsSampleNs = 0L
            mainHandler.post {
                if (choreographerRunning) {
                    Choreographer.getInstance().postFrameCallback(fpsCallback)
                }
            }
        } else if (!shouldRun && choreographerRunning) {
            choreographerRunning = false
            mainHandler.post { Choreographer.getInstance().removeFrameCallback(fpsCallback) }
            realtimeCompEma = 1.0f
        }
    }

    private fun syncTiltSensorState(shouldRun: Boolean) {
        val sm = sensorManager ?: return
        if (shouldRun && !isSensorRegistered) {
            val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (sensor != null) {
                isSensorRegistered = sm.registerListener(gravityListener, sensor, SensorManager.SENSOR_DELAY_UI)
            }
        } else if (!shouldRun && isSensorRegistered) {
            runCatching { sm.unregisterListener(gravityListener) }
            isSensorRegistered = false
            wristTiltBiasDeg = 0f
            lastDrawnTiltBiasDeg = 0f
        }
    }

    private fun startPingProbe() {
        telemetryScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        telemetryScope = scope
        telemetryJob = scope.launch {
            while (isActive) {
                currentPingMs = probePingMs()
                refreshTelemetryText()
                delay(4_000L)
            }
        }
    }

    private suspend fun probePingMs(): Int? = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.nanoTime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress("1.1.1.1", 443), 1_200)
            }
            val elapsed = ((System.nanoTime() - start) / 1_000_000L).toInt()
            elapsed.coerceIn(1, 999)
        }.getOrNull()
    }

    private fun refreshTelemetryText() {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        if (tempTenths > 0) lastTempTenthsC = tempTenths

        val view = telemetryView ?: return
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
        val pct = if (level >= 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else null
        val tempStr = if (tempTenths > 0) "${(tempTenths / 10f).roundToInt()}°C" else "--°C"
        val pingStr = currentPingMs?.let { "${it}ms" } ?: "--ms"
        val batStr = pct?.let { "${it}%" } ?: "--%"

        val color = when {
            (currentPingMs ?: 40) > 130 || (tempTenths > 430) -> Color.parseColor("#FF6B6B")
            (currentPingMs ?: 40) > 75 || (tempTenths > 395) -> Color.parseColor("#FBBF24")
            else -> Color.parseColor("#34D399")
        }
        view.setTextColor(color)
        view.text = "${currentFps}FPS • $pingStr • $tempStr • $batStr"
    }

    private fun hideTelemetryOnly() {
        telemetryJob?.cancel()
        telemetryJob = null
        telemetryScope?.cancel()
        telemetryScope = null
        if (!isTelemetryAttached) return
        runCatching { telemetryView?.let { windowManager.removeView(it) } }
        telemetryView = null
        telemetryParams = null
        isTelemetryAttached = false
        lastTelemetryScreenW = 0
        lastTelemetryScreenH = 0
    }

    // -------------------------------------------------------------------------
    // 3. Multi-Zone Mathematical Fire-Button Drag-Arc Guide
    // -------------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility")
    private fun showOrUpdateDragArc(prefs: FfPreferencesState) {
        val metrics = FfHardwareInspector.readHardwareMetrics(context)
        val savedProfile = FfSensitivityCalculator.deserializeProfile(prefs.savedSensitivityJson)
        val genSens = savedProfile?.general ?: 176
        val rdSens = savedProfile?.redDot ?: 164
        val matchScale = FfSensitivityCalculator.computeMatchDragScale(prefs.matchTuningLevel)
        val fireBtnPct = if (prefs.customFireButtonPct in 36..72) {
            prefs.customFireButtonPct
        } else {
            savedProfile?.recommendedFireButtonPct ?: 50
        }
        val fireRingRadiusDp = FfSensitivityCalculator.computeFireRingRadiusDp(fireBtnPct)

        val closeBallistics = FfSensitivityCalculator.computeRangeBallistics(
            genSens, rdSens, prefs.selectedPlayStyle, metrics, FfEngagementRange.CLOSE_10M, realtimeCompEma, matchScale
        )
        val midBallistics = FfSensitivityCalculator.computeRangeBallistics(
            genSens, rdSens, prefs.selectedPlayStyle, metrics, FfEngagementRange.MID_35M, realtimeCompEma, matchScale
        )
        val longBallistics = FfSensitivityCalculator.computeRangeBallistics(
            genSens, rdSens, prefs.selectedPlayStyle, metrics, FfEngagementRange.LONG_80M, realtimeCompEma, matchScale
        )

        val closePx = closeBallistics.requiredDragPx.roundToInt().coerceIn(dp(64), dp(185))
        val midPx = midBallistics.requiredDragPx.roundToInt().coerceIn(dp(44), (closePx - dp(12)).coerceAtLeast(dp(44)))
        val longPx = longBallistics.requiredDragPx.roundToInt().coerceIn(dp(24), (midPx - dp(10)).coerceAtLeast(dp(24)))

        val activeBallistics = when (prefs.activeRange) {
            FfEngagementRange.CLOSE_10M -> closeBallistics
            FfEngagementRange.MID_35M -> midBallistics
            FfEngagementRange.LONG_80M -> longBallistics
        }

        val ringRadiusPx = (fireRingRadiusDp * context.resources.displayMetrics.density).roundToInt()
        val viewW = dp(168)
        val viewH = closePx + ringRadiusPx * 2 + dp(34)

        val (screenW, screenH) = readFullscreenBounds()
        val accent = prefs.iconAccent.colorHex.toInt()
        val unlocked = prefs.dragArcUnlocked
        val compBonusPct = ((realtimeCompEma - 1f) * 100f).roundToInt().coerceAtLeast(0)
        val leadDeg = FfSensitivityCalculator.computeDirectionalDragLeadDeg(
            range = prefs.activeRange,
            movement = prefs.targetMovement,
            playStyle = prefs.selectedPlayStyle
        )

        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val finalFlags = if (unlocked) baseFlags else (baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)

        if (!isDragArcAttached || dragArcView == null) {
            val view = DragArcCanvasView(context).apply {
                configure(
                    accentColor = accent,
                    activeRange = prefs.activeRange,
                    targetMovement = prefs.targetMovement,
                    playStyleShortTag = prefs.selectedPlayStyle.shortHudTag,
                    cadenceCue = prefs.selectedPlayStyle.cadenceCue,
                    leadDeg = leadDeg,
                    fireRingRadiusDp = fireRingRadiusDp,
                    matchTuningLevel = prefs.matchTuningLevel,
                    closePx = closePx.toFloat(),
                    midPx = midPx.toFloat(),
                    longPx = longPx.toFloat(),
                    closeMm = closeBallistics.requiredDragMm,
                    midMm = midBallistics.requiredDragMm,
                    longMm = longBallistics.requiredDragMm,
                    activeSpeedMmPerSec = activeBallistics.targetSpeedMmPerSec,
                    tiltDeg = activeBallistics.recommendedTiltDeg.toFloat(),
                    wristTiltBiasDeg = wristTiltBiasDeg,
                    compBonusPct = compBonusPct,
                    isUnlocked = unlocked
                )
            }
            val params = WindowManager.LayoutParams(
                viewW,
                viewH,
                overlayWindowType(),
                finalFlags,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = ((prefs.dragArcXFraction * screenW) - (viewW / 2f)).roundToInt()
                    .coerceIn(0, (screenW - viewW).coerceAtLeast(0))
                y = ((prefs.dragArcYFraction * screenH) - (viewH - ringRadiusPx - dp(8))).roundToInt()
                    .coerceIn(dp(12), (screenH - viewH).coerceAtLeast(dp(12)))
                applyCutoutShortEdges()
            }

            var initX = 0
            var initY = 0
            var downX = 0f
            var downY = 0f
            view.setOnTouchListener { _, ev ->
                if (!lastDragArcUnlockedOrFalse()) return@setOnTouchListener false
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x
                        initY = params.y
                        downX = ev.rawX
                        downY = ev.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val (liveW, liveH) = readFullscreenBounds()
                        val maxX = (liveW - viewW).coerceAtLeast(0)
                        val maxY = (liveH - viewH).coerceAtLeast(dp(12))
                        params.x = (initX + (ev.rawX - downX).roundToInt()).coerceIn(0, maxX)
                        params.y = (initY + (ev.rawY - downY).roundToInt()).coerceIn(dp(12), maxY)
                        runCatching { windowManager.updateViewLayout(view, params) }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        val (liveW, liveH) = readFullscreenBounds()
                        val centerX = (params.x + viewW / 2f) / liveW.coerceAtLeast(1).toFloat()
                        val ringCenterY = (params.y + viewH - ringRadiusPx - dp(8)).toFloat() /
                            liveH.coerceAtLeast(1).toFloat()
                        onDragArcPositionSaved(
                            centerX.coerceIn(0.05f, 0.95f),
                            ringCenterY.coerceIn(0.20f, 0.92f)
                        )
                        true
                    }
                    else -> false
                }
            }

            val ok = runCatching {
                windowManager.addView(view, params)
                true
            }.getOrDefault(false)
            if (ok) {
                dragArcView = view
                dragArcParams = params
                isDragArcAttached = true
                lastDragArcUnlocked = unlocked
                lastDragScreenW = screenW
                lastDragScreenH = screenH
            }
        } else {
            dragArcView?.configure(
                accentColor = accent,
                activeRange = prefs.activeRange,
                targetMovement = prefs.targetMovement,
                playStyleShortTag = prefs.selectedPlayStyle.shortHudTag,
                cadenceCue = prefs.selectedPlayStyle.cadenceCue,
                leadDeg = leadDeg,
                fireRingRadiusDp = fireRingRadiusDp,
                matchTuningLevel = prefs.matchTuningLevel,
                closePx = closePx.toFloat(),
                midPx = midPx.toFloat(),
                longPx = longPx.toFloat(),
                closeMm = closeBallistics.requiredDragMm,
                midMm = midBallistics.requiredDragMm,
                longMm = longBallistics.requiredDragMm,
                activeSpeedMmPerSec = activeBallistics.targetSpeedMmPerSec,
                tiltDeg = activeBallistics.recommendedTiltDeg.toFloat(),
                wristTiltBiasDeg = wristTiltBiasDeg,
                compBonusPct = compBonusPct,
                isUnlocked = unlocked
            )
            dragArcParams?.let { p ->
                val screenRotated = screenW != lastDragScreenW || screenH != lastDragScreenH
                var changed = false
                if (screenRotated) {
                    lastDragScreenW = screenW
                    lastDragScreenH = screenH
                    p.x = ((prefs.dragArcXFraction * screenW) - (viewW / 2f)).roundToInt()
                        .coerceIn(0, (screenW - viewW).coerceAtLeast(0))
                    p.y = ((prefs.dragArcYFraction * screenH) - (viewH - ringRadiusPx - dp(8))).roundToInt()
                        .coerceIn(dp(12), (screenH - viewH).coerceAtLeast(dp(12)))
                    changed = true
                }
                if (p.width != viewW || p.height != viewH || lastDragArcUnlocked != unlocked) {
                    p.width = viewW
                    p.height = viewH
                    p.flags = finalFlags
                    lastDragArcUnlocked = unlocked
                    changed = true
                }
                if (changed) {
                    dragArcView?.let { v -> runCatching { windowManager.updateViewLayout(v, p) } }
                }
            }
        }
    }

    private fun lastDragArcUnlockedOrFalse(): Boolean = lastDragArcUnlocked == true

    private fun hideDragArc() {
        if (!isDragArcAttached) return
        runCatching { dragArcView?.let { windowManager.removeView(it) } }
        dragArcView = null
        dragArcParams = null
        isDragArcAttached = false
        lastDragArcUnlocked = null
        lastDragScreenW = 0
        lastDragScreenH = 0
    }

    // -------------------------------------------------------------------------
    // 5. 1-Tap Quick-Direction Mini-Pill (Left ↖ | Straight ↑ | Right ↗)
    // -------------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility")
    private fun showOrUpdateDirPill(prefs: FfPreferencesState) {
        val accent = prefs.iconAccent.colorHex.toInt()
        val (screenW, screenH) = readFullscreenBounds()
        if (!isDirPillAttached || dirPillView == null) {
            val btnMap = linkedMapOf<FfTargetMovement, TextView>()
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(3), dp(4), dp(3))
                elevation = dp(8).toFloat()
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(99).toFloat()
                    setColor(Color.parseColor("#D6080C17"))
                    setStroke(dp(1), Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (screenW - dp(148)).coerceAtLeast(dp(12))
                y = (screenH * 0.055f).roundToInt().coerceAtLeast(dp(24))
                applyCutoutShortEdges()
            }

            var initX = 0
            var initY = 0
            var downX = 0f
            var downY = 0f
            var moved = false

            FfTargetMovement.entries.forEach { movement ->
                val btn = TextView(context).apply {
                    text = movement.arrow
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                }
                btn.setOnTouchListener { _, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            initX = params.x
                            initY = params.y
                            downX = ev.rawX
                            downY = ev.rawY
                            moved = false
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = (ev.rawX - downX).roundToInt()
                            val dy = (ev.rawY - downY).roundToInt()
                            if (abs(dx) > dp(7) || abs(dy) > dp(7)) moved = true
                            val (liveW, liveH) = readFullscreenBounds()
                            val pillW = row.width.coerceAtLeast(dp(108))
                            val pillH = row.height.coerceAtLeast(dp(30))
                            params.x = (initX + dx).coerceIn(0, (liveW - pillW).coerceAtLeast(0))
                            params.y = (initY + dy).coerceIn(dp(12), (liveH - pillH - dp(10)).coerceAtLeast(dp(16)))
                            runCatching { windowManager.updateViewLayout(row, params) }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (!moved) {
                                styleDirPillButtons(btnMap, movement, accent)
                                onTargetMovementSelected(movement)
                            }
                            true
                        }
                        else -> false
                    }
                }
                btnMap[movement] = btn
                row.addView(btn)
            }

            val ok = runCatching {
                windowManager.addView(row, params)
                true
            }.getOrDefault(false)
            if (ok) {
                dirPillView = row
                dirPillButtons = btnMap
                dirPillParams = params
                isDirPillAttached = true
                lastDirScreenW = screenW
                lastDirScreenH = screenH
                styleDirPillButtons(btnMap, prefs.targetMovement, accent)
            }
        } else {
            if (screenW != lastDirScreenW || screenH != lastDirScreenH) {
                lastDirScreenW = screenW
                lastDirScreenH = screenH
                dirPillParams?.let { p ->
                    p.x = (screenW - dp(148)).coerceAtLeast(dp(12))
                    p.y = (screenH * 0.055f).roundToInt().coerceAtLeast(dp(24))
                    dirPillView?.let { v -> runCatching { windowManager.updateViewLayout(v, p) } }
                }
            }
            dirPillView?.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(99).toFloat()
                setColor(Color.parseColor("#D6080C17"))
                setStroke(dp(1), Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
            styleDirPillButtons(dirPillButtons, prefs.targetMovement, accent)
        }
    }

    private fun styleDirPillButtons(
        buttons: Map<FfTargetMovement, TextView>,
        selected: FfTargetMovement,
        accent: Int
    ) {
        buttons.forEach { (movement, btn) ->
            val isActive = movement == selected
            val activeBg = when (movement) {
                FfTargetMovement.LEFT_RUN, FfTargetMovement.RIGHT_RUN -> Color.parseColor("#FFD166")
                FfTargetMovement.CENTER_STILL -> accent
            }
            btn.setTextColor(if (isActive) Color.parseColor("#06101B") else Color.parseColor("#CBD5E1"))
            btn.background = if (isActive) {
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(99).toFloat()
                    setColor(activeBg)
                }
            } else {
                null
            }
        }
    }

    private fun hideDirPill() {
        if (!isDirPillAttached) return
        runCatching { dirPillView?.let { windowManager.removeView(it) } }
        dirPillView = null
        dirPillButtons = emptyMap()
        dirPillParams = null
        isDirPillAttached = false
        lastDirScreenW = 0
        lastDirScreenH = 0
    }

    // -------------------------------------------------------------------------
    // 4. Skill / Safe-Zone Countdown Timer Pill
    // -------------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility")
    private fun showOrUpdateCooldown(prefs: FfPreferencesState) {
        cooldownPresetSec = prefs.cooldownPresetSec.coerceIn(10, 120)
        if (!isCooldownAttached || cooldownView == null) {
            val pill = TextView(context).apply {
                textSize = 10.5f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                elevation = dp(8).toFloat()
            }

            val (screenW, screenH) = readFullscreenBounds()
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(14)
                y = (screenH * 0.12f).roundToInt().coerceAtLeast(dp(56))
                applyCutoutShortEdges()
            }

            var initX = 0
            var initY = 0
            var downX = 0f
            var downY = 0f
            var moved = false
            pill.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x
                        initY = params.y
                        downX = ev.rawX
                        downY = ev.rawY
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (ev.rawX - downX).roundToInt()
                        val dy = (ev.rawY - downY).roundToInt()
                        if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                        val (liveW, liveH) = readFullscreenBounds()
                        val maxX = (liveW - v.width.coerceAtLeast(dp(72))).coerceAtLeast(0)
                        val maxY = (liveH - v.height.coerceAtLeast(dp(28)) - dp(12)).coerceAtLeast(dp(16))
                        params.x = (initX + dx).coerceIn(0, maxX)
                        params.y = (initY + dy).coerceIn(dp(12), maxY)
                        runCatching { windowManager.updateViewLayout(v, params) }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) toggleOrResetCooldownTimer()
                        true
                    }
                    else -> false
                }
            }

            val ok = runCatching {
                windowManager.addView(pill, params)
                true
            }.getOrDefault(false)
            if (ok) {
                cooldownView = pill
                cooldownParams = params
                isCooldownAttached = true
                lastCooldownScreenW = screenW
                lastCooldownScreenH = screenH
                refreshCooldownText()
            }
        } else {
            val (screenW, screenH) = readFullscreenBounds()
            if (screenW != lastCooldownScreenW || screenH != lastCooldownScreenH) {
                lastCooldownScreenW = screenW
                lastCooldownScreenH = screenH
                cooldownParams?.let { p ->
                    p.x = dp(14)
                    p.y = (screenH * 0.12f).roundToInt().coerceAtLeast(dp(56))
                    cooldownView?.let { v -> runCatching { windowManager.updateViewLayout(v, p) } }
                }
            }
            refreshCooldownText()
        }
    }

    private fun toggleOrResetCooldownTimer() {
        if (isCooldownRunning) {
            cooldownJob?.cancel()
            isCooldownRunning = false
            cooldownRemainingSec = 0
            refreshCooldownText()
            return
        }
        cooldownRemainingSec = cooldownPresetSec
        isCooldownRunning = true
        refreshCooldownText()
        cooldownScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        cooldownScope = scope
        cooldownJob = scope.launch {
            while (isActive && cooldownRemainingSec > 0) {
                delay(1_000L)
                cooldownRemainingSec = (cooldownRemainingSec - 1).coerceAtLeast(0)
                if (cooldownRemainingSec == 0) {
                    isCooldownRunning = false
                }
                refreshCooldownText()
            }
        }
    }

    private fun refreshCooldownText() {
        val pill = cooldownView ?: return
        val borderColor = when {
            isCooldownRunning && cooldownRemainingSec <= 5 -> Color.parseColor("#34D399")
            isCooldownRunning -> Color.parseColor("#FBBF24")
            else -> Color.parseColor("#2CE6FF")
        }
        pill.setTextColor(borderColor)
        pill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(99).toFloat()
            setColor(Color.parseColor("#D4080C17"))
            setStroke(dp(1), borderColor)
        }
        pill.text = if (isCooldownRunning) {
            "⏱ CD ${cooldownRemainingSec}s"
        } else {
            "⏱ ${cooldownPresetSec}s READY"
        }
    }

    private fun hideCooldown() {
        cooldownJob?.cancel()
        cooldownJob = null
        cooldownScope?.cancel()
        cooldownScope = null
        isCooldownRunning = false
        cooldownRemainingSec = 0
        if (!isCooldownAttached) return
        runCatching { cooldownView?.let { windowManager.removeView(it) } }
        cooldownView = null
        cooldownParams = null
        isCooldownAttached = false
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()

    // -------------------------------------------------------------------------
    // Custom Canvas Views
    // -------------------------------------------------------------------------
    private class CrosshairCanvasView(context: Context) : View(context) {
        private var style: FfCrosshairStyle = FfCrosshairStyle.TACTICAL_DOT
        private var color: Int = Color.parseColor("#FF4D5A")
        private var sizeDp: Int = 18

        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 0, 0, 0)
            style = Paint.Style.STROKE
        }
        private val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val milTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.LEFT
        }

        fun updateStyle(newStyle: FfCrosshairStyle, newColor: Int, newSizeDp: Int) {
            style = newStyle
            color = newColor
            sizeDp = newSizeDp
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val d = resources.displayMetrics.density
            val r = (sizeDp * d) / 2f
            val strokeW = (1.8f * d).coerceAtLeast(2f)

            haloPaint.strokeWidth = strokeW + (2.0f * d)
            mainPaint.color = color
            mainPaint.strokeWidth = strokeW
            mainPaint.strokeCap = Paint.Cap.ROUND

            when (style) {
                FfCrosshairStyle.TACTICAL_DOT -> {
                    val dotR = (r * 0.34f).coerceIn(2.5f * d, 5.5f * d)
                    haloPaint.style = Paint.Style.FILL
                    canvas.drawCircle(cx, cy, dotR + (1.3f * d), haloPaint)
                    mainPaint.style = Paint.Style.FILL
                    canvas.drawCircle(cx, cy, dotR, mainPaint)
                    haloPaint.style = Paint.Style.STROKE
                    haloPaint.strokeWidth = 1.2f * d
                    canvas.drawCircle(cx, cy, r * 0.85f, haloPaint)
                }
                FfCrosshairStyle.PRECISION_PLUS -> {
                    val gap = r * 0.32f
                    val arm = r
                    drawLineWithHalo(canvas, cx - arm, cy, cx - gap, cy)
                    drawLineWithHalo(canvas, cx + gap, cy, cx + arm, cy)
                    drawLineWithHalo(canvas, cx, cy - arm, cx, cy - gap)
                    drawLineWithHalo(canvas, cx, cy + gap, cx, cy + arm)
                    mainPaint.style = Paint.Style.FILL
                    canvas.drawCircle(cx, cy, 1.8f * d, mainPaint)
                }
                FfCrosshairStyle.CIRCLE_DOT -> {
                    haloPaint.style = Paint.Style.STROKE
                    canvas.drawCircle(cx, cy, r * 0.82f, haloPaint)
                    mainPaint.style = Paint.Style.STROKE
                    canvas.drawCircle(cx, cy, r * 0.82f, mainPaint)
                    mainPaint.style = Paint.Style.FILL
                    canvas.drawCircle(cx, cy, 2.4f * d, mainPaint)
                }
                FfCrosshairStyle.CYBER_X -> {
                    val gap = r * 0.28f
                    val arm = r * 0.92f
                    drawLineWithHalo(canvas, cx - arm, cy - arm, cx - gap, cy - gap)
                    drawLineWithHalo(canvas, cx + gap, cy - gap, cx + arm, cy - arm)
                    drawLineWithHalo(canvas, cx - arm, cy + arm, cx - gap, cy + gap)
                    drawLineWithHalo(canvas, cx + gap, cy + gap, cx + arm, cy + arm)
                    mainPaint.style = Paint.Style.FILL
                    canvas.drawCircle(cx, cy, 2.0f * d, mainPaint)
                }
                FfCrosshairStyle.RANGEFINDER_MIL -> {
                    // Center precision aim dot + top head-offset MIL marker + 3 stadia width brackets (80m/35m/10m)
                    val span = (r * 1.45f).coerceAtLeast(16f * d)
                    drawLineWithHalo(canvas, cx - span, cy, cx - (4f * d), cy)
                    drawLineWithHalo(canvas, cx + (4f * d), cy, cx + span, cy)
                    drawLineWithHalo(canvas, cx, cy - span, cx, cy + span)

                    // Stadia ticks below center for estimating enemy height (Long 80m, Mid 35m, Close 10m)
                    val tick1 = cy + span * 0.36f
                    val tick2 = cy + span * 0.68f
                    val tick3 = cy + span * 0.96f
                    drawLineWithHalo(canvas, cx - 4f * d, tick1, cx + 4f * d, tick1)
                    drawLineWithHalo(canvas, cx - 7f * d, tick2, cx + 7f * d, tick2)
                    drawLineWithHalo(canvas, cx - 10f * d, tick3, cx + 10f * d, tick3)

                    // Center dot & top green head-offset micro-dot
                    mainPaint.style = Paint.Style.FILL
                    canvas.drawCircle(cx, cy, 2.2f * d, mainPaint)
                    val headTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#24E38B")
                        style = Paint.Style.FILL
                    }
                    canvas.drawCircle(cx, cy - span * 0.55f, 1.8f * d, headTickPaint)

                    milTextPaint.textSize = 7f * d
                    milTextPaint.color = Color.argb(215, 226, 232, 240)
                    canvas.drawText("80m", cx + 6f * d, tick1 + 2.5f * d, milTextPaint)
                    canvas.drawText("35m", cx + 9f * d, tick2 + 2.5f * d, milTextPaint)
                }
            }
        }

        private fun drawLineWithHalo(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
            haloPaint.style = Paint.Style.STROKE
            canvas.drawLine(x1, y1, x2, y2, haloPaint)
            mainPaint.style = Paint.Style.STROKE
            canvas.drawLine(x1, y1, x2, y2, mainPaint)
        }
    }

    private class DragArcCanvasView(context: Context) : View(context) {
        private var accentColor: Int = Color.parseColor("#2CE6FF")
        private var activeRange: FfEngagementRange = FfEngagementRange.MID_35M
        private var targetMovement: FfTargetMovement = FfTargetMovement.CENTER_STILL
        private var playStyleShortTag: String = "All"
        private var cadenceCue: String = "BALANCED"
        private var leadDeg: Float = 0f
        private var fireRingRadiusDp: Float = 22f
        private var matchTuningLevel: Int = 0
        private var closePx: Float = 200f
        private var midPx: Float = 135f
        private var longPx: Float = 80f
        private var closeMm: Float = 22f
        private var midMm: Float = 14.5f
        private var longMm: Float = 8.5f
        private var activeSpeedMmPerSec: Float = 115f
        private var tiltDeg: Float = 12f
        private var wristTiltBiasDeg: Float = 0f
        private var compBonusPct: Int = 0
        private var isUnlocked: Boolean = false

        private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val hookDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#FFD166")
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        fun configure(
            accentColor: Int,
            activeRange: FfEngagementRange,
            targetMovement: FfTargetMovement,
            playStyleShortTag: String,
            cadenceCue: String,
            leadDeg: Float,
            fireRingRadiusDp: Float,
            matchTuningLevel: Int,
            closePx: Float,
            midPx: Float,
            longPx: Float,
            closeMm: Float,
            midMm: Float,
            longMm: Float,
            activeSpeedMmPerSec: Float,
            tiltDeg: Float,
            wristTiltBiasDeg: Float,
            compBonusPct: Int,
            isUnlocked: Boolean
        ) {
            this.accentColor = accentColor
            this.activeRange = activeRange
            this.targetMovement = targetMovement
            this.playStyleShortTag = playStyleShortTag
            this.cadenceCue = cadenceCue
            this.leadDeg = leadDeg
            this.fireRingRadiusDp = fireRingRadiusDp
            this.matchTuningLevel = matchTuningLevel
            this.closePx = closePx
            this.midPx = midPx
            this.longPx = longPx
            this.closeMm = closeMm
            this.midMm = midMm
            this.longMm = longMm
            this.activeSpeedMmPerSec = activeSpeedMmPerSec
            this.tiltDeg = tiltDeg
            this.wristTiltBiasDeg = wristTiltBiasDeg
            this.compBonusPct = compBonusPct
            this.isUnlocked = isUnlocked
            invalidate()
        }

        fun updateTiltBias(newTiltBiasDeg: Float) {
            this.wristTiltBiasDeg = newTiltBiasDeg
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val d = resources.displayMetrics.density
            val cx = width / 2f
            val ringRadius = fireRingRadiusDp * d
            val baseCy = height - ringRadius - (8f * d)

            // Fire-button alignment ring
            ringPaint.color = if (isUnlocked) Color.argb(240, 36, 227, 139) else Color.argb(145, 255, 255, 255)
            ringPaint.strokeWidth = if (isUnlocked) 2.5f * d else 1.5f * d
            ringPaint.pathEffect = if (isUnlocked) null else DashPathEffect(floatArrayOf(6f * d, 5f * d), 0f)
            canvas.drawCircle(cx, baseCy, ringRadius, ringPaint)

            // Active span & height
            val activeSpan = when (activeRange) {
                FfEngagementRange.CLOSE_10M -> closePx
                FfEngagementRange.MID_35M -> midPx
                FfEngagementRange.LONG_80M -> longPx
            }.coerceAtLeast(24f * d)
            val span = activeSpan.coerceAtLeast(20f * d)

            val centerRad = Math.toRadians(wristTiltBiasDeg.toDouble())
            val centerTipX = cx + (span * sin(centerRad)).toFloat()
            val centerTipY = (baseCy - (span * cos(centerRad)).toFloat()).coerceAtLeast(18f * d)

            val activeAbsLead = abs(leadDeg).takeIf { it > 1f } ?: tiltDeg
            val leftAngle = (-activeAbsLead + wristTiltBiasDeg).toDouble()
            val rightAngle = (activeAbsLead + wristTiltBiasDeg).toDouble()
            val leftTipX = (cx + (span * sin(Math.toRadians(leftAngle))).toFloat()).coerceIn(10f * d, width - 10f * d)
            val leftTipY = (baseCy - (span * cos(Math.toRadians(leftAngle))).toFloat()).coerceAtLeast(18f * d)
            val rightTipX = (cx + (span * sin(Math.toRadians(rightAngle))).toFloat()).coerceIn(10f * d, width - 10f * d)
            val rightTipY = (baseCy - (span * cos(Math.toRadians(rightAngle))).toFloat()).coerceAtLeast(18f * d)

            // Stop-zone arcs for 80m, 35m, 10m
            drawStopZoneArc(
                canvas, cx, baseCy - longPx, 24f * d,
                isPrimary = activeRange == FfEngagementRange.LONG_80M,
                color = Color.parseColor("#FFD166"),
                label = "80m ${longMm.roundToInt()}mm",
                d = d
            )
            drawStopZoneArc(
                canvas, cx, baseCy - midPx, 34f * d,
                isPrimary = activeRange == FfEngagementRange.MID_35M,
                color = Color.parseColor("#24E38B"),
                label = "35m ${midMm.roundToInt()}mm",
                d = d
            )
            drawStopZoneArc(
                canvas, cx, baseCy - closePx, 44f * d,
                isPrimary = activeRange == FfEngagementRange.CLOSE_10M,
                color = Color.parseColor("#2CE6FF"),
                label = "10m ${closeMm.roundToInt()}mm",
                d = d
            )

            // Non-active faint dashed hints + bright primary trajectory curve (J-Hook vs Straight Laser)
            val centerActive = targetMovement == FfTargetMovement.CENTER_STILL
            val leftActive = targetMovement == FfTargetMovement.LEFT_RUN
            val rightActive = targetMovement == FfTargetMovement.RIGHT_RUN
            val jHookGlow = Color.parseColor("#FFD166")

            // 1. Center vertical laser
            rayPaint.color = if (centerActive) {
                Color.argb(245, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            } else {
                Color.argb(60, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            }
            rayPaint.strokeWidth = if (centerActive) 3.0f * d else 1.2f * d
            rayPaint.pathEffect = if (centerActive) null else DashPathEffect(floatArrayOf(5f * d, 4f * d), 0f)
            canvas.drawLine(cx, baseCy - ringRadius * 0.35f, centerTipX, centerTipY, rayPaint)
            rayPaint.pathEffect = null
            if (centerActive) {
                drawArrowHead(canvas, centerTipX, centerTipY, wristTiltBiasDeg, 6.5f * d)
            }

            // 2. Left Rotation J-Hook curve (dip slightly down-right ↘ to unlock chest, then whip ↖ to head)
            val leftStartY = if (leftActive) baseCy + 5f * d else baseCy - ringRadius * 0.35f
            val leftStartX = if (leftActive) cx + 6f * d else cx
            val leftCtrlX = if (leftActive) cx - (span * 0.14f) else (cx + leftTipX) * 0.5f
            val leftCtrlY = if (leftActive) baseCy - span * 0.25f else baseCy - span * 0.55f
            val leftPath = Path().apply {
                moveTo(leftStartX, leftStartY)
                if (leftActive) {
                    cubicTo(
                        cx - 10f * d, baseCy + 11f * d,
                        leftCtrlX, leftCtrlY,
                        leftTipX, leftTipY
                    )
                } else {
                    quadTo(leftCtrlX, leftCtrlY, leftTipX, leftTipY)
                }
            }
            rayPaint.color = if (leftActive) jHookGlow else Color.argb(60, 255, 209, 102)
            rayPaint.strokeWidth = if (leftActive) 3.2f * d else 1.2f * d
            rayPaint.pathEffect = if (leftActive) null else DashPathEffect(floatArrayOf(5f * d, 4f * d), 0f)
            canvas.drawPath(leftPath, rayPaint)
            rayPaint.pathEffect = null
            if (leftActive) {
                canvas.drawCircle(leftStartX, leftStartY, 3.2f * d, hookDotPaint)
                drawArrowHead(canvas, leftTipX, leftTipY, leftAngle.toFloat(), 6.8f * d)
            }

            // 3. Right Rotation J-Hook curve (dip slightly down-left ↙ to unlock chest, then whip ↗ to head)
            val rightStartY = if (rightActive) baseCy + 5f * d else baseCy - ringRadius * 0.35f
            val rightStartX = if (rightActive) cx - 6f * d else cx
            val rightCtrlX = if (rightActive) cx + (span * 0.14f) else (cx + rightTipX) * 0.5f
            val rightCtrlY = if (rightActive) baseCy - span * 0.25f else baseCy - span * 0.55f
            val rightPath = Path().apply {
                moveTo(rightStartX, rightStartY)
                if (rightActive) {
                    cubicTo(
                        cx + 10f * d, baseCy + 11f * d,
                        rightCtrlX, rightCtrlY,
                        rightTipX, rightTipY
                    )
                } else {
                    quadTo(rightCtrlX, rightCtrlY, rightTipX, rightTipY)
                }
            }
            rayPaint.color = if (rightActive) jHookGlow else Color.argb(60, 255, 209, 102)
            rayPaint.strokeWidth = if (rightActive) 3.2f * d else 1.2f * d
            rayPaint.pathEffect = if (rightActive) null else DashPathEffect(floatArrayOf(5f * d, 4f * d), 0f)
            canvas.drawPath(rightPath, rayPaint)
            rayPaint.pathEffect = null
            if (rightActive) {
                canvas.drawCircle(rightStartX, rightStartY, 3.2f * d, hookDotPaint)
                drawArrowHead(canvas, rightTipX, rightTipY, rightAngle.toFloat(), 6.8f * d)
            }

            val topLabelY = (baseCy - closePx - 8f * d).coerceAtLeast(11f * d)
            labelPaint.textSize = 9.0f * d
            labelPaint.color = when {
                isUnlocked -> Color.parseColor("#24E38B")
                targetMovement != FfTargetMovement.CENTER_STILL -> jHookGlow
                else -> Color.argb(225, 226, 232, 240)
            }
            val compSuffix = if (compBonusPct >= 2) " +${compBonusPct}%" else ""
            val tuneSuffix = when {
                matchTuningLevel > 0 -> " T+$matchTuningLevel"
                matchTuningLevel < 0 -> " T$matchTuningLevel"
                else -> ""
            }
            val topMsg = if (isUnlocked) {
                "MOVE RING TO FIRE BTN"
            } else {
                val cue = when (targetMovement) {
                    FfTargetMovement.LEFT_RUN -> "↙→↖ ${abs(leadDeg).roundToInt()}°"
                    FfTargetMovement.RIGHT_RUN -> "↘→↗ ${abs(leadDeg).roundToInt()}°"
                    FfTargetMovement.CENTER_STILL -> "↑"
                }
                "$playStyleShortTag • ${activeRange.shortLabel} $cue • ${activeSpeedMmPerSec.roundToInt()}mm/s$compSuffix$tuneSuffix"
            }
            canvas.drawText(topMsg, cx, topLabelY, labelPaint)
        }

        private fun drawStopZoneArc(
            canvas: Canvas,
            cx: Float,
            y: Float,
            halfWidth: Float,
            isPrimary: Boolean,
            color: Int,
            label: String,
            d: Float
        ) {
            val safeY = y.coerceAtLeast(18f * d)
            arcPaint.color = Color.argb(
                if (isPrimary) 235 else 85,
                Color.red(color),
                Color.green(color),
                Color.blue(color)
            )
            arcPaint.strokeWidth = if (isPrimary) 2.6f * d else 1.3f * d
            val p = Path().apply {
                moveTo(cx - halfWidth, safeY + 4f * d)
                quadTo(cx, safeY - 4f * d, cx + halfWidth, safeY + 4f * d)
            }
            canvas.drawPath(p, arcPaint)
            if (isPrimary) {
                labelPaint.textSize = 8.2f * d
                labelPaint.color = color
                canvas.drawText(label, cx, (safeY - 4f * d).coerceAtLeast(10f * d), labelPaint)
            }
        }

        private fun drawArrowHead(canvas: Canvas, tipX: Float, tipY: Float, tiltDeg: Float, size: Float) {
            canvas.save()
            canvas.translate(tipX, tipY)
            canvas.rotate(tiltDeg)
            val p = Path().apply {
                moveTo(-size, size * 1.15f)
                lineTo(0f, 0f)
                lineTo(size, size * 1.15f)
            }
            canvas.drawPath(p, rayPaint)
            canvas.restore()
        }
    }
}
