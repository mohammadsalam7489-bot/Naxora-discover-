package com.example.ffmusic

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Lightweight transparent trampoline Activity used to request Android's official
 * [MediaProjectionManager.createScreenCaptureIntent] dialog from either the in-app switch
 * or the floating HUD over Free Fire, then start [FfLiveVisionService].
 */
class FfVisionConsentActivity : ComponentActivity() {

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            FfLiveVisionBus.consentDeclinedThisSession = false
            FfLiveVisionService.startWithResult(applicationContext, result.resultCode, data)
        } else {
            FfLiveVisionBus.consentDeclinedThisSession = true
            FfLiveVisionBus.reset()
        }
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mgr == null) {
            finish()
            return
        }
        runCatching {
            captureLauncher.launch(mgr.createScreenCaptureIntent())
        }.onFailure {
            finish()
        }
    }

    companion object {
        fun launch(context: Context): Boolean {
            val intent = Intent(context, FfVisionConsentActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            return runCatching {
                context.startActivity(intent)
                true
            }.getOrElse { err ->
                FfMusicRuntimeBus.update {
                    it.copy(statusMessage = "Screen Vision prompt blocked in background (${err.javaClass.simpleName}) — open bubble or app to allow")
                }
                false
            }
        }
    }
}
