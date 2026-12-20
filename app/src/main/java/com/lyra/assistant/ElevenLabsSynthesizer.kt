package com.lyra.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.widget.Toast
import com.lyra.assistant.ai.SpeechSynthesizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class ElevenLabsSynthesizer(private val context: Context) : SpeechSynthesizer {

    companion object {
        const val DEFAULT_VOICE_ID = "RABOvaPec1ymXz02oDQi" // Anika
        private const val MODEL_ID = "eleven_multilingual_v2"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaPlayer: MediaPlayer? = null

    override fun speak(text: String, onDone: () -> Unit) {
        val prefs = context.getSharedPreferences("lyra_prefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("elevenlabs_api_key", "") ?: ""
        val voiceId = prefs.getString("elevenlabs_voice_id", DEFAULT_VOICE_ID) ?: DEFAULT_VOICE_ID

        if (apiKey.isBlank()) {
            Toast.makeText(context, "ElevenLabs API key missing in app settings!", Toast.LENGTH_LONG).show()
            onDone()
            return
        }

        scope.launch {
            try {
                val url = URL("https://api.elevenlabs.io/v1/text-to-speech/$voiceId")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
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

                if (conn.responseCode in 200..299) {
                    val tempFile = File(context.cacheDir, "lyra_reply.mp3")
                    conn.inputStream.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    withContext(Dispatchers.Main) {
                        if (tempFile.length() < 100L) {
                            Toast.makeText(context, "ElevenLabs returned empty audio (${tempFile.length()} bytes)", Toast.LENGTH_LONG).show()
                            onDone()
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
                            setOnErrorListener { _, what, extra ->
                                Toast.makeText(context, "MediaPlayer error: $what/$extra", Toast.LENGTH_LONG).show()
                                onDone()
                                true
                            }
                            setOnCompletionListener { onDone() }
                            prepare()
                            start()
                        }
                    }
                } else {
                    val code = conn.responseCode
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "ElevenLabs error: HTTP $code", Toast.LENGTH_LONG).show()
                        onDone()
                    }
                }
                conn.disconnect()
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                        Toast.makeText(context, "ElevenLabs failed: ${e.message}", Toast.LENGTH_LONG).show()
                        onDone()
                    }
            }
        }
    }

    override fun stop() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {}
    }

    override fun release() {
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {}
        mediaPlayer = null
    }
}
