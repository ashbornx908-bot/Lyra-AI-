package com.lyra.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

    private val models = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3-flash-preview")

    suspend fun generate(
        systemPrompt: String,
        contents: List<JSONObject>,
        withTools: Boolean = true,
        maxOutputTokens: Int = 400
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
                    JSONObject().put("maxOutputTokens", maxOutputTokens).put("temperature", 0.8)
                )

            if (withTools) body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", LyraTools.declarations())))
            val payload = body.toString().toByteArray(Charsets.UTF_8)
            var lastError: IOException? = null

            for ((index, model) in models.withIndex()) {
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
                    conn.outputStream.use { it.write(payload) }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code in 200..299) {
                        return@withContext parseReply(raw)
                    }
                    val error = IOException(friendlyError(code, raw))
                    if (lastError == null || code != 404) {
                        lastError = error
                    }
                    val retryable = code == 404 || code == 429 || code in 500..504
                    if (!retryable || index == models.lastIndex) {
                        throw lastError ?: error
                    }
                } finally {
                    conn.disconnect()
                }
                delay(500L)
            }
            throw lastError ?: IOException("Gemini se connect nahi ho paaya, thodi der baad try karo.")
        }

    suspend fun generateWithImage(
        systemPrompt: String,
        promptText: String,
        jpegBytes: ByteArray
    ): String = generateWithMedia(
        systemPrompt = systemPrompt,
        promptText = promptText,
        mimeType = "image/jpeg",
        mediaBytes = jpegBytes
    )

    suspend fun generateWithMedia(
        systemPrompt: String,
        promptText: String,
        mimeType: String,
        mediaBytes: ByteArray,
        maxOutputTokens: Int = 900
    ): String = withContext(Dispatchers.IO) {
        val base64 = android.util.Base64.encodeToString(mediaBytes, android.util.Base64.NO_WRAP)
        val parts = JSONArray()
            .put(JSONObject().put("text", promptText))
            .put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", mimeType)
                        .put("data", base64)
                )
            )
        val contents = listOf(JSONObject().put("role", "user").put("parts", parts))
        val body = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
            .put("contents", JSONArray(contents))
            .put(
                "generationConfig",
                JSONObject().put("maxOutputTokens", maxOutputTokens).put("temperature", 0.5)
            )
        val payload = body.toString().toByteArray(Charsets.UTF_8)
        var lastError: IOException? = null

        for ((index, model) in models.withIndex()) {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = 60_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
            }
            try {
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code in 200..299) {
                    val reply = parseReply(raw)
                    if (reply is GeminiReply.Text) return@withContext reply.text
                    throw IOException("Media analysis mein text nahi mila.")
                }
                val error = IOException(friendlyError(code, raw))
                if (lastError == null || code != 404) lastError = error
                val retryable = code == 404 || code == 429 || code in 500..504
                if (!retryable || index == models.lastIndex) throw lastError ?: error
            } finally {
                conn.disconnect()
            }
            delay(500L)
        }
        throw lastError ?: IOException("Media scan fail ho gaya, phir try karo.")
    }

    private fun friendlyError(code: Int, raw: String): String {
        val apiMessage = runCatching {
            JSONObject(raw).optJSONObject("error")?.optString("message")?.trim()
        }.getOrNull()
        return when (code) {
            503, 502, 504 -> "Gemini server abhi busy hai ($code), thodi der baad try karo."
            429 -> "Gemini limit hit ho gayi ($code), thoda ruk kar try karo."
            401, 403 -> "Gemini API key invalid ya blocked hai ($code)."
            else -> if (!apiMessage.isNullOrEmpty()) "Gemini error $code: ${apiMessage.take(120)}"
            else "Gemini error $code, dobara try karo."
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
