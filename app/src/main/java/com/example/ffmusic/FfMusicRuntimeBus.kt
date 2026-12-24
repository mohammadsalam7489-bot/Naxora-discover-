package com.example.ffmusic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Lightweight in-process bridge syncing foreground detection, Cast Sensitivity service state,
 * and notification channels (zero music channels).
 */
object FfMusicRuntimeBus {
    const val CHANNEL_MONITOR_ID = "naxora_ff_monitor"
    const val CHANNEL_DETECT_ID = "naxora_ff_detected"
    const val CHANNEL_VISION_ID = "naxora_ff_live_vision"

    const val NOTIF_MONITOR_ID = 7101
    const val NOTIF_DETECTED_ID = 7102
    const val NOTIF_VISION_ID = 7104

    const val ACTION_NOT_NOW = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_NOT_NOW"
    const val ACTION_RESTART_MONITOR = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_RESTART_MONITOR"
    const val EXTRA_OPEN_FF_MUSIC_SETTINGS = "extra_open_ff_music_settings"

    private val _snapshot = MutableStateFlow(FfPlaybackSnapshot())
    val snapshot: StateFlow<FfPlaybackSnapshot> = _snapshot.asStateFlow()

    fun update(transform: (FfPlaybackSnapshot) -> FfPlaybackSnapshot) {
        _snapshot.update(transform)
    }

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        if (manager.getNotificationChannel(CHANNEL_MONITOR_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_MONITOR_ID,
                    "Free Fire Cast Prompt Status",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Optional detector that prompts Cast Sensitivity Coach when Free Fire opens."
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                }
            )
        }

        if (manager.getNotificationChannel(CHANNEL_DETECT_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DETECT_ID,
                    "Free Fire Cast Prompt",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Prompts you to start Cast Sensitivity analysis when Free Fire launches."
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }

        if (manager.getNotificationChannel(CHANNEL_VISION_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_VISION_ID,
                    "Live Cast Sensitivity Analyzer",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Active while screen cast observes gameplay/training playstyle for sensitivity calibration."
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
    }
}
