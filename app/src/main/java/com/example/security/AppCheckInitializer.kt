package com.example.security

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val HAS_INJECTED_TOKEN_KEY = "com.example.appcheck.HAS_INJECTED_DEBUG_TOKEN"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

internal enum class AppCheckMode {
    DEBUG_PROVIDER,
    RECAPTCHA_PROVIDER
}

internal fun resolveAppCheckMode(
    isDebugBuild: Boolean,
    intentDebugToken: String?,
    hasPreviouslyInjectedDebugToken: Boolean,
    storedDebugSecret: String?,
    recaptchaSiteKey: String?
): AppCheckMode {
    val canUseDebugProvider = isDebugBuild && (
        !intentDebugToken.isNullOrBlank() ||
            (hasPreviouslyInjectedDebugToken && !storedDebugSecret.isNullOrBlank())
        )
    if (canUseDebugProvider) {
        return AppCheckMode.DEBUG_PROVIDER
    }
    if (!recaptchaSiteKey.isNullOrBlank()) {
        return AppCheckMode.RECAPTCHA_PROVIDER
    }
    return if (isDebugBuild) AppCheckMode.DEBUG_PROVIDER else AppCheckMode.RECAPTCHA_PROVIDER
}

/**
 * Ensures FirebaseApp is reliably initialized across local, emulator, and GitHub release APKs.
 * If the Google Services Gradle plugin did not run in CI, provides fallback options so the app
 * never crashes with IllegalStateException.
 */
fun ensureFirebaseInitialized(context: Context): Boolean {
    return try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            val app = try { FirebaseApp.initializeApp(context) } catch (_: Exception) { null }
            if (app != null) return true

            val options = FirebaseOptions.Builder()
                .setApplicationId("1:657289271011:android:c14d5bc26cfebf7b3897d6")
                .setApiKey("AIzaSyAZCBUDiDG0HyWpAKPGQClWefcKMa628iA")
                .setProjectId("gen-lang-client-0869349442")
                .setGcmSenderId("657289271011")
                .setStorageBucket("gen-lang-client-0869349442.firebasestorage.app")
                .build()
            FirebaseApp.initializeApp(context.applicationContext, options)
        }
        FirebaseApp.getApps(context).isNotEmpty()
    } catch (e: Exception) {
        Log.w(TAG, "FirebaseApp initialization check: ${e.message}")
        FirebaseApp.getApps(context).isNotEmpty()
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        ensureFirebaseInitialized(context)
        if (FirebaseApp.getApps(context).isEmpty()) {
            Log.w(TAG, "Skipping App Check: FirebaseApp is not initialized.")
            return
        }

        val app = FirebaseApp.getInstance()
        val persistenceKey = app.persistenceKey
        val prefs = context.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val intentDebugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.takeIf { it.isNotBlank() }
        val hasInjectedToken = prefs.getBoolean(HAS_INJECTED_TOKEN_KEY, false)
        val storedDebugSecret = prefs.getString(DEBUG_SECRET_KEY, null)

        val resId = context.resources.getIdentifier(
            RECAPTCHA_SITE_KEY_RES,
            "string",
            context.packageName
        )
        val recaptchaSiteKey = if (resId != 0) context.getString(resId).trim() else null

        val mode = resolveAppCheckMode(
            isDebugBuild = BuildConfig.DEBUG,
            intentDebugToken = intentDebugToken,
            hasPreviouslyInjectedDebugToken = hasInjectedToken,
            storedDebugSecret = storedDebugSecret,
            recaptchaSiteKey = recaptchaSiteKey
        )

        when (mode) {
            AppCheckMode.DEBUG_PROVIDER -> {
                if (intentDebugToken != null) {
                    // CRITICAL: MUST use commit() instead of apply() so the secret is written
                    // synchronously before DebugAppCheckProviderFactory reads it.
                    prefs.edit()
                        .putString(DEBUG_SECRET_KEY, intentDebugToken)
                        .putBoolean(HAS_INJECTED_TOKEN_KEY, true)
                        .commit()
                    Log.d(TAG, "App Check debug secret configured successfully.")
                } else {
                    Log.d(TAG, "Using previously injected App Check debug secret.")
                }

                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "DebugAppCheckProviderFactory installed.")
            }

            AppCheckMode.RECAPTCHA_PROVIDER -> {
                if (!hasInjectedToken && prefs.contains(DEBUG_SECRET_KEY)) {
                    // Clean up any unregistered random debug secret generated by older installs
                    prefs.edit()
                        .remove(DEBUG_SECRET_KEY)
                        .commit()
                }
                if (!recaptchaSiteKey.isNullOrBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(recaptchaSiteKey)
                    )
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(TAG, "recaptcha_site_key string resource is missing or blank.")
                }
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
