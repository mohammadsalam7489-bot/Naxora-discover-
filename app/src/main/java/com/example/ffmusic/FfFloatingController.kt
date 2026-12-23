package com.example.ffmusic

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import coil.imageLoader
import coil.request.ImageRequest
import com.example.MainActivity
import com.example.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lightweight native-View [WindowManager] floating gaming music controller.
 * Uses minimal RAM/CPU over Free Fire (no Compose runtime attached to overlay window).
 * Supports dragging, neon customization, expand/collapse, playback controls,
 * independent music volume slider + Vol-/Vol+ buttons, hide icon, and open settings.
 */
class FfFloatingController(
    private val context: Context,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onTogglePlayPause()
        fun onPrevious()
        fun onNext()
        fun onVolumeChanged(volume: Float)
        fun onStepVolume(delta: Float)
        fun onHideRequested()
        fun onPositionSaved(xFraction: Float, yFraction: Float)
        fun onExpandedChanged(expanded: Boolean)
        fun onSearchOnline(query: String)
        fun onPlayOnlineCandidate(candidate: FfOnlineCandidate, saveToDb: Boolean)
        fun onToggleCrosshair()
        fun onToggleTelemetryHud()
        fun onToggleDragArc()
        fun onToggleDragArcLock()
        fun onToggleLiveVision()
        fun onToggleFootstepFocus()
        fun onCycleEngagementRange()
        fun onCyclePlayStyle()
        fun onSelectTargetMovement(movement: FfTargetMovement)
        fun onAdjustMatchTuning(deltaStep: Int)
        fun onResetMatchTuning()
        fun onToggleCooldownHud()
        fun onDragArcPositionSaved(xFraction: Float, yFraction: Float)
        fun onAutoLocateFireButton()
        fun onToggleCombatCleanMode()
        fun onApplyMatchReportDelta(deltaStep: Int)
        fun onDismissMatchReport()
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootContainer: FrameLayout? = null
    private var bubbleView: FrameLayout? = null
    private var bubbleIcon: ImageView? = null
    private var panelView: LinearLayout? = null
    private var artworkView: ImageView? = null
    private var titleText: TextView? = null
    private var artistText: TextView? = null
    private var statusChip: TextView? = null
    private var timeText: TextView? = null
    private var progressBar: ProgressBar? = null
    private var playPauseBtn: TextView? = null
    private var volumeSeekBar: SeekBar? = null
    private var volumePercentText: TextView? = null
    private var searchBtn: TextView? = null
    private var searchSection: LinearLayout? = null
    private var searchInput: EditText? = null
    private var searchStatusText: TextView? = null
    private var searchScrollView: ScrollView? = null
    private var searchResultsContainer: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var currentPrefs: FfPreferencesState = FfPreferencesState()
    private var currentSnapshot: FfPlaybackSnapshot = FfPlaybackSnapshot()
    private var isExpanded = false
    private var isSearchOpen = false
    private var isGuideOpen = false
    private var isOverlayFocusable = false
    private var isAttached = false
    private var lastLoadedArtUrl: String? = null
    private var isUserDraggingVolume = false
    private var lastScreenW = 0
    private var lastScreenH = 0
    private var lastOverlayAttachError: String? = null
    private var helpBtn: TextView? = null
    private var guideSection: LinearLayout? = null
    private var proHudRow: LinearLayout? = null
    private var dragArcSubRow: LinearLayout? = null
    private var aimToggleBtn: TextView? = null
    private var hudToggleBtn: TextView? = null
    private var arcToggleBtn: TextView? = null
    private var arcLockBtn: TextView? = null
    private var gunCycleBtn: TextView? = null
    private var rangeCycleBtn: TextView? = null
    private var dirCycleBtn: TextView? = null
    private var matchTunerRow: LinearLayout? = null
    private var tuneAdjustRow: LinearLayout? = null
    private var liveVisionBtn: TextView? = null
    private var chestFixBtn: TextView? = null
    private var overFixBtn: TextView? = null
    private var tuneStatusBtn: TextView? = null
    private var snapFireBtn: TextView? = null
    private var cleanModeBtn: TextView? = null
    private var timerToggleBtn: TextView? = null
    private var clutchToggleBtn: TextView? = null

    private val proHudOverlays by lazy {
        FfProHudOverlays(
            context = context,
            onDragArcPositionSaved = { xFraction, yFraction ->
                callbacks.onDragArcPositionSaved(xFraction, yFraction)
            },
            onTargetMovementSelected = { movement ->
                callbacks.onSelectTargetMovement(movement)
            },
            onLockDragArc = {
                callbacks.onToggleDragArcLock()
            },
            onApplyMatchReportDelta = { delta ->
                callbacks.onApplyMatchReportDelta(delta)
            },
            onDismissMatchReport = {
                callbacks.onDismissMatchReport()
            }
        )
    }

    fun showOrUpdate(prefs: FfPreferencesState, snapshot: FfPlaybackSnapshot) {
        currentPrefs = prefs
        currentSnapshot = snapshot

        val previewActive = snapshot.previewHudUntilMs > System.currentTimeMillis()
        proHudOverlays.showOrUpdate(prefs, previewActive = previewActive)

        if (prefs.isIconHidden || !FfPermissionHelper.hasOverlayPermission(context)) {
            hideBubbleAndPanelOnly()
            return
        }
        val containerDetached = rootContainer == null || rootContainer?.parent == null
        if (!isAttached || containerDetached) {
            if (isAttached) hideBubbleAndPanelOnly()
            attachOverlay(prefs)
        }
        val (liveW, liveH) = readFullscreenBounds()
        if (liveW != lastScreenW || liveH != lastScreenH) {
            lastScreenW = liveW
            lastScreenH = liveH
            repositionFromSavedFractions(prefs)
        }
        applyStyling(prefs)
        renderSnapshot(snapshot)
    }

    fun getOverlayError(): String? = lastOverlayAttachError ?: proHudOverlays.lastAttachError

    fun markManualHudPreview(durationMs: Long = 4_000L) {
        proHudOverlays.triggerManualHudPreview(durationMs)
    }

    fun collapseForCleanScan() {
        if (isExpanded) {
            toggleExpanded(false)
        }
    }

    fun hide() {
        proHudOverlays.hideAll()
        hideBubbleAndPanelOnly()
    }

    private fun hideBubbleAndPanelOnly() {
        if (!isAttached) return
        setFocusableForSearch(false)
        isSearchOpen = false
        isGuideOpen = false
        runCatching {
            rootContainer?.let { windowManager.removeView(it) }
        }
        rootContainer = null
        isAttached = false
        lastLoadedArtUrl = null
    }

    fun showSearchResults(
        query: String,
        results: List<FfOnlineCandidate>,
        isLoading: Boolean,
        errorMsg: String?
    ) {
        val status = searchStatusText ?: return
        val container = searchResultsContainer ?: return
        val scroll = searchScrollView ?: return

        container.removeAllViews()
        when {
            isLoading -> {
                status.visibility = View.VISIBLE
                status.setTextColor(Color.parseColor("#38BDF8"))
                status.text = "Searching \"$query\" online…"
                scroll.visibility = View.GONE
            }
            !errorMsg.isNullOrBlank() -> {
                status.visibility = View.VISIBLE
                status.setTextColor(Color.parseColor("#F87171"))
                status.text = errorMsg
                scroll.visibility = View.GONE
            }
            results.isEmpty() -> {
                status.visibility = View.VISIBLE
                status.setTextColor(Color.parseColor("#A8B3CE"))
                status.text = "No online phonks found for \"$query\"."
                scroll.visibility = View.GONE
            }
            else -> {
                val display = results.take(8)
                status.visibility = View.VISIBLE
                status.setTextColor(Color.parseColor("#4ADE80"))
                status.text = "${display.size} online hits — tap Play or + Save"
                scroll.visibility = View.VISIBLE
                val accent = currentPrefs.iconAccent.colorHex.toInt()
                display.forEach { cand ->
                    container.addView(buildSearchResultRow(cand, accent))
                }
                val rowH = dp(42)
                val targetH = (display.size * rowH).coerceAtMost(dp(135))
                scroll.layoutParams = (scroll.layoutParams as? LinearLayout.LayoutParams)?.apply {
                    height = targetH
                } ?: LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, targetH)
            }
        }
        clampWithinScreen()
    }

    fun isVisible(): Boolean = isAttached

    @SuppressLint("ClickableViewAccessibility")
    private fun attachOverlay(prefs: FfPreferencesState) {
        val (screenW, screenH) = readFullscreenBounds()
        lastScreenW = screenW
        lastScreenH = screenH
        val iconPx = dp(prefs.iconSize.sizeDp)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            x = (prefs.iconPosXFraction * (screenW - iconPx)).roundToInt().coerceIn(0, (screenW - iconPx).coerceAtLeast(0))
            y = (prefs.iconPosYFraction * (screenH - iconPx)).roundToInt().coerceIn(dp(24), (screenH - iconPx - dp(24)).coerceAtLeast(dp(24)))
        }
        layoutParams = params

        val container = FrameLayout(context)
        val bubble = buildCollapsedBubble(prefs, params, screenW, screenH)
        val panel = buildExpandedPanel(prefs, params, screenW, screenH)
        panel.visibility = if (isExpanded) View.VISIBLE else View.GONE
        bubble.visibility = if (isExpanded) View.GONE else View.VISIBLE

        container.addView(bubble)
        container.addView(panel)

        bubbleView = bubble
        panelView = panel
        rootContainer = container

        val added = try {
            windowManager.addView(container, params)
            val attached = container.parent != null
            if (attached) {
                lastOverlayAttachError = null
            } else {
                lastOverlayAttachError = "Floating window detached by system"
            }
            attached
        } catch (e: Exception) {
            val detail = "${e.javaClass.simpleName}: ${e.message ?: "Overlay blocked by system"}"
            android.util.Log.e("FfFloatingController", "Failed to add floating bubble overlay: $detail", e)
            lastOverlayAttachError = detail
            false
        }
        isAttached = added
        val combinedError = getOverlayError()
        FfMusicRuntimeBus.update {
            it.copy(
                hasOverlayPermission = FfPermissionHelper.hasOverlayPermission(context),
                overlayAttachError = combinedError
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildCollapsedBubble(
        prefs: FfPreferencesState,
        params: WindowManager.LayoutParams,
        screenW: Int,
        screenH: Int
    ): FrameLayout {
        val sizePx = dp(prefs.iconSize.sizeDp)
        val bubble = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(sizePx, sizePx)
            elevation = dp(10).toFloat()
            alpha = prefs.iconOpacity
            contentDescription = "Naxora FF Music Floating Controller"
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.noxora_icon_art)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#070B14"))
            }
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ).apply {
                val inset = dp(3)
                setMargins(inset, inset, inset, inset)
            }
        }
        bubble.addView(icon)
        bubbleIcon = icon

        attachDragAndTapListener(bubble, params, screenW, screenH) {
            toggleExpanded(true)
        }
        return bubble
    }

    private fun buildExpandedPanel(
        prefs: FfPreferencesState,
        params: WindowManager.LayoutParams,
        screenW: Int,
        screenH: Int
    ): LinearLayout {
        val panelW = dp(268).coerceAtMost((screenW * 0.84f).roundToInt())
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(panelW, FrameLayout.LayoutParams.WRAP_CONTENT)
            setPadding(dp(11), dp(8), dp(11), dp(8))
            elevation = dp(14).toFloat()
        }

        // Top drag header: badge + customize + hide + collapse
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chip = TextView(context).apply {
            text = "FF MUSIC"
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }
        statusChip = chip
        headerRow.addView(chip)

        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }
        headerRow.addView(spacer)

        val hBtn = makeTinyHeaderButton("?", "How to use in Free Fire") {
            toggleGuideDrawer(!isGuideOpen)
        }.apply {
            minWidth = dp(24)
            setPadding(dp(5), dp(3), dp(5), dp(3))
            (layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(3)
        }
        helpBtn = hBtn
        val sBtn = makeTinyHeaderButton("🔍", "Search Online Phonk") {
            toggleSearchDrawer(!isSearchOpen)
        }.apply {
            minWidth = dp(26)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            (layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(3)
        }
        searchBtn = sBtn
        val customizeBtn = makeTinyHeaderButton("⚙", "Customize Floating Icon") {
            setFocusableForSearch(false)
            openFfSettings()
        }.apply {
            minWidth = dp(26)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            (layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(3)
        }
        val hideBtn = makeTinyHeaderButton("Hide", "Hide Floating Icon") {
            callbacks.onHideRequested()
        }.apply {
            setPadding(dp(6), dp(3), dp(6), dp(3))
            (layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(3)
        }
        val collapseBtn = makeTinyHeaderButton("−", "Collapse Player") {
            toggleExpanded(false)
        }.apply {
            minWidth = dp(26)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            (layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(3)
        }
        headerRow.addView(hBtn)
        headerRow.addView(sBtn)
        headerRow.addView(customizeBtn)
        headerRow.addView(hideBtn)
        headerRow.addView(collapseBtn)
        card.addView(headerRow)

        attachDragAndTapListener(headerRow, params, screenW, screenH, onTap = null)

        // Collapsible quick step-by-step Free Fire guide inside floating controller
        val gSection = buildGuideSection()
        gSection.visibility = if (isGuideOpen) View.VISIBLE else View.GONE
        guideSection = gSection
        card.addView(gSection)

        // Collapsible inline online phonk search section
        val sSection = buildSearchSection()
        sSection.visibility = if (isSearchOpen) View.VISIBLE else View.GONE
        searchSection = sSection
        card.addView(sSection)

        // Track info row
        val infoRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(4))
        }
        val art = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                marginEnd = dp(9)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.noxora_icon_art)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#182236"))
            }
            clipToOutline = true
        }
        artworkView = art
        infoRow.addView(art)

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tView = TextView(context).apply {
            text = "FF Gaming Playlist"
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val aView = TextView(context).apply {
            text = "Tap play or link audio"
            setTextColor(Color.parseColor("#A8B3CE"))
            textSize = 10f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleText = tView
        artistText = aView
        textCol.addView(tView)
        textCol.addView(aView)
        infoRow.addView(textCol)
        card.addView(infoRow)

        // Progress bar + timestamps
        val pBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(4)
            )
        }
        progressBar = pBar
        card.addView(pBar)

        val tm = TextView(context).apply {
            text = "0:00 / 0:00"
            setTextColor(Color.parseColor("#7D8AA8"))
            textSize = 9.5f
            gravity = Gravity.END
            setPadding(0, dp(2), 0, dp(3))
        }
        timeText = tm
        card.addView(tm)

        // Transport row
        val transport = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(1), 0, dp(4))
        }
        val prevBtn = makeControlButton("⏮", "Previous Song", dp(36), Color.parseColor("#162038"), Color.WHITE) {
            callbacks.onPrevious()
        }
        val playBtn = makeControlButton("▶", "Play or Pause", dp(42), Color.parseColor(hexStr(prefs.iconAccent.colorHex)), Color.BLACK) {
            callbacks.onTogglePlayPause()
        }
        playPauseBtn = playBtn
        val nextBtn = makeControlButton("⏭", "Next Song", dp(36), Color.parseColor("#162038"), Color.WHITE) {
            callbacks.onNext()
        }
        transport.addView(prevBtn)
        transport.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(12), 1) })
        transport.addView(playBtn)
        transport.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(12), 1) })
        transport.addView(nextBtn)
        card.addView(transport)

        // Independent Music Volume Row (Vol-, SeekBar, Vol+)
        val volRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val volDown = makeTinyHeaderButton("−", "Volume Down") {
            callbacks.onStepVolume(-0.10f)
        }
        val seek = SeekBar(context).apply {
            max = 100
            progress = (prefs.musicVolume * 100).roundToInt()
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val v = (progress / 100f).coerceIn(0f, 1f)
                        volumePercentText?.text = "${progress}%"
                        callbacks.onVolumeChanged(v)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {
                    isUserDraggingVolume = true
                }
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    isUserDraggingVolume = false
                }
            })
        }
        volumeSeekBar = seek
        val volUp = makeTinyHeaderButton("+", "Volume Up") {
            callbacks.onStepVolume(+0.10f)
        }
        val volPct = TextView(context).apply {
            text = "${(prefs.musicVolume * 100).roundToInt()}%"
            setTextColor(Color.parseColor("#A8B3CE"))
            textSize = 9.5f
            setPadding(dp(4), 0, 0, 0)
        }
        volumePercentText = volPct

        volRow.addView(volDown)
        volRow.addView(seek)
        volRow.addView(volUp)
        volRow.addView(volPct)
        card.addView(volRow)

        // Pro Gaming HUD quick-toggle bar (Aim, FPS/Ping, Drag-Arc, Skill Timer, Clutch Duck)
        val hudRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(1))
        }
        val aimBtn = makeHudChipButton("⌖ Aim", "Toggle Crosshair") { callbacks.onToggleCrosshair() }
        val hudBtn = makeHudChipButton("⚡HUD", "Toggle FPS Ping HUD") { callbacks.onToggleTelemetryHud() }
        val arcBtn = makeHudChipButton("↗ Arc", "Toggle Drag-Arc Guide") { callbacks.onToggleDragArc() }
        val timerBtn = makeHudChipButton("⏱ 45s", "Toggle Skill Timer") { callbacks.onToggleCooldownHud() }
        val clutchBtn = makeHudChipButton("👣", "Footstep Focus Mode") { callbacks.onToggleFootstepFocus() }

        aimToggleBtn = aimBtn
        hudToggleBtn = hudBtn
        arcToggleBtn = arcBtn
        timerToggleBtn = timerBtn
        clutchToggleBtn = clutchBtn
        proHudRow = hudRow

        hudRow.addView(aimBtn)
        hudRow.addView(hudBtn)
        hudRow.addView(arcBtn)
        hudRow.addView(timerBtn)
        hudRow.addView(clutchBtn)
        card.addView(hudRow)

        // Sub-row shown when Drag-Arc Guide is active: Gun + Range + Direction (↖/↑/↗) + Move/Lock
        val subRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(1))
            visibility = if (prefs.dragArcGuideEnabled) View.VISIBLE else View.GONE
        }
        val gunBtn = makeHudChipButton(prefs.selectedPlayStyle.shortHudTag, "Switch Gun Speed Preset") {
            callbacks.onCyclePlayStyle()
        }
        val rangeBtn = makeHudChipButton(prefs.activeRange.shortLabel, "Switch Engagement Range") {
            callbacks.onCycleEngagementRange()
        }
        val dirBtn = makeHudChipButton("↑ Mid", "Switch Enemy Direction") {
            callbacks.onSelectTargetMovement(currentPrefs.targetMovement.next())
        }
        val lockBtn = makeHudChipButton("✥ Move", "Move or Lock Drag Guide") { callbacks.onToggleDragArcLock() }
        gunCycleBtn = gunBtn
        rangeCycleBtn = rangeBtn
        dirCycleBtn = dirBtn
        arcLockBtn = lockBtn
        dragArcSubRow = subRow
        subRow.addView(gunBtn)
        subRow.addView(rangeBtn)
        subRow.addView(dirBtn)
        subRow.addView(lockBtn)
        card.addView(subRow)

        // Row A: Live Vision, Auto-Find Fire Btn, Clean Combat Mode (always accessible)
        val tunerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(1))
        }
        val visionBtn = makeHudChipButton("👁 Live", "Toggle Live Enemy Aim Vision") {
            callbacks.onToggleLiveVision()
        }
        val snapBtn = makeHudChipButton("🎯 Snap Fire", "Auto-Find Fire Button on Screen") {
            callbacks.onAutoLocateFireButton()
        }
        val cleanBtn = makeHudChipButton("✨ Clean", "Fade extra HUD pills during fights") {
            callbacks.onToggleCombatCleanMode()
        }
        liveVisionBtn = visionBtn
        snapFireBtn = snapBtn
        cleanModeBtn = cleanBtn
        matchTunerRow = tunerRow
        tunerRow.addView(visionBtn)
        tunerRow.addView(snapBtn)
        tunerRow.addView(cleanBtn)
        card.addView(tunerRow)

        // Row B: Match Shot-Outcome Auto-Tuner (shown when Drag-Arc Guide is enabled)
        val adjustRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(1))
            visibility = if (prefs.dragArcGuideEnabled) View.VISIBLE else View.GONE
        }
        val cFixBtn = makeHudChipButton("Chest +", "Boost Sensitivity and Drag Arc if shots hit chest") {
            callbacks.onAdjustMatchTuning(+1)
        }
        val oFixBtn = makeHudChipButton("Over −", "Soften Sensitivity and Drag Arc if shots go above head") {
            callbacks.onAdjustMatchTuning(-1)
        }
        val tStatBtn = makeHudChipButton("↺ 0", "Reset Match Sensitivity Tuning") {
            callbacks.onResetMatchTuning()
        }
        chestFixBtn = cFixBtn
        overFixBtn = oFixBtn
        tuneStatusBtn = tStatBtn
        tuneAdjustRow = adjustRow
        adjustRow.addView(cFixBtn)
        adjustRow.addView(oFixBtn)
        adjustRow.addView(tStatBtn)
        card.addView(adjustRow)

        return card
    }

    private fun toggleExpanded(expand: Boolean) {
        isExpanded = expand
        if (!expand) {
            isSearchOpen = false
            isGuideOpen = false
            searchSection?.visibility = View.GONE
            guideSection?.visibility = View.GONE
            setFocusableForSearch(false)
        }
        bubbleView?.visibility = if (expand) View.GONE else View.VISIBLE
        panelView?.visibility = if (expand) View.VISIBLE else View.GONE
        clampWithinScreen()
        callbacks.onExpandedChanged(expand)
    }

    private fun toggleGuideDrawer(open: Boolean) {
        isGuideOpen = open
        guideSection?.visibility = if (open) View.VISIBLE else View.GONE
        if (open && isSearchOpen) {
            isSearchOpen = false
            searchSection?.visibility = View.GONE
            setFocusableForSearch(false)
        }
        clampWithinScreen()
    }

    private fun toggleSearchDrawer(open: Boolean) {
        isSearchOpen = open
        searchSection?.visibility = if (open) View.VISIBLE else View.GONE
        if (open && isGuideOpen) {
            isGuideOpen = false
            guideSection?.visibility = View.GONE
        }
        if (open) {
            searchInput?.let { input ->
                setFocusableForSearch(true)
                input.post {
                    if (isSearchOpen && isAttached) {
                        input.requestFocus()
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            }
        } else {
            setFocusableForSearch(false)
        }
        clampWithinScreen()
    }

    private fun submitOverlaySearch() {
        val query = searchInput?.text?.toString()?.trim().orEmpty()
        setFocusableForSearch(false)
        if (query.length < 2) {
            searchStatusText?.apply {
                visibility = View.VISIBLE
                setTextColor(Color.parseColor("#FBBF24"))
                text = "Type at least 2 letters to search."
            }
            return
        }
        callbacks.onSearchOnline(query)
    }

    private fun setFocusableForSearch(focusable: Boolean) {
        val params = layoutParams ?: return
        val root = rootContainer ?: return
        val input = searchInput
        if (!focusable) {
            input?.clearFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            input?.windowToken?.let { imm?.hideSoftInputFromWindow(it, 0) }
        }
        if (isOverlayFocusable == focusable) return
        isOverlayFocusable = focusable
        if (focusable) {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        } else {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun buildGuideSection(): LinearLayout {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#10192D"))
                setStroke(dp(1), Color.parseColor("#2A426E"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
            setOnClickListener { toggleGuideDrawer(false) }
        }
        val title = TextView(context).apply {
            text = "FF IN-GAME SETUP GUIDE (Tap to close)"
            setTextColor(Color.parseColor("#2CE6FF"))
            textSize = 9.5f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, dp(3))
        }
        val steps = TextView(context).apply {
            text = "1. Tap ↗ Arc → drag ring onto Fire Btn → tap 🔒 TAP TO LOCK\n" +
                "2. Tap 👁 Live for auto red-aim & Left/Right QTE trigger\n" +
                "3. Switch Gun (1-Tap/SMG/AR) & Distance (10m/35m)\n" +
                "4. Chest lock? Chest+ | Over head? Over-"
            setTextColor(Color.parseColor("#DCE6FA"))
            textSize = 9.0f
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        box.addView(title)
        box.addView(steps)
        return box
    }

    private fun buildSearchSection(): LinearLayout {
        val section = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }

        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val edit = EditText(context).apply {
            hint = "Search any phonk…"
            setHintTextColor(Color.parseColor("#6B7A99"))
            setTextColor(Color.WHITE)
            textSize = 11.5f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#11192B"))
                setStroke(dp(1), Color.parseColor("#2A3B5E"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (!isOverlayFocusable) {
                    setFocusableForSearch(true)
                    post {
                        requestFocus()
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    submitOverlaySearch()
                    true
                } else {
                    false
                }
            }
        }
        searchInput = edit

        val goBtn = makeTinyHeaderButton("Go", "Search Online") {
            submitOverlaySearch()
        }
        val closeBtn = makeTinyHeaderButton("×", "Close Search") {
            toggleSearchDrawer(false)
        }
        inputRow.addView(edit)
        inputRow.addView(goBtn)
        inputRow.addView(closeBtn)
        section.addView(inputRow)

        val status = TextView(context).apply {
            text = "Type a phonk name & tap Go"
            setTextColor(Color.parseColor("#A8B3CE"))
            textSize = 9.5f
            setPadding(dp(2), dp(4), dp(2), dp(2))
        }
        searchStatusText = status
        section.addView(status)

        val resultsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        searchResultsContainer = resultsContainer

        val scroll = ScrollView(context).apply {
            visibility = View.GONE
            isVerticalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(120)
            ).apply {
                topMargin = dp(2)
            }
            addView(resultsContainer)
        }
        searchScrollView = scroll
        section.addView(scroll)

        return section
    }

    private fun buildSearchResultRow(cand: FfOnlineCandidate, accentColor: Int): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(4), dp(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(7).toFloat()
                setColor(Color.parseColor("#131C31"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(4)
            }
            setOnClickListener {
                setFocusableForSearch(false)
                callbacks.onPlayOnlineCandidate(cand, saveToDb = false)
            }
        }

        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tView = TextView(context).apply {
            text = cand.title
            setTextColor(Color.WHITE)
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val sub = buildString {
            append(cand.artist.ifBlank { "Online Artist" })
            append(" • ")
            append(cand.sourceLabel)
        }
        val aView = TextView(context).apply {
            text = sub
            setTextColor(Color.parseColor("#8FA0C0"))
            textSize = 9f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        infoCol.addView(tView)
        infoCol.addView(aView)
        row.addView(infoCol)

        val saveBtn = TextView(context).apply {
            text = "+"
            setTextColor(Color.BLACK)
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            contentDescription = "Save and play ${cand.title}"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accentColor)
            }
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                marginStart = dp(6)
            }
            setOnClickListener {
                setFocusableForSearch(false)
                callbacks.onPlayOnlineCandidate(cand, saveToDb = true)
            }
        }
        row.addView(saveBtn)
        return row
    }

    private fun repositionFromSavedFractions(prefs: FfPreferencesState) {
        val params = layoutParams ?: return
        val root = rootContainer ?: return
        val (screenW, screenH) = readFullscreenBounds()
        val iconPx = dp(prefs.iconSize.sizeDp)
        val approxW = if (isExpanded) dp(268).coerceAtMost((screenW * 0.84f).roundToInt()) else iconPx
        val approxH = when {
            !isExpanded -> iconPx
            isSearchOpen -> dp(420).coerceAtMost((screenH * 0.88f).roundToInt())
            isGuideOpen -> (if (prefs.dragArcGuideEnabled) dp(428) else dp(360)).coerceAtMost((screenH * 0.88f).roundToInt())
            prefs.dragArcGuideEnabled -> dp(312).coerceAtMost((screenH - dp(24)).coerceAtLeast(dp(220)))
            else -> dp(246)
        }
        params.x = (prefs.iconPosXFraction * (screenW - iconPx)).roundToInt()
            .coerceIn(0, (screenW - approxW).coerceAtLeast(0))
        params.y = (prefs.iconPosYFraction * (screenH - iconPx)).roundToInt()
            .coerceIn(dp(12), (screenH - approxH - dp(12)).coerceAtLeast(dp(12)))
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun clampWithinScreen() {
        val params = layoutParams ?: return
        val root = rootContainer ?: return
        val (screenW, screenH) = readFullscreenBounds()
        val approxW = if (isExpanded) dp(268).coerceAtMost((screenW * 0.84f).roundToInt()) else dp(currentPrefs.iconSize.sizeDp)
        val approxH = when {
            !isExpanded -> dp(currentPrefs.iconSize.sizeDp)
            isSearchOpen -> dp(420).coerceAtMost((screenH * 0.88f).roundToInt())
            isGuideOpen -> (if (currentPrefs.dragArcGuideEnabled) dp(428) else dp(360)).coerceAtMost((screenH * 0.88f).roundToInt())
            currentPrefs.dragArcGuideEnabled -> dp(312).coerceAtMost((screenH - dp(24)).coerceAtLeast(dp(220)))
            else -> dp(246)
        }
        params.x = params.x.coerceIn(0, (screenW - approxW).coerceAtLeast(0))
        params.y = params.y.coerceIn(dp(12), (screenH - approxH - dp(12)).coerceAtLeast(dp(12)))
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun applyStyling(prefs: FfPreferencesState) {
        val accent = prefs.iconAccent.colorHex.toInt()
        val sizePx = dp(prefs.iconSize.sizeDp)

        val visionNow = FfLiveVisionBus.state.value
        val inFightCleanFade = prefs.combatCleanMode && visionNow.isActive && visionNow.inMatch && visionNow.combatActive && !isExpanded

        bubbleView?.apply {
            layoutParams = (layoutParams as? FrameLayout.LayoutParams)?.apply {
                width = sizePx
                height = sizePx
            }
            alpha = if (inFightCleanFade) 0.25f else prefs.iconOpacity
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E6070B14"))
                setStroke(dp(2), accent)
            }
        }
        bubbleIcon?.clearColorFilter()

        panelView?.apply {
            alpha = prefs.iconOpacity.coerceAtLeast(0.86f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#EE090E1C"))
                setStroke(dp(1), accent)
            }
        }
        statusChip?.apply {
            text = when {
                visionNow.isActive && visionNow.inBuyPhase -> "🛒 BUY"
                visionNow.isActive && visionNow.inMatch && visionNow.weaponClass != FfWeaponClass.UNKNOWN ->
                    "${visionNow.weaponClass.badgeIcon}${visionNow.weaponClass.shortLabel}"
                visionNow.isActive && visionNow.inMatch && visionNow.activeWeaponSlot != FfWeaponSlot.UNKNOWN ->
                    "MATCH • ${visionNow.activeWeaponSlot.shortLabel}"
                visionNow.isActive && visionNow.inMatch -> "FF MATCH"
                visionNow.isActive -> "FF LOBBY"
                else -> "FF MUSIC"
            }
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(99).toFloat()
                setColor(
                    when {
                        visionNow.isActive && visionNow.inBuyPhase -> Color.parseColor("#38BDF8")
                        visionNow.isActive && visionNow.inMatch -> Color.parseColor("#24E38B")
                        visionNow.isActive -> Color.parseColor("#38BDF8")
                        else -> accent
                    }
                )
            }
        }
        playPauseBtn?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
        }
        progressBar?.progressDrawable?.setColorFilter(accent, android.graphics.PorterDuff.Mode.SRC_IN)
        volumeSeekBar?.thumb?.setColorFilter(accent, android.graphics.PorterDuff.Mode.SRC_IN)
        volumeSeekBar?.progressDrawable?.setColorFilter(accent, android.graphics.PorterDuff.Mode.SRC_IN)

        styleHudChip(aimToggleBtn, prefs.crosshairEnabled, prefs.crosshairAccent.colorHex.toInt())
        styleHudChip(hudToggleBtn, prefs.telemetryHudEnabled, accent)
        styleHudChip(arcToggleBtn, prefs.dragArcGuideEnabled, Color.parseColor("#24E38B"))
        timerToggleBtn?.text = "⏱ ${prefs.cooldownPresetSec}s"
        styleHudChip(timerToggleBtn, prefs.cooldownHudEnabled, Color.parseColor("#A77BFF"))
        styleHudChip(clutchToggleBtn, prefs.footstepFocusActive, Color.parseColor("#2CE6FF"))

        dragArcSubRow?.visibility = if (prefs.dragArcGuideEnabled) View.VISIBLE else View.GONE
        helpBtn?.apply {
            setTextColor(if (isGuideOpen) Color.BLACK else Color.parseColor("#E2E8F0"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(if (isGuideOpen) accent else Color.parseColor("#182236"))
            }
        }
        gunCycleBtn?.apply {
            text = prefs.selectedPlayStyle.shortHudTag
            val gColor = when (prefs.selectedPlayStyle) {
                FfPlayStyle.ONE_TAP -> Color.parseColor("#FF7A45")
                FfPlayStyle.SMG_RUSH -> Color.parseColor("#2CE6FF")
                FfPlayStyle.AR_SPRAY -> Color.parseColor("#24E38B")
                FfPlayStyle.SNIPER -> Color.parseColor("#A77BFF")
                FfPlayStyle.ALL_ROUNDER -> Color.parseColor("#FFD166")
            }
            styleHudChip(this, true, gColor)
        }
        rangeCycleBtn?.apply {
            text = prefs.activeRange.shortLabel
            val rColor = when (prefs.activeRange) {
                FfEngagementRange.CLOSE_10M -> Color.parseColor("#2CE6FF")
                FfEngagementRange.MID_35M -> Color.parseColor("#24E38B")
                FfEngagementRange.LONG_80M -> Color.parseColor("#FFD166")
            }
            styleHudChip(this, true, rColor)
        }
        dirCycleBtn?.apply {
            text = when (prefs.targetMovement) {
                FfTargetMovement.LEFT_RUN -> "↖ Left"
                FfTargetMovement.CENTER_STILL -> "↑ Mid"
                FfTargetMovement.RIGHT_RUN -> "↗ Right"
            }
            val dColor = when (prefs.targetMovement) {
                FfTargetMovement.LEFT_RUN -> Color.parseColor("#2CE6FF")
                FfTargetMovement.CENTER_STILL -> Color.parseColor("#A77BFF")
                FfTargetMovement.RIGHT_RUN -> Color.parseColor("#24E38B")
            }
            styleHudChip(this, true, dColor)
        }
        arcLockBtn?.apply {
            text = if (prefs.dragArcUnlocked) "🔒 Lock" else "✥ Move"
            styleHudChip(this, prefs.dragArcUnlocked, Color.parseColor("#FBBF24"))
        }
        matchTunerRow?.visibility = View.VISIBLE
        tuneAdjustRow?.visibility = if (prefs.dragArcGuideEnabled) View.VISIBLE else View.GONE
        val isVisionOn = visionNow.isActive
        liveVisionBtn?.apply {
            text = when {
                isVisionOn && visionNow.inMatch -> "👁 MATCH"
                isVisionOn -> "👁 LOBBY"
                else -> "👁 Live"
            }
            styleHudChip(
                this,
                isVisionOn,
                if (visionNow.inMatch) Color.parseColor("#24E38B") else Color.parseColor("#38BDF8")
            )
        }
        styleHudChip(snapFireBtn, isVisionOn, Color.parseColor("#2CE6FF"))
        styleHudChip(cleanModeBtn, prefs.combatCleanMode, Color.parseColor("#A77BFF"))
        styleHudChip(chestFixBtn, prefs.matchTuningLevel > 0, Color.parseColor("#24E38B"))
        styleHudChip(overFixBtn, prefs.matchTuningLevel < 0, Color.parseColor("#2CE6FF"))
        tuneStatusBtn?.apply {
            val lvl = prefs.matchTuningLevel
            text = if (lvl == 0) "↺ 0" else if (lvl > 0) "↺ +$lvl" else "↺ $lvl"
            styleHudChip(this, lvl != 0, Color.parseColor("#FFD166"))
        }
    }

    private fun renderSnapshot(snapshot: FfPlaybackSnapshot) {
        val track = snapshot.currentTrack
        titleText?.text = track?.title ?: if (snapshot.linkedTrackCount == 0) {
            "Link FF Audio Files"
        } else {
            "FF Gaming Playlist"
        }
        artistText?.text = when {
            snapshot.isBuffering -> "Buffering…"
            !snapshot.statusMessage.isNullOrBlank() -> snapshot.statusMessage
            track != null -> track.displayArtist
            else -> "${snapshot.linkedTrackCount}/${snapshot.totalTrackCount} tracks ready"
        }
        playPauseBtn?.text = if (snapshot.isPlaying) "⏸" else "▶"

        val dur = snapshot.durationMs.coerceAtLeast(0L)
        val pos = snapshot.currentPositionMs.coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        progressBar?.progress = if (dur > 0L) ((pos.toFloat() / dur.toFloat()) * 1000f).roundToInt().coerceIn(0, 1000) else 0
        timeText?.text = "${formatTime(pos)} / ${formatTime(dur)}"

        if (!isUserDraggingVolume) {
            val volPct = (snapshot.musicVolume * 100).roundToInt().coerceIn(0, 100)
            volumeSeekBar?.progress = volPct
            volumePercentText?.text = "${volPct}%"
        }

        val artUrl = track?.albumArtworkUrl
        if (artUrl != lastLoadedArtUrl) {
            lastLoadedArtUrl = artUrl
            val target = artworkView
            if (target != null) {
                if (!artUrl.isNullOrBlank()) {
                    val req = ImageRequest.Builder(context)
                        .data(artUrl)
                        .crossfade(true)
                        .error(R.drawable.noxora_icon_art)
                        .target(target)
                        .build()
                    context.imageLoader.enqueue(req)
                } else {
                    target.setImageResource(R.drawable.noxora_icon_art)
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragAndTapListener(
        view: View,
        params: WindowManager.LayoutParams,
        screenW: Int,
        screenH: Int,
        onTap: (() -> Unit)?
    ) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val (liveW, liveH) = readFullscreenBounds()
                    val dx = (event.rawX - touchX).roundToInt()
                    val dy = (event.rawY - touchY).roundToInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        moved = true
                    }
                    val maxX = (liveW - view.width.coerceAtLeast(dp(44))).coerceAtLeast(0)
                    val maxY = (liveH - view.height.coerceAtLeast(dp(44)) - dp(12)).coerceAtLeast(dp(16))
                    params.x = (initialX + dx).coerceIn(0, maxX)
                    params.y = (initialY + dy).coerceIn(dp(16), maxY)
                    rootContainer?.let { runCatching { windowManager.updateViewLayout(it, params) } }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && onTap != null) {
                        onTap()
                    } else if (moved) {
                        val (liveW, liveH) = readFullscreenBounds()
                        val usableW = (liveW - dp(currentPrefs.iconSize.sizeDp)).coerceAtLeast(1)
                        val usableH = (liveH - dp(currentPrefs.iconSize.sizeDp)).coerceAtLeast(1)
                        callbacks.onPositionSaved(
                            xFraction = (params.x.toFloat() / usableW.toFloat()).coerceIn(0f, 1f),
                            yFraction = (params.y.toFloat() / usableH.toFloat()).coerceIn(0.06f, 0.88f)
                        )
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun makeTinyHeaderButton(label: String, cd: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            contentDescription = cd
            minWidth = dp(28)
            minHeight = dp(28)
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#182236"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeHudChipButton(label: String, cd: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 9.5f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            contentDescription = cd
            minHeight = dp(30)
            setPadding(dp(5), dp(4), dp(5), dp(4))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(3)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun styleHudChip(btn: TextView?, active: Boolean, activeColor: Int) {
        if (btn == null) return
        btn.setTextColor(if (active) Color.BLACK else Color.parseColor("#B8C4DF"))
        btn.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(7).toFloat()
            setColor(if (active) activeColor else Color.parseColor("#131C30"))
            if (!active) setStroke(dp(1), Color.parseColor("#243352"))
        }
    }

    private fun makeControlButton(
        symbol: String,
        cd: String,
        sizePx: Int,
        bgColor: Int,
        fgColor: Int,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = symbol
            setTextColor(fgColor)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            contentDescription = cd
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(bgColor)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun openFfSettings() {
        runCatching {
            val intent = Intent(context, MainActivity::class.java).apply {
                putExtra(FfMusicRuntimeBus.EXTRA_OPEN_FF_MUSIC_SETTINGS, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(intent)
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return "%d:%02d".format(m, s)
    }

    private fun hexStr(colorHex: Long): String = String.format("#%06X", 0xFFFFFF and colorHex.toInt())

    private fun readFullscreenBounds(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = runCatching { windowManager.currentWindowMetrics.bounds }.getOrNull()
            if (b != null && b.width() > 0 && b.height() > 0) {
                return b.width().coerceAtLeast(320) to b.height().coerceAtLeast(320)
            }
        }
        val dm = context.resources.displayMetrics
        return dm.widthPixels.coerceAtLeast(320) to dm.heightPixels.coerceAtLeast(320)
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()
}
