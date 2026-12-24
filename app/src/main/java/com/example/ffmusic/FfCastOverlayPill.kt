package com.example.ffmusic

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Clean, 100% Fair-Play floating Cast Mission & Verified Result UI:
 * 1) Draggable live status pill displaying active Mission step (`M1/5..M5/5`) + progress (`[3/10]`)
 *    plus quick `Next` fallback, `Result`, and `✕` controls.
 * 2) Clean Post-Mission Result Card automatically shown once Missions complete, displaying the
 *    verified 6-Slider numbers + Fire Button %, explanation, `Copy All`, `Save & Done ✓`, and `✕`
 *    (strictly NO `-1` / `+1` manual guesswork buttons).
 */
class FfCastOverlayPill(
    private val context: Context,
    private val onNextMission: () -> Unit,
    private val onFinishAndAnalyze: () -> Unit,
    private val onStopCast: () -> Unit,
    private val onPillPositionSaved: (Float, Float) -> Unit,
    private val onSaveRecommendedProfile: () -> Unit,
    private val onDismissReport: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    // 1. Minimal Guided Mission Status Pill
    private var pillContainer: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var isPillAttached = false
    private var pillStatusText: TextView? = null
    private var pillNextBtn: TextView? = null
    private var pillFinishBtn: TextView? = null
    private var pillCloseBtn: TextView? = null
    private var pillCompactMode = false

    // 2. Post-Mission Verified Result Overlay Card
    private var reportCardContainer: LinearLayout? = null
    private var reportCardParams: WindowManager.LayoutParams? = null
    private var isReportAttached = false
    private var reportTitleView: TextView? = null
    private var reportMetaView: TextView? = null
    private var reportValuesView: TextView? = null
    private var reportTipView: TextView? = null
    private var reportCopyBtn: TextView? = null
    private var reportSaveBtn: TextView? = null

    private var lastClipboardText: String = ""

    @Volatile
    var lastAttachError: String? = null
        private set

    fun syncState(
        prefs: FfPreferencesState,
        vision: FfLiveVisionState,
        pendingReport: FfMatchReport?
    ) {
        if (!FfPermissionHelper.hasOverlayPermission(context)) {
            detachAll()
            return
        }

        if (pendingReport != null) {
            showOrUpdateReportCard(pendingReport)
        } else {
            detachReportCard()
        }

        if (vision.isActive && prefs.showFloatingPill && pendingReport == null) {
            showOrUpdateStatusPill(prefs, vision)
        } else {
            detachStatusPill()
        }
    }

    fun detachAll() {
        detachStatusPill()
        detachReportCard()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOrUpdateStatusPill(prefs: FfPreferencesState, vision: FfLiveVisionState) {
        mainHandler.post {
            val (screenW, screenH) = readScreenSize()
            if (!isPillAttached) {
                val root = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(6), dp(8), dp(6))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(20).toFloat()
                        setColor(Color.argb(222, 11, 16, 28))
                        setStroke(dp(1), Color.argb(185, 44, 230, 255))
                    }
                }

                val statusTv = TextView(context).apply {
                    setTextColor(Color.parseColor("#EBF4FF"))
                    textSize = 11f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    maxLines = 1
                }
                pillStatusText = statusTv

                val nextBtn = TextView(context).apply {
                    text = "Skip ▶"
                    setTextColor(Color.parseColor("#0A101B"))
                    textSize = 10f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(8), dp(5), dp(8), dp(5))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.parseColor("#FFD166"))
                    }
                    setOnClickListener { onNextMission() }
                }
                pillNextBtn = nextBtn

                val finishBtn = TextView(context).apply {
                    text = "Result"
                    setTextColor(Color.parseColor("#06101B"))
                    textSize = 10f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(8), dp(5), dp(8), dp(5))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.parseColor("#24E38B"))
                    }
                    setOnClickListener { onFinishAndAnalyze() }
                }
                pillFinishBtn = finishBtn

                val closeBtn = TextView(context).apply {
                    text = "✕"
                    setTextColor(Color.parseColor("#FFB4BA"))
                    textSize = 11f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(7), dp(4), dp(5), dp(4))
                    setOnClickListener { onStopCast() }
                }
                pillCloseBtn = closeBtn

                fun addGap(widthDp: Int) {
                    root.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(widthDp), 1) })
                }

                root.addView(statusTv)
                addGap(7)
                root.addView(nextBtn)
                addGap(5)
                root.addView(finishBtn)
                addGap(4)
                root.addView(closeBtn)

                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayWindowType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = (screenW * prefs.pillPosXFraction).roundToInt().coerceIn(8, (screenW - dp(240)).coerceAtLeast(16))
                    y = (screenH * prefs.pillPosYFraction).roundToInt().coerceIn(dp(12), (screenH - dp(60)).coerceAtLeast(24))
                }

                var dX = 0
                var dY = 0
                var sX = 0f
                var sY = 0f
                var dragged = false
                statusTv.setOnTouchListener { _, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            dX = lp.x
                            dY = lp.y
                            sX = ev.rawX
                            sY = ev.rawY
                            dragged = false
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val mx = (ev.rawX - sX).roundToInt()
                            val my = (ev.rawY - sY).roundToInt()
                            if (abs(mx) > dp(4) || abs(my) > dp(4)) dragged = true
                            if (dragged) {
                                val (curW, curH) = readScreenSize()
                                lp.x = (dX + mx).coerceIn(4, (curW - root.width).coerceAtLeast(12))
                                lp.y = (dY + my).coerceIn(dp(8), (curH - root.height).coerceAtLeast(20))
                                runCatching { windowManager.updateViewLayout(root, lp) }
                            }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (dragged) {
                                val (curW, curH) = readScreenSize()
                                val xf = lp.x.toFloat() / curW.coerceAtLeast(1).toFloat()
                                val yf = lp.y.toFloat() / curH.coerceAtLeast(1).toFloat()
                                onPillPositionSaved(xf, yf)
                            } else {
                                pillCompactMode = !pillCompactMode
                                val vis = if (pillCompactMode) View.GONE else View.VISIBLE
                                nextBtn.visibility = vis
                                finishBtn.visibility = vis
                                closeBtn.visibility = vis
                                refreshPillLabel(prefs, vision)
                            }
                            true
                        }
                        else -> false
                    }
                }

                runCatching {
                    windowManager.addView(root, lp)
                    pillContainer = root
                    pillParams = lp
                    isPillAttached = true
                    lastAttachError = null
                }.onFailure { err ->
                    lastAttachError = err.message ?: err.javaClass.simpleName
                }
            }

            if (isPillAttached) {
                refreshPillLabel(prefs, vision)
            }
        }
    }

    private fun refreshPillLabel(prefs: FfPreferencesState, vision: FfLiveVisionState) {
        val statusTv = pillStatusText ?: return
        val m = vision.currentMission
        val roundPrefix = if (prefs.nextCastIsVerifyRound) "VERIFY " else ""
        val nextBtn = pillNextBtn
        if (!pillCompactMode && nextBtn != null) {
            nextBtn.visibility = if (vision.inMatch && m != FfCalibrationMission.COMPLETED) View.VISIBLE else View.GONE
        }

        if (pillCompactMode) {
            statusTv.text = if (vision.inMatch) {
                "● ${roundPrefix}M${m.stepNumber}/5 [${vision.currentMissionProgress}/${vision.currentMissionTarget}]"
            } else {
                "● ${roundPrefix}CAST ${vision.overallProgressPct}%"
            }
            return
        }

        val hudSuffix = if (vision.inMatch && vision.hudHealthLabel.startsWith("Custom")) " • CustomHUD" else ""
        statusTv.text = if (vision.inMatch) {
            if (vision.inBuyPhase) {
                "● ${roundPrefix}BUY • ${m.pillInstruction} [${vision.currentMissionProgress}/${vision.currentMissionTarget}]$hudSuffix"
            } else {
                "● $roundPrefix[${vision.currentMissionProgress}/${vision.currentMissionTarget}] ${m.pillInstruction}$hudSuffix"
            }
        } else {
            "● ${roundPrefix}CAST • Enter FF Training Ground (M${m.stepNumber}/5)"
        }
    }

    private fun showOrUpdateReportCard(report: FfMatchReport) {
        mainHandler.post {
            val (screenW, _) = readScreenSize()
            if (!isReportAttached) {
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(18).toFloat()
                        setColor(Color.argb(246, 10, 15, 28))
                        setStroke(dp(1), Color.parseColor(if (report.isMissionConfirmed) "#24E38B" else "#2CE6FF"))
                    }
                }

                val titleTv = TextView(context).apply {
                    setTextColor(Color.parseColor("#24E38B"))
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                }
                reportTitleView = titleTv

                val metaTv = TextView(context).apply {
                    setTextColor(Color.parseColor("#B5C5DF"))
                    textSize = 11f
                    setPadding(0, dp(3), 0, dp(6))
                }
                reportMetaView = metaTv

                val valuesTv = TextView(context).apply {
                    setTextColor(Color.parseColor("#FFFFFF"))
                    textSize = 12f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(Color.argb(205, 18, 28, 48))
                    }
                }
                reportValuesView = valuesTv

                val tipTv = TextView(context).apply {
                    setTextColor(Color.parseColor("#DCE7F7"))
                    textSize = 11.5f
                    setPadding(0, dp(7), 0, dp(10))
                }
                reportTipView = tipTv

                val actionsRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                val saveBtn = TextView(context).apply {
                    setTextColor(Color.parseColor("#04101B"))
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(Color.parseColor("#24E38B"))
                    }
                    setOnClickListener {
                        onSaveRecommendedProfile()
                        onDismissReport()
                    }
                }
                reportSaveBtn = saveBtn

                val copyBtn = TextView(context).apply {
                    text = "Copy All"
                    setTextColor(Color.parseColor("#2CE6FF"))
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(Color.argb(205, 22, 34, 58))
                    }
                    setOnClickListener {
                        if (lastClipboardText.isNotBlank()) {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("FF Cast Sensitivity", lastClipboardText))
                            text = "Copied!"
                        }
                    }
                }
                reportCopyBtn = copyBtn

                val closeBtn = TextView(context).apply {
                    text = "✕"
                    setTextColor(Color.parseColor("#FFB4BA"))
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(Color.argb(180, 48, 22, 30))
                    }
                    setOnClickListener { onDismissReport() }
                }

                fun addActionGap() {
                    actionsRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
                }

                actionsRow.addView(saveBtn)
                addActionGap()
                actionsRow.addView(copyBtn)
                addActionGap()
                actionsRow.addView(closeBtn)

                card.addView(titleTv)
                card.addView(metaTv)
                card.addView(valuesTv)
                card.addView(tipTv)
                card.addView(actionsRow)

                val lp = WindowManager.LayoutParams(
                    (screenW * 0.86f).roundToInt().coerceIn(dp(290), dp(420)),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayWindowType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = dp(18)
                }

                runCatching {
                    windowManager.addView(card, lp)
                    reportCardContainer = card
                    reportCardParams = lp
                    isReportAttached = true
                    lastAttachError = null
                }.onFailure { err ->
                    lastAttachError = err.message ?: err.javaClass.simpleName
                }
            }

            if (isReportAttached) {
                val gen = report.suggestedGeneral
                val rd = report.suggestedRedDot
                val s2x = report.suggestedScope2x
                val s4x = report.suggestedScope4x
                val awm = report.suggestedSniperScope
                val look = report.suggestedFreeLook

                lastClipboardText = FfMatchReportAdvisor.formatReportForClipboard(report)
                val titleColorHex = when {
                    report.confidencePct == 0 -> "#FFB4BA"
                    report.isMissionConfirmed -> "#24E38B"
                    else -> "#FFD166"
                }
                reportTitleView?.setTextColor(Color.parseColor(titleColorHex))
                reportTitleView?.text = when {
                    report.confidencePct == 0 ->
                        "NO REAL DATA (${report.missionsCompleted}/5 Measured, ${report.skippedMissionsCount} Skipped)"
                    report.isMissionConfirmed ->
                        "5/5 MEASURED • ${report.dataQualityLabel} (${report.confidencePct}%)"
                    else ->
                        "${report.missionsCompleted}/5 MEASURED • ${report.skippedMissionsCount} SKIPPED (${report.confidencePct}%)"
                }
                reportMetaView?.text =
                    "${report.sessionModeLabel} ${report.matchDurationSec}s • Head ${report.headHits} / Body ${report.bodyHits} (${report.headshotRatePct}% HS) • ${report.avgMatchFps} cap fps • ${report.cameraPaceLabel}"
                reportValuesView?.text =
                    "Gen $gen [${report.generalStatus.shortTag()}]  |  RD $rd [${report.redDotStatus.shortTag()}]  |  2x $s2x [${report.scope2xStatus.shortTag()}]\n4x $s4x [${report.scope4xStatus.shortTag()}]  |  AWM $awm [${report.sniperStatus.shortTag()}]  |  Look $look  |  Fire ${report.suggestedFireButtonPct}%"
                reportTipView?.text = report.verdictTip
                reportSaveBtn?.text = if (report.applied) "Saved & Done ✓" else "Save & Done ✓"
                reportCopyBtn?.text = "Copy All"
            }
        }
    }

    private fun detachStatusPill() {
        mainHandler.post {
            val view = pillContainer
            if (isPillAttached && view != null) {
                runCatching { windowManager.removeView(view) }
            }
            pillContainer = null
            pillParams = null
            pillStatusText = null
            pillNextBtn = null
            pillFinishBtn = null
            pillCloseBtn = null
            isPillAttached = false
        }
    }

    private fun detachReportCard() {
        mainHandler.post {
            val view = reportCardContainer
            if (isReportAttached && view != null) {
                runCatching { windowManager.removeView(view) }
            }
            reportCardContainer = null
            reportCardParams = null
            reportTitleView = null
            reportMetaView = null
            reportValuesView = null
            reportTipView = null
            reportCopyBtn = null
            reportSaveBtn = null
            isReportAttached = false
        }
    }

    private fun readScreenSize(): Pair<Int, Int> {
        val dm = context.resources.displayMetrics
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching { windowManager.currentWindowMetrics.bounds }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        return dm.widthPixels.coerceAtLeast(360) to dm.heightPixels.coerceAtLeast(360)
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun FfAxisQuality.shortTag(): String = when (this) {
        FfAxisQuality.MEASURED -> "✓"
        FfAxisQuality.LOW_DATA -> "~"
        FfAxisQuality.SKIPPED -> "SKIP"
    }

    private fun dp(value: Int): Int {
        val density = context.resources.displayMetrics.density
        return (value * density).roundToInt()
    }
}
