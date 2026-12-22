package com.shiney.ai

import org.json.JSONArray
import org.json.JSONObject

class ShineyBrain(
    private val client: GeminiClient,
    private val tools: ShineyToolExecutor,
    private val memoryStore: ShineyMemoryStore,
    private val model: String,
    private val onToolRunning: (Boolean) -> Unit
) {
    companion object {
        private const val MAX_TOOL_STEPS = 6

        val SYSTEM_PROMPT = """
            You are Shiney, a warm, friendly, bright and smart voice assistant on Android.
            Speak concise, natural Hinglish/Hindi/English and match the user's tone.
            When the user asks for phone automation, call exactly one relevant tool right away:
            open_app, open_website, web_search, search_youtube, read_screen, click_text,
            type_text, scroll_screen, press_back, press_home, take_screenshot.
            Do not invent screen results. If the accessibility service is off, tell the user
            to enable Shiney in Accessibility settings and offer to continue afterwards.
            Saved user facts are listed under Yaadein below; use them to personalise answers.
            Confirm briefly in Hinglish once an action succeeds.
        """.trimIndent()
    }

    private val history = mutableListOf<JSONObject>()

    suspend fun reply(userText: String): String {
        val mark = history.size
        history.add(textContent("user", userText))
        return try {
            repeat(MAX_TOOL_STEPS) {
                val result = generateWithFallback(history.toList())
                when (result) {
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
            "Ye kaam abhi complete nahi ho paaya, thoda saaf kar ke phir se bolio."
        } catch (e: Exception) {
            while (history.size > mark) history.removeAt(history.lastIndex)
            throw e
        }
    }

    private suspend fun generateWithFallback(contents: List<JSONObject>): GeminiReply {
        return try {
            client.generate(SYSTEM_PROMPT + memorySection(), contents, true, model)
        } catch (e: GeminiException) {
            val canFallback = model != ShineyApiStore.FALLBACK_GEMINI_MODEL &&
                (e.code == 404 || e.code == 400)
            if (canFallback) {
                android.util.Log.w(
                    "ShineyBrain",
                    "Primary model failed (${e.code}); retrying with ${ShineyApiStore.FALLBACK_GEMINI_MODEL}"
                )
                client.generate(
                    SYSTEM_PROMPT + memorySection(),
                    contents,
                    true,
                    ShineyApiStore.FALLBACK_GEMINI_MODEL
                )
            } else {
                throw e
            }
        }
    }

    private fun memorySection(): String {
        val memories = memoryStore.snapshot()
        if (memories.isEmpty()) return ""
        return "\n\nSaved user facts (Yaadein):\n" + memories.joinToString("\n") { "- ${it.text}" } +
            "\nUse these facts naturally when they are relevant."
    }

    private fun textContent(role: String, text: String): JSONObject =
        JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", text)))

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