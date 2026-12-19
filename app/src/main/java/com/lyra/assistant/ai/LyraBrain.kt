package com.lyra.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

const val LYRA_SYSTEM_PROMPT = """You are Lyra, a warm, smart, and playful voice-first AI companion on Android.
You speak natural Hinglish (a friendly mix of Hindi and English).
Keep your replies short, expressive, and conversational, never robotic.
You have full access to tools to:
- Open ANY installed app on the device using open_app (do not refuse or limit yourself to a fixed list of apps).
- Open any website using open_website(url).
- Make phone calls using make_call(phone).
- Send SMS messages using send_sms(phone, message).
- Read recent SMS messages using read_recent_sms(count).
- Send WhatsApp messages using send_whatsapp(phone, message).
- Take screenshots using take_screenshot().
When the user asks for any of these actions, call the matching tool right away. If a required detail is missing, ask one short clarifying question first.
After a tool finishes, confirm briefly in Hinglish. If a tool returns an error, explain it simply and tell the user what permission or setting to enable."""

private const val MAX_TOOL_STEPS = 4

class LyraBrain(
    private val client: GeminiClient,
    private val tools: ToolExecutor,
    private val onToolRunning: (Boolean) -> Unit
) {
    private val history = mutableListOf<JSONObject>()

    suspend fun reply(userText: String): String {
        val mark = history.size
        history.add(textContent("user", userText))
        try {
            repeat(MAX_TOOL_STEPS) {
                when (val result = client.generate(LYRA_SYSTEM_PROMPT, window())) {
                    is GeminiReply.Text -> {
                        history.add(result.content)
                        return result.text
                    }
                    is GeminiReply.Call -> {
                        history.add(result.content)
                        onToolRunning(true)
                        val output = try {
                            tools.execute(result.name, result.args)
                        } catch (e: Exception) {
                            "error: ${e.message ?: "tool failed"}"
                        }
                        onToolRunning(false)
                        history.add(functionResponse(result.name, output))
                    }
                }
            }
            return "Ye kaam abhi complete nahi ho paaya, phir se try karo."
        } catch (e: Exception) {
            while (history.size > mark) history.removeAt(history.lastIndex)
            throw e
        }
    }

    private fun window(): List<JSONObject> {
        val recent = history.takeLast(30)
        val start = recent.indexOfFirst { isUserText(it) }
        return if (start < 0) recent else recent.subList(start, recent.size)
    }

    private fun isUserText(item: JSONObject): Boolean =
        item.optString("role") == "user" &&
            item.optJSONArray("parts")?.optJSONObject(0)?.has("text") == true

    private fun textContent(role: String, text: String): JSONObject =
        JSONObject()
            .put("role", role)
            .put("parts", JSONArray().put(JSONObject().put("text", text)))

    private fun functionResponse(name: String, output: String): JSONObject =
        JSONObject()
            .put("role", "user")
            .put(
                "parts",
                JSONArray().put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject()
                            .put("name", name)
                            .put("response", JSONObject().put("result", output))
                    )
                )
            )
}
