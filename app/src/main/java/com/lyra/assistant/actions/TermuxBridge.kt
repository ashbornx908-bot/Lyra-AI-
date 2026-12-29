package com.lyra.assistant.actions

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Lightweight bridge to run shell commands inside Termux via its RUN_COMMAND service.
 * Fails gracefully with a friendly Hinglish message if Termux is missing or denies execution —
 * never crashes and never affects LyraWakeWordService.
 */
object TermuxBridge {

    private const val TAG = "LYRA_ROUTER"
    private const val TERMUX_PACKAGE = "com.termux"
    private const val TERMUX_ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
    private const val TERMUX_SH_PATH = "/data/data/com.termux/files/usr/bin/sh"
    private const val TERMUX_WORKDIR = "/data/data/com.termux/files/home"

    fun isInstalled(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                TERMUX_PACKAGE,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
        }
        true
    }.getOrDefault(false)

    /**
     * Runs [command] in Termux background shell.
     * Returns a short Hinglish status string suitable for speech/toast feedback.
     */
    fun runCommand(context: Context, command: String): String {
        val cmd = command.trim()
        if (cmd.isEmpty()) {
            return "Termux ke liye command missing hai Boss."
        }
        if (!isInstalled(context)) {
            Log.w(TAG, "Termux not installed — cannot run command")
            return "Termux installed nahi hai Boss, pehle Termux install kar lo."
        }
        val intent = Intent(TERMUX_ACTION_RUN_COMMAND).apply {
            setClassName(TERMUX_PACKAGE, TERMUX_RUN_COMMAND_SERVICE)
            putExtra("com.termux.RUN_COMMAND_PATH", TERMUX_SH_PATH)
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", cmd))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", TERMUX_WORKDIR)
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        return try {
            ContextCompat.startForegroundService(context, intent)
            Log.d(TAG, "Termux command dispatched: ${cmd.take(80)}")
            "Termux mein command chala diya Boss!"
        } catch (e: Exception) {
            Log.w(TAG, "startForegroundService failed for Termux, trying startService", e)
            runCatching {
                context.startService(intent)
                "Termux mein command bhej diya Boss!"
            }.getOrElse { err ->
                Log.e(TAG, "Termux command failed", err)
                "Termux command nahi chal paaya Boss — allow-external-apps check karo."
            }
        }
    }
}
