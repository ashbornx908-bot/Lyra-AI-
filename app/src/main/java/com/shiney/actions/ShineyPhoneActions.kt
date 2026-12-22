package com.shiney.actions

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import java.util.Locale

/**
 * Parses natural voice commands into phone actions. Returns a Hinglish confirmation
 * when a command was handled, or null so the Gemini brain can answer normally.
 */
object ShineyPhoneActions {

    private const val TAG = "ShineyPhoneActions"

    private val TRANSIENT_ACC_GUIDANCE =
        "Accessibility service band hai — Settings mein jakar Shiney enable karo."

    /** Launches the best matching installed app. Returns the app label, or null. */
    fun launchAppByName(context: Context, query: String): String? {
        val target = query.trim()
        if (target.isEmpty()) return null

        val packageManager = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = runCatching {
            packageManager.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        }.getOrElse { return null }

        val normalizedTarget = target.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        var best: ResolveInfo? = null
        var bestLabel = ""
        var bestScore = Int.MIN_VALUE

        for (info in activities) {
            val label = runCatching { info.loadLabel(packageManager).toString().trim() }.getOrDefault("")
            if (label.isEmpty()) continue
            val labelLower = label.lowercase(Locale.ROOT)
            val packageLower = info.activityInfo.packageName.lowercase(Locale.ROOT)
            val labelNormalized = labelLower.replace(Regex("[^a-z0-9]"), "")
            var score = 0

            when {
                packageLower == target.lowercase(Locale.ROOT) -> score = 1000
                labelLower == target.lowercase(Locale.ROOT) -> score = 900
                labelNormalized == normalizedTarget -> score = 800
                labelLower.startsWith(target.lowercase(Locale.ROOT)) -> score = 600
                labelNormalized.contains(normalizedTarget) && normalizedTarget.isNotEmpty() -> score = 400
                packageLower.contains(normalizedTarget) && normalizedTarget.isNotEmpty() -> score = 300
            }

            if (score > bestScore) {
                bestScore = score
                best = info
                bestLabel = label
            }
        }

        if (best == null || bestScore < 300) return null
        val launchIntent = packageManager.getLaunchIntentForPackage(best.activityInfo.packageName) ?: return null
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            bestLabel
        } catch (e: Exception) {
            Log.w(TAG, "Could not launch ${best.activityInfo.packageName}", e)
            null
        }
    }

    /** Handles direct voice commands; returns null when the request is a chat/tool request. */
    fun tryExecute(context: Context, rawText: String): String? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase(Locale.ROOT)
        val service = ShineyAccessibilityService.instance

        // --- Accessibility global actions ---
        if (lower.contains("screenshot") || lower.contains("screen shot")) {
            if (service == null) return TRANSIENT_ACC_GUIDANCE
            return if (service.takeScreenshot()) "Screenshot le liya!" else "Screenshot available nahi hai."
        }
        if (lower == "go back" || lower == "back" || lower == "wapas jao" || lower == "peeche jao") {
            if (service == null) return TRANSIENT_ACC_GUIDANCE
            return if (service.goBack()) "Back kar diya." else "Back nahi press kar saka."
        }
        if (lower == "go home" || lower == "home" || lower == "home screen") {
            if (service == null) return TRANSIENT_ACC_GUIDANCE
            return if (service.goHome()) "Home screen par aa gaye." else "Home nahi press kar saka."
        }
        if (lower.contains("recent apps") || lower == "recents") {
            if (service == null) return TRANSIENT_ACC_GUIDANCE
            return if (service.openRecents()) "Recent apps khol diye." else "Recents nahi khol saka."
        }
        if (lower.contains("notification") && (lower.contains("open") || lower.contains("show") || lower.contains("kholo"))) {
            if (service == null) return TRANSIENT_ACC_GUIDANCE
            return if (service.openNotifications()) "Notifications khol diye." else "Notifications nahi khol saka."
        }
        if (lower.contains("quick settings") || lower.contains("control center")) {
            if (service == null) return TRANSIENT_ACC_GUIDANCE
            return if (service.openQuickSettings()) "Quick settings khol diya." else "Quick settings nahi khol saka."
        }

        // --- System settings screens ---
        if (lower.contains("wifi") || lower.contains("wi-fi")) {
            return openSettings(context, Settings.ACTION_WIFI_SETTINGS, "Wi-Fi settings khol diya.")
        }
        if (lower.contains("bluetooth")) {
            return openSettings(context, Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth settings khol diya.")
        }
        if (lower.contains("sound") || lower.contains("volume")) {
            return openSettings(context, Settings.ACTION_SOUND_SETTINGS, "Sound settings khol diya.")
        }
        if (lower.contains("display") || lower.contains("brightness")) {
            return openSettings(context, Settings.ACTION_DISPLAY_SETTINGS, "Display settings khol diya.")
        }
        if (lower == "open settings" || lower == "settings" || lower.contains("settings kholo")) {
            return openSettings(context, Settings.ACTION_SETTINGS, "Settings khol diya.")
        }
        if (lower.contains("accessibility")) {
            return openSettings(context, Settings.ACTION_ACCESSIBILITY_SETTINGS, "Accessibility settings khol diya. Wahan Shiney enable kar do.")
        }
        if (lower.contains("notification settings")) {
            return openSettings(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, "Notification settings khol diya.")
        }

        // --- App launching ---
        val appQuery = when {
            lower.startsWith("open ") -> text.substring(5).trim()
            lower.startsWith("launch ") -> text.substring(7).trim()
            lower.startsWith("start ") -> text.substring(6).trim()
            lower.endsWith(" kholo") -> text.substring(0, text.length - 6).trim()
            lower.endsWith(" open karo") -> text.substring(0, text.length - 10).trim()
            lower.endsWith(" chalo") -> text.substring(0, text.length - 6).trim()
            else -> null
        }
        if (!appQuery.isNullOrBlank()) {
            val label = launchAppByName(context, appQuery)
            if (label != null) return "$label khol diya!"
        }

        // --- Tap / click by visible text or content description ---
        val clickTarget = when {
            lower.startsWith("click ") -> text.substring(6).trim()
            lower.startsWith("tap ") -> text.substring(4).trim()
            lower.startsWith("press ") -> text.substring(6).trim()
            else -> null
        }
        if (clickTarget != null && clickTarget.isNotEmpty()) {
            if (service == null) return TRANSIENT_ACC_GUIDANCE
            return if (service.clickByText(clickTarget)) "'$clickTarget' par click kar diya." else "Screen par '$clickTarget' nahi mila."
        }

        // --- Typing ---
        val typedText = when {
            lower.startsWith("type ") -> text.substring(5).trim()
            lower.startsWith("likho ") -> text.substring(6).trim()
            lower.startsWith("type this ") -> text.substring(10).trim()
            else -> null
        }
        if (typedText != null && typedText.isNotEmpty()) {
            if (service == null) return TRANSIENT_ACC_GUIDANCE
            return if (service.typeText(typedText)) "Typing kar diya." else "Koi input field focus mein nahi hai."
        }

        // --- Scrolling ---
        if (lower.contains("scroll")) {
            val up = lower.contains("up") || lower.contains("upar") || lower.contains("upward")
            if (service == null) return TRANSIENT_ACC_GUIDANCE
            return if (service.scroll(up = up)) {
                if (up) "Scrolled up." else "Scrolled down."
            } else {
                "Screen scrollable nahi mila."
            }
        }

        // --- Search shortcuts ---
        if (lower.startsWith("search youtube for ") || lower.startsWith("youtube par search ")) {
            val query = text.replace(Regex("(?i)(search youtube for|youtube par search)\\s+"), "").trim()
            if (query.isEmpty()) return null
            return openUrl(
                context,
                "https://www.youtube.com/results?search_query=${android.net.Uri.encode(query)}",
                "YouTube par '$query' search kar rahi hoon."
            )
        }
        if (lower.startsWith("search google for ") || lower.startsWith("google par search ") || lower.startsWith("search for ")) {
            val query = text.replace(Regex("(?i)(search google for|google par search|search for)\\s+"), "").trim()
            if (query.isEmpty()) return null
            return openUrl(
                context,
                "https://www.google.com/search?q=${android.net.Uri.encode(query)}",
                "Google par '$query' search kar rahi hoon."
            )
        }

        return null
    }

    private fun openSettings(context: Context, action: String, successMessage: String): String {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            successMessage
        } catch (e: Exception) {
            "Sorry, yeh screen open nahi ho paaya: ${e.message}"
        }
    }

    private fun openUrl(context: Context, url: String, successMessage: String): String {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            successMessage
        } catch (e: Exception) {
            "Sorry, link open nahi ho paaya: ${e.message}"
        }
    }
}