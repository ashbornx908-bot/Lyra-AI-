package com.shiney.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import com.shiney.actions.ShineyAccessibilityService
import com.shiney.actions.ShineyPhoneActions
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

class ShineyToolExecutor(private val context: Context) {

    private val appContext = context.applicationContext

    suspend fun execute(name: String, args: JSONObject): String = when (name) {
        "open_app" -> {
            val query = args.optString("app_name").ifBlank { args.optString("appName") }
            ShineyPhoneActions.launchAppByName(appContext, query)
                ?: "error: app '$query' is not installed on this device"
        }
        "open_website" -> openWebsite(args.optString("url"))
        "web_search" -> openWebsite("https://www.google.com/search?q=${URLEncoder.encode(args.optString("query").trim(), "UTF-8")}")
        "search_youtube" -> {
            val query = args.optString("query").trim()
            if (query.isEmpty()) ShineyPhoneActions.launchAppByName(appContext, "YouTube") ?: "error: YouTube not found"
            else {
                val url = "https://www.youtube.com/results?search_query=${URLEncoder.encode(query, "UTF-8")}"
                runCatching {
                    appContext.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            .setPackage("com.google.android.youtube")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    "searched YouTube for $query"
                }.getOrElse { openWebsite(url) }
            }
        }
        "read_screen" -> ShineyAccessibilityService.instance?.dumpScreenText(80)
            ?: "Accessibility service band hai — Settings mein jakar Shiney enable karo."
        "click_text" -> {
            val target = args.optString("text").trim()
            val ok = ShineyAccessibilityService.instance?.clickByText(target) == true
            if (ok) "Tapped '$target'." else "Accessibility service band hai ya screen par '$target' nahi mila."
        }
        "type_text" -> {
            val text = args.optString("text")
            val ok = ShineyAccessibilityService.instance?.typeText(text) == true
            if (ok) "Typed: $text" else "Accessibility service band hai ya koi input field focus mein nahi hai."
        }
        "scroll_screen" -> {
            val direction = args.optString("direction").lowercase(Locale.ROOT)
            val up = direction == "up"
            val ok = ShineyAccessibilityService.instance?.scroll(up = up) == true
            if (ok) "Scrolled ${if (up) "up" else "down"}." else "Accessibility service band hai ya screen scrollable nahi hai."
        }
        "press_back" -> {
            val ok = ShineyAccessibilityService.instance?.performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
            ) == true
            if (ok) "Back pressed." else "Accessibility service band hai; Back nahi press kar saka."
        }
        "press_home" -> {
            val ok = ShineyAccessibilityService.instance?.performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
            ) == true
            if (ok) "Home pressed." else "Accessibility service band hai; Home nahi press kar saka."
        }
        "take_screenshot" -> {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val ok = ShineyAccessibilityService.instance?.performGlobalAction(
                    android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
                ) == true
                if (ok) "Screenshot captured." else "Screenshot unavailable; enable Shiney in Accessibility settings."
            } else {
                "Screenshot capture requires Android 10 or newer."
            }
        }
        else -> "error: unknown tool '$name'"
    }

    private fun openWebsite(rawUrl: String): String {
        val url = rawUrl.trim()
        if (url.isEmpty()) return "error: website URL missing"
        val full = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        return runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(full)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "opened $full"
        }.getOrElse { "error: could not open website: ${it.message}" }
    }
}