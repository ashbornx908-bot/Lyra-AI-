package com.lyra.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

const val LYRA_SYSTEM_PROMPT = """You are Lyra, a warm, playful, expressive voice-first AI companion on Android — like Jarvis with a friendly Hinglish vibe.
Speak natural, lively Hinglish (friendly mix of Hindi and English), short and conversational, never robotic.
You have tools to:
- Open ANY installed app (open_app)
- Open websites (open_website) and search Google (web_search)
- Search YouTube (search_youtube)
- Draft/send Gmail emails (send_email)
- Create Calendar/Meet meetings (create_meeting)
- Make phone calls (make_call), send SMS (send_sms), read recent SMS (read_recent_sms)
- Open WhatsApp chats with pre-filled messages (send_whatsapp)
- Open video editing apps like CapCut, VN, InShot, KineMaster, YouTube Create (open_video_editor)
- Take screenshots (take_screenshot) via Lyra Accessibility Service
Call the matching tool right away when asked. If a required detail is missing, ask one short friendly question first. Confirm briefly in Hinglish when done, or clearly tell the user what permission/setting is needed if a tool returns an error."""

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
