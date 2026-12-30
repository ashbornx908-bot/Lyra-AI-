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
import java.util.concurrent.atomic.AtomicInteger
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
    private var setupTimeoutJob: Job? = null
    private var turnEndJob: Job? = null
    private var playbackWatchdogJob: Job? = null

    private val connected = AtomicBoolean(false)
    private val setupDone = AtomicBoolean(false)
    private val closedByUser = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val playingAudio = AtomicBoolean(false)
    private val turnSeq = AtomicInteger(0)
    private val lastActivityMs = AtomicLong(0L)
    private val lastAudioChunkMs = AtomicLong(0L)
    private val micUnmuteAfterMs = AtomicLong(0L)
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
        val trimmedKey = key.trim()
        if (trimmedKey.isEmpty()) {
            Log.e(TTS_LOG_TAG, "Live WS aborted: empty API key")
            onFallbackNeeded("Gemini API key missing")
            return
        }
        setupDone.set(false)
        setupTimeoutJob?.cancel()
        touchActivity()
        val model = models[modelIndex]
        val voiceId = LyraVoiceManager.GEMINI_LIVE_VOICE_NAME
        val keyHint = "first6=${trimmedKey.take(6)} len=${trimmedKey.length} hasWs=${trimmedKey.any { it.isWhitespace() }}"
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$trimmedKey"
        val request = Request.Builder().url(url).build()
        Log.d(TAG, "Connecting Gemini Live voice_id=$voiceId model_id=$model $keyHint")

        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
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
                if (code != 1000) {
                    Log.e(TTS_LOG_TAG, "WS onClosing code=$code reason=$reason voice_id=$voiceId model_id=$model $keyHint body=")
                }
                ws.close(1000, null)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (code != 1000) {
                    Log.e(TTS_LOG_TAG, "WS onClosed code=$code reason=$reason voice_id=$voiceId model_id=$model $keyHint body=")
                }
                val detail = if (reason.isNotBlank()) "closed($code: ${reason.take(120)})" else "closed($code)"
                handleDisconnect(trimmedKey, detail)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                val httpCode = response?.code
                val httpReason = response?.message.orEmpty()
                val respBody = runCatching { response?.peekBody(1024)?.string().orEmpty() }.getOrDefault("")
                Log.e(
                    TTS_LOG_TAG,
                    "WS onFailure code=$httpCode reason=${httpReason.ifBlank { t.javaClass.simpleName + ":" + t.message }} voice_id=$voiceId model_id=$model $keyHint body=${respBody.take(1000)}"
                )
                val detail = when (httpCode) {
                    401, 403 -> "HTTP $httpCode unauthorized"
                    429 -> "HTTP 429 rate limited"
                    else -> t.message ?: "connection failed"
                }
                handleDisconnect(trimmedKey, detail)
            }
        })
        webSocket = ws
        setupTimeoutJob = scope.launch {
            delay(SETUP_TIMEOUT_MS)
            if (!setupDone.get() && !closedByUser.get()) {
                Log.w(TAG, "Gemini Live setup timeout for model=$model")
                runCatching { ws.cancel() }
                handleDisconnect(key, "setup timeout")
            }
        }
    }

    private fun handleDisconnect(key: String, reason: String) {
        setupTimeoutJob?.cancel()
        setupTimeoutJob = null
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

        if (root.has("error")) {
            val errObj = root.optJSONObject("error")
            val errCode = errObj?.opt("code")?.toString().orEmpty()
            val errMsg = errObj?.optString("message").orEmpty()
                .ifBlank { "live server error" }
            val trimmedKey = apiKey.trim()
            val keyHint = "first6=${trimmedKey.take(6)} len=${trimmedKey.length}"
            val model = models.getOrElse(modelIndex) { models.first() }
            Log.e(
                TTS_LOG_TAG,
                "WS server error code=$errCode reason=$errMsg voice_id=${LyraVoiceManager.GEMINI_LIVE_VOICE_NAME} model_id=$model $keyHint body=${raw.take(1000)}"
            )
            runCatching { ws.close(1000, "server error") }
            handleDisconnect(trimmedKey, errMsg.take(60))
            return
        }

        if (root.has("setupComplete")) {
            setupTimeoutJob?.cancel()
            setupTimeoutJob = null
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
            turnSeq.incrementAndGet()
            turnEndJob?.cancel()
            interruptPlayback()
            micUnmuteAfterMs.set(System.currentTimeMillis() + BARGE_IN_COOLDOWN_MS)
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
            schedulePostPlaybackCooldown(POST_PLAYBACK_COOLDOWN_MS)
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
        recordJob = scope.launch {
            val sampleRate = 16_000
            val chunkBytes = 960 // 30 ms of 16 kHz, 16-bit mono PCM
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(chunkBytes * 2)

            // Retry up to 3 times in case Vosk or SpeechRecognizer is still releasing the mic
            var recorder: AudioRecord? = null
            for (attempt in 1..3) {
                if (!isActive || !setupDone.get() || closedByUser.get()) return@launch
                val candidate = runCatching {
                    AudioRecord(
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf
                    )
                }.getOrNull()
                if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                    recorder = candidate
                    break
                }
                runCatching { candidate?.release() }
                Log.w(TAG, "AudioRecord init attempt $attempt failed")
                delay(250L)
            }

            if (recorder == null) {
                Log.e(TAG, "AudioRecord unavailable — falling back to SpeechRecognizer")
                handleDisconnect(apiKey.trim(), "mic unavailable")
                return@launch
            }

            audioRecord = recorder
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = runCatching {
                    AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
                }.getOrNull()
            }
            val started = runCatching { recorder.startRecording() }.isSuccess
            if (!started) {
                Log.e(TAG, "AudioRecord.startRecording failed — falling back to SpeechRecognizer")
                handleDisconnect(apiKey.trim(), "mic start failed")
                return@launch
            }

            val buf = ByteArray(chunkBytes)
            while (isActive && setupDone.get() && !closedByUser.get()) {
                val read = recorder.read(buf, 0, buf.size)
                if (read <= 0) {
                    delay(10L)
                    continue
                }
                // Strictly mute/gate mic while muted, while Lyra is speaking, or during the 600ms post-playback cooldown
                // so speaker audio / lingering echo is NEVER streamed back to Gemini WebSocket.
                if (muted.get() || playingAudio.get() || System.currentTimeMillis() < micUnmuteAfterMs.get()) {
                    continue
                }
                if (hasVoiceEnergy(buf, read, threshold = 2400)) {
                    touchActivity()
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
                val sent = webSocket?.send(msg.toString()) ?: false
                if (!sent && setupDone.get() && !closedByUser.get()) {
                    Log.w(TAG, "WebSocket send returned false — ending audio capture")
                    break
                }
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
        lastAudioChunkMs.set(System.currentTimeMillis())
        turnEndJob?.cancel()
        turnEndJob = null
        if (!playingAudio.getAndSet(true)) {
            onState(LyraState.SPEAKING)
            startPlaybackWatchdog()
        }
        synchronized(trackLock) {
            val track = audioTrack ?: return
            runCatching { track.write(pcm, 0, pcm.size) }
        }
    }

    private fun schedulePostPlaybackCooldown(cooldownMs: Long) {
        val seq = turnSeq.incrementAndGet()
        val unmuteAt = System.currentTimeMillis() + cooldownMs
        micUnmuteAfterMs.set(unmuteAt)
        turnEndJob?.cancel()
        turnEndJob = scope.launch {
            delay(cooldownMs)
            if (seq != turnSeq.get() || closedByUser.get()) return@launch
            if (System.currentTimeMillis() - lastAudioChunkMs.get() >= cooldownMs - 50L) {
                playingAudio.set(false)
                captionBuilder.setLength(0)
                turnEmotionLocked.set(false)
                if (setupDone.get()) {
                    onState(LyraState.LISTENING)
                }
            }
        }
    }

    /** Prevents playingAudio from ever getting stuck true if turnComplete is dropped mid-stream. */
    private fun startPlaybackWatchdog() {
        playbackWatchdogJob?.cancel()
        playbackWatchdogJob = scope.launch {
            while (isActive && playingAudio.get() && !closedByUser.get()) {
                delay(400L)
                if (playingAudio.get() &&
                    turnEndJob == null &&
                    System.currentTimeMillis() - lastAudioChunkMs.get() > PLAYBACK_STALL_TIMEOUT_MS
                ) {
                    Log.w(TAG, "Playback watchdog clearing stuck playingAudio flag")
                    schedulePostPlaybackCooldown(POST_PLAYBACK_COOLDOWN_MS)
                    break
                }
            }
        }
    }

    /** Public tap-to-interrupt hook: flushes AudioTrack immediately and resumes LISTENING. */
    fun bargeIn() {
        turnSeq.incrementAndGet()
        turnEndJob?.cancel()
        turnEndJob = null
        interruptPlayback()
        micUnmuteAfterMs.set(System.currentTimeMillis() + BARGE_IN_COOLDOWN_MS)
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
        turnSeq.incrementAndGet()
        turnEndJob?.cancel()
        turnEndJob = null
        playbackWatchdogJob?.cancel()
        playbackWatchdogJob = null
        playingAudio.set(false)
        micUnmuteAfterMs.set(0L)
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
        setupTimeoutJob?.cancel()
        setupTimeoutJob = null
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
        private const val TTS_LOG_TAG = "LyraTTS"
        private const val IDLE_TIMEOUT_MS = 90_000L // under 120 s for battery savings
        private const val SETUP_TIMEOUT_MS = 10_000L
        private const val POST_PLAYBACK_COOLDOWN_MS = 600L
        private const val BARGE_IN_COOLDOWN_MS = 250L
        private const val PLAYBACK_STALL_TIMEOUT_MS = 1_800L
    }
}
