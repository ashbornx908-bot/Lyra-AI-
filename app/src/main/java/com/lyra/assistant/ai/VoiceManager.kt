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

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post(block)
    }

    private val restartRunnable = Runnable {
        if (isContinuousMode && !isSpeaking && !isListening) {
            startListening()
        }
    }

    private fun scheduleRestartIfContinuous(delayMs: Long = 400L) {
        runOnMain {
            mainHandler.removeCallbacks(restartRunnable)
            if (isContinuousMode && !isSpeaking) {
                mainHandler.postDelayed(restartRunnable, delayMs)
            }
        }
    }

    /** Immediately pauses SpeechRecognizer and clears pending restarts on the Main thread. */
    fun pauseListening() {
        runOnMain {
            mainHandler.removeCallbacks(restartRunnable)
            isListening = false
            runCatching { recognizer?.cancel() }
        }
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!isSpeaking) isListening = true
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
            isListening = false
            // Strictly ignore mic results while TTS is speaking (prevents self-triggering)
            if (isSpeaking) return
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (text.isNullOrBlank()) {
                if (isContinuousMode) scheduleRestartIfContinuous(400L)
                else onFailure("Sun nahi paayi, dobara bolo")
            } else {
                onSpeechResult(text)
                if (isContinuousMode && !isSpeaking) scheduleRestartIfContinuous(400L)
            }
        }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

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
                            isSpeaking = false
                            mainHandler.post {
                                onSpeakingDone()
                                scheduleRestartIfContinuous(400L)
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (activeBaseId.isNotEmpty() && utteranceId?.startsWith(activeBaseId) == false) return
                            isSpeaking = false
                            mainHandler.post {
                                onSpeakingDone()
                                scheduleRestartIfContinuous(400L)
                            }
                        }
                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (activeBaseId.isNotEmpty() && utteranceId?.startsWith(activeBaseId) == false) return
                            isSpeaking = false
                            mainHandler.post {
                                onSpeakingDone()
                                scheduleRestartIfContinuous(400L)
                            }
                        }
                    })
                    ttsReady = true
                }
            }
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
            mainHandler.removeCallbacks(restartRunnable)
            if (isListening) {
                isListening = false
                runCatching { speech.cancel() }
            }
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
        mainHandler.removeCallbacks(restartRunnable)
        runCatching { externalSynthesizer?.stop() }
        runCatching { tts?.stop() }
        onSpeakingDone()
    }

    /** #12 STOP_ALL kill-switch: immediately halts TTS playback and mic recognition. */
    fun stopAll() {
        speakSeq.incrementAndGet()
        activeBaseId = ""
        isContinuousMode = false
        isSpeaking = false
        pauseListening()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { externalSynthesizer?.stop() }
        runCatching { tts?.stop() }
    }

    fun speak(text: String, emotion: LyraEmotion = LyraEmotion.NEUTRAL) {
        val parsed = EmotionParser.parse(text)
        val effectiveEmotion = if (parsed.emotion != LyraEmotion.NEUTRAL) parsed.emotion else emotion
        val clean = cleanForTts(parsed.cleanText)
        if (clean.isEmpty()) {
            isSpeaking = false
            mainHandler.post { onSpeakingDone() }
            return
        }
        // Cleanly stop any previous TTS / ElevenLabs buffer before starting the next response
        val mySeq = speakSeq.incrementAndGet()
        activeBaseId = ""
        runCatching { externalSynthesizer?.stop() }
        runCatching { tts?.stop() }

        val ext = externalSynthesizer
        if (ext != null) {
            isSpeaking = true
            pauseListening()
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
                    isSpeaking = false
                    mainHandler.post {
                        onSpeakingDone()
                        scheduleRestartIfContinuous(400L)
                    }
                },
                onError = {
                    if (mySeq != speakSeq.get()) return@speak
                    speakWithAndroidTts(clean, effectiveEmotion, mySeq)
                }
            )
            return
        }
        speakWithAndroidTts(clean, effectiveEmotion, mySeq)
    }

    private fun speakWithAndroidTts(clean: String, emotion: LyraEmotion, seq: Int) {
        if (seq != speakSeq.get()) return
        val engine = tts
        if (!ttsReady || engine == null) {
            isSpeaking = false
            mainHandler.post {
                onSpeakingDone()
                scheduleRestartIfContinuous(400L)
            }
            return
        }
        val mood = runCatching { moodProvider() }.getOrDefault(MoodState.BADHIYA)
        LyraVoiceManager.applyEmotionTuning(engine, emotion, mood)

        isSpeaking = true
        pauseListening()
        // Start speaking immediately on the first sentence chunk (low latency)
        val chunks = clean.split(Regex("(?<=[.!?।])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (chunks.isEmpty()) {
            isSpeaking = false
            mainHandler.post {
                onSpeakingDone()
                scheduleRestartIfContinuous(400L)
            }
            return
        }
        val baseId = "lyra-$seq-${System.nanoTime()}"
        activeBaseId = baseId
        val params = LyraVoiceManager.ttsParams()
        chunks.forEachIndexed { idx, chunk ->
            val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val id = if (idx == chunks.lastIndex) "$baseId-final" else "$baseId-$idx"
            engine.speak(chunk, mode, params, id)
        }
    }

    fun release() {
        speakSeq.incrementAndGet()
        activeBaseId = ""
        isContinuousMode = false
        isSpeaking = false
        isListening = false
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.destroy() }
        externalSynthesizer?.stop()
        tts?.stop()
        tts?.shutdown()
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
}
