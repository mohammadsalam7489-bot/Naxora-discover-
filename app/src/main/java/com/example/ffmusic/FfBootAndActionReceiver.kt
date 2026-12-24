package com.example.ffmusic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restores FF Mode detection service on phone restart, app update, or task-removal alarm
 * when enabled & Usage Access is granted, and handles the "NOT NOW" notification action.
 */
class FfBootAndActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            FfMusicRuntimeBus.ACTION_NOT_NOW -> {
                runCatching {
                    NotificationManagerCompat.from(context)
                        .cancel(FfMusicRuntimeBus.NOTIF_DETECTED_ID)
                }
            }
            FfMusicRuntimeBus.ACTION_RESTART_MONITOR,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val prefs = FfMusicPreferencesStore.getSnapshot(context)
                        if (prefs.autoPromptOnFfLaunch && FfPermissionHelper.hasUsageStatsPermission(context)) {
                            FfMonitorService.startSafely(context)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
