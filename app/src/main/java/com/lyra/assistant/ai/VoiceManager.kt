package com.lyra.assistant.ai

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale

interface SpeechSynthesizer {
    fun speak(text: String, onDone: () -> Unit)
    fun speak(text: String, onDone: () -> Unit, onError: () -> Unit) = speak(text, onDone)
    fun speak(text: String, onStart: () -> Unit, onDone: () -> Unit, onError: () -> Unit) {
        onStart()
        speak(text, onDone, onError)
    }
    fun stop()
    fun release()
}

class VoiceManager(
    context: Context,
    private val onSpeechResult: (String) -> Unit,
    private val onFailure: (String) -> Unit,
    private val onSpeakingDone: () -> Unit,
    private val externalSynthesizer: SpeechSynthesizer? = null,
    private val moodProvider: () -> MoodState = { MoodState.BADHIYA },
    private val onSpeakingStart: () -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ttsReady = false
    private var tts: TextToSpeech? = null
    @Volatile
    private var isSpeaking = false
    private val speakSeq = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile
    private var activeBaseId: String = ""

    /** Hands-free continuous listening mode (auto-restarts after results & recoverable errors). */
    @Volatile
    var isContinuousMode: Boolean = false
    /** True strictly while SpeechRecognizer has an active listening session (prevents ERROR_RECOGNIZER_BUSY). */
    @Volatile
    private var isListening: Boolean = false
    /** Prevents duplicate onResults callbacks emitted by Android SpeechRecognizer for the same session. */
    @Volatile
    private var sessionHandled: Boolean = false
    private var lastCallbackText: String = ""
    private var lastCallbackMs: Long = 0L
    @Volatile
    private var lastSpeakingDoneMs: Long = 0L
    private var pendingSpeakRunnable: Runnable? = null
    @Volatile
    private var ttsInitFailed = false
    private data class PendingTtsFallback(val text: String, val emotion: LyraEmotion, val seq: Int)
    @Volatile
    private var pendingTtsFallback: PendingTtsFallback? = null
    private val ttsInitTimeoutRunnable: Runnable = Runnable {
        val pending = pendingTtsFallback ?: return@Runnable
        pendingTtsFallback = null
        if (pending.seq == speakSeq.get()) {
            Log.e(TTS_LOG_TAG, "Android TTS fallback timed out waiting for engine init — ending turn cleanly")
            finishSpeakingAndMaybeRestart()
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post(block)
    }

    private val restartRunnable = Runnable {
        if (isContinuousMode && !isSpeaking && !isListening) {
            startListening()
        }
    }

    private fun scheduleRestartIfContinuous(delayMs: Long = POST_PLAYBACK_COOLDOWN_MS) {
        runOnMain {
            mainHandler.removeCallbacks(restartRunnable)
            if (isContinuousMode && !isSpeaking) {
                mainHandler.postDelayed(restartRunnable, delayMs)
            }
        }
    }

    /** Immediately cancels SpeechRecognizer and clears pending restarts on the Main thread. */
    fun pauseListening() {
        runOnMain {
            mainHandler.removeCallbacks(restartRunnable)
            isListening = false
            sessionHandled = true
            runCatching { recognizer?.cancel() }
        }
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!isSpeaking) {
                isListening = true
                sessionHandled = false
            }
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            isListening = false
        }
        override fun onError(error: Int) {
            isListening = false
            // Strictly ignore mic errors while TTS is speaking to prevent echo loops
            if (isSpeaking) return
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    isContinuousMode = false
                    pauseListening()
                    onFailure("Mic permission enable karo")
                }
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    if (isContinuousMode) {
                        scheduleRestartIfContinuous(400L)
                    } else {
                        onFailure("Sun nahi paayi, dobara bolo")
                    }
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT -> {
                    pauseListening()
                    if (isContinuousMode) {
                        scheduleRestartIfContinuous(700L)
                    } else {
                        onFailure("Sun nahi paayi, dobara bolo")
                    }
                }
                SpeechRecognizer.ERROR_AUDIO,
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER -> {
                    pauseListening()
                    if (isContinuousMode) {
                        scheduleRestartIfContinuous(1000L)
                    } else {
                        onFailure("Sun nahi paayi, dobara bolo")
                    }
                }
                else -> {
                    pauseListening()
                    if (isContinuousMode) scheduleRestartIfContinuous(700L)
                    else onFailure("Sun nahi paayi, dobara bolo")
                }
            }
        }
        override fun onResults(results: Bundle?) {
            // Strictly ignore duplicate or speaking-state callbacks from the recognizer itself
            if (isSpeaking || sessionHandled) return
            sessionHandled = true
            isListening = false
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            pendingTranscript = ""
            if (text.isEmpty()) {
                if (isContinuousMode) scheduleRestartIfContinuous(400L)
                else onFailure("Sun nahi paayi, dobara bolo")
                return
            }
            val now = System.currentTimeMillis()
            if (text.equals(lastCallbackText, ignoreCase = true) && now - lastCallbackMs < 1200L) {
                return
            }
            lastCallbackText = text
            lastCallbackMs = now
            // Cancel mic and clear transcript buffer immediately BEFORE dispatching to LyraBrain
            pendingTranscript = ""
            pauseListening()
            onSpeechResult(text)
        }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    @Volatile
    private var pendingTranscript: String = ""

    private val recognizer: SpeechRecognizer? =
        if (SpeechRecognizer.isRecognitionAvailable(appContext)) {
            SpeechRecognizer.createSpeechRecognizer(appContext).also { it.setRecognitionListener(recognitionListener) }
        } else null

    init {
        if (true) {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@TextToSpeech
                    configureExpressiveHindiVoice(engine)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (activeBaseId.isNotEmpty() && utteranceId?.startsWith(activeBaseId) == false) return
                            isSpeaking = true
                            pauseListening()
                            mainHandler.post { onSpeakingStart() }
                        }
                        override fun onDone(utteranceId: String?) {
                            if (activeBaseId.isNotEmpty() && utteranceId?.startsWith(activeBaseId) == false) return
                            if (utteranceId?.endsWith("-final") == false) return
                            finishSpeakingAndMaybeRestart()
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (activeBaseId.isNotEmpty() && utteranceId?.startsWith(activeBaseId) == false) return
                            finishSpeakingAndMaybeRestart()
                        }
                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (activeBaseId.isNotEmpty() && utteranceId?.startsWith(activeBaseId) == false) return
                            Log.e(TTS_LOG_TAG, "Android TTS utterance error code=$errorCode id=$utteranceId")
                            finishSpeakingAndMaybeRestart()
                        }
                    })
                    ttsReady = true
                    ttsInitFailed = false
                    val pending = pendingTtsFallback
                    pendingTtsFallback = null
                    mainHandler.removeCallbacks(ttsInitTimeoutRunnable)
                    if (pending != null && pending.seq == speakSeq.get()) {
                        mainHandler.post { speakWithAndroidTts(pending.text, pending.emotion, pending.seq) }
                    }
                } else {
                    ttsInitFailed = true
                    Log.e(TTS_LOG_TAG, "Android TextToSpeech init FAILED status=$status")
                    val pending = pendingTtsFallback
                    pendingTtsFallback = null
                    mainHandler.removeCallbacks(ttsInitTimeoutRunnable)
                    if (pending != null && pending.seq == speakSeq.get()) {
                        finishSpeakingAndMaybeRestart()
                    }
                }
            }
        }
    }

    private fun finishSpeakingAndMaybeRestart() {
        isSpeaking = false
        lastCallbackText = ""
        lastCallbackMs = 0L
        lastSpeakingDoneMs = System.currentTimeMillis()
        LyraVoiceManager.abandonSpeechFocus(appContext)
        mainHandler.post {
            onSpeakingDone()
            scheduleRestartIfContinuous(POST_PLAYBACK_COOLDOWN_MS)
        }
    }

    private fun configureExpressiveHindiVoice(engine: TextToSpeech) {
        LyraVoiceManager.configureTts(engine)
    }

    fun startListening() {
        runOnMain {
            val speech = recognizer ?: run {
                onFailure("Is phone par speech recognition available nahi hai")
                return@runOnMain
            }
            if (isSpeaking) return@runOnMain
            val sinceDone = System.currentTimeMillis() - lastSpeakingDoneMs
            if (lastSpeakingDoneMs > 0L && sinceDone < POST_PLAYBACK_COOLDOWN_MS) {
                if (isContinuousMode) {
                    scheduleRestartIfContinuous(POST_PLAYBACK_COOLDOWN_MS - sinceDone)
                }
                return@runOnMain
            }
            mainHandler.removeCallbacks(restartRunnable)
            if (isListening) {
                isListening = false
                runCatching { speech.cancel() }
            }
            sessionHandled = false
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            isListening = true
            runCatching { speech.startListening(intent) }.onFailure {
                isListening = false
                runCatching { speech.cancel() }
                if (isContinuousMode) scheduleRestartIfContinuous(700L)
                else onFailure("Mic start nahi ho paaya")
            }
        }
    }

    fun stopContinuousListening() {
        isContinuousMode = false
        pauseListening()
    }

    /** Tap-to-interrupt: immediately stops TTS/ElevenLabs playback without ending the app session. */
    fun stopSpeaking() {
        speakSeq.incrementAndGet()
        activeBaseId = ""
        isSpeaking = false
        pendingTtsFallback = null
        mainHandler.removeCallbacks(ttsInitTimeoutRunnable)
        pendingSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSpeakRunnable = null
        mainHandler.removeCallbacks(restartRunnable)
        runCatching { externalSynthesizer?.stop() }
        runCatching { tts?.stop() }
        LyraVoiceManager.abandonSpeechFocus(appContext)
        mainHandler.post { onSpeakingDone() }
    }

    /** Tap-to-interrupt barge-in: immediately halts TTS, clears callbacks, and resumes listening after ~250ms. */
    fun interruptAndResumeListening(delayMs: Long = 250L) {
        speakSeq.incrementAndGet()
        activeBaseId = ""
        isSpeaking = false
        lastCallbackText = ""
        lastCallbackMs = 0L
        lastSpeakingDoneMs = 0L
        pendingTtsFallback = null
        mainHandler.removeCallbacks(ttsInitTimeoutRunnable)
        pendingSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSpeakRunnable = null
        mainHandler.removeCallbacks(restartRunnable)
        runCatching { externalSynthesizer?.stop() }
        runCatching { tts?.stop() }
        LyraVoiceManager.abandonSpeechFocus(appContext)
        mainHandler.post {
            onSpeakingDone()
            if (isContinuousMode) scheduleRestartIfContinuous(delayMs)
        }
    }

    /** #12 STOP_ALL kill-switch: immediately halts TTS playback and mic recognition. */
    fun stopAll() {
        speakSeq.incrementAndGet()
        activeBaseId = ""
        isContinuousMode = false
        isSpeaking = false
        lastCallbackText = ""
        lastCallbackMs = 0L
        lastSpeakingDoneMs = 0L
        pendingTtsFallback = null
        pendingSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSpeakRunnable = null
        pauseListening()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { externalSynthesizer?.stop() }
        runCatching { tts?.stop() }
        LyraVoiceManager.abandonSpeechFocus(appContext)
    }

    fun speak(text: String, emotion: LyraEmotion = LyraEmotion.NEUTRAL) {
        val parsed = EmotionParser.parse(text)
        val effectiveEmotion = if (parsed.emotion != LyraEmotion.NEUTRAL) parsed.emotion else emotion
        val clean = cleanForTts(parsed.cleanText)
        if (clean.isEmpty()) {
            finishSpeakingAndMaybeRestart()
            return
        }
        // Cleanly stop any previous TTS / ElevenLabs buffer before starting the next response
        val mySeq = speakSeq.incrementAndGet()
        activeBaseId = ""
        pendingTtsFallback = null
        mainHandler.removeCallbacks(ttsInitTimeoutRunnable)
        pendingSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSpeakRunnable = null
        runCatching { externalSynthesizer?.stop() }
        runCatching { tts?.stop() }

        val wasListening = isListening
        isSpeaking = true
        pauseListening()

        val beginPlayback = Runnable {
            if (mySeq != speakSeq.get()) return@Runnable
            LyraVoiceManager.requestSpeechFocus(appContext)
            val ext = externalSynthesizer
            if (ext != null) {
                ext.speak(
                    text = clean,
                    onStart = {
                        if (mySeq != speakSeq.get()) return@speak
                        isSpeaking = true
                        pauseListening()
                        mainHandler.post { onSpeakingStart() }
                    },
                    onDone = {
                        if (mySeq != speakSeq.get()) return@speak
                        finishSpeakingAndMaybeRestart()
                    },
                    onError = {
                        if (mySeq != speakSeq.get()) return@speak
                        Log.w(TTS_LOG_TAG, "Falling back to Android TextToSpeech (len=${clean.length}, emotion=$effectiveEmotion)")
                        speakWithAndroidTts(clean, effectiveEmotion, mySeq)
                    }
                )
            } else {
                speakWithAndroidTts(clean, effectiveEmotion, mySeq)
            }
        }
        pendingSpeakRunnable = beginPlayback
        // Let SpeechRecognizer finish releasing the mic/audio focus before TTS starts
        if (wasListening) {
            mainHandler.postDelayed(beginPlayback, 160L)
        } else {
            runOnMain { beginPlayback.run() }
        }
    }

    private fun speakWithAndroidTts(clean: String, emotion: LyraEmotion, seq: Int) {
        if (seq != speakSeq.get()) return
        val engine = tts
        if (engine == null || ttsInitFailed) {
            Log.e(TTS_LOG_TAG, "Android TTS fallback unavailable (engineNull=${engine == null}, initFailed=$ttsInitFailed)")
            finishSpeakingAndMaybeRestart()
            return
        }
        if (!ttsReady) {
            Log.w(TTS_LOG_TAG, "Android TTS still initializing — queuing fallback reply (seq=$seq)")
            pendingTtsFallback = PendingTtsFallback(clean, emotion, seq)
            mainHandler.removeCallbacks(ttsInitTimeoutRunnable)
            mainHandler.postDelayed(ttsInitTimeoutRunnable, TTS_INIT_TIMEOUT_MS)
            return
        }
        val mood = runCatching { moodProvider() }.getOrDefault(MoodState.BADHIYA)
        LyraVoiceManager.applyEmotionTuning(engine, emotion, mood)

        isSpeaking = true
        pauseListening()
        LyraVoiceManager.requestSpeechFocus(appContext)
        // Start speaking immediately on the first sentence chunk (low latency)
        val chunks = clean.split(Regex("(?<=[.!?।])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (chunks.isEmpty()) {
            finishSpeakingAndMaybeRestart()
            return
        }
        val baseId = "lyra-$seq-${System.nanoTime()}"
        activeBaseId = baseId
        val params = LyraVoiceManager.ttsParams()
        var queuedFinal = false
        chunks.forEachIndexed { idx, chunk ->
            val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val isFinal = idx == chunks.lastIndex
            val id = if (isFinal) "$baseId-final" else "$baseId-$idx"
            val result = runCatching { engine.speak(chunk, mode, params, id) }.getOrDefault(TextToSpeech.ERROR)
            if (result == TextToSpeech.ERROR) {
                Log.e(TTS_LOG_TAG, "Android TTS speak() returned ERROR chunk=$idx/${chunks.size} id=$id")
            } else if (isFinal) {
                queuedFinal = true
            }
        }
        if (!queuedFinal) {
            finishSpeakingAndMaybeRestart()
        }
    }

    fun release() {
        speakSeq.incrementAndGet()
        activeBaseId = ""
        isContinuousMode = false
        isSpeaking = false
        isListening = false
        pendingTtsFallback = null
        pendingSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSpeakRunnable = null
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.destroy() }
        externalSynthesizer?.stop()
        tts?.stop()
        tts?.shutdown()
        LyraVoiceManager.abandonSpeechFocus(appContext)
    }

    private fun cleanForTts(raw: String): String {
        val stripped = EmotionParser.stripForSpeech(raw)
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
        val cleaned = sb.toString().replace(Regex("""\s+"""), " ").trim()
        return if (cleaned.isNotEmpty()) cleaned else stripped.trim()
    }

    companion object {
        private const val TTS_LOG_TAG = "LyraTTS"
        private const val TTS_INIT_TIMEOUT_MS = 2_500L
        const val POST_PLAYBACK_COOLDOWN_MS = 600L
    }
}
