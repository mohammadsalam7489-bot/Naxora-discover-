package com.example.ffmusic

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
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
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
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
 * 3) Animated Multi-Zone Fire-Button Drag-Arc & God-of-War QTE Timing Ring
 * 4) 1-Tap Skill / Safe-Zone Cooldown Countdown Pill (draggable)
 * 5) 1-Tap Enemy Direction Mini-Pill (↖ Left | ↑ Straight | ↗ Right) + Live Vision status
 */
class FfProHudOverlays(
    private val context: Context,
    private val onDragArcPositionSaved: (Float, Float) -> Unit,
    private val onTargetMovementSelected: (FfTargetMovement) -> Unit = {},
    private val onLockDragArc: () -> Unit = {},
    private val onApplyMatchReportDelta: (Int) -> Unit = {},
    private val onDismissMatchReport: () -> Unit = {}
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var lastAttachError: String? = null
        private set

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

    // 3. Drag-Arc Guide window + Gravity wrist-tilt listener + Live Vision observer
    private var dragArcContainer: FrameLayout? = null
    private var dragArcLockPill: TextView? = null
    private var dragArcView: DragArcCanvasView? = null
    private var dragArcParams: WindowManager.LayoutParams? = null
    private var isDragArcAttached = false
    private var lastDragArcUnlocked: Boolean? = null
    private var lastDragScreenW = 0
    private var lastDragScreenH = 0
    private var wristTiltBiasDeg = 0f
    private var lastDrawnTiltBiasDeg = 0f
    private var isSensorRegistered = false
    private var latestVisionState: FfLiveVisionState = FfLiveVisionBus.state.value
    private var visionScope: CoroutineScope? = null
    private var visionJob: Job? = null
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
    private var dirVisionBadge: TextView? = null
    private var dirPillButtons: Map<FfTargetMovement, TextView> = emptyMap()
    private var dirPillParams: WindowManager.LayoutParams? = null
    private var isDirPillAttached = false
    private var lastDirScreenW = 0
    private var lastDirScreenH = 0

    private var lastObservedVisionInMatch: Boolean? = null
    private var lastObservedVisionActive: Boolean? = null
    private var lastObservedWeaponSlot: FfWeaponSlot? = null
    private var lastObservedWeaponClass: FfWeaponClass? = null
    private var lastObservedScopedIn: Boolean? = null
    private var lastObservedFlankAlert: FfRadarAlert? = null

    private val customTelemetryPos = mutableMapOf<Boolean, Pair<Int, Int>>()
    private val customCooldownPos = mutableMapOf<Boolean, Pair<Int, Int>>()
    private val customDirPillPos = mutableMapOf<Boolean, Pair<Int, Int>>()

    // 6. Post-Match Score & Sensitivity Adjuster floating card
    private var matchReportView: LinearLayout? = null
    private var matchReportParams: WindowManager.LayoutParams? = null
    private var isMatchReportAttached = false
    private var latestMatchReport: FfMatchReport? = null
    private var customMatchReportPos: Pair<Int, Int>? = null
    private var reportScope: CoroutineScope? = null
    private var reportJob: Job? = null

    private var latestPreviewActive = false

    fun triggerManualHudPreview(durationMs: Long = 4_000L) {
        dragArcView?.triggerManualHighlight(durationMs)
    }

    fun showOrUpdate(prefs: FfPreferencesState, previewActive: Boolean = false) {
        latestPrefs = prefs
        latestPreviewActive = previewActive
        if (!FfPermissionHelper.hasOverlayPermission(context)) {
            hideAll()
            return
        }

        val (screenW, screenH) = readFullscreenBounds()
        val isLandscape = screenW > screenH
        val vState = FfLiveVisionBus.state.value
        latestVisionState = vState
        val showCombatHud = shouldShowCombatOverlays(prefs, vState, isLandscape, previewActive)

        if (prefs.crosshairEnabled && showCombatHud) showOrUpdateCrosshair(prefs) else hideCrosshair()
        if (prefs.telemetryHudEnabled && showCombatHud) showOrUpdateTelemetry(prefs) else hideTelemetryOnly()
        if (prefs.dragArcGuideEnabled && (showCombatHud || prefs.dragArcUnlocked)) {
            showOrUpdateDragArc(prefs)
        } else {
            hideDragArc()
        }
        if (prefs.dragArcGuideEnabled && showCombatHud) showOrUpdateDirPill(prefs) else hideDirPill()
        if (prefs.cooldownHudEnabled && showCombatHud) showOrUpdateCooldown(prefs) else hideCooldown()

        syncFpsProbeState(showCombatHud && (prefs.telemetryHudEnabled || prefs.dragArcGuideEnabled))
        syncTiltSensorState(showCombatHud && prefs.dragArcGuideEnabled)
        syncVisionObserver(
            prefs.dragArcGuideEnabled ||
                prefs.crosshairEnabled ||
                prefs.telemetryHudEnabled ||
                prefs.cooldownHudEnabled
        )
        latestMatchReport = FfLiveVisionBus.lastMatchReport.value
        refreshMatchReportVisibility()
    }

    fun hideAll() {
        syncFpsProbeState(false)
        syncTiltSensorState(false)
        syncVisionObserver(false)
        hideCrosshair()
        hideTelemetryOnly()
        hideDragArc()
        hideDirPill()
        hideCooldown()
        hideMatchReportOverlay()
    }

    private fun shouldShowCombatOverlays(
        prefs: FfPreferencesState,
        visionState: FfLiveVisionState,
        isLandscape: Boolean,
        previewActive: Boolean = false
    ): Boolean {
        val snap = FfMusicRuntimeBus.snapshot.value
        return shouldShowCombatOverlays(
            matchOnlyHud = prefs.matchOnlyHud,
            isLandscape = isLandscape,
            visionActive = visionState.isActive,
            visionInMatch = visionState.inMatch,
            freeFireDetected = snap.freeFireDetected,
            sessionActive = snap.sessionActive,
            previewActive = previewActive
        )
    }

    private fun resolveEffectivePlayStyle(
        prefs: FfPreferencesState,
        visionState: FfLiveVisionState
    ): FfPlayStyle {
        if (prefs.selectedPlayStyle == FfPlayStyle.ALL_ROUNDER &&
            visionState.isActive &&
            visionState.inMatch
        ) {
            if (visionState.weaponClass != FfWeaponClass.UNKNOWN) {
                return visionState.weaponClass.suggestedStyle
            }
            return when (visionState.activeWeaponSlot) {
                FfWeaponSlot.SLOT_1_PRIMARY -> FfPlayStyle.AR_SPRAY
                FfWeaponSlot.SLOT_2_SECONDARY -> FfPlayStyle.SMG_RUSH
                else -> prefs.selectedPlayStyle
            }
        }
        return prefs.selectedPlayStyle
    }

    private fun syncCleanModeAlpha(prefs: FfPreferencesState, vState: FfLiveVisionState) {
        val fade = prefs.combatCleanMode &&
            vState.isActive &&
            vState.inMatch &&
            (vState.enemyLocked || vState.combatActive)
        val alphaVal = if (fade) 0.20f else 1.0f
        telemetryView?.alpha = alphaVal
        cooldownView?.alpha = alphaVal
        dirPillView?.alpha = alphaVal
    }

    private fun syncVisionObserver(shouldObserve: Boolean) {
        if (shouldObserve && visionJob == null) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            visionScope = scope
            visionJob = scope.launch {
                FfLiveVisionBus.state.collectLatest { vState ->
                    val transitionChanged = lastObservedVisionInMatch != vState.inMatch ||
                        lastObservedVisionActive != vState.isActive
                    val slotChanged = lastObservedWeaponSlot != vState.activeWeaponSlot ||
                        lastObservedWeaponClass != vState.weaponClass ||
                        lastObservedScopedIn != vState.isScopedIn ||
                        lastObservedFlankAlert != vState.flankAlert
                    lastObservedVisionInMatch = vState.inMatch
                    lastObservedVisionActive = vState.isActive
                    lastObservedWeaponSlot = vState.activeWeaponSlot
                    lastObservedWeaponClass = vState.weaponClass
                    lastObservedScopedIn = vState.isScopedIn
                    lastObservedFlankAlert = vState.flankAlert
                    latestVisionState = vState

                    if (transitionChanged || slotChanged) {
                        showOrUpdate(latestPrefs, latestPreviewActive)
                        refreshMatchReportVisibility()
                    }
                    syncCleanModeAlpha(latestPrefs, vState)
                    if (isCrosshairAttached) {
                        crosshairView?.updateLiveVision(vState)
                    }
                    if (isTelemetryAttached) {
                        refreshTelemetryText()
                    }
                    if (isCooldownAttached) {
                        refreshCooldownText()
                    }
                    if (isDragArcAttached) {
                        val effectiveStyle = resolveEffectivePlayStyle(latestPrefs, vState)
                        val effectiveMovement = if (vState.isActive && vState.enemyLocked) {
                            vState.suggestedMovement
                        } else {
                            latestPrefs.targetMovement
                        }
                        val effectiveRange = if (vState.isActive && vState.enemyLocked) {
                            vState.detectedRange
                        } else {
                            latestPrefs.activeRange
                        }
                        val leadDeg = FfSensitivityCalculator.computeDirectionalDragLeadDeg(
                            range = effectiveRange,
                            movement = effectiveMovement,
                            playStyle = effectiveStyle
                        )
                        dragArcView?.updateLiveVision(
                            newVision = vState,
                            effectiveMovement = effectiveMovement,
                            effectiveRange = effectiveRange,
                            newLeadDeg = leadDeg,
                            newPlayStyleShortTag = effectiveStyle.shortHudTag
                        )
                    }
                    if (isDirPillAttached) {
                        updateDirVisionBadge(vState)
                        val shownMovement = if (vState.isActive && vState.enemyLocked) {
                            vState.suggestedMovement
                        } else {
                            latestPrefs.targetMovement
                        }
                        styleDirPillButtons(dirPillButtons, shownMovement, latestPrefs.iconAccent.colorHex.toInt())
                    }
                }
            }
            val rScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            reportScope = rScope
            reportJob = rScope.launch {
                FfLiveVisionBus.lastMatchReport.collectLatest { rep ->
                    latestMatchReport = rep
                    refreshMatchReportVisibility()
                }
            }
        } else if (!shouldObserve && visionJob != null) {
            visionJob?.cancel()
            visionJob = null
            visionScope?.cancel()
            visionScope = null
            reportJob?.cancel()
            reportJob = null
            reportScope?.cancel()
            reportScope = null
            lastObservedVisionInMatch = null
            lastObservedVisionActive = null
            lastObservedWeaponSlot = null
            lastObservedWeaponClass = null
            lastObservedScopedIn = null
            lastObservedFlankAlert = null
        }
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

    private fun safeAddView(label: String, view: View, params: WindowManager.LayoutParams): Boolean {
        return try {
            windowManager.addView(view, params)
            val attached = view.parent != null
            if (attached) {
                lastAttachError = null
            } else {
                lastAttachError = "$label detached by system"
                FfMusicRuntimeBus.update { it.copy(overlayAttachError = lastAttachError) }
            }
            attached
        } catch (e: Exception) {
            val detail = "$label: ${e.javaClass.simpleName} (${e.message ?: "blocked"})"
            android.util.Log.e("FfProHudOverlays", "Failed to add $detail", e)
            lastAttachError = detail
            FfMusicRuntimeBus.update { it.copy(overlayAttachError = detail) }
            false
        }
    }

    // -------------------------------------------------------------------------
    // 1. Custom Sniper & MIL-Rangefinder Crosshair
    // -------------------------------------------------------------------------
    private fun showOrUpdateCrosshair(prefs: FfPreferencesState) {
        val baseBox = when {
            prefs.crosshairStyle == FfCrosshairStyle.RANGEFINDER_MIL -> (prefs.crosshairSizeDp + 44).coerceIn(56, 90)
            latestVisionState.isActive -> (prefs.crosshairSizeDp + 36).coerceIn(48, 80)
            else -> (prefs.crosshairSizeDp + 18).coerceIn(28, 56)
        }
        val boxPx = dp(baseBox)
        if (!isCrosshairAttached || crosshairView == null || crosshairView?.parent == null) {
            if (isCrosshairAttached) hideCrosshair()
            val view = CrosshairCanvasView(context).apply {
                updateStyle(prefs.crosshairStyle, prefs.crosshairAccent.colorHex.toInt(), prefs.crosshairSizeDp)
                updateLiveVision(latestVisionState)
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
            val ok = safeAddView("Crosshair", view, params)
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
            crosshairView?.updateLiveVision(latestVisionState)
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
        if (!isTelemetryAttached || telemetryView == null || telemetryView?.parent == null) {
            if (isTelemetryAttached) hideTelemetryOnly()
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
            val isLand = screenW > screenH
            val (defX, defY) = customTelemetryPos[isLand] ?: defaultTelemetryPos(screenW, screenH)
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
                x = defX
                y = defY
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
                        customTelemetryPos[liveW > liveH] = params.x to params.y
                        runCatching { windowManager.updateViewLayout(v, params) }
                        true
                    }
                    else -> false
                }
            }

            val ok = safeAddView("Telemetry HUD", pill, params)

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
                val (defX, defY) = customTelemetryPos[screenW > screenH] ?: defaultTelemetryPos(screenW, screenH)
                telemetryParams?.let { p ->
                    p.x = defX
                    p.y = defY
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
            latestVisionState.isActive && latestVisionState.lowHpAlert -> Color.parseColor("#FF4D5A")
            latestVisionState.isActive && latestVisionState.enemyLocked -> Color.parseColor("#24E38B")
            latestVisionState.isActive && latestVisionState.inBuyPhase -> Color.parseColor("#38BDF8")
            latestVisionState.isActive && (latestVisionState.radarAlert != FfRadarAlert.NONE || latestVisionState.damageDirection != FfRadarAlert.NONE) ->
                Color.parseColor("#FBBF24")
            (currentPingMs ?: 40) > 130 || (tempTenths > 430) -> Color.parseColor("#FF6B6B")
            (currentPingMs ?: 40) > 75 || (tempTenths > 395) -> Color.parseColor("#FBBF24")
            else -> Color.parseColor("#34D399")
        }
        val compBonusPct = ((realtimeCompEma - 1f) * 100f).roundToInt().coerceAtLeast(0)
        val visionSuffix = if (latestVisionState.isActive) {
            if (!latestVisionState.inMatch) {
                " • 🏠 LOBBY"
            } else if (latestVisionState.inBuyPhase) {
                " • 🛒 BUY"
            } else {
                val slotTag = when {
                    latestVisionState.weaponClass != FfWeaponClass.UNKNOWN ->
                        " ${latestVisionState.weaponClass.badgeIcon}${latestVisionState.weaponClass.shortLabel}"
                    latestVisionState.activeWeaponSlot == FfWeaponSlot.SLOT_1_PRIMARY -> " 🔫GUN"
                    latestVisionState.activeWeaponSlot == FfWeaponSlot.SLOT_2_SECONDARY -> " 🔫CQC"
                    latestVisionState.activeWeaponSlot == FfWeaponSlot.SLOT_3_MELEE -> " ✊FIST"
                    else -> ""
                }
                val scopeTag = if (latestVisionState.isScopedIn) " 🎯ADS" else ""
                val hpTag = if (latestVisionState.lowHpAlert) {
                    " 🛡${(latestVisionState.hpFraction * 100f).roundToInt()}%"
                } else ""
                val radarTag = when {
                    latestVisionState.damageDirection != FfRadarAlert.NONE -> " 💥${latestVisionState.damageDirection.arrow}"
                    latestVisionState.radarAlert != FfRadarAlert.NONE -> " ⚠${latestVisionState.radarAlert.arrow}"
                    latestVisionState.flankAlert != FfRadarAlert.NONE -> " 👁${latestVisionState.flankAlert.arrow}"
                    else -> ""
                }
                val rangeTag = if (latestVisionState.enemyLocked && latestVisionState.estimatedMeters != null) {
                    " ⚡~${latestVisionState.estimatedMeters}m"
                } else if (radarTag.isEmpty() && hpTag.isEmpty()) {
                    " 👁"
                } else {
                    ""
                }
                val scoreTag = if (latestVisionState.matchHeadHits + latestVisionState.matchBodyHits > 0) {
                    " H${latestVisionState.matchHeadHits}/B${latestVisionState.matchBodyHits}"
                } else ""
                val autoTag = if (latestVisionState.autoTuningAppliedStep > 0) {
                    " ⚡+${latestVisionState.autoTuningAppliedStep}"
                } else ""
                val duckTag = if (latestPrefs.footstepFocusActive && latestVisionState.combatActive) " 👣" else ""
                " •$slotTag$scopeTag$hpTag$rangeTag$radarTag$scoreTag$autoTag$duckTag"
            }
        } else {
            if (compBonusPct >= 2) " • +${compBonusPct}%" else ""
        }
        view.setTextColor(color)
        view.text = "${currentFps}FPS • $pingStr • $tempStr • $batStr$visionSuffix"
    }

    private fun defaultTelemetryPos(screenW: Int, screenH: Int): Pair<Int, Int> {
        return if (screenW > screenH) {
            (screenW * 0.175f).roundToInt() to dp(4)
        } else {
            dp(14) to (screenH * 0.055f).roundToInt().coerceAtLeast(dp(24))
        }
    }

    private fun defaultCooldownPos(screenW: Int, screenH: Int): Pair<Int, Int> {
        return if (screenW > screenH) {
            (screenW * 0.175f).roundToInt() to dp(28)
        } else {
            dp(14) to (screenH * 0.12f).roundToInt().coerceAtLeast(dp(56))
        }
    }

    private fun defaultDirPillPos(screenW: Int, screenH: Int): Pair<Int, Int> {
        return if (screenW > screenH) {
            dp(14) to (screenH * 0.34f).roundToInt().coerceAtLeast(dp(92))
        } else {
            dp(14) to (screenH * 0.185f).roundToInt().coerceAtLeast(dp(90))
        }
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
        val vState = latestVisionState
        val scopedActive = vState.isActive && vState.inMatch && vState.isScopedIn
        val genSens = if (scopedActive) {
            savedProfile?.scope2x ?: 142
        } else {
            savedProfile?.general ?: 176
        }
        val rdSens = if (scopedActive) {
            savedProfile?.scope4x ?: 124
        } else {
            savedProfile?.redDot ?: 164
        }
        val matchScale = FfSensitivityCalculator.computeMatchDragScale(prefs.matchTuningLevel) *
            if (scopedActive) 0.86f else 1.0f
        val fireBtnPct = if (prefs.customFireButtonPct in 36..72) {
            prefs.customFireButtonPct
        } else {
            savedProfile?.recommendedFireButtonPct ?: 50
        }
        val fireRingRadiusDp = FfSensitivityCalculator.computeFireRingRadiusDp(fireBtnPct)

        val effectivePlayStyle = resolveEffectivePlayStyle(prefs, vState)
        val closeBallistics = FfSensitivityCalculator.computeRangeBallistics(
            genSens, rdSens, effectivePlayStyle, metrics, FfEngagementRange.CLOSE_10M, realtimeCompEma, matchScale
        )
        val midBallistics = FfSensitivityCalculator.computeRangeBallistics(
            genSens, rdSens, effectivePlayStyle, metrics, FfEngagementRange.MID_35M, realtimeCompEma, matchScale
        )
        val longBallistics = FfSensitivityCalculator.computeRangeBallistics(
            genSens, rdSens, effectivePlayStyle, metrics, FfEngagementRange.LONG_80M, realtimeCompEma, matchScale
        )

        val closePx = closeBallistics.requiredDragPx.roundToInt().coerceIn(dp(64), dp(185))
        val midPx = midBallistics.requiredDragPx.roundToInt().coerceIn(dp(44), (closePx - dp(12)).coerceAtLeast(dp(44)))
        val longPx = longBallistics.requiredDragPx.roundToInt().coerceIn(dp(24), (midPx - dp(10)).coerceAtLeast(dp(24)))

        val effectiveRange = if (vState.isActive && vState.enemyLocked) {
            vState.detectedRange
        } else {
            prefs.activeRange
        }
        val activeBallistics = when (effectiveRange) {
            FfEngagementRange.CLOSE_10M -> closeBallistics
            FfEngagementRange.MID_35M -> midBallistics
            FfEngagementRange.LONG_80M -> longBallistics
        }

        val ringRadiusPx = (fireRingRadiusDp * context.resources.displayMetrics.density).roundToInt()
        val viewW = dp(184)
        val viewH = closePx + ringRadiusPx * 2 + dp(46)

        val (screenW, screenH) = readFullscreenBounds()
        val accent = prefs.iconAccent.colorHex.toInt()
        val unlocked = prefs.dragArcUnlocked
        val compBonusPct = ((realtimeCompEma - 1f) * 100f).roundToInt().coerceAtLeast(0)
        val effectiveMovement = if (vState.isActive && vState.enemyLocked) {
            vState.suggestedMovement
        } else {
            prefs.targetMovement
        }
        val leadDeg = FfSensitivityCalculator.computeDirectionalDragLeadDeg(
            range = effectiveRange,
            movement = effectiveMovement,
            playStyle = effectivePlayStyle
        )

        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val finalFlags = if (unlocked) baseFlags else (baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)

        if (!isDragArcAttached || dragArcContainer == null || dragArcContainer?.parent == null || dragArcView == null) {
            if (isDragArcAttached) hideDragArc()
            val canvasView = DragArcCanvasView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                configure(
                    accentColor = accent,
                    activeRange = effectiveRange,
                    targetMovement = effectiveMovement,
                    playStyleShortTag = effectivePlayStyle.shortHudTag,
                    cadenceCue = effectivePlayStyle.cadenceCue,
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
                    targetDurationMs = prefs.activeRange.targetDurationMs,
                    tiltDeg = activeBallistics.recommendedTiltDeg.toFloat(),
                    wristTiltBiasDeg = wristTiltBiasDeg,
                    compBonusPct = compBonusPct,
                    isUnlocked = unlocked,
                    visionState = vState
                )
            }

            val lockPill = TextView(context).apply {
                text = "🔒 TAP TO LOCK"
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#04120B"))
                setPadding(dp(12), dp(5), dp(12), dp(5))
                elevation = dp(4).toFloat()
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(99).toFloat()
                    setColor(Color.parseColor("#24E38B"))
                    setStroke(dp(1), Color.WHITE)
                }
                visibility = if (unlocked) View.VISIBLE else View.GONE
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply {
                    bottomMargin = (ringRadiusPx * 2 + dp(12)).coerceIn(dp(8), (viewH - dp(34)).coerceAtLeast(dp(8)))
                }
                setOnClickListener {
                    onLockDragArc()
                }
            }

            val container = FrameLayout(context).apply {
                addView(canvasView)
                addView(lockPill)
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
            container.setOnTouchListener { _, ev ->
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
                        runCatching { windowManager.updateViewLayout(container, params) }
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

            val ok = safeAddView("Drag Arc", container, params)
            if (ok) {
                dragArcContainer = container
                dragArcLockPill = lockPill
                dragArcView = canvasView
                dragArcParams = params
                isDragArcAttached = true
                lastDragArcUnlocked = unlocked
                lastDragScreenW = screenW
                lastDragScreenH = screenH
            }
        } else {
            dragArcLockPill?.visibility = if (unlocked) View.VISIBLE else View.GONE
            dragArcView?.configure(
                accentColor = accent,
                activeRange = effectiveRange,
                targetMovement = effectiveMovement,
                playStyleShortTag = effectivePlayStyle.shortHudTag,
                cadenceCue = effectivePlayStyle.cadenceCue,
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
                targetDurationMs = effectiveRange.targetDurationMs,
                tiltDeg = activeBallistics.recommendedTiltDeg.toFloat(),
                wristTiltBiasDeg = wristTiltBiasDeg,
                compBonusPct = compBonusPct,
                isUnlocked = unlocked,
                visionState = vState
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
                    dragArcContainer?.let { v -> runCatching { windowManager.updateViewLayout(v, p) } }
                }
            }
        }
    }

    private fun lastDragArcUnlockedOrFalse(): Boolean = lastDragArcUnlocked == true

    private fun hideDragArc() {
        if (!isDragArcAttached) return
        runCatching { dragArcContainer?.let { windowManager.removeView(it) } }
        dragArcContainer = null
        dragArcLockPill = null
        dragArcView = null
        dragArcParams = null
        isDragArcAttached = false
        lastDragArcUnlocked = null
        lastDragScreenW = 0
        lastDragScreenH = 0
    }

    // -------------------------------------------------------------------------
    // 5. 1-Tap Quick-Direction Mini-Pill (Left ↖ | Straight ↑ | Right ↗) + Live Vision Badge
    // -------------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility")
    private fun showOrUpdateDirPill(prefs: FfPreferencesState) {
        val accent = prefs.iconAccent.colorHex.toInt()
        val (screenW, screenH) = readFullscreenBounds()
        val vState = latestVisionState
        val shownMovement = if (vState.isActive && vState.enemyLocked) {
            vState.suggestedMovement
        } else {
            prefs.targetMovement
        }
        if (!isDirPillAttached || dirPillView == null || dirPillView?.parent == null) {
            if (isDirPillAttached) hideDirPill()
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

            // Default neatly under top-left minimap (clear of top-center scoreboard & floating N icon)
            val isLand = screenW > screenH
            val (defDirX, defDirY) = customDirPillPos[isLand] ?: defaultDirPillPos(screenW, screenH)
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
                x = defDirX
                y = defDirY
                applyCutoutShortEdges()
            }

            val vBadge = TextView(context).apply {
                text = "👁"
                textSize = 10.5f
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(4), dp(4), dp(4))
                visibility = if (vState.isActive) View.VISIBLE else View.GONE
            }
            dirVisionBadge = vBadge
            row.addView(vBadge)

            var initX = 0
            var initY = 0
            var downX = 0f
            var downY = 0f
            var moved = false

            fun attachPillTouch(target: View, onTapAction: (() -> Unit)? = null) {
                target.setOnTouchListener { _, ev ->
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
                            val pillH = row.height.coerceAtLeast(dp(32))
                            params.x = (initX + dx).coerceIn(0, (liveW - pillW).coerceAtLeast(0))
                            params.y = (initY + dy).coerceIn(dp(12), (liveH - pillH - dp(10)).coerceAtLeast(dp(16)))
                            customDirPillPos[liveW > liveH] = params.x to params.y
                            runCatching { windowManager.updateViewLayout(row, params) }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (!moved && onTapAction != null) {
                                onTapAction()
                            }
                            true
                        }
                        else -> false
                    }
                }
            }
            attachPillTouch(row)
            attachPillTouch(vBadge)

            FfTargetMovement.entries.forEach { movement ->
                val btn = TextView(context).apply {
                    text = movement.arrow
                    textSize = 13.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(11), dp(6), dp(11), dp(6))
                }
                attachPillTouch(btn) {
                    styleDirPillButtons(btnMap, movement, accent)
                    dragArcView?.triggerManualHighlight(3_500L)
                    onTargetMovementSelected(movement)
                }
                btnMap[movement] = btn
                row.addView(btn)
            }

            val ok = safeAddView("Direction Pill", row, params)
            if (ok) {
                dirPillView = row
                dirPillButtons = btnMap
                dirPillParams = params
                isDirPillAttached = true
                lastDirScreenW = screenW
                lastDirScreenH = screenH
                updateDirVisionBadge(vState)
                styleDirPillButtons(btnMap, shownMovement, accent)
            }
        } else {
            if (screenW != lastDirScreenW || screenH != lastDirScreenH) {
                lastDirScreenW = screenW
                lastDirScreenH = screenH
                val (defDirX, defDirY) = customDirPillPos[screenW > screenH] ?: defaultDirPillPos(screenW, screenH)
                dirPillParams?.let { p ->
                    p.x = defDirX
                    p.y = defDirY
                    dirPillView?.let { v -> runCatching { windowManager.updateViewLayout(v, p) } }
                }
            }
            dirPillView?.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(99).toFloat()
                setColor(Color.parseColor("#D6080C17"))
                setStroke(dp(1), Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
            updateDirVisionBadge(vState)
            styleDirPillButtons(dirPillButtons, shownMovement, accent)
        }
    }

    private fun updateDirVisionBadge(vState: FfLiveVisionState) {
        dirVisionBadge?.apply {
            visibility = if (vState.isActive) View.VISIBLE else View.GONE
            text = when {
                vState.lowHpAlert -> "🛡LOW"
                vState.inBuyPhase -> "🛒BUY"
                vState.enemyLocked && vState.estimatedMeters != null ->
                    (if (vState.isScopedIn) "🎯" else "⚡") + "~${vState.estimatedMeters}m"
                vState.enemyLocked -> if (vState.isScopedIn) "🎯LOCK" else "⚡"
                vState.damageDirection != FfRadarAlert.NONE -> "💥${vState.damageDirection.arrow}"
                vState.radarAlert != FfRadarAlert.NONE -> "⚠${vState.radarAlert.arrow}"
                vState.flankAlert != FfRadarAlert.NONE -> "👁${vState.flankAlert.arrow}"
                vState.isScopedIn -> "🎯ADS"
                vState.weaponClass != FfWeaponClass.UNKNOWN -> "${vState.weaponClass.badgeIcon}${vState.weaponClass.shortLabel}"
                vState.activeWeaponSlot == FfWeaponSlot.SLOT_3_MELEE -> "✊FIST"
                vState.activeWeaponSlot != FfWeaponSlot.UNKNOWN -> "👁${vState.activeWeaponSlot.shortLabel}"
                else -> "👁"
            }
            setTextColor(
                when {
                    vState.lowHpAlert || vState.damageDirection != FfRadarAlert.NONE -> Color.parseColor("#FF4D5A")
                    vState.enemyLocked -> Color.parseColor("#24E38B")
                    vState.radarAlert != FfRadarAlert.NONE -> Color.parseColor("#FBBF24")
                    vState.flankAlert != FfRadarAlert.NONE -> Color.parseColor("#2CE6FF")
                    vState.weaponClass == FfWeaponClass.MELEE_FIST -> Color.parseColor("#FFD166")
                    else -> Color.parseColor("#38BDF8")
                }
            )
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
        dirVisionBadge = null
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
        if (!isCooldownAttached || cooldownView == null || cooldownView?.parent == null) {
            if (isCooldownAttached) hideCooldown()
            val pill = TextView(context).apply {
                textSize = 10.5f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                elevation = dp(8).toFloat()
            }

            val (screenW, screenH) = readFullscreenBounds()
            val isLand = screenW > screenH
            val (defCdX, defCdY) = customCooldownPos[isLand] ?: defaultCooldownPos(screenW, screenH)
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
                x = defCdX
                y = defCdY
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
                        customCooldownPos[liveW > liveH] = params.x to params.y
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

            val ok = safeAddView("Cooldown Timer", pill, params)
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
                val (defCdX, defCdY) = customCooldownPos[screenW > screenH] ?: defaultCooldownPos(screenW, screenH)
                cooldownParams?.let { p ->
                    p.x = defCdX
                    p.y = defCdY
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
        val vState = latestVisionState
        val isMatchLive = vState.isActive && vState.inMatch

        val borderColor = when {
            isCooldownRunning && cooldownRemainingSec <= 5 -> Color.parseColor("#34D399")
            isCooldownRunning -> Color.parseColor("#FBBF24")
            isMatchLive && vState.combatActive -> Color.parseColor("#FF6B6B")
            isMatchLive && vState.radarAlert != FfRadarAlert.NONE -> Color.parseColor("#FBBF24")
            isMatchLive -> Color.parseColor("#34D399")
            else -> Color.parseColor("#2CE6FF")
        }
        pill.setTextColor(borderColor)
        pill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(99).toFloat()
            setColor(Color.parseColor("#D4080C17"))
            setStroke(dp(1), borderColor)
        }
        pill.text = when {
            isCooldownRunning -> "⏱ CD ${cooldownRemainingSec}s"
            isMatchLive && vState.lowHpAlert -> "🛡 LOW HP • MEDKIT / GLOO!"
            isMatchLive && vState.inBuyPhase -> "🛒 BUY PHASE • ${formatMatchClock(vState.matchElapsedSec)}"
            isMatchLive && vState.damageDirection != FfRadarAlert.NONE ->
                "💥 HIT ${vState.damageDirection.arrow} ${vState.damageDirection.label}"
            isMatchLive && vState.combatActive -> {
                val duckMark = if (latestPrefs.footstepFocusActive) " 👣" else ""
                "⚔ FIGHT ${vState.combatElapsedSec}s$duckMark"
            }
            isMatchLive && vState.radarAlert != FfRadarAlert.NONE -> {
                "⚠ ${vState.radarAlert.arrow} ${vState.radarAlert.label} • ${formatMatchClock(vState.matchElapsedSec)}"
            }
            isMatchLive && vState.flankAlert != FfRadarAlert.NONE -> {
                "👁 FLANK ${vState.flankAlert.arrow} ${vState.flankAlert.label} • ${formatMatchClock(vState.matchElapsedSec)}"
            }
            isMatchLive -> {
                val hint = vState.liveTuningHint
                if (hint != null) "💡 $hint" else "🟢 ${formatMatchClock(vState.matchElapsedSec)} • CD ${cooldownPresetSec}s"
            }
            else -> "⏱ ${cooldownPresetSec}s TAP"
        }
    }

    private fun formatMatchClock(totalSec: Int): String {
        val mins = (totalSec / 60).coerceAtLeast(0)
        val secs = (totalSec % 60).coerceAtLeast(0)
        return "%02d:%02d".format(mins, secs)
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

    // -------------------------------------------------------------------------
    // 6. Post-Match Score & Sensitivity Adjuster Floating Overlay
    // -------------------------------------------------------------------------
    private fun refreshMatchReportVisibility() {
        val report = latestMatchReport ?: FfLiveVisionBus.lastMatchReport.value
        val shouldShow = report != null &&
            !latestVisionState.inMatch &&
            FfPermissionHelper.hasOverlayPermission(context)
        if (shouldShow && report != null) {
            showOrUpdateMatchReportOverlay(report)
        } else {
            hideMatchReportOverlay()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOrUpdateMatchReportOverlay(report: FfMatchReport) {
        hideMatchReportOverlay()
        val (screenW, screenH) = readFullscreenBounds()
        val cardW = dp(318).coerceAtMost((screenW * 0.90f).roundToInt())

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            elevation = dp(14).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#F0090E1C"))
                setStroke(dp(1), Color.parseColor(if (report.applied) "#24E38B" else "#2CE6FF"))
            }
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTxt = TextView(context).apply {
            val statusBadge = if (report.applied) "✓ APPLIED" else "${report.confidencePct}% CONF"
            text = "🏆 MATCH RESULT • ${report.headshotRatePct}% HS (${report.headHits}H/${report.bodyHits}B) • $statusBadge"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(if (report.applied) "#24E38B" else "#2CE6FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(context).apply {
            text = "✕"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(36)
            minHeight = dp(32)
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(dp(6), dp(2), dp(4), dp(2))
            setOnClickListener { onDismissMatchReport() }
        }
        headerRow.addView(titleTxt)
        headerRow.addView(closeBtn)
        card.addView(headerRow)

        val verdictTxt = TextView(context).apply {
            text = "${report.verdictTitle}: ${report.verdictTip}"
            textSize = 9.4f
            setTextColor(Color.parseColor("#DCE6FA"))
            setPadding(0, dp(3), 0, dp(5))
        }
        card.addView(verdictTxt)

        // Complete 6-Slider Confirmed Free Fire Sensitivity Grid
        val gridBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#111A2E"))
                setStroke(dp(1), Color.parseColor("#243554"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }
        fun makeSensCell(name: String, cur: Int, sug: Int): TextView {
            val valueStr = if (report.applied || cur == sug) "$cur" else "$cur→$sug"
            return TextView(context).apply {
                text = "$name: $valueStr"
                textSize = 9.4f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(
                    Color.parseColor(
                        if (report.applied) "#4ADE80" else if (cur != sug) "#FFD166" else "#E2E8F0"
                    )
                )
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        }
        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(3))
            addView(makeSensCell("GEN", report.currentGeneral, report.suggestedGeneral))
            addView(makeSensCell("RD", report.currentRedDot, report.suggestedRedDot))
            addView(makeSensCell("2X", report.currentScope2x, report.suggestedScope2x))
        }
        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(makeSensCell("4X", report.currentScope4x, report.suggestedScope4x))
            addView(makeSensCell("AWM", report.currentSniperScope, report.suggestedSniperScope))
            addView(makeSensCell("LOOK", report.currentFreeLook, report.suggestedFreeLook))
        }
        gridBox.addView(row1)
        gridBox.addView(row2)
        card.addView(gridBox)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun makeReportBtn(label: String, bgHex: String, fgHex: String, weight: Float = 1f, onClick: () -> Unit): TextView {
            return TextView(context).apply {
                text = label
                textSize = 9.8f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minHeight = dp(34)
                setTextColor(Color.parseColor(fgHex))
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(8).toFloat()
                    setColor(Color.parseColor(bgHex))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight).apply {
                    marginEnd = dp(4)
                }
                setOnClickListener { onClick() }
            }
        }
        btnRow.addView(makeReportBtn("-2", "#182236", "#2CE6FF", 0.75f) { onApplyMatchReportDelta(-2) })
        val applyLabel = when {
            report.applied -> "✓ Active"
            report.recommendedDelta > 0 -> "Apply +${report.recommendedDelta}"
            report.recommendedDelta < 0 -> "Apply ${report.recommendedDelta}"
            else -> "✓ Confirm"
        }
        val applyDeltaToUse = if (report.applied) 0 else report.recommendedDelta
        btnRow.addView(makeReportBtn(applyLabel, if (report.applied) "#166534" else "#24E38B", if (report.applied) "#DCFCE7" else "#04120B", 1.25f) {
            onApplyMatchReportDelta(applyDeltaToUse)
        })
        btnRow.addView(makeReportBtn("+2", "#182236", "#FFD166", 0.75f) { onApplyMatchReportDelta(+2) })

        var copyBtnRef: TextView? = null
        val copyBtn = makeReportBtn("📋 Copy", "#182236", "#F8FAFC", 1.0f) {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("FF Confirmed Sensitivity", FfMatchReportAdvisor.formatReportForClipboard(report)))
                copyBtnRef?.text = "✓ Copied!"
                copyBtnRef?.setTextColor(Color.parseColor("#4ADE80"))
            }
        }.apply {
            (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = 0
        }
        copyBtnRef = copyBtn
        btnRow.addView(copyBtn)
        card.addView(btnRow)

        val noteTxt = TextView(context).apply {
            text = "Updates Naxora + Drag-Arc live • Copy & paste numbers in FF Settings"
            textSize = 8.4f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, dp(4), 0, 0)
        }
        card.addView(noteTxt)

        val defaultX = ((screenW - cardW) / 2).coerceAtLeast(dp(8))
        val defaultY = dp(12)
        val savedPos = customMatchReportPos
        val params = WindowManager.LayoutParams(
            cardW,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (savedPos?.first ?: defaultX).coerceIn(dp(6), (screenW - cardW - dp(6)).coerceAtLeast(dp(6)))
            y = (savedPos?.second ?: defaultY).coerceIn(dp(8), (screenH - dp(160)).coerceAtLeast(dp(8)))
            applyCutoutShortEdges()
        }

        // Allow dragging top match result card by its header so it never blocks lobby buttons
        var initX = 0
        var initY = 0
        var downRawX = 0f
        var downRawY = 0f
        headerRow.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val (liveW, liveH) = readFullscreenBounds()
                    val dx = (event.rawX - downRawX).roundToInt()
                    val dy = (event.rawY - downRawY).roundToInt()
                    params.x = (initX + dx).coerceIn(dp(6), (liveW - cardW - dp(6)).coerceAtLeast(dp(6)))
                    params.y = (initY + dy).coerceIn(dp(8), (liveH - card.height.coerceAtLeast(dp(120)) - dp(8)).coerceAtLeast(dp(8)))
                    customMatchReportPos = params.x to params.y
                    runCatching { windowManager.updateViewLayout(card, params) }
                    true
                }
                else -> false
            }
        }

        val added = safeAddView("Match Report", card, params)
        if (added) {
            matchReportView = card
            matchReportParams = params
            isMatchReportAttached = true
        }
    }

    private fun hideMatchReportOverlay() {
        if (!isMatchReportAttached) return
        runCatching { matchReportView?.let { windowManager.removeView(it) } }
        matchReportView = null
        matchReportParams = null
        isMatchReportAttached = false
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()

    // -------------------------------------------------------------------------
    // Custom Canvas Views
    // -------------------------------------------------------------------------
    private class CrosshairCanvasView(context: Context) : View(context) {
        private var style: FfCrosshairStyle = FfCrosshairStyle.TACTICAL_DOT
        private var color: Int = Color.parseColor("#FF4D5A")
        private var sizeDp: Int = 18
        private var visionState: FfLiveVisionState = FfLiveVisionState()

        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 0, 0, 0)
            style = Paint.Style.STROKE
        }
        private val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val lockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val lockShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val milTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.LEFT
        }
        private val liveRangePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val liveRangeHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            style = Paint.Style.STROKE
            color = Color.argb(220, 0, 0, 0)
        }

        fun updateStyle(newStyle: FfCrosshairStyle, newColor: Int, newSizeDp: Int) {
            style = newStyle
            color = newColor
            sizeDp = newSizeDp
            invalidate()
        }

        fun updateLiveVision(newVision: FfLiveVisionState) {
            visionState = newVision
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
                    val span = (r * 1.35f).coerceAtLeast(15f * d)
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

            // Subtle Pre-Aim Head-Height Horizon Guide when actively scanning in-match (zero clutter)
            if (visionState.isActive && visionState.inMatch && !visionState.inBuyPhase && !visionState.enemyLocked) {
                val horizonSpan = (r * 1.15f).coerceAtLeast(10f * d)
                val innerGap = (r * 0.55f).coerceAtLeast(5f * d)
                val headTickY = (cy - horizonSpan * 0.42f).coerceAtLeast(4f * d)
                haloPaint.style = Paint.Style.STROKE
                haloPaint.strokeWidth = 1.4f * d
                haloPaint.color = Color.argb(115, 36, 227, 139)
                canvas.drawLine(cx - horizonSpan, headTickY, cx - innerGap, headTickY, haloPaint)
                canvas.drawLine(cx + innerGap, headTickY, cx + horizonSpan, headTickY, haloPaint)
            }

            // Live 360° Red Damage-Taken Arc OR Minimap Radar Threat Arc OR Sixth-Sense Flank Arc
            val threatDir = when {
                visionState.damageDirection != FfRadarAlert.NONE -> visionState.damageDirection
                visionState.radarAlert != FfRadarAlert.NONE -> visionState.radarAlert
                else -> visionState.flankAlert
            }
            val isDirectDamage = visionState.damageDirection != FfRadarAlert.NONE
            val isFlankOnly = !isDirectDamage && visionState.radarAlert == FfRadarAlert.NONE && visionState.flankAlert != FfRadarAlert.NONE
            if (visionState.isActive && visionState.inMatch && !visionState.inBuyPhase && threatDir != FfRadarAlert.NONE) {
                val radarR = (r * 1.28f).coerceAtLeast(13f * d).coerceAtMost(width * 0.46f)
                val arcRect = RectF(cx - radarR, cy - radarR, cx + radarR, cy + radarR)
                val startAngle = when (threatDir) {
                    FfRadarAlert.FRONT -> -125f
                    FfRadarAlert.RIGHT -> -35f
                    FfRadarAlert.BACK -> 55f
                    FfRadarAlert.LEFT -> 145f
                    FfRadarAlert.NONE -> 0f
                }
                lockShadowPaint.strokeWidth = if (isDirectDamage) 4.4f * d else 3.6f * d
                lockPaint.strokeWidth = if (isDirectDamage) 2.5f * d else 2.0f * d
                lockPaint.color = when {
                    isDirectDamage -> Color.parseColor("#FF2A42")
                    isFlankOnly -> Color.parseColor("#2CE6FF")
                    else -> Color.parseColor("#FBBF24")
                }
                canvas.drawArc(arcRect, startAngle, 70f, false, lockShadowPaint)
                canvas.drawArc(arcRect, startAngle, 70f, false, lockPaint)
            }

            // Live Enemy Vision lock brackets, Dynamic Lead-Dot & ~m distance readout
            if (visionState.isActive && visionState.enemyLocked) {
                val lockCol = when (visionState.detectedRange) {
                    FfEngagementRange.CLOSE_10M -> Color.parseColor("#2CE6FF")
                    FfEngagementRange.MID_35M -> Color.parseColor("#24E38B")
                    FfEngagementRange.LONG_80M -> Color.parseColor("#FFD166")
                }
                val br = (r * 1.18f).coerceAtLeast(11f * d).coerceAtMost(width * 0.44f)
                val tl = (4.5f * d).coerceAtMost(br * 0.45f)
                lockShadowPaint.strokeWidth = 3.2f * d
                lockPaint.strokeWidth = 1.6f * d
                lockPaint.color = lockCol

                // Top-left & top-right & bottom-left & bottom-right lock corners
                drawCorner(canvas, cx - br, cy - br, tl, tl)
                drawCorner(canvas, cx + br, cy - br, -tl, tl)
                drawCorner(canvas, cx - br, cy + br, tl, -tl)
                drawCorner(canvas, cx + br, cy + br, -tl, -tl)

                // Predicted Head-Offset & Horizontal Target Drift Lead Pip
                val leadOffsetX = (visionState.cxBias.coerceIn(-1f, 1f) * br * 0.55f)
                val liftFactor = when (visionState.detectedRange) {
                    FfEngagementRange.CLOSE_10M -> 0.52f
                    FfEngagementRange.MID_35M -> 0.36f
                    FfEngagementRange.LONG_80M -> 0.22f
                }
                val leadY = (cy - br * liftFactor).coerceAtLeast(3f * d)
                val leadX = (cx + leadOffsetX).coerceIn(3f * d, width - 3f * d)
                haloPaint.style = Paint.Style.FILL
                haloPaint.color = Color.argb(215, 0, 0, 0)
                canvas.drawCircle(leadX, leadY, 2.8f * d, haloPaint)
                mainPaint.style = Paint.Style.FILL
                mainPaint.color = lockCol
                canvas.drawCircle(leadX, leadY, 1.8f * d, mainPaint)

                visionState.estimatedMeters?.let { meters ->
                    val adsPrefix = if (visionState.isScopedIn) "🎯" else ""
                    val label = "$adsPrefix~${meters}m"
                    liveRangePaint.textSize = 8.5f * d
                    liveRangeHaloPaint.textSize = 8.5f * d
                    liveRangeHaloPaint.strokeWidth = 2.6f * d
                    liveRangePaint.color = lockCol
                    val labelY = if (style == FfCrosshairStyle.RANGEFINDER_MIL) {
                        10.5f * d
                    } else {
                        (cy + br + 9.5f * d).coerceAtMost(height - 2.5f * d)
                    }
                    canvas.drawText(label, cx, labelY, liveRangeHaloPaint)
                    canvas.drawText(label, cx, labelY, liveRangePaint)
                }
            }
        }

        private fun drawCorner(canvas: Canvas, x: Float, y: Float, dx: Float, dy: Float) {
            canvas.drawLine(x, y, x + dx, y, lockShadowPaint)
            canvas.drawLine(x, y, x, y + dy, lockShadowPaint)
            canvas.drawLine(x, y, x + dx, y, lockPaint)
            canvas.drawLine(x, y, x, y + dy, lockPaint)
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
        private var targetDurationMs: Long = 132L
        private var tiltDeg: Float = 12f
        private var wristTiltBiasDeg: Float = 0f
        private var compBonusPct: Int = 0
        private var isUnlocked: Boolean = false
        private var visionState: FfLiveVisionState = FfLiveVisionState()
        private var animPhase: Float = 0f
        private var manualHighlightUntilMs: Long = 0L

        fun triggerManualHighlight(durationMs: Long = 4_000L) {
            manualHighlightUntilMs = System.currentTimeMillis() + durationMs
            invalidate()
        }

        private val sweepAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                animPhase = anim.animatedValue as Float
                invalidate()
            }
        }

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
        private val qteRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val qtePillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val qtePillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val orbGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val orbCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        private val hookDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#FFD166")
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        private val pillRect = RectF()

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (!sweepAnimator.isStarted) sweepAnimator.start()
        }

        override fun onDetachedFromWindow() {
            sweepAnimator.cancel()
            super.onDetachedFromWindow()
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
            targetDurationMs: Long,
            tiltDeg: Float,
            wristTiltBiasDeg: Float,
            compBonusPct: Int,
            isUnlocked: Boolean,
            visionState: FfLiveVisionState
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
            this.targetDurationMs = targetDurationMs
            this.tiltDeg = tiltDeg
            this.wristTiltBiasDeg = wristTiltBiasDeg
            this.compBonusPct = compBonusPct
            this.isUnlocked = isUnlocked
            this.visionState = visionState
            syncAnimatorPace()
            invalidate()
        }

        fun updateLiveVision(
            newVision: FfLiveVisionState,
            effectiveMovement: FfTargetMovement,
            effectiveRange: FfEngagementRange,
            newLeadDeg: Float,
            newPlayStyleShortTag: String
        ) {
            this.visionState = newVision
            this.targetMovement = effectiveMovement
            this.activeRange = effectiveRange
            this.leadDeg = newLeadDeg
            this.playStyleShortTag = newPlayStyleShortTag
            syncAnimatorPace()
            invalidate()
        }

        fun updateTiltBias(newTiltBiasDeg: Float) {
            this.wristTiltBiasDeg = newTiltBiasDeg
            invalidate()
        }

        private fun syncAnimatorPace() {
            val desiredMs = when {
                visionState.isActive && visionState.enemyLocked -> (targetDurationMs * 4L).coerceIn(420L, 620L)
                visionState.isActive -> 1250L
                else -> (targetDurationMs * 6L).coerceIn(680L, 1020L)
            }
            if (sweepAnimator.duration != desiredMs) {
                sweepAnimator.duration = desiredMs
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val d = resources.displayMetrics.density
            val cx = width / 2f
            val ringRadius = fireRingRadiusDp * d
            val baseCy = height - ringRadius - (8f * d)

            val isManualPreview = System.currentTimeMillis() <= manualHighlightUntilMs
            val isVisionOn = visionState.isActive
            val isEnemyLocked = isVisionOn && visionState.enemyLocked
            val isStandby = isVisionOn && !isEnemyLocked && !isUnlocked && !isManualPreview
            val isMeleeEquipped = isVisionOn && visionState.inMatch && visionState.activeWeaponSlot == FfWeaponSlot.SLOT_3_MELEE
            val isRadarAlert = isStandby && visionState.radarAlert != FfRadarAlert.NONE
            val isFlankAlert = isStandby && visionState.flankAlert != FfRadarAlert.NONE
            val standbyAlphaScale = when {
                !isStandby -> 1f
                !visionState.inMatch -> 0.56f
                else -> 0.72f
            }

            // Fire-button alignment ring
            ringPaint.color = when {
                isUnlocked -> Color.argb(245, 36, 227, 139)
                isEnemyLocked && isMeleeEquipped -> Color.argb(250, 251, 191, 36)
                isEnemyLocked -> Color.argb(255, 255, 209, 102)
                isRadarAlert -> Color.argb(210, 251, 191, 36)
                isFlankAlert -> Color.argb(215, 44, 230, 255)
                isStandby -> Color.argb(145, 203, 213, 225)
                else -> Color.argb(180, 255, 255, 255)
            }
            ringPaint.strokeWidth = when {
                isUnlocked || isEnemyLocked || isManualPreview -> 2.8f * d
                else -> 1.6f * d
            }
            ringPaint.pathEffect = if (isUnlocked || isEnemyLocked || isManualPreview) null else DashPathEffect(floatArrayOf(6f * d, 5f * d), 0f)
            canvas.drawCircle(cx, baseCy, ringRadius, ringPaint)

            // Live Radar or Sixth-Sense Flank Warning Arc around Fire Button when scanning
            if (isRadarAlert || isFlankAlert) {
                val activeAlert = if (isRadarAlert) visionState.radarAlert else visionState.flankAlert
                val radarR = ringRadius + 5f * d
                val arcRect = RectF(cx - radarR, baseCy - radarR, cx + radarR, baseCy + radarR)
                val startAngle = when (activeAlert) {
                    FfRadarAlert.FRONT -> -130f
                    FfRadarAlert.RIGHT -> -40f
                    FfRadarAlert.BACK -> 50f
                    FfRadarAlert.LEFT -> 140f
                    FfRadarAlert.NONE -> 0f
                }
                qteRingPaint.color = if (isRadarAlert) Color.argb(235, 251, 191, 36) else Color.argb(235, 44, 230, 255)
                qteRingPaint.strokeWidth = 2.4f * d
                canvas.drawArc(arcRect, startAngle, 80f, false, qteRingPaint)
            }

            // Urgent live alert badge right above Fire Ring (without hiding the drag guide!)
            var urgentCueDrawn = false
            if (isStandby) {
                val hasLowHp = visionState.inMatch && visionState.lowHpAlert
                val hasDmg = visionState.inMatch && visionState.damageDirection != FfRadarAlert.NONE
                val hasRecoilCue = visionState.inMatch &&
                    (visionState.recoilState == FfRecoilCoachState.RESET_NOW || visionState.recoilState == FfRecoilCoachState.SWAP_GLOO)
                val hasHitCue = visionState.inMatch && visionState.hitFeedback != FfHitFeedback.NONE
                val hasAutoTuneCue = visionState.inMatch && (visionState.liveTuningHint?.startsWith("⚡") == true)
                val hasActionableCue = !visionState.inBuyPhase &&
                    (hasLowHp || hasDmg || hasRecoilCue || hasHitCue || hasAutoTuneCue || isRadarAlert || isFlankAlert || isMeleeEquipped)
                if (hasActionableCue) {
                    urgentCueDrawn = true
                    val standbyMsg = when {
                        hasLowHp -> "🛡 LOW HP • GLOO / MEDKIT"
                        hasDmg -> "💥 HIT ${visionState.damageDirection.arrow} ${visionState.damageDirection.label}"
                        visionState.recoilState == FfRecoilCoachState.RESET_NOW -> "↻ RESET RECOIL • $playStyleShortTag"
                        visionState.recoilState == FfRecoilCoachState.SWAP_GLOO -> "⚡ GLOO / SWAP • $playStyleShortTag"
                        visionState.hitFeedback == FfHitFeedback.HEADSHOT_CONFIRMED -> "🔥 HEAD LOCK!"
                        visionState.hitFeedback == FfHitFeedback.BODY_CHEST_HIT -> "↑ BODY HIT • DRAG FASTER"
                        hasAutoTuneCue -> visionState.liveTuningHint ?: "⚡ AUTO TUNED"
                        isRadarAlert -> "⚠ RADAR ${visionState.radarAlert.arrow} ${visionState.radarAlert.label} • $playStyleShortTag"
                        isFlankAlert -> "👁 FLANK ${visionState.flankAlert.arrow} ${visionState.flankAlert.label}"
                        else -> "✊ FIST • SWAP GUN"
                    }
                    labelPaint.textSize = 9.2f * d
                    val textW = labelPaint.measureText(standbyMsg)
                    val badgeCenterY = (baseCy - ringRadius - 12f * d).coerceAtLeast(16f * d)
                    val padX = 7f * d
                    val padY = 4f * d
                    pillRect.set(
                        (cx - textW / 2f - padX).coerceAtLeast(2f * d),
                        badgeCenterY - 9f * d - padY,
                        (cx + textW / 2f + padX).coerceAtMost(width - 2f * d),
                        badgeCenterY + 3f * d + padY
                    )
                    val isDanger = hasLowHp || hasDmg || visionState.hitFeedback == FfHitFeedback.BODY_CHEST_HIT
                    val isSuccess = visionState.hitFeedback == FfHitFeedback.HEADSHOT_CONFIRMED || hasAutoTuneCue
                    val isCyanInfo = isFlankAlert && !isDanger && !isSuccess && !isRadarAlert
                    qtePillBgPaint.color = when {
                        isDanger -> Color.argb(230, 42, 10, 14)
                        isSuccess -> Color.argb(230, 8, 30, 18)
                        isCyanInfo -> Color.argb(230, 8, 26, 36)
                        else -> Color.argb(220, 32, 22, 6)
                    }
                    qtePillStrokePaint.color = when {
                        isDanger -> Color.parseColor("#FF4D5A")
                        isSuccess -> Color.parseColor("#24E38B")
                        isCyanInfo -> Color.parseColor("#2CE6FF")
                        else -> Color.parseColor("#FBBF24")
                    }
                    qtePillStrokePaint.strokeWidth = 1.3f * d
                    canvas.drawRoundRect(pillRect, 99f * d, 99f * d, qtePillBgPaint)
                    canvas.drawRoundRect(pillRect, 99f * d, 99f * d, qtePillStrokePaint)
                    labelPaint.color = when {
                        isDanger -> Color.parseColor("#FDA4AF")
                        isSuccess -> Color.parseColor("#4ADE80")
                        isCyanInfo -> Color.parseColor("#67E8F9")
                        else -> Color.parseColor("#FCD34D")
                    }
                    canvas.drawText(standbyMsg, cx, badgeCenterY, labelPaint)
                }
            }

            // God-of-War style shrinking QTE ring when enemy locks OR in active unlocked setup/fallback
            if (!isUnlocked) {
                val qteShrink = 1f - animPhase
                val qteR = ringRadius * (1.02f + 0.58f * qteShrink)
                val qteAlpha = ((1f - abs(animPhase - 0.5f) * 1.4f).coerceIn(0.2f, 1f) * if (isEnemyLocked) 245 else 135).roundToInt()
                val qteColor = when {
                    isEnemyLocked && isMeleeEquipped -> Color.parseColor("#FBBF24")
                    isEnemyLocked -> Color.parseColor("#24E38B")
                    else -> accentColor
                }
                qteRingPaint.color = Color.argb(qteAlpha, Color.red(qteColor), Color.green(qteColor), Color.blue(qteColor))
                qteRingPaint.strokeWidth = if (isEnemyLocked) 2.6f * d else 1.5f * d
                canvas.drawCircle(cx, baseCy, qteR, qteRingPaint)
            }

            // If enemy locks while holding Fist/Melee, show urgent Swap warning instead of firearm drag
            if (isEnemyLocked && isMeleeEquipped) {
                val mTag = visionState.estimatedMeters?.let { "~${it}m " } ?: ""
                val msg = "✊ $mTag${visionState.qtePrompt}"
                labelPaint.textSize = 9.6f * d
                val textW = labelPaint.measureText(msg)
                val badgeCenterY = (baseCy - ringRadius - 14f * d).coerceAtLeast(16f * d)
                val padX = 8f * d
                val padY = 4.5f * d
                pillRect.set(
                    (cx - textW / 2f - padX).coerceAtLeast(2f * d),
                    badgeCenterY - 9f * d - padY,
                    (cx + textW / 2f + padX).coerceAtMost(width - 2f * d),
                    badgeCenterY + 3f * d + padY
                )
                qtePillBgPaint.color = Color.argb(235, 36, 18, 6)
                qtePillStrokePaint.color = Color.parseColor("#FBBF24")
                qtePillStrokePaint.strokeWidth = 1.6f * d
                canvas.drawRoundRect(pillRect, 99f * d, 99f * d, qtePillBgPaint)
                canvas.drawRoundRect(pillRect, 99f * d, 99f * d, qtePillStrokePaint)
                labelPaint.color = Color.parseColor("#FDE047")
                canvas.drawText(msg, cx, badgeCenterY, labelPaint)
                return
            }

            // Active span & height
            val activeSpan = when (activeRange) {
                FfEngagementRange.CLOSE_10M -> closePx
                FfEngagementRange.MID_35M -> midPx
                FfEngagementRange.LONG_80M -> longPx
            }.coerceAtLeast(24f * d)
            val span = activeSpan.coerceAtLeast(20f * d)

            val centerRad = Math.toRadians(wristTiltBiasDeg.toDouble())
            val centerTipX = cx + (span * sin(centerRad)).toFloat()
            val centerTipY = (baseCy - (span * cos(centerRad)).toFloat()).coerceAtLeast(24f * d)

            val activeAbsLead = abs(leadDeg).takeIf { it > 1f } ?: tiltDeg
            val leftAngle = (-activeAbsLead + wristTiltBiasDeg).toDouble()
            val rightAngle = (activeAbsLead + wristTiltBiasDeg).toDouble()
            val leftTipX = (cx + (span * sin(Math.toRadians(leftAngle))).toFloat()).coerceIn(10f * d, width - 10f * d)
            val leftTipY = (baseCy - (span * cos(Math.toRadians(leftAngle))).toFloat()).coerceAtLeast(24f * d)
            val rightTipX = (cx + (span * sin(Math.toRadians(rightAngle))).toFloat()).coerceIn(10f * d, width - 10f * d)
            val rightTipY = (baseCy - (span * cos(Math.toRadians(rightAngle))).toFloat()).coerceAtLeast(24f * d)

            drawStopZoneArc(
                canvas, cx, baseCy - longPx, 24f * d,
                isPrimary = activeRange == FfEngagementRange.LONG_80M,
                color = Color.parseColor("#FFD166"),
                label = "80m ${longMm.roundToInt()}mm",
                d = d,
                alphaScale = standbyAlphaScale
            )
            drawStopZoneArc(
                canvas, cx, baseCy - midPx, 34f * d,
                isPrimary = activeRange == FfEngagementRange.MID_35M,
                color = Color.parseColor("#24E38B"),
                label = "35m ${midMm.roundToInt()}mm",
                d = d,
                alphaScale = standbyAlphaScale
            )
            drawStopZoneArc(
                canvas, cx, baseCy - closePx, 44f * d,
                isPrimary = activeRange == FfEngagementRange.CLOSE_10M,
                color = Color.parseColor("#2CE6FF"),
                label = "10m ${closeMm.roundToInt()}mm",
                d = d,
                alphaScale = standbyAlphaScale
            )

            val centerActive = targetMovement == FfTargetMovement.CENTER_STILL
            val leftActive = targetMovement == FfTargetMovement.LEFT_RUN
            val rightActive = targetMovement == FfTargetMovement.RIGHT_RUN
            val jHookGlow = if (isEnemyLocked) Color.parseColor("#24E38B") else Color.parseColor("#FFD166")
            val activeStrokeW = if (isEnemyLocked) 3.8f * d else 3.1f * d
            val activeAlpha = (245f * standbyAlphaScale).roundToInt().coerceIn(85, 255)

            // 1. Center vertical laser
            val cStartX = cx
            val cStartY = baseCy - ringRadius * 0.25f
            rayPaint.color = if (centerActive) {
                val cCol = if (isEnemyLocked) Color.parseColor("#24E38B") else accentColor
                Color.argb(activeAlpha, Color.red(cCol), Color.green(cCol), Color.blue(cCol))
            } else {
                Color.argb(42, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            }
            rayPaint.strokeWidth = if (centerActive) activeStrokeW else 1.1f * d
            rayPaint.pathEffect = if (centerActive) null else DashPathEffect(floatArrayOf(5f * d, 4f * d), 0f)
            canvas.drawLine(cStartX, cStartY, centerTipX, centerTipY, rayPaint)
            rayPaint.pathEffect = null
            if (centerActive) {
                drawArrowHead(canvas, centerTipX, centerTipY, wristTiltBiasDeg, 6.8f * d)
            }

            // 2. Left Rotation J-Hook curve
            val leftStartY = if (leftActive) baseCy + 5f * d else baseCy - ringRadius * 0.35f
            val leftStartX = if (leftActive) cx + 6f * d else cx
            val leftCtrl1X = cx - 10f * d
            val leftCtrl1Y = baseCy + 11f * d
            val leftCtrl2X = if (leftActive) cx - (span * 0.14f) else (cx + leftTipX) * 0.5f
            val leftCtrl2Y = if (leftActive) baseCy - span * 0.25f else baseCy - span * 0.55f
            val leftPath = Path().apply {
                moveTo(leftStartX, leftStartY)
                if (leftActive) {
                    cubicTo(leftCtrl1X, leftCtrl1Y, leftCtrl2X, leftCtrl2Y, leftTipX, leftTipY)
                } else {
                    quadTo(leftCtrl2X, leftCtrl2Y, leftTipX, leftTipY)
                }
            }
            rayPaint.color = if (leftActive) {
                Color.argb(activeAlpha, Color.red(jHookGlow), Color.green(jHookGlow), Color.blue(jHookGlow))
            } else {
                Color.argb(42, 255, 209, 102)
            }
            rayPaint.strokeWidth = if (leftActive) activeStrokeW else 1.1f * d
            rayPaint.pathEffect = if (leftActive) null else DashPathEffect(floatArrayOf(5f * d, 4f * d), 0f)
            canvas.drawPath(leftPath, rayPaint)
            rayPaint.pathEffect = null
            if (leftActive) {
                canvas.drawCircle(leftStartX, leftStartY, 3.2f * d, hookDotPaint)
                drawArrowHead(canvas, leftTipX, leftTipY, leftAngle.toFloat(), 7.0f * d)
            }

            // 3. Right Rotation J-Hook curve
            val rightStartY = if (rightActive) baseCy + 5f * d else baseCy - ringRadius * 0.35f
            val rightStartX = if (rightActive) cx - 6f * d else cx
            val rightCtrl1X = cx + 10f * d
            val rightCtrl1Y = baseCy + 11f * d
            val rightCtrl2X = if (rightActive) cx + (span * 0.14f) else (cx + rightTipX) * 0.5f
            val rightCtrl2Y = if (rightActive) baseCy - span * 0.25f else baseCy - span * 0.55f
            val rightPath = Path().apply {
                moveTo(rightStartX, rightStartY)
                if (rightActive) {
                    cubicTo(rightCtrl1X, rightCtrl1Y, rightCtrl2X, rightCtrl2Y, rightTipX, rightTipY)
                } else {
                    quadTo(rightCtrl2X, rightCtrl2Y, rightTipX, rightTipY)
                }
            }
            rayPaint.color = if (rightActive) {
                Color.argb(activeAlpha, Color.red(jHookGlow), Color.green(jHookGlow), Color.blue(jHookGlow))
            } else {
                Color.argb(42, 255, 209, 102)
            }
            rayPaint.strokeWidth = if (rightActive) activeStrokeW else 1.1f * d
            rayPaint.pathEffect = if (rightActive) null else DashPathEffect(floatArrayOf(5f * d, 4f * d), 0f)
            canvas.drawPath(rightPath, rayPaint)
            rayPaint.pathEffect = null
            if (rightActive) {
                canvas.drawCircle(rightStartX, rightStartY, 3.2f * d, hookDotPaint)
                drawArrowHead(canvas, rightTipX, rightTipY, rightAngle.toFloat(), 7.0f * d)
            }

            // 4. Live Animated Free-Fire Tutorial Swipe Comet + Motion Trail + Head-Lock Ripple
            if (!isUnlocked) {
                val travelT = (animPhase / 0.65f).coerceIn(0f, 1f)
                val orbColor = when {
                    isEnemyLocked -> Color.parseColor("#24E38B")
                    centerActive -> accentColor
                    else -> jHookGlow
                }
                for (step in 4 downTo 0) {
                    val sampleT = (travelT - step * 0.08f).coerceIn(0f, 1f)
                    val (px, py) = when {
                        leftActive -> evalCubic(
                            sampleT,
                            leftStartX, leftStartY,
                            leftCtrl1X, leftCtrl1Y,
                            leftCtrl2X, leftCtrl2Y,
                            leftTipX, leftTipY
                        )
                        rightActive -> evalCubic(
                            sampleT,
                            rightStartX, rightStartY,
                            rightCtrl1X, rightCtrl1Y,
                            rightCtrl2X, rightCtrl2Y,
                            rightTipX, rightTipY
                        )
                        else -> (cStartX + (centerTipX - cStartX) * sampleT) to (cStartY + (centerTipY - cStartY) * sampleT)
                    }
                    val fade = ((5 - step) / 5f)
                    val radius = (3.0f + fade * if (isEnemyLocked) 4.6f else 3.2f) * d
                    orbGlowPaint.color = Color.argb(
                        (fade * if (isEnemyLocked) 235 else 185).roundToInt(),
                        Color.red(orbColor),
                        Color.green(orbColor),
                        Color.blue(orbColor)
                    )
                    canvas.drawCircle(px, py, radius, orbGlowPaint)
                    if (step == 0) {
                        orbCorePaint.alpha = if (isEnemyLocked) 255 else 225
                        canvas.drawCircle(px, py, 2.5f * d, orbCorePaint)
                    }
                }

                // Target-stop pulse ripple at tip during final 35% of cycle
                if (animPhase > 0.65f) {
                    val rippleP = ((animPhase - 0.65f) / 0.35f).coerceIn(0f, 1f)
                    val (tipX, tipY) = when {
                        leftActive -> leftTipX to leftTipY
                        rightActive -> rightTipX to rightTipY
                        else -> centerTipX to centerTipY
                    }
                    qteRingPaint.color = Color.argb(
                        ((1f - rippleP) * 235).roundToInt(),
                        Color.red(orbColor),
                        Color.green(orbColor),
                        Color.blue(orbColor)
                    )
                    qteRingPaint.strokeWidth = 2.0f * d
                    canvas.drawCircle(tipX, tipY, (4f + rippleP * 14f) * d, qteRingPaint)
                }
            }

            // 5. Top live QTE / Ballistics badge
            val topMsg = when {
                isUnlocked -> "DRAG RING ONTO FIRE BTN"
                isEnemyLocked -> {
                    val mTag = visionState.estimatedMeters?.let { "~${it}m " } ?: ""
                    val adsTag = if (visionState.isScopedIn) "🎯ADS " else ""
                    "⚡ $adsTag$mTag${visionState.qtePrompt}"
                }
                else -> {
                    val cue = when (targetMovement) {
                        FfTargetMovement.LEFT_RUN -> "↙→↖ ${abs(leadDeg).roundToInt()}°"
                        FfTargetMovement.RIGHT_RUN -> "↘→↗ ${abs(leadDeg).roundToInt()}°"
                        FfTargetMovement.CENTER_STILL -> "↑"
                    }
                    val compSuffix = if (compBonusPct >= 2) " +${compBonusPct}%" else ""
                    val tuneSuffix = when {
                        matchTuningLevel > 0 -> " T+$matchTuningLevel"
                        matchTuningLevel < 0 -> " T$matchTuningLevel"
                        else -> ""
                    }
                    "$playStyleShortTag $cue • ${activeSpeedMmPerSec.roundToInt()}mm/s$compSuffix$tuneSuffix"
                }
            }
            labelPaint.textSize = if (isEnemyLocked) 9.6f * d else 8.6f * d
            val textW = labelPaint.measureText(topMsg)
            val badgeCenterY = when {
                isUnlocked -> (baseCy - closePx - 8f * d).coerceAtLeast(32f * d)
                urgentCueDrawn -> minOf(baseCy - closePx - 10f * d, baseCy - ringRadius - 32f * d).coerceAtLeast(16f * d)
                else -> (baseCy - closePx - 10f * d).coerceAtLeast(16f * d)
            }

            val padX = 7f * d
            val padY = 4f * d
            pillRect.set(
                (cx - textW / 2f - padX).coerceAtLeast(2f * d),
                badgeCenterY - 9f * d - padY,
                (cx + textW / 2f + padX).coerceAtMost(width - 2f * d),
                badgeCenterY + 3f * d + padY
            )
            val borderCol = when {
                isUnlocked -> Color.parseColor("#24E38B")
                isEnemyLocked -> Color.parseColor("#24E38B")
                targetMovement != FfTargetMovement.CENTER_STILL -> jHookGlow
                else -> accentColor
            }
            qtePillBgPaint.color = if (isEnemyLocked) {
                Color.argb(230, 8, 28, 20)
            } else {
                Color.argb(190, 8, 12, 23)
            }
            qtePillStrokePaint.color = borderCol
            qtePillStrokePaint.strokeWidth = if (isEnemyLocked) 1.5f * d else 0.9f * d
            canvas.drawRoundRect(pillRect, 99f * d, 99f * d, qtePillBgPaint)
            canvas.drawRoundRect(pillRect, 99f * d, 99f * d, qtePillStrokePaint)

            labelPaint.color = when {
                isUnlocked -> Color.parseColor("#24E38B")
                isEnemyLocked -> Color.parseColor("#4ADE80")
                targetMovement != FfTargetMovement.CENTER_STILL -> jHookGlow
                else -> Color.argb(235, 226, 232, 240)
            }
            canvas.drawText(topMsg, cx, badgeCenterY, labelPaint)
        }

        private fun evalCubic(
            t: Float,
            x0: Float, y0: Float,
            x1: Float, y1: Float,
            x2: Float, y2: Float,
            x3: Float, y3: Float
        ): Pair<Float, Float> {
            val u = 1f - t
            val tt = t * t
            val uu = u * u
            val uuu = uu * u
            val ttt = tt * t
            val x = uuu * x0 + 3f * uu * t * x1 + 3f * u * tt * x2 + ttt * x3
            val y = uuu * y0 + 3f * uu * t * y1 + 3f * u * tt * y2 + ttt * y3
            return x to y
        }

        private fun drawStopZoneArc(
            canvas: Canvas,
            cx: Float,
            y: Float,
            halfWidth: Float,
            isPrimary: Boolean,
            color: Int,
            label: String,
            d: Float,
            alphaScale: Float = 1f
        ) {
            val safeY = y.coerceAtLeast(22f * d)
            val baseAlpha = if (isPrimary) 235 else 85
            arcPaint.color = Color.argb(
                (baseAlpha * alphaScale).roundToInt().coerceIn(20, 255),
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
                labelPaint.color = Color.argb(
                    (240 * alphaScale).roundToInt().coerceIn(40, 255),
                    Color.red(color),
                    Color.green(color),
                    Color.blue(color)
                )
                canvas.drawText(label, cx, (safeY - 4f * d).coerceAtLeast(12f * d), labelPaint)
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

    companion object {
        fun shouldShowCombatOverlays(
            matchOnlyHud: Boolean,
            isLandscape: Boolean,
            visionActive: Boolean,
            visionInMatch: Boolean,
            freeFireDetected: Boolean,
            sessionActive: Boolean,
            previewActive: Boolean = false
        ): Boolean {
            if (!matchOnlyHud || previewActive) return true
            if (!isLandscape) return false
            return visionActive || visionInMatch || freeFireDetected || sessionActive
        }
    }
}
