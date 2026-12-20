package com.lyra.assistant.actions

import android.accessibilityservice.AccessibilityService
import android.content.Context
import kotlinx.coroutines.delay
import org.json.JSONObject

object ScreenAgent {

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
        val acc = LyraAccessibilityService.instance
            ?: return "Task automation ke liye pehle Settings > Accessibility mein Lyra ON karo."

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
                appendLine("""{"action":"open_app|click|type|scroll|back|home|wait|done","value":"text if needed","say":"short Hinglish message when done"}""")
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
