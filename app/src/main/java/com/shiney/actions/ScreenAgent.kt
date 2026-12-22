package com.shiney.actions

import android.content.Context
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * Multi-step phone automation agent. Every step asks Gemini for one compact JSON
 * action, executes it through the accessibility service, and reports a clean status.
 */
object ScreenAgent {

    suspend fun runGoal(
        context: Context,
        goal: String,
        maxSteps: Int = 8,
        askAi: suspend (String) -> String
    ): String {
        val acc = ShineyAccessibilityService.instance ?: return "Accessibility service band hai — Settings mein jakar Shiney enable karo."

        val history = mutableListOf<String>()
        val limit = maxSteps.coerceIn(1, 20)

        for (step in 1..limit) {
            val screen = acc.dumpScreenText(80)
            val prompt = buildString {
                appendLine("You are controlling an Android phone for this goal: $goal")
                appendLine("Step $step of $limit.")
                if (history.isNotEmpty()) appendLine("Previous actions: ${history.joinToString(" -> ")}")
                appendLine("Current screen elements:")
                appendLine(screen)
                appendLine()
                appendLine("Reply with ONLY one compact JSON object, no markdown, no explanation:")
                appendLine("""{"action":"open_app|click|type|scroll|back|home|wait|done","value":"text or direction","say":"short Hinglish confirmation"}""")
            }

            val raw = try {
                askAi(prompt)
            } catch (e: Exception) {
                return "AI step fail ho gaya: ${e.message ?: "unknown error"}"
            }

            val jsonText = extractJsonObject(raw)
            if (jsonText == null) return "Samajh nahi aaya agla step kya lena hai."

            val json = try {
                JSONObject(jsonText)
            } catch (e: Exception) {
                return "Action JSON parse nahi hua."
            }

            val action = json.optString("action").lowercase(Locale.ROOT).trim()
            val value = json.optString("value").trim()
            val say = json.optString("say").trim()

            val result = when (action) {
                "open_app" -> {
                    val label = ShineyPhoneActions.launchAppByName(context, value)
                    if (label == null) {
                        return say.ifBlank { "App '$value' parh nahi paya." }
                    }
                    history.add("open_app($value)")
                    delay(1600)
                    "OK"
                }
                "click" -> {
                    if (!acc.clickByText(value)) {
                        return say.ifBlank { "Screen par '$value' nahi mila." }
                    }
                    history.add("click($value)")
                    delay(1200)
                    "OK"
                }
                "type" -> {
                    if (!acc.typeText(value)) {
                        return say.ifBlank { "Koi input field focus mein nahi hai." }
                    }
                    history.add("type($value)")
                    delay(900)
                    "OK"
                }
                "scroll" -> {
                    val up = value.equals("up", ignoreCase = true) ||
                        value.equals("upar", ignoreCase = true)
                    if (!acc.scroll(up = up)) {
                        return say.ifBlank { "Screen scrollable nahi mila." }
                    }
                    history.add("scroll(${if (up) "up" else "down"})")
                    delay(1000)
                    "OK"
                }
                "back" -> {
                    if (!acc.goBack()) return say.ifBlank { "Back nahi press kar saka." }
                    history.add("back")
                    delay(800)
                    "OK"
                }
                "home" -> {
                    if (!acc.goHome()) return say.ifBlank { "Home nahi press kar saka." }
                    history.add("home")
                    delay(800)
                    "OK"
                }
                "wait" -> {
                    history.add("wait")
                    delay(1200)
                    "OK"
                }
                "done" -> return say.ifBlank { "Ho gaya!" }
                else -> return say.ifBlank { "Task yahin ruk gaya ($action)." }
            }

            if (result == "OK" && action == "done") return say.ifBlank { "Ho gaya!" }
        }

        return "Max steps poora ho gaya — jitna ho saka maine try kiya!"
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }
}