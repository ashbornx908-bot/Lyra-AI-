package com.lyra.assistant.voice

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Lightweight 15-minute WorkManager watchdog that restarts [LyraWakeWordService]
 * whenever the user's wake-word preference is still ON and the service is not running.
 * Designed for low-RAM Android 14 / HyperOS devices where the OS may reap background services.
 */
class WakeWordWatchdogWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!LyraWakeWordService.isEnabledPref(ctx)) {
            Log.d(TAG, "Watchdog skip — wake-word toggle is OFF")
            return Result.success()
        }
        if (LyraWakeWordService.isRunning) {
            return Result.success()
        }
        if (!LyraWakeWordService.hasMicPermission(ctx)) {
            Log.w(TAG, "Watchdog skip — RECORD_AUDIO permission missing (keeping toggle ON)")
            return Result.success()
        }

        Log.d(TAG, "Watchdog restarting LyraWakeWordService")
        runCatching {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, LyraWakeWordService::class.java)
            )
        }.onFailure { e ->
            // On Android 14 without Default Assistant exemption, FGS start from background may be blocked.
            // Keep the toggle ON and try again on the next cycle without crashing.
            Log.w(TAG, "Watchdog could not start FGS right now: ${e.javaClass.simpleName}: ${e.message}")
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "LYRA_WAKE"
        private const val UNIQUE_WORK_NAME = "lyra_wake_word_watchdog"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<WakeWordWatchdogWorker>(
                15, TimeUnit.MINUTES
            ).build()
            runCatching {
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }.onFailure {
                Log.w(TAG, "Failed to schedule WakeWordWatchdogWorker: ${it.message}")
            }
        }

        fun cancel(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
            }
        }
    }
}
