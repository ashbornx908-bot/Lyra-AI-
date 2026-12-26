package com.lyra.assistant.ai

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.util.Base64
import android.util.Log
import com.lyra.assistant.ui.LyraState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Lightweight Gemini Live API (BidiGenerateContent) WebSocket client optimized
 * for Android 14 / 4 GB RAM devices:
 * - Captures 16 kHz, 16-bit mono PCM in ~30 ms chunks (960 bytes) via AudioRecord
 *   and streams them as realtimeInput.audio (audio/pcm;rate=16000).
 * - Plays returned 24 kHz, 16-bit mono PCM immediately via AudioTrack.
 * - Supports barge-in (flushes AudioTrack on serverContent.interrupted or speech).
 * - Supports rate-limited <= 1 FPS JPEG vision frames via realtimeInput.video.
 * - Executes tool calls in the background (AccessibilityService etc.) without
 *   bringing MainActivity to the foreground.
 * - Auto-disconnects after 90 s idle to protect battery and RAM.
 */
class GeminiLiveClient(
    private val apiKey: String,
    private val tools: ToolExecutor,
    private val onState: (LyraState) -> Unit,
    private val onCaption: (String) -> Unit,
    private val onConnectionChanged: (Boolean) -> Unit,
    private val onFallbackNeeded: (String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val models = listOf(
        "models/gemini-live-1",
        "models/gemini-live-duplex-1",
        "models/gemini-2.0-flash-exp"
    )
    private var modelIndex = 0
    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var audioTrack: AudioTrack? = null
    private val trackLock = Any()
    private var recordJob: Job? = null
    private var idleJob: Job? = null

    private val connected = AtomicBoolean(false)
    private val setupDone = AtomicBoolean(false)
    private val closedByUser = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val playingAudio = AtomicBoolean(false)
    private val lastActivityMs = AtomicLong(0L)
    private val lastVideoFrameMs = AtomicLong(0L)
    private val turnEmotionLocked = AtomicBoolean(false)
    private val captionBuilder = StringBuilder()

    fun isConnected(): Boolean = connected.get()

    fun setMuted(value: Boolean) {
        muted.set(value)
        if (!value) touchActivity()
    }

    fun isMuted(): Boolean = muted.get()

    fun connect() {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            onFallbackNeeded("Gemini API key missing")
            return
        }
        closedByUser.set(false)
        modelIndex = 0
        connectWithCurrentModel(key)
    }

    private fun connectWithCurrentModel(key: String) {
        if (closedByUser.get()) return
        setupDone.set(false)
        touchActivity()
        val model = models[modelIndex]
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$key"
        val request = Request.Builder().url(url).build()
        Log.d(TAG, "Connecting Gemini Live model=$model")

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                connected.set(true)
                touchActivity()
                sendSetup(ws, model)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleServerMessage(ws, text)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                handleServerMessage(ws, bytes.utf8())
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(1000, null)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                handleDisconnect(key, "closed($code)")
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "Live WS failure: ${t.javaClass.simpleName} ${response?.code ?: ""}")
                handleDisconnect(key, t.message ?: "connection failed")
            }
        })
    }

    private fun handleDisconnect(key: String, reason: String) {
        val hadSetup = setupDone.getAndSet(false)
        connected.set(false)
        stopAudioCapture()
        stopAudioPlayback()
        onConnectionChanged(false)
        if (closedByUser.get()) return

        if (!hadSetup && modelIndex < models.lastIndex) {
            modelIndex += 1
            scope.launch {
                delay(350L)
                connectWithCurrentModel(key)
            }
            return
        }
        onState(LyraState.IDLE)
        onFallbackNeeded(reason)
    }

    private fun sendSetup(ws: WebSocket, model: String) {
        val setup = JSONObject()
            .put("model", model)
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", LyraVoiceManager.GEMINI_LIVE_VOICE_NAME)
                            )
                        )
                    )
                    .put("temperature", 0.7)
            )
            .put("outputAudioTranscription", JSONObject())
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            LYRA_SYSTEM_PROMPT.replace(
                                Regex("""EMOTION TAG RULE[\s\S]*?sentence\.\s*"""),
                                ""
                            ) + "\nNever output bracketed tags like [HAPPY] or [PLAYFUL] in spoken audio or transcripts."
                        )
                    )
                )
            )
            .put(
                "tools",
                JSONArray().put(JSONObject().put("functionDeclarations", LyraTools.declarations()))
            )
        ws.send(JSONObject().put("setup", setup).toString())
    }

    private fun handleServerMessage(ws: WebSocket, raw: String) {
        touchActivity()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return

        if (root.has("setupComplete")) {
            setupDone.set(true)
            onConnectionChanged(true)
            onState(LyraState.LISTENING)
            startAudioPlayback()
            startAudioCapture()
            startIdleWatchdog()
            return
        }

        // Handle tool calls from Live API right in the background
        root.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            scope.launch {
                val responses = JSONArray()
                onState(LyraState.AUTOMATING)
                for (i in 0 until calls.length()) {
                    val call = calls.optJSONObject(i) ?: continue
                    val id = call.optString("id")
                    val name = call.optString("name")
                    val args = call.optJSONObject("args") ?: JSONObject()
                    val output = try {
                        tools.execute(name, args)
                    } catch (e: Exception) {
                        "error: ${e.message ?: "tool failed"}"
                    }
                    val resp = JSONObject()
                        .put("name", name)
                        .put("response", JSONObject().put("result", output))
                    if (id.isNotEmpty()) resp.put("id", id)
                    responses.put(resp)
                }
                ws.send(
                    JSONObject()
                        .put("toolResponse", JSONObject().put("functionResponses", responses))
                        .toString()
                )
                onState(if (playingAudio.get()) LyraState.SPEAKING else LyraState.LISTENING)
            }
            return
        }

        val serverContent = root.optJSONObject("serverContent") ?: return

        if (serverContent.optBoolean("interrupted", false)) {
            interruptPlayback()
            captionBuilder.setLength(0)
            turnEmotionLocked.set(false)
            onState(LyraState.LISTENING)
            return
        }

        serverContent.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let { chunk ->
            emitCleanStreamingCaption(chunk)
        }

        serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                part.optString("text").takeIf { it.isNotEmpty() }?.let { t ->
                    emitCleanStreamingCaption(t)
                }
                val inline = part.optJSONObject("inlineData") ?: continue
                val mime = inline.optString("mimeType")
                val data = inline.optString("data")
                if (mime.startsWith("audio/pcm") && data.isNotEmpty()) {
                    val pcm = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull() ?: continue
                    playPcmChunk(pcm)
                }
            }
        }

        if (serverContent.optBoolean("turnComplete", false)) {
            playingAudio.set(false)
            captionBuilder.setLength(0)
            turnEmotionLocked.set(false)
            onState(LyraState.LISTENING)
        }
    }

    private fun emitCleanStreamingCaption(chunk: String) {
        captionBuilder.append(chunk)
        if (captionBuilder.length > 260) {
            captionBuilder.delete(0, captionBuilder.length - 260)
        }
        val raw = captionBuilder.toString()
        if (!turnEmotionLocked.get() && raw.contains(']')) {
            val parsed = EmotionParser.parse(raw)
            if (parsed.emotion != LyraEmotion.NEUTRAL) {
                com.lyra.assistant.ui.LyraOverlayBus.emotion.value = parsed.emotion
                turnEmotionLocked.set(true)
            }
        }
        val clean = EmotionParser.stripAllTags(raw)
        if (clean.isNotEmpty()) {
            onCaption(clean)
        }
    }

    /** Sends a compressed JPEG frame at max 1 FPS (realtimeInput.video). */
    fun sendJpegFrame(jpegBytes: ByteArray) {
        if (!setupDone.get() || jpegBytes.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastVideoFrameMs.get() < 1_000L) return
        lastVideoFrameMs.set(now)
        touchActivity()
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "video",
                JSONObject()
                    .put("mimeType", "image/jpeg")
                    .put("data", b64)
            )
        )
        webSocket?.send(payload.toString())
    }

    fun sendText(text: String) {
        if (!setupDone.get() || text.isBlank()) return
        touchActivity()
        val payload = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", text)))
                    )
                )
                .put("turnComplete", true)
        )
        webSocket?.send(payload.toString())
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCapture() {
        stopAudioCapture()
        val sampleRate = 16_000
        val chunkBytes = 960 // 30 ms of 16 kHz, 16-bit mono PCM
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(chunkBytes * 2)

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
        }.getOrNull() ?: return

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return
        }
        audioRecord = recorder
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching {
                AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        recorder.startRecording()

        recordJob = scope.launch {
            val buf = ByteArray(chunkBytes)
            var bargeInFrames = 0
            while (isActive && setupDone.get()) {
                val read = recorder.read(buf, 0, buf.size)
                if (read <= 0) {
                    delay(10L)
                    continue
                }
                if (muted.get()) {
                    bargeInFrames = 0
                    continue
                }
                val isPlaying = playingAudio.get()
                if (isPlaying) {
                    // Require sustained high energy across 3 consecutive frames (~90ms) so Lyra's
                    // own speaker audio never triggers self-interruption or echoes back into Gemini.
                    if (hasVoiceEnergy(buf, read, threshold = 5200)) {
                        bargeInFrames += 1
                        if (bargeInFrames >= 3) {
                            bargeInFrames = 0
                            touchActivity()
                            interruptPlayback()
                            onState(LyraState.LISTENING)
                        } else {
                            continue
                        }
                    } else {
                        bargeInFrames = 0
                        continue
                    }
                } else {
                    bargeInFrames = 0
                    if (hasVoiceEnergy(buf, read, threshold = 2400)) {
                        touchActivity()
                    }
                }
                val chunk = if (read == buf.size) buf else buf.copyOf(read)
                val b64 = Base64.encodeToString(chunk, Base64.NO_WRAP)
                val msg = JSONObject().put(
                    "realtimeInput",
                    JSONObject().put(
                        "audio",
                        JSONObject()
                            .put("mimeType", "audio/pcm;rate=16000")
                            .put("data", b64)
                    )
                )
                webSocket?.send(msg.toString())
            }
        }
    }

    private fun hasVoiceEnergy(pcm: ByteArray, length: Int, threshold: Int = 2400): Boolean {
        var peak = 0
        var i = 0
        while (i + 1 < length) {
            val sample = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            val signed = sample.toShort().toInt()
            val amp = abs(signed)
            if (amp > peak) peak = amp
            i += 2
        }
        return peak > threshold
    }

    private fun startAudioPlayback() {
        stopAudioPlayback()
        val sampleRate = 24_000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(19_200)

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(LyraVoiceManager.speechAudioAttributes())
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: return

        LyraVoiceManager.configureAudioTrack(track)
        synchronized(trackLock) {
            audioTrack = track
            track.play()
        }
    }

    private fun playPcmChunk(pcm: ByteArray) {
        if (!playingAudio.getAndSet(true)) {
            onState(LyraState.SPEAKING)
        }
        synchronized(trackLock) {
            val track = audioTrack ?: return
            runCatching { track.write(pcm, 0, pcm.size) }
        }
    }

    /** Public tap-to-interrupt hook: flushes AudioTrack immediately and resumes LISTENING. */
    fun bargeIn() {
        interruptPlayback()
        captionBuilder.setLength(0)
        turnEmotionLocked.set(false)
        if (setupDone.get()) {
            onState(LyraState.LISTENING)
        }
    }

    private fun interruptPlayback() {
        playingAudio.set(false)
        synchronized(trackLock) {
            audioTrack?.let { track ->
                runCatching {
                    track.pause()
                    track.flush()
                    track.play()
                }
            }
        }
    }

    private fun startIdleWatchdog() {
        idleJob?.cancel()
        idleJob = scope.launch {
            while (isActive && connected.get()) {
                delay(10_000L)
                if (System.currentTimeMillis() - lastActivityMs.get() > IDLE_TIMEOUT_MS) {
                    Log.d(TAG, "Gemini Live idle timeout reached, closing cleanly")
                    disconnect()
                    onFallbackNeeded("Idle timeout")
                    break
                }
            }
        }
    }

    private fun touchActivity() {
        lastActivityMs.set(System.currentTimeMillis())
    }

    private fun stopAudioCapture() {
        recordJob?.cancel()
        recordJob = null
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
    }

    private fun stopAudioPlayback() {
        playingAudio.set(false)
        synchronized(trackLock) {
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
            runCatching { audioTrack?.stop() }
            runCatching { audioTrack?.release() }
            audioTrack = null
        }
    }

    fun disconnect() {
        closedByUser.set(true)
        setupDone.set(false)
        connected.set(false)
        idleJob?.cancel()
        idleJob = null
        stopAudioCapture()
        stopAudioPlayback()
        runCatching { webSocket?.close(1000, "client disconnect") }
        webSocket = null
        onConnectionChanged(false)
        onState(LyraState.IDLE)
    }

    fun release() {
        disconnect()
        scope.cancel()
        httpClient.dispatcher.executorService.shutdown()
    }

    companion object {
        private const val TAG = "GeminiLiveClient"
        private const val IDLE_TIMEOUT_MS = 90_000L // under 120 s for battery savings
    }
}
