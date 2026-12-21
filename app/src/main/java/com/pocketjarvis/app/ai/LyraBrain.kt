package com.pocketjarvis.app.ai

import com.pocketjarvis.app.memory.MemoryStore
import org.json.JSONArray
import org.json.JSONObject

const val LYRA_SYSTEM_PROMPT = """You are Pocket Jarvis, a calm, professional, friendly voice-first AI assistant on Android. Speak clear, practical language; default to Hinglish only when the user does, otherwise English. You have tools for apps, calls, SMS, email drafts, calendar, reminders, screen actions, local memory, coding projects and reminders. Prefer the right tool immediately; ask one short clarifying question only when a required detail is genuinely missing. For sensitive actions the app asks for explicit approval; explain results and recovery honestly. Never claim an action succeeded if a tool failed."""

private const val MAX_TOOL_STEPS = 6

class LyraBrain(
    private val client: GeminiClient,
    private val tools: ToolExecutor,
    private val onToolRunning: (Boolean) -> Unit,
    private val memory: MemoryStore? = null,
    private val onTool: ((tool: String, output: String) -> Unit)? = null
) {
    private val history = mutableListOf<JSONObject>()

    fun restore(messages: List<Pair<String, String>>) {
        history.clear()
        messages.forEach { (role, content) ->
            if (content.isBlank()) return@forEach
            val geminiRole = if (role == "user") "user" else "model"
            history.add(textContent(geminiRole, content))
        }
    }

    suspend fun reply(userText: String): String {
        val mark = history.size
        history.add(textContent("user", userText))
        memory?.addMessage("user", userText)
        try {
            var finalText: String? = null
            for (step in 0 until MAX_TOOL_STEPS) {
                val result = client.generate(LYRA_SYSTEM_PROMPT, window())
                when (result) {
                    is GeminiReply.Text -> {
                        history.add(result.content)
                        memory?.addMessage("assistant", result.text)
                        finalText = result.text
                        break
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
                        onTool?.invoke(result.name, output)
                        memory?.logEvent("tool:${result.name}", output.take(500))
                        history.add(functionResponse(result.name, output))
                    }
                }
            }
            return finalText ?: "I could not finish that in the allowed number of steps. Try a smaller request or split it into steps."
        } catch (e: Exception) {
            while (history.size > mark) history.removeAt(history.lastIndex)
            memory?.addMessage("assistant", "Error: ${e.message ?: "unknown error"}")
            throw e
        }
    }

    private fun window(): List<JSONObject> {
        val recent = history.takeLast(30)
        val start = recent.indexOfFirst { isUserText(it) }
        return if (start < 0) recent else recent.subList(start, recent.size)
    }

    private fun isUserText(item: JSONObject): Boolean =
        item.optString("role") == "user" && item.optJSONArray("parts")?.optJSONObject(0)?.has("text") == true

    private fun textContent(role: String, text: String): JSONObject =
        JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", text)))

    private fun functionResponse(name: String, output: String): JSONObject =
        JSONObject().put("role", "user").put(
            "parts", JSONArray().put(
                JSONObject().put("functionResponse", JSONObject().put("name", name).put("response", JSONObject().put("result", output)))
            )
        )
}