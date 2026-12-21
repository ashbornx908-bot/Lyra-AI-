package com.pocketjarvis.app.automation

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.pocketjarvis.app.MainActivity

class ReminderManager(private val context: Context) {
    private val appContext = context.applicationContext

    fun notificationsEnabled(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            androidx.core.content.ContextCompat.checkSelfPermission(
                appContext,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun schedule(title: String, minutes: Int): String {
        if (!notificationsEnabled()) {
            return "error: notification permission is not granted. Enable notifications for Pocket Jarvis, then try again."
        }
        val safeMinutes = minutes.coerceIn(1, 24 * 60 * 30)
        val at = System.currentTimeMillis() + safeMinutes * 60_000L
        val requestCode = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val intent = Intent(appContext, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_TITLE, title.ifBlank { "Jarvis reminder" })
            putExtra(ReminderReceiver.EXTRA_AT, at)
        }
        val pending = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val manager = appContext.getSystemService(AlarmManager::class.java)
        return runCatching {
            // Inexact but Doze-friendly. Exact alarms require SCHEDULE_EXACT_ALARM
            // on Android 12+, which is deliberately not requested for user reminders.
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            "ok: reminder \"${title.ifBlank { "Jarvis reminder" }}\" scheduled for ${format(at)} (in about ${safeMinutes} min)"
        }.getOrElse { "error: could not schedule reminder: ${it.message}" }
    }

    private fun format(millis: Long): String =
        android.text.format.DateFormat.getTimeFormat(appContext).format(millis)

    companion object {
        const val CHANNEL_ID = "jarvis_reminders"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Reminders",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply { description = "Jarvis reminders" }
                )
            }
        }
    }
}

class ReminderReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderManager.ensureChannel(context)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Jarvis reminder"
        val open = PendingIntent.getActivity(
            context,
            System.currentTimeMillis().toInt(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ReminderManager.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("Time to check in with Jarvis.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            context.getSystemService(NotificationManager::class.java).notify(
                (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                notification
            )
        }
    }

    companion object {
        const val EXTRA_TITLE = "jarvis_reminder_title"
        const val EXTRA_AT = "jarvis_reminder_at"
    }
}