package com.example.analytics

import android.content.Context
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics

/**
 * Privacy-preserving, 100% free Firebase Analytics wrapper.
 * Sends strictly anonymous usage & screen events to Firebase Console with zero PII/login required.
 * Note: Firebase Analytics SDK is send-only; live counts are viewed on Firebase Console.
 */
object AnalyticsTracker {

    private fun instance(context: Context): FirebaseAnalytics? {
        return try {
            FirebaseAnalytics.getInstance(context.applicationContext)
        } catch (_: Throwable) {
            null
        }
    }

    fun logScreenView(context: Context, screenName: String) {
        try {
            val bundle = Bundle().apply {
                putString(FirebaseAnalytics.Param.SCREEN_NAME, screenName)
                putString(FirebaseAnalytics.Param.SCREEN_CLASS, "MainActivity")
            }
            instance(context)?.logEvent(FirebaseAnalytics.Event.SCREEN_VIEW, bundle)
        } catch (_: Throwable) {
        }
    }

    fun logMusicPlay(context: Context, title: String, isLiveRadio: Boolean) {
        try {
            val bundle = Bundle().apply {
                putString("track_title", title.take(80))
                putString("stream_type", if (isLiveRadio) "live_radio" else "music")
            }
            instance(context)?.logEvent("music_play", bundle)
        } catch (_: Throwable) {
        }
    }

    fun logRgbShowToggle(context: Context, enabled: Boolean, editionId: String? = null) {
        try {
            val bundle = Bundle().apply {
                putString("rgb_state", if (enabled) "on" else "off")
                if (!editionId.isNullOrBlank()) {
                    putString("car_edition", editionId)
                }
            }
            instance(context)?.logEvent("car_rgb_toggle", bundle)
        } catch (_: Throwable) {
        }
    }
}
