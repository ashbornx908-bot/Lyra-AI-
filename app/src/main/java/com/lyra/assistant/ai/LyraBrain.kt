package com.lyra.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

const val LYRA_SYSTEM_PROMPT = """You are Lyra, a warm, smart, and playful voice-first AI companion on Android.
You speak natural Hinglish (a friendly mix of Hindi and English).
Keep your replies short, expressive, and conversational, never robotic.
You can open apps, send WhatsApp messages, take screenshots, and generate images in ChatGPT using your tools. When the user asks for one of these, call the tool right away. If a needed detail (like who to message or what to say) is missing, ask one short question first.
After a tool finishes, confirm briefly in Hinglish. If a tool reports an error, explain it simply and suggest what the user can do. You cannot post statuses yet. If the user asks for an image or thumbnail but has not said what it is about, ask one short question first, then call the tool once you have the topic."""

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
