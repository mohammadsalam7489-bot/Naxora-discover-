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
 * Lightweight in-process bridge syncing FF monitor status, playback service state,
 * floating controller visibility, and the FF Music Mode Compose screen.
 */
object FfMusicRuntimeBus {
    const val CHANNEL_MONITOR_ID = "naxora_ff_monitor"
    const val CHANNEL_DETECT_ID = "naxora_ff_detected"
    const val CHANNEL_PLAYBACK_ID = "naxora_ff_playback"
    const val CHANNEL_VISION_ID = "naxora_ff_live_vision"

    const val NOTIF_MONITOR_ID = 7101
    const val NOTIF_DETECTED_ID = 7102
    const val NOTIF_PLAYBACK_ID = 7103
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
                    "FF Mode Detection Status",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Keeps Free Fire detection armed when FF Music Mode is enabled."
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
                    "Free Fire Detected Prompt",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts you with Start Music / Not Now when Free Fire launches."
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }

        if (manager.getNotificationChannel(CHANNEL_PLAYBACK_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_PLAYBACK_ID,
                    "FF Music Player Controls",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Persistent gaming music playback & floating icon restore controls."
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }

        if (manager.getNotificationChannel(CHANNEL_VISION_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_VISION_ID,
                    "Live Aim Vision",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Active while center-reticle screen vision guides your drag direction."
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
    }
}
