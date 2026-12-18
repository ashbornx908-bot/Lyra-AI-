package com.lyra.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ChatTurn(val role: String, val text: String)

class GeminiClient(private val apiKey: String) {

    private val model = "gemini-3.5-flash-lite"

    suspend fun generate(systemPrompt: String, history: List<ChatTurn>): String =
        withContext(Dispatchers.IO) {
            val contents = JSONArray()
            history.forEach { turn ->
                contents.put(
                    JSONObject()
                        .put("role", turn.role)
                        .put("parts", JSONArray().put(JSONObject().put("text", turn.text)))
                )
            }

            val body = JSONObject()
                .put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                )
                .put("contents", contents)
                .put(
                    "generationConfig",
                    JSONObject().put("maxOutputTokens", 1024).put("temperature", 0.8)
                )

            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }

            try {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw IOException("Gemini error $code: ${raw.take(200)}")
                }

                val parts = JSONObject(raw)
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")

                val text = StringBuilder()
                for (i in 0 until parts.length()) {
                    text.append(parts.getJSONObject(i).optString("text"))
                }
                text.toString().trim().ifEmpty { throw IOException("Empty reply from Gemini") }
            } finally {
                conn.disconnect()
            }
        }
}
