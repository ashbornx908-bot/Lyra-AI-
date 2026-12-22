package com.shiney.ai

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class GeminiException(val code: Int, override val message: String) : Exception(message)

sealed class GeminiReply {
    abstract val content: JSONObject

    class Text(val text: String, override val content: JSONObject) : GeminiReply()

    class Call(
        val name: String,
        val args: JSONObject,
        override val content: JSONObject
    ) : GeminiReply()
}

/**
 * Minimal, dependency-free Gemini client using HttpURLConnection.
 * All non-200 responses are logged with their exact HTTP code and body and then
 * surfaced as [GeminiException] so the voice loop can recover or explain the issue.
 */
class GeminiClient(private val apiKey: String) {

    suspend fun generate(
        systemPrompt: String,
        contents: List<JSONObject>,
        withTools: Boolean = true,
        model: String = ShineyApiStore.DEFAULT_GEMINI_MODEL
    ): GeminiReply = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        require(key.isNotEmpty()) { "Gemini API key is empty" }

        val body = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
            .put("contents", JSONArray(contents))
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.7)
                    .put("topP", 0.95)
                    .put("maxOutputTokens", 1024)
            )

        if (withTools) {
            body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", ShineyTools.declarations())))
        }

        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }

        try {
            conn.outputStream.use { output ->
                output.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                Log.e("ShineyGemini", "Gemini HTTP $code model=$model body=$raw")
                throw GeminiException(code, "Gemini HTTP $code: ${raw.take(1000)}")
            }

            parseReply(raw)
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun parseReply(raw: String): GeminiReply {
        val root = try {
            JSONObject(raw)
        } catch (e: Exception) {
            throw IOException("Gemini returned invalid JSON: ${e.message}")
        }

        val candidates = root.optJSONArray("candidates")
            ?: throw IOException("Gemini response has no candidates: ${raw.take(500)}")
        if (candidates.length() == 0) throw IOException("Gemini response had zero candidates")

        val candidate = candidates.optJSONObject(0) ?: throw IOException("Gemini candidate was null")
        val content = candidate.optJSONObject("content") ?: throw IOException("Gemini content was null")
        val parts = content.optJSONArray("parts") ?: throw IOException("Gemini content had no parts")

        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val call = part.optJSONObject("functionCall")
            if (call != null) {
                return GeminiReply.Call(
                    name = call.optString("name"),
                    args = call.optJSONObject("args") ?: JSONObject(),
                    content = content
                )
            }
        }

        val text = buildString {
            for (i in 0 until parts.length()) {
                append(parts.optJSONObject(i)?.optString("text").orEmpty())
            }
        }.trim()

        if (text.isEmpty()) throw IOException("Gemini returned no text or tool call")
        return GeminiReply.Text(text, content)
    }
}