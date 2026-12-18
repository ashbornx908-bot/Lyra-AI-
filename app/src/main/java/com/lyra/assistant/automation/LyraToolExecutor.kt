package com.lyra.assistant.automation

import android.content.Context
import android.content.Intent
import com.lyra.assistant.ai.ToolExecutor
import org.json.JSONObject

class LyraToolExecutor(private val context: Context) : ToolExecutor {

    private val sparks = SparkCounter(context)

    override suspend fun execute(name: String, args: JSONObject): String {
        if (name in COSTED_TOOLS && !sparks.tryUse()) {
            return "error: aaj ke Sparks khatam ho gaye, kal phir try karna"
        }
        return when (name) {
            "open_app" -> openApp(args.optString("app_name"))
            "send_whatsapp" -> WhatsAppSender.send(
                context,
                args.optString("contact"),
                args.optString("message")
            )
            "take_screenshot" -> ScreenshotTool.capture(context)
            else -> "error: unknown tool $name"
        }
    }

    private fun openApp(appName: String): String {
        val key = appName.lowercase().trim()
        val pkg = APP_PACKAGES.entries.firstOrNull { key.contains(it.key) }?.value
            ?: return "error: '$appName' is not in Lyra's supported app list"
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return "error: $appName is not installed"
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return "ok: opened $appName"
    }

    private companion object {
        val COSTED_TOOLS = setOf("open_app", "send_whatsapp", "take_screenshot")

        val APP_PACKAGES = linkedMapOf(
            "whatsapp" to "com.whatsapp",
            "chatgpt" to "com.openai.chatgpt",
            "youtube" to "com.google.android.youtube",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "settings" to "com.android.settings"
        )
    }
}
