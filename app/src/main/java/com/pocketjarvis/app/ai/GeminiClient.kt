package com.pocketjarvis.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed class GeminiReply {
    abstract val content: JSONObject

    class Text(val text: String, override val content: JSONObject) : GeminiReply()

    class Call(
        val name: String,
        val args: JSONObject,
        override val content: JSONObject
    ) : GeminiReply()
}

class GeminiClient(private val apiKey: String) {

    private val model = "gemini-3.5-flash-lite"

    suspend fun generate(
        systemPrompt: String,
        contents: List<JSONObject>,
        withTools: Boolean = true
    ): GeminiReply =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                )
                .put("contents", JSONArray(contents))
                .put(
                    "generationConfig",
                    JSONObject().put("maxOutputTokens", 400).put("temperature", 0.8)
                )

            if (withTools) body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", LyraTools.declarations())))
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 60_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
            }

            try {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw IOException("Gemini error $code: ${raw.take(200)}")
                }
                parseReply(raw)
            } finally {
                conn.disconnect()
            }
        }

    private fun parseReply(raw: String): GeminiReply {
        val content = JSONObject(raw)
            .getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
        val parts = content.getJSONArray("parts")

        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            if (part.has("functionCall")) {
                val call = part.getJSONObject("functionCall")
                return GeminiReply.Call(
                    name = call.getString("name"),
                    args = call.optJSONObject("args") ?: JSONObject(),
                    content = content
                )
            }
        }

        val text = buildString {
            for (i in 0 until parts.length()) {
                append(parts.getJSONObject(i).optString("text"))
            }
        }.trim()
        if (text.isEmpty()) throw IOException("Empty reply from Gemini")
        return GeminiReply.Text(text, content)
    }
}
