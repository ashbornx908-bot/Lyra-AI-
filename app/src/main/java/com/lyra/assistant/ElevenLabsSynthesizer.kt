package com.lyra.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import android.widget.Toast
import com.lyra.assistant.ai.SpeechSynthesizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.io.readText

class ElevenLabsSynthesizer(private val context: Context) : SpeechSynthesizer {

    companion object {
        const val DEFAULT_VOICE_ID = "zSmsjFGHDeq7I5MQEsJs" // Anika
        private const val MODEL_ID = "eleven_multilingual_v2"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaPlayer: MediaPlayer? = null
    @Volatile
    private var failedAuthKey: String? = null

    override fun speak(text: String, onDone: () -> Unit) {
        speak(text, onDone, onError = onDone)
    }

    override fun speak(text: String, onDone: () -> Unit, onError: () -> Unit) {
        val prefs = context.getSharedPreferences("lyra_prefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("elevenlabs_api_key", "")?.trim().orEmpty()
        val voiceId = DEFAULT_VOICE_ID

        if (apiKey.isBlank() || apiKey == failedAuthKey) {
            onError()
            return
        }

        scope.launch {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("https://api.elevenlabs.io/v1/text-to-speech/$voiceId")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 20_000
                    setRequestProperty("xi-api-key", apiKey)
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "audio/mpeg")
                    doOutput = true
                }

                val body = JSONObject().apply {
                    put("text", text)
                    put("model_id", MODEL_ID)
                    put("voice_settings", JSONObject().apply {
                        put("stability", 0.45)
                        put("similarity_boost", 0.78)
                        put("style", 0.20)
                        put("use_speaker_boost", true)
                    })
                }

                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                Log.d("ElevenLabsSynthesizer", "TTS request voiceId=$voiceId code=$code")

                if (code in 200..299) {
                    val tempFile = File(context.cacheDir, "lyra_reply.mp3")
                    conn.inputStream.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    withContext(Dispatchers.Main) {
                        if (tempFile.length() < 100L) {
                            tempFile.delete()
                            onError()
                            return@withContext
                        }
                        mediaPlayer?.release()
                        mediaPlayer = MediaPlayer().apply {
                            setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build()
                            )
                            setDataSource(tempFile.absolutePath)
                            setOnErrorListener { _, _, _ ->
                                onError()
                                true
                            }
                            setOnCompletionListener { onDone() }
                            prepare()
                            start()
                        }
                    }
                } else {
                    Log.e("ElevenLabsSynthesizer", "TTS failed HTTP $code for voiceId=$voiceId")
                    if (code == 401 || code == 403) {
                        failedAuthKey = apiKey
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                context,
                                "ElevenLabs key invalid ($code) — switched to phone female voice. Update/clear key in Settings.",
                                Toast.LENGTH_LONG
                            ).show()
                            onError()
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "ElevenLabs error ($code), using phone voice", Toast.LENGTH_SHORT).show()
                            onError()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("ElevenLabsSynthesizer", "TTS request failed voiceId=$voiceId", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "ElevenLabs unavailable, using phone voice", Toast.LENGTH_SHORT).show()
                    onError()
                }
            } finally {
                conn?.disconnect()
            }
        }
    }

    override fun stop() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {}
    }

    override fun release() {
        scope.cancel()
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }
}
