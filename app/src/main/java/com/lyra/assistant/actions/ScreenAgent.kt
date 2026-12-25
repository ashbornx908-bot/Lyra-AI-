package com.lyra.assistant.actions

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.delay
import org.json.JSONObject

object ScreenAgent {

    /**
     * Ensures Lyra's AccessibilityService is enabled. If not, opens the system
     * Accessibility settings so the user can turn Lyra on.
     * Returns true when the service instance is currently active.
     */
    fun ensureAccessibilityEnabled(context: Context): Boolean {
        if (LyraAccessibilityService.instance != null) return true
        context.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return false
    }

    /**
     * Runs a multi-step automation loop on any app using LyraAccessibilityService + Gemini.
     * `askAi` sends a prompt to your existing Gemini brain and returns its text reply.
     */
    suspend fun runGoal(
        context: Context,
        goal: String,
        maxSteps: Int = 8,
        askAi: suspend (String) -> String
    ): String {
        if (!ensureAccessibilityEnabled(context)) {
            return "Accessibility service band hai — maine Accessibility settings khol diye. Wahan Lyra enable karo, phir dobara try karo."
        }

        val acc = LyraAccessibilityService.instance
            ?: return "Accessibility service band hai — maine Accessibility settings khol diye. Wahan Lyra enable karo, phir dobara try karo."

        val history = mutableListOf<String>()

        for (step in 1..maxSteps) {
            val screen = acc.dumpScreenText(50)
            val prompt = buildString {
                appendLine("You are an Android phone automation agent.")
                appendLine("User goal: $goal")
                appendLine("Step: $step of $maxSteps")
                if (history.isNotEmpty()) {
                    appendLine("Previous actions: ${history.joinToString(" -> ")}")
                }
                appendLine("Current screen elements:")
                appendLine(screen)
                appendLine()
                appendLine("Reply with ONLY ONE compact JSON object (no markdown, no explanation):")
                appendLine("""{"action":"open_app|click|tap|type|scroll|swipe|back|home|wait|done","value":"text, direction, or x,y percent (e.g. 50,35)","say":"short Hinglish message when done"}""")
            }

            val raw = try {
                askAi(prompt)
            } catch (e: Exception) {
                return "AI step fail ho gaya: ${e.message}"
            }

            val jsonStr = raw.substringAfter("{").substringBeforeLast("}")
            if (jsonStr.isBlank() || !raw.contains("{")) {
                return "Samajh nahi aaya agla step kya lena hai."
            }

            val obj = try {
                JSONObject("{$jsonStr}")
            } catch (e: Exception) {
                return "Action JSON parse nahi hua."
            }

            val action = obj.optString("action").lowercase().trim()
            val value = obj.optString("value").trim()
            val say = obj.optString("say").trim()

            when (action) {
                "open_app" -> {
                    val res = PhoneActions.tryExecute(context, "open $value")
                    history.add("open_app($value)=${res != null}")
                    delay(1800)
                }
                "click" -> {
                    val ok = acc.clickByText(value)
                    history.add("click($value)=$ok")
                    delay(1200)
                }
                "tap" -> {
                    val parts = value.split(",").mapNotNull { it.trim().toFloatOrNull() }
                    val ok = if (parts.size == 2) acc.tapPercent(parts[0], parts[1]) else false
                    history.add("tap($value)=$ok")
                    delay(1200)
                }
                "swipe" -> {
                    val dir = value.ifBlank { "up" }
                    val ok = acc.swipe(dir)
                    history.add("swipe($dir)=$ok")
                    delay(1000)
                }
                "type" -> {
                    val ok = acc.typeText(value)
                    history.add("type($value)=$ok")
                    delay(900)
                }
                "scroll" -> {
                    val down = !value.equals("up", ignoreCase = true)
                    val ok = acc.scroll(down)
                    history.add("scroll(${if (down) "down" else "up"})=$ok")
                    delay(1000)
                }
                "back" -> {
                    acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    history.add("back")
                    delay(900)
                }
                "home" -> {
                    acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    history.add("home")
                    delay(900)
                }
                "wait" -> {
                    history.add("wait")
                    delay(1500)
                }
                "done" -> {
                    return say.ifEmpty { "Ho gaya!" }
                }
                else -> {
                    return say.ifEmpty { "Task yahin ruk gaya ($action)." }
                }
            }
        }
        return "Max steps poora ho gaya — jitna ho saka maine try kiya!"
    }
}
