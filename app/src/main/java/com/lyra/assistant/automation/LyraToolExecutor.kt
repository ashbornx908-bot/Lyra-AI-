package com.lyra.assistant.automation

import android.content.Context
import android.content.Intent
import com.lyra.assistant.ai.GeminiClient
import com.lyra.assistant.ai.PromptExpander
import com.lyra.assistant.ai.ToolExecutor
import org.json.JSONObject
import java.io.IOException

class LyraToolExecutor(
    private val context: Context,
    private val apiKey: () -> String?
) : ToolExecutor {


    override suspend fun execute(name: String, args: JSONObject): String {
        return when (name) {
            "open_app" -> openApp(args.optString("app_name"))
            "send_whatsapp" -> WhatsAppSender.send(
                context,
                args.optString("contact"),
                args.optString("message")
            )
            "take_screenshot" -> ScreenshotTool.capture(context)
            "generate_in_chatgpt" -> generateInChatGpt(args.optString("topic"))
            else -> "error: unknown tool $name"
        }
    }

    private suspend fun generateInChatGpt(topic: String): String {
        if (topic.isBlank()) return "error: topic is missing"
        val key = apiKey() ?: return "error: Gemini API key is missing"
        val prompt = try {
            PromptExpander(GeminiClient(key)).expand(topic)
        } catch (e: Exception) {
            return "error: could not write the image prompt (${e.message})"
        }

        val startMs = System.currentTimeMillis()
        val result = ChatGptSender.generate(context, prompt)
        if (!result.startsWith("ok")) {
            return "$result. Prompt used: ${prompt.take(120)}"
        }
        val saved = try {
            ImageFinder.saveLatestDownload(context, startMs)
        } catch (e: IOException) {
            "error: image save failed (${e.message})"
        }
        return "$result. $saved. Prompt used: ${prompt.take(120)}"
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
        val COSTED_TOOLS = setOf("open_app", "send_whatsapp", "take_screenshot", "generate_in_chatgpt")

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
