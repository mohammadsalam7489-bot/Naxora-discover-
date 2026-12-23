package com.example.ffmusic

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Reliable Foreground Service that detects when Free Fire opens or closes using
 * sliding-window Android [UsageEvents] tracking ([FfForegroundTracker]).
 *
 * Key stability fixes:
 * - Never loses an active Free Fire session just because no new ACTIVITY_RESUMED event
 *   occurred during gameplay (unlike short queryEvents + noisy queryUsageStats fallbacks).
 * - Ignores OEM Game Space/Turbo overlays, keyboards, WebViews, Play Billing, and SystemUI.
 * - Survives swiping Naxora from Recents via `stopWithTask="false"` + `onTaskRemoved` restart alarm.
 * - Pauses polling completely when screen is OFF to preserve battery.
 */
class FfMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateMachine = FfDetectionStateMachine(closeGraceMs = 8_000L)
    private val fgTracker by lazy { FfForegroundTracker(ownPackageName = packageName) }
    private var monitorJob: Job? = null
    @Volatile private var ffModeEnabled = false
    @Volatile private var autoStartOnFfLaunch = false
    @Volatile private var isScreenInteractive = true
    @Volatile private var userManuallyDisabled = false
    private var lastEventQueryTimeMs: Long = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                }
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        FfMusicRuntimeBus.ensureNotificationChannels(this)
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val started = startForegroundSafely()
        FfMusicRuntimeBus.update { it.copy(monitorServiceRunning = started) }

        scope.launch {
            runCatching { FfMusicPreferencesStore.ensureAutoProDefaultsIfNeeded(applicationContext) }
            // Hydrate immediately before flow emits
            val initial = runCatching { FfMusicPreferencesStore.getSnapshot(applicationContext) }.getOrNull()
            if (initial != null) {
                ffModeEnabled = initial.enabled
                autoStartOnFfLaunch = initial.autoStartOnFfLaunch
            }

            FfMusicPreferencesStore.observe(applicationContext).collectLatest { prefs ->
                ffModeEnabled = prefs.enabled
                autoStartOnFfLaunch = prefs.autoStartOnFfLaunch
                if (!prefs.enabled) {
                    userManuallyDisabled = true
                    cancelRestartAlarm(applicationContext)
                    cancelDetectedNotification()
                    FfMusicPlaybackService.stopSessionSafely(applicationContext)
                    FfMusicRuntimeBus.update {
                        it.copy(
                            freeFireDetected = false,
                            detectedPackage = null,
                            monitorServiceRunning = false
                        )
                    }
                    stopSelf()
                } else {
                    userManuallyDisabled = false
                }
            }
        }

        monitorJob = scope.launch {
            // Seed initial state from recent 2-minute window so already-open Free Fire is detected immediately
            val seedNow = System.currentTimeMillis()
            lastEventQueryTimeMs = seedNow - INITIAL_LOOKBACK_MS

            while (isActive) {
                if (!ffModeEnabled) {
                    delay(800L)
                    continue
                }
                if (!isScreenInteractive) {
                    delay(2_500L)
                    continue
                }
                if (!FfPermissionHelper.hasUsageStatsPermission(applicationContext)) {
                    delay(3_000L)
                    continue
                }

                val nowMs = System.currentTimeMillis()
                val activePkg = pollForegroundPackage(nowMs)

                when (
                    val event = stateMachine.onForegroundPackage(
                        ffModeEnabled = ffModeEnabled,
                        foregroundPackage = activePkg,
                        nowMs = nowMs,
                        ownPackageName = packageName
                    )
                ) {
                    is FfDetectionEvent.ShowDetectedNotification -> {
                        FfMusicRuntimeBus.update {
                            it.copy(
                                freeFireDetected = true,
                                detectedPackage = event.packageName,
                                monitorServiceRunning = true
                            )
                        }
                        if (autoStartOnFfLaunch) {
                            val musicStarted = FfMusicPlaybackService.startMusic(applicationContext)
                            if (!musicStarted) {
                                FfMusicRuntimeBus.update {
                                    it.copy(statusMessage = "Tap START MUSIC in notification (OS blocked background launch)")
                                }
                            }
                        }
                        showFreeFireDetectedNotification(event.packageName)
                    }
                    FfDetectionEvent.StopSessionAndPause -> {
                        FfLiveVisionBus.consentDeclinedThisSession = false
                        cancelDetectedNotification()
                        FfMusicRuntimeBus.update {
                            it.copy(freeFireDetected = false, detectedPackage = null)
                        }
                        FfMusicPlaybackService.stopSessionSafely(applicationContext)
                    }
                    FfDetectionEvent.NoOp -> Unit
                }

                delay(POLL_INTERVAL_MS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISABLE_FF_MODE) {
            userManuallyDisabled = true
            cancelRestartAlarm(applicationContext)
            scope.launch {
                FfMusicPreferencesStore.setEnabled(applicationContext, false)
                cancelDetectedNotification()
                FfMusicPlaybackService.stopSessionSafely(applicationContext)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        val started = startForegroundSafely()
        FfMusicRuntimeBus.update { it.copy(monitorServiceRunning = started) }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (ffModeEnabled && !userManuallyDisabled && FfPermissionHelper.hasUsageStatsPermission(applicationContext)) {
            scheduleRestartAlarm(applicationContext, delayMs = 1_500L)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        monitorJob?.cancel()
        cancelDetectedNotification()
        FfMusicRuntimeBus.update { it.copy(monitorServiceRunning = false) }
        if (ffModeEnabled && !userManuallyDisabled && FfPermissionHelper.hasUsageStatsPermission(applicationContext)) {
            scheduleRestartAlarm(applicationContext, delayMs = 2_000L)
        }
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Reads incremental UsageEvents transitions (`ACTIVITY_RESUMED` / `ACTIVITY_STOPPED`)
     * into [fgTracker]. Only falls back to `queryUsageStats` when the tracker has never seen
     * ANY foreground app yet (e.g., fresh service start before user switched apps).
     */
    private fun pollForegroundPackage(nowMs: Long): String? {
        return runCatching {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
            val startMs = (lastEventQueryTimeMs - EVENT_OVERLAP_MS).coerceAtLeast(nowMs - MAX_LOOKBACK_MS)
            val events = usm.queryEvents(startMs, nowMs)
            val event = UsageEvents.Event()
            var sawAnyRelevantEvent = false

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName
                val type = event.eventType
                val ts = event.timeStamp

                val isResumed = type == UsageEvents.Event.ACTIVITY_RESUMED ||
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                        @Suppress("DEPRECATION")
                        type == UsageEvents.Event.MOVE_TO_FOREGROUND)

                val isStopped = type == UsageEvents.Event.ACTIVITY_STOPPED ||
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                        @Suppress("DEPRECATION")
                        type == UsageEvents.Event.MOVE_TO_BACKGROUND)

                when {
                    isResumed -> {
                        fgTracker.onResumed(pkg, ts)
                        sawAnyRelevantEvent = true
                    }
                    isStopped && FfDetectionLogic.isFreeFirePackage(pkg) -> {
                        fgTracker.onStopped(pkg, ts)
                        sawAnyRelevantEvent = true
                    }
                }
            }
            lastEventQueryTimeMs = nowMs

            val tracked = fgTracker.resolveActivePackage()
            if (tracked != null) {
                return@runCatching tracked
            }

            // Bootstrap fallback whenever tracker has no active app and FF session hasn't latched yet
            if (!stateMachine.isCurrentlyInFreeFire) {
                val stats = usm.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY,
                    nowMs - 90_000L,
                    nowMs
                )
                val recent = stats
                    ?.filter { !FfDetectionStateMachine.isIgnoredPackage(it.packageName, packageName) }
                    ?.maxByOrNull { it.lastTimeUsed }
                if (recent != null && nowMs - recent.lastTimeUsed < 90_000L) {
                    return@runCatching recent.packageName
                }
            }
            null
        }.getOrNull()
    }

    private fun startForegroundSafely(): Boolean {
        val openSettingsIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(FfMusicRuntimeBus.EXTRA_OPEN_FF_MUSIC_SETTINGS, true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            REQ_OPEN_SETTINGS,
            openSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val disableIntent = Intent(this, FfMonitorService::class.java).apply {
            action = ACTION_DISABLE_FF_MODE
        }
        val disablePending = PendingIntent.getService(
            this,
            REQ_DISABLE_MODE,
            disableIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val largeIcon = runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.noxora_icon_art)
        }.getOrNull()

        val notification = NotificationCompat.Builder(this, FfMusicRuntimeBus.CHANNEL_MONITOR_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setLargeIcon(largeIcon)
            .setContentTitle("Naxora FF Mode Active")
            .setContentText("Auto-detecting Free Fire • Tap to manage")
            .setContentIntent(openPending)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Turn Off", disablePending)
            .build()

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    FfMusicRuntimeBus.NOTIF_MONITOR_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(FfMusicRuntimeBus.NOTIF_MONITOR_ID, notification)
            }
            true
        }.getOrElse { err ->
            FfMusicRuntimeBus.update {
                it.copy(
                    monitorServiceRunning = false,
                    statusMessage = "Monitor foreground blocked: ${err.javaClass.simpleName}"
                )
            }
            false
        }
    }

    private fun showFreeFireDetectedNotification(detectedPackage: String) {
        if (!FfPermissionHelper.hasNotificationPermission(this)) return

        val startMusicIntent = Intent(this, FfMusicPlaybackService::class.java).apply {
            action = FfMusicPlaybackService.ACTION_START_FF_MUSIC
        }
        val startPending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                this,
                REQ_START_MUSIC,
                startMusicIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                this,
                REQ_START_MUSIC,
                startMusicIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notNowIntent = Intent(this, FfBootAndActionReceiver::class.java).apply {
            action = FfMusicRuntimeBus.ACTION_NOT_NOW
        }
        val notNowPending = PendingIntent.getBroadcast(
            this,
            REQ_NOT_NOW,
            notNowIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openSettingsIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(FfMusicRuntimeBus.EXTRA_OPEN_FF_MUSIC_SETTINGS, true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            REQ_DETECT_TAP,
            openSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val largeIcon = runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.noxora_icon_art)
        }.getOrNull()

        val editionLabel = if (detectedPackage == "com.dts.freefiremax") "Free Fire MAX" else "Free Fire"
        val notification = NotificationCompat.Builder(this, FfMusicRuntimeBus.CHANNEL_DETECT_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setLargeIcon(largeIcon)
            .setContentTitle("NAXORA – FREE FIRE DETECTED")
            .setContentText("Ready for your gaming music? ($editionLabel)")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Ready for your gaming music? Tap START MUSIC to launch your dedicated 50-track FF player and floating Naxora icon.")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(0, "START MUSIC", startPending)
            .addAction(0, "NOT NOW", notNowPending)
            .build()

        runCatching {
            NotificationManagerCompat.from(this).notify(FfMusicRuntimeBus.NOTIF_DETECTED_ID, notification)
        }
    }

    private fun cancelDetectedNotification() {
        runCatching {
            NotificationManagerCompat.from(this).cancel(FfMusicRuntimeBus.NOTIF_DETECTED_ID)
        }
    }

    companion object {
        const val ACTION_DISABLE_FF_MODE = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_DISABLE_FF_MODE"
        private const val POLL_INTERVAL_MS = 1_200L
        private const val INITIAL_LOOKBACK_MS = 120_000L
        private const val MAX_LOOKBACK_MS = 180_000L
        private const val EVENT_OVERLAP_MS = 2_000L
        private const val REQ_OPEN_SETTINGS = 7201
        private const val REQ_DISABLE_MODE = 7202
        private const val REQ_START_MUSIC = 7203
        private const val REQ_NOT_NOW = 7204
        private const val REQ_DETECT_TAP = 7205
        private const val REQ_RESTART_ALARM = 7206

        fun startSafely(context: Context): Boolean {
            if (!FfPermissionHelper.hasUsageStatsPermission(context)) return false
            return runCatching {
                val intent = Intent(context, FfMonitorService::class.java)
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { err ->
                FfMusicRuntimeBus.update {
                    it.copy(
                        monitorServiceRunning = false,
                        statusMessage = "Auto-detector start blocked: ${err.javaClass.simpleName}"
                    )
                }
                false
            }
        }

        fun stopSafely(context: Context) {
            cancelRestartAlarm(context)
            runCatching {
                context.stopService(Intent(context, FfMonitorService::class.java))
            }
            FfMusicRuntimeBus.update { it.copy(monitorServiceRunning = false) }
        }

        fun scheduleRestartAlarm(context: Context, delayMs: Long) {
            runCatching {
                val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(context, FfBootAndActionReceiver::class.java).apply {
                    action = FfMusicRuntimeBus.ACTION_RESTART_MONITOR
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    REQ_RESTART_ALARM,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val triggerAt = SystemClock.elapsedRealtime() + delayMs
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmMgr.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                } else {
                    alarmMgr.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                }
            }
        }

        fun cancelRestartAlarm(context: Context) {
            runCatching {
                val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(context, FfBootAndActionReceiver::class.java).apply {
                    action = FfMusicRuntimeBus.ACTION_RESTART_MONITOR
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    REQ_RESTART_ALARM,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarmMgr.cancel(pi)
            }
        }
    }
}
