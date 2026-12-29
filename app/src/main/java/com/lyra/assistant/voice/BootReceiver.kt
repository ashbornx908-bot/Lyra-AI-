package com.lyra.assistant.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Restarts [LyraWakeWordService] and arms the 15-minute [WakeWordWatchdogWorker]
 * after device reboot or app update whenever the wake-word toggle is enabled.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_QUICKBOOT_POWERON
        ) {
            return
        }
        Log.d(TAG, "BootReceiver triggered (action=$action)")
        if (!LyraWakeWordService.isEnabledPref(context)) {
            Log.d(TAG, "BootReceiver skip — wake-word toggle is OFF")
            return
        }

        // Always re-arm the 15-minute WorkManager watchdog first
        WakeWordWatchdogWorker.schedule(context)

        if (!LyraWakeWordService.hasMicPermission(context)) {
            Log.w(TAG, "BootReceiver skip FGS start — RECORD_AUDIO missing")
            return
        }

        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, LyraWakeWordService::class.java)
            )
            Log.d(TAG, "BootReceiver restarted LyraWakeWordService")
        }.onFailure { e ->
            // Do NOT turn off the toggle; WorkManager watchdog / Assistant binding will retry
            Log.w(TAG, "BootReceiver FGS start deferred: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "LYRA_WAKE"
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }
}
