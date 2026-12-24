package com.lyra.assistant.automation

import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsManager
import android.net.Uri
import com.lyra.assistant.actions.LyraAccessibilityService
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
                args.optString("phoneOrName").ifBlank { args.optString("contact") },
                args.optString("message")
            )
            "take_screenshot" -> ScreenshotTool.capture(context)
            "generate_in_chatgpt" -> generateInChatGpt(
                args.optString("prompt").ifBlank { args.optString("topic") }
            )
            "open_website" -> openWebsite(args.optString("url"))
            "make_call" -> makeCall(args.optString("phoneOrName").ifBlank { args.optString("phone") })
            "send_sms" -> sendSms(
                args.optString("phoneOrName").ifBlank { args.optString("phone") },
                args.optString("message")
            )
            "read_recent_sms" -> readRecentSms(args.optInt("count", 5))
            "read_screen" -> LyraAccessibilityService.instance?.readVisibleScreen() ?: "error: Accessibility Service is not active"
            "click_text" -> LyraAccessibilityService.instance?.clickByTextResult(args.optString("text")) ?: "error: Accessibility Service is not active"
            "type_text" -> LyraAccessibilityService.instance?.typeIntoFocused(args.optString("text")) ?: "error: Accessibility Service is not active"
            "scroll_screen" -> LyraAccessibilityService.instance?.scrollScreen(args.optString("direction", "down")) ?: "error: Accessibility Service is not active"
            "press_back" -> if (LyraAccessibilityService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) == true) "ok: pressed back" else "error: failed"
            "press_home" -> if (LyraAccessibilityService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) == true) "ok: pressed home" else "error: failed"
            "answer_call" -> com.lyra.assistant.calls.CallManager.answerCall(context)
            "end_call" -> com.lyra.assistant.calls.CallManager.endCall(context)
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

    private fun openWebsite(rawUrl: String): String {
        if (rawUrl.isBlank()) return "error: url is missing"
        val url = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "opened website $url"
        } catch (e: Exception) {
            "error opening website: ${e.message}"
        }
    }

    private fun makeCall(phone: String): String {
        if (phone.isBlank()) return "error: phone number is missing"
        return try {
            val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$phone")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "calling $phone"
        } catch (e: SecurityException) {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(dialIntent)
            "opened dialer for $phone (grant Phone permission for direct calling)"
        } catch (e: Exception) {
            "error making call: ${e.message}"
        }
    }

    private fun sendSms(phone: String, message: String): String {
        if (phone.isBlank() || message.isBlank()) return "error: phone or message is missing"
        return try {
            @Suppress("DEPRECATION")
            val smsManager = SmsManager.getDefault()
            smsManager.sendTextMessage(phone, null, message, null, null)
            "sms sent to $phone"
        } catch (e: SecurityException) {
            "error: grant SMS permission to Lyra in Settings"
        } catch (e: Exception) {
            "error sending sms: ${e.message}"
        }
    }

    private fun readRecentSms(count: Int): String {
        return try {
            val limit = count.coerceIn(1, 10)
            val cursor = context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            ) ?: return "no sms found"
            val result = StringBuilder()
            cursor.use {
                var i = 0
                while (it.moveToNext() && i < limit) {
                    val sender = it.getString(0) ?: "unknown"
                    val body = it.getString(1) ?: ""
                    result.append("$sender: $body\n")
                    i++
                }
            }
            if (result.isEmpty()) "no recent sms" else result.toString().trim()
        } catch (e: SecurityException) {
            "error: grant SMS permission to Lyra in Settings"
        } catch (e: Exception) {
            "error reading sms: ${e.message}"
        }
    }
}
