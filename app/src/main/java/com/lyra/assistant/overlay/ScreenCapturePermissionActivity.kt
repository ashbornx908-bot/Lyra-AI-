package com.lyra.assistant.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Lightweight transparent Activity used to request a MediaProjection token from Android 14+
 * without ever calling createScreenCaptureIntent() directly inside LyraOverlayService.
 * Hands the granted token straight to [ScreenCaptureService] (which enters foreground with
 * FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION before calling getMediaProjection()).
 */
class ScreenCapturePermissionActivity : ComponentActivity() {

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ScreenCaptureService.start(this, result.resultCode, data)
        } else {
            Toast.makeText(this, "Screen share cancel ho gaya", Toast.LENGTH_SHORT).show()
        }
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mpm == null) {
            Toast.makeText(this, "Screen capture unavailable", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        runCatching {
            captureLauncher.launch(mpm.createScreenCaptureIntent())
        }.onFailure {
            Toast.makeText(this, "Screen share prompt nahi khul paaya", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        fun launch(context: Context) {
            val intent = Intent(context, ScreenCapturePermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            }
            context.startActivity(intent)
        }
    }
}
