package com.lyra.assistant

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import android.widget.Toast
import com.lyra.assistant.ai.LyraVoiceManager
import com.lyra.assistant.ai.SpeechSynthesizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ElevenLabsSynthesizer(private val context: Context) : SpeechSynthesizer {

    companion object {
        private const val TAG = "LyraTTS"
        const val DEFAULT_VOICE_ID = LyraVoiceManager.ELEVENLABS_VOICE_ID // Anika
        private const val MODEL_ID = "eleven_multilingual_v2"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private fun maskKey(key: String): String =
            if (key.isEmpty()) "first6=<empty> len=0"
            else "first6=${key.take(6)} len=${key.length} hasWs=${key.any { it.isWhitespace() }}"
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaPlayer: MediaPlayer? = null
    private val generation = AtomicInteger(0)

    @Volatile
    private var failedAuthKey: String? = null

    /** Clears cached 401/403/1008 auth failure so updated or fixed keys retry immediately. */
    fun clearAuthFailureCache() {
        failedAuthKey = null
    }

    override fun speak(text: String, onDone: () -> Unit) {
        speak(text, onStart = {}, onDone = onDone, onError = onDone)
    }

    override fun speak(text: String, onDone: () -> Unit, onError: () -> Unit) {
        speak(text, onStart = {}, onDone = onDone, onError = onError)
    }

    override fun speak(
        text: String,
        onStart: () -> Unit,
        onDone: () -> Unit,
        onError: () -> Unit
    ) {
        val apiKey = com.lyra.assistant.ai.ApiKeyStore(context).getElevenLabsKey().orEmpty().trim()
        val voiceId = LyraVoiceManager.resolveVoiceId(context).trim()
        val keyDiag = maskKey(apiKey)

        if (apiKey.isBlank()) {
            Log.e(TAG, "ElevenLabs REST skipped: empty apiKey voice_id=$voiceId model_id=$MODEL_ID $keyDiag — falling back to Android TTS")
            onError()
            return
        }
        if (apiKey == failedAuthKey) {
            Log.e(TAG, "ElevenLabs REST skipped: cached auth failure voice_id=$voiceId model_id=$MODEL_ID $keyDiag — falling back to Android TTS")
            onError()
            return
        }

        val sanitized = sanitizeForElevenLabs(text)
        if (sanitized.isBlank()) {
            onDone()
            return
        }

        val myGen = generation.incrementAndGet()
        val endpointUrl = "https://api.elevenlabs.io/v1/text-to-speech/$voiceId"

        scope.launch {
            try {
                val payload = JSONObject().apply {
                    put("text", sanitized)
                    put("model_id", MODEL_ID)
                    put("voice_settings", JSONObject().apply {
                        put("stability", 0.45)
                        put("similarity_boost", 0.78)
                        put("style", 0.20)
                        put("use_speaker_boost", true)
                    })
                }.toString()

                Log.d(TAG, "ElevenLabs REST POST url=$endpointUrl voice_id=$voiceId model_id=$MODEL_ID $keyDiag")
                val request = Request.Builder()
                    .url(endpointUrl)
                    .addHeader("xi-api-key", apiKey)
                    .addHeader("Accept", "audio/mpeg")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    val reason = response.message
                    if (myGen != generation.get()) return@launch

                    if (response.isSuccessful) {
                        val bytes = response.body?.bytes()
                        if (bytes == null || bytes.size < 100) {
                            Log.e(
                                TAG,
                                "ElevenLabs REST empty/tiny audio (${bytes?.size ?: 0} bytes) code=$code reason=$reason voice_id=$voiceId model_id=$MODEL_ID $keyDiag"
                            )
                            withContext(Dispatchers.Main) {
                                if (myGen == generation.get()) onError()
                            }
                            return@launch
                        }

                        val tempFile = File(context.cacheDir, "lyra_reply.mp3")
                        tempFile.writeBytes(bytes)
                        Log.d(TAG, "ElevenLabs REST OK code=$code reason=$reason bytes=${bytes.size} voice_id=$voiceId model_id=$MODEL_ID $keyDiag")

                        withContext(Dispatchers.Main) {
                            if (myGen != generation.get()) return@withContext
                            releasePlayer()
                            val player = MediaPlayer()
                            mediaPlayer = player
                            try {
                                LyraVoiceManager.configureMediaPlayer(player)
                                player.setDataSource(tempFile.absolutePath)
                                player.setOnPreparedListener { prepared ->
                                    if (myGen != generation.get()) {
                                        releasePlayer()
                                        return@setOnPreparedListener
                                    }
                                    prepared.start()
                                    // Strictly notify playback-start ONLY after MediaPlayer.start()
                                    onStart()
                                }
                                player.setOnCompletionListener {
                                    releasePlayer()
                                    if (myGen == generation.get()) onDone()
                                }
                                player.setOnErrorListener { _, what, extra ->
                                    Log.e(TAG, "MediaPlayer error what=$what extra=$extra voice_id=$voiceId model_id=$MODEL_ID $keyDiag")
                                    releasePlayer()
                                    if (myGen == generation.get()) onError()
                                    true
                                }
                                player.prepareAsync()
                            } catch (e: Exception) {
                                Log.e(TAG, "MediaPlayer setup failed voice_id=$voiceId model_id=$MODEL_ID $keyDiag", e)
                                releasePlayer()
                                if (myGen == generation.get()) onError()
                            }
                        }
                    } else {
                        val errorBody = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                        Log.e(
                            TAG,
                            "ElevenLabs REST FAILED code=$code reason=$reason voice_id=$voiceId model_id=$MODEL_ID $keyDiag body=${errorBody.take(1000)}"
                        )
                        if (code == 401 || code == 403 || code == 1008) {
                            failedAuthKey = apiKey
                        }
                        withContext(Dispatchers.Main) {
                            if (myGen != generation.get()) return@withContext
                            val msg = when (code) {
                                401, 403, 1008 -> "ElevenLabs key invalid ($code) — using phone voice"
                                402 -> "ElevenLabs quota/billing ($code) — using phone voice"
                                429 -> "ElevenLabs rate limit ($code) — using phone voice"
                                else -> "ElevenLabs error ($code) — using phone voice"
                            }
                            runCatching { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
                            onError()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "ElevenLabs REST exception reason=${e.javaClass.simpleName}:${e.message} voice_id=$voiceId model_id=$MODEL_ID $keyDiag",
                    e
                )
                withContext(Dispatchers.Main) {
                    if (myGen == generation.get()) {
                        runCatching {
                            Toast.makeText(context, "ElevenLabs unavailable — using phone voice", Toast.LENGTH_SHORT).show()
                        }
                        onError()
                    }
                }
            }
        }
    }

    override fun stop() {
        generation.incrementAndGet()
        releasePlayer()
    }

    override fun release() {
        generation.incrementAndGet()
        scope.cancel()
        releasePlayer()
    }

    private fun releasePlayer() {
        val current = mediaPlayer
        mediaPlayer = null
        if (current != null) {
            runCatching { if (current.isPlaying) current.stop() }
            runCatching { current.release() }
        }
    }

    /** Strips code blocks, emotion tags ([...]), markdown, syntax symbols, and emojis for clean spoken audio. */
    private fun sanitizeForElevenLabs(raw: String): String {
        val stripped = com.lyra.assistant.ai.EmotionParser.stripForSpeech(raw)
        val sb = StringBuilder(stripped.length)
        var i = 0
        while (i < stripped.length) {
            val cp = stripped.codePointAt(i)
            val type = Character.getType(cp)
            val isEmojiOrSymbol =
                type == Character.OTHER_SYMBOL.toInt() ||
                    type == Character.SURROGATE.toInt() ||
                    cp in 0x1F300..0x1FAFF ||
                    cp in 0x2600..0x27BF ||
                    cp == 0xFE0F ||
                    cp == 0x200D
            if (!isEmojiOrSymbol) {
                sb.appendCodePoint(cp)
            }
            i += Character.charCount(cp)
        }
        return sb.toString().replace(Regex("""\s+"""), " ").trim()
    }
}
