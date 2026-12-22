package com.shiney.ai

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private class ElevenLabsException(
    val code: Int,
    val body: String
) : Exception("ElevenLabs HTTP $code: $body")

/**
 * ElevenLabs primary voice. On a blank key, HTTP 401/402/429, or a network failure it
 * transparently falls back to Android TextToSpeech (Hindi/Indian English). Every
 * non-2xx response is logged with its exact status and body.
 */
class ElevenLabsSynthesizer(
    private val context: android.content.Context,
    private val apiStore: ShineyApiStore
) : SpeechSynthesizer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val androidTts = AndroidTextToSpeech(context)
    private var mediaPlayer: MediaPlayer? = null
    private var playbackGeneration = 0

    override fun speak(text: String, onDone: () -> Unit) {
        val clean = cleanForTts(text)
        if (clean.isEmpty()) {
            onDone()
            return
        }

        val apiKey = apiStore.getElevenLabsKey()
        if (apiKey == null) {
            androidTts.speak(clean, onDone)
            return
        }

        val voiceId = apiStore.getElevenLabsVoiceId()
        val model = apiStore.getElevenLabsModel()
        val generation = ++playbackGeneration

        scope.launch {
            try {
                val audio = requestAudio(apiKey, voiceId, model, clean)
                withContext(Dispatchers.Main) {
                    if (generation != playbackGeneration) return@withContext
                    playAudio(audio) {
                        if (generation == playbackGeneration) onDone()
                    }
                }
            } catch (e: ElevenLabsException) {
                Log.e(TAG, "ElevenLabs TTS HTTP ${e.code} voiceId=$voiceId model=$model body=${e.body.take(1000)}")
                val shouldFallback = e.code == 401 || e.code == 402 || e.code == 429
                withContext(Dispatchers.Main) {
                    if (generation != playbackGeneration) return@withContext
                    if (shouldFallback) androidTts.speak(clean, onDone) else onDone()
                }
            } catch (e: Exception) {
                Log.e(TAG, "ElevenLabs TTS network/IO failure voiceId=$voiceId model=$model", e)
                withContext(Dispatchers.Main) {
                    if (generation == playbackGeneration) androidTts.speak(clean, onDone)
                }
            }
        }
    }

    private fun requestAudio(apiKey: String, voiceId: String, model: String, text: String): ByteArray {
        val url = URL("https://api.elevenlabs.io/v1/text-to-speech/$voiceId")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("xi-api-key", apiKey.trim())
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "audio/mpeg")
        }

        val payload = JSONObject()
            .put("text", text)
            .put("model_id", model)
            .put(
                "voice_settings",
                JSONObject()
                    .put("stability", 0.45)
                    .put("similarity_boost", 0.78)
            )

        try {
            conn.outputStream.use { output ->
                output.write(payload.toString().toByteArray(Charsets.UTF_8))
            }

            val code = conn.responseCode
            if (code in 200..299) {
                val audio = conn.inputStream.use { it.readBytes() }
                if (audio.size < 100) {
                    throw ElevenLabsException(code, "empty audio (${audio.size} bytes)")
                }
                return audio
            }

            val body = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            throw ElevenLabsException(code, body)
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun playAudio(audio: ByteArray, onDone: () -> Unit) {
        releaseMediaPlayer()
        val file = File(context.cacheDir, "shiney_reply.mp3")
        try {
            file.writeBytes(audio)
        } catch (e: Exception) {
            Log.e(TAG, "Could not cache ElevenLabs audio", e)
            onDone()
            return
        }

        val player = MediaPlayer()
        mediaPlayer = player
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        player.setOnCompletionListener {
            releaseMediaPlayer()
            onDone()
        }
        player.setOnErrorListener { _, what, extra ->
            Log.e(TAG, "MediaPlayer error what=$what extra=$extra")
            releaseMediaPlayer()
            onDone()
            true
        }
        try {
            player.setDataSource(file.absolutePath)
            player.prepare()
            player.start()
        } catch (e: Exception) {
            Log.e(TAG, "Could not play ElevenLabs audio", e)
            releaseMediaPlayer()
            onDone()
        }
    }

    override fun stop() {
        playbackGeneration++
        releaseMediaPlayer()
        androidTts.stop()
    }

    override fun release() {
        playbackGeneration++
        scope.cancel()
        releaseMediaPlayer()
        androidTts.release()
    }

    private fun releaseMediaPlayer() {
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }

    private fun cleanForTts(raw: String): String {
        val withoutTags = raw.replace(Regex("\\[[A-Z_]+]"), "")
        val builder = StringBuilder()
        var index = 0
        while (index < withoutTags.length) {
            val codePoint = withoutTags.codePointAt(index)
            val type = Character.getType(codePoint)
            if (type != Character.OTHER_SYMBOL.toInt() && type != Character.SURROGATE.toInt()) {
                builder.appendCodePoint(codePoint)
            }
            index += Character.charCount(codePoint)
        }
        return builder.toString().replace(Regex("\\s+"), " ").trim()
    }

    companion object {
        private const val TAG = "ShineyElevenLabs"
    }
}