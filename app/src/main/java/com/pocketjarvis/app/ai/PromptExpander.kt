package com.pocketjarvis.app.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private const val EXPANDER_PROMPT = """You write detailed English prompts for an AI image generator.
Given a short topic, write one vivid prompt of 60 to 120 words for a YouTube thumbnail.
Describe a bold composition, a clear focal subject, strong contrast, expressive lighting, and open space where a title could go.
The image must not contain any written text. Ask for a 16:9 landscape format.
Return only the prompt itself, with no preamble and no quotation marks."""

class PromptExpander(private val client: GeminiClient) {

    suspend fun expand(topic: String): String {
        val userTurn = JSONObject()
            .put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", "Topic: $topic")))
        return when (val reply = client.generate(EXPANDER_PROMPT, listOf(userTurn), withTools = false)) {
            is GeminiReply.Text -> reply.text
            is GeminiReply.Call -> throw IOException("unexpected tool call while writing prompt")
        }
    }
}
