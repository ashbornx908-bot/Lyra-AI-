package com.lyra.assistant.ai

import android.content.Context
import android.content.Intent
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
    fun stop()
    fun release()
}

class VoiceManager(
    context: Context,
    private val onSpeechResult: (String) -> Unit,
    private val onFailure: (String) -> Unit,
    private val onSpeakingDone: () -> Unit,
    private val externalSynthesizer: SpeechSynthesizer? = null
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ttsReady = false
    private var tts: TextToSpeech? = null
    private var isSpeaking = false

    /** Hands-free continuous listening mode (auto-restarts after results & recoverable errors). */
    @Volatile
    var isContinuousMode: Boolean = false

    private val restartRunnable = Runnable {
        if (isContinuousMode && !isSpeaking) {
            startListening()
        }
    }

    private fun scheduleRestartIfContinuous(delayMs: Long = 600L) {
        mainHandler.removeCallbacks(restartRunnable)
        if (isContinuousMode && !isSpeaking) {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            // Strictly ignore mic errors while TTS is speaking to prevent echo loops
            if (isSpeaking) return
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    isContinuousMode = false
                    onFailure("Mic permission enable karo")
                }
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_CLIENT,
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    if (isContinuousMode) {
                        scheduleRestartIfContinuous(600L)
                    } else {
                        onFailure("Sun nahi paayi, dobara bolo")
                    }
                }
                else -> {
                    if (isContinuousMode) scheduleRestartIfContinuous(600L)
                    else onFailure("Sun nahi paayi, dobara bolo")
                }
            }
        }
        override fun onResults(results: Bundle?) {
            // Strictly ignore mic results while TTS is speaking (prevents self-triggering)
            if (isSpeaking) return
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (text.isNullOrBlank()) {
                if (isContinuousMode) scheduleRestartIfContinuous(600L)
                else onFailure("Sun nahi paayi, dobara bolo")
            } else {
                onSpeechResult(text)
                if (isContinuousMode && !isSpeaking) scheduleRestartIfContinuous(600L)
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
                            isSpeaking = true
                            mainHandler.removeCallbacks(restartRunnable)
                            mainHandler.post {
                                runCatching {
                                    recognizer?.stopListening()
                                    recognizer?.cancel()
                                }
                            }
                        }
                        override fun onDone(utteranceId: String?) {
                            if (utteranceId?.endsWith("-final") == false) return
                            isSpeaking = false
                            onSpeakingDone()
                            scheduleRestartIfContinuous(600L)
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            isSpeaking = false
                            onSpeakingDone()
                            scheduleRestartIfContinuous(600L)
                        }
                        override fun onError(utteranceId: String?, errorCode: Int) {
                            isSpeaking = false
                            onSpeakingDone()
                            scheduleRestartIfContinuous(600L)
                        }
                    })
                    ttsReady = true
                }
            }
        }
    }

    private fun configureExpressiveHindiVoice(engine: TextToSpeech) {
        val hiIn = Locale.forLanguageTag("hi-IN")
        val langResult = engine.setLanguage(hiIn)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            val enIn = Locale.forLanguageTag("en-IN")
            val enResult = engine.setLanguage(enIn)
            if (enResult == TextToSpeech.LANG_MISSING_DATA || enResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.US)
            }
        }
        engine.setPitch(1.08f)
        engine.setSpeechRate(1.05f)
        pickBestFemaleHindiVoice(engine.voices.orEmpty())?.let { engine.voice = it }
    }

    private fun pickBestFemaleHindiVoice(voices: Set<Voice>): Voice? {
        val installed = voices.filter { v ->
            !v.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        val hiCandidates = installed.filter { v ->
            v.locale?.language?.lowercase(Locale.ROOT) == "hi"
        }
        val pool = hiCandidates.ifEmpty {
            installed.filter { v ->
                v.locale?.language?.lowercase(Locale.ROOT) == "en" &&
                    v.locale?.country.equals("IN", ignoreCase = true)
            }
        }
        if (pool.isEmpty()) return null
        return pool.maxByOrNull { v ->
            val name = v.name.lowercase(Locale.ROOT)
            var score = v.quality
            if (name.contains("female") || name.contains("hia") || name.contains("hic") || name.contains("hie") || name.contains("ene")) score += 400
            if (name.contains("neural") || name.contains("wavenet") || v.isNetworkConnectionRequired) score += 150
            if (v.locale?.country.equals("IN", ignoreCase = true)) score += 100
            score
        }
    }

    fun startListening() {
        val speech = recognizer ?: run {
            onFailure("Is phone par speech recognition available nahi hai"); return
        }
        if (isSpeaking) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        runCatching { speech.startListening(intent) }.onFailure {
            if (isContinuousMode) scheduleRestartIfContinuous(400L)
            else onFailure("Mic start nahi ho paaya")
        }
    }

    fun stopContinuousListening() {
        isContinuousMode = false
        mainHandler.removeCallbacks(restartRunnable)
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
        }
    }

    /** #12 STOP_ALL kill-switch: immediately halts TTS playback and mic recognition. */
    fun stopAll() {
        isContinuousMode = false
        isSpeaking = false
        mainHandler.removeCallbacksAndMessages(null)
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
        }
        runCatching { externalSynthesizer?.stop() }
        runCatching { tts?.stop() }
    }

    fun speak(text: String) {
        val clean = cleanForTts(text)
        val ext = externalSynthesizer
        if (ext != null) {
            isSpeaking = true
            mainHandler.removeCallbacks(restartRunnable)
            mainHandler.post {
                runCatching {
                    recognizer?.stopListening()
                    recognizer?.cancel()
                }
            }
            ext.speak(
                text = clean,
                onDone = {
                    isSpeaking = false
                    onSpeakingDone()
                    scheduleRestartIfContinuous(600L)
                },
                onError = { speakWithAndroidTts(clean) }
            )
            return
        }
        speakWithAndroidTts(clean)
    }

    private fun speakWithAndroidTts(clean: String) {
        val engine = tts
        if (!ttsReady || engine == null) {
            isSpeaking = false
            onSpeakingDone()
            scheduleRestartIfContinuous(600L)
            return
        }
        isSpeaking = true
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.post {
            runCatching {
                recognizer?.stopListening()
                recognizer?.cancel()
            }
        }
        // Start speaking immediately on the first sentence chunk (low latency)
        val chunks = clean.split(Regex("(?<=[.!?।])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (chunks.isEmpty()) {
            isSpeaking = false
            onSpeakingDone()
            scheduleRestartIfContinuous(600L)
            return
        }
        val baseId = "lyra-${System.nanoTime()}"
        chunks.forEachIndexed { idx, chunk ->
            val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val id = if (idx == chunks.lastIndex) "$baseId-final" else "$baseId-$idx"
            engine.speak(chunk, mode, null, id)
        }
    }

    fun release() {
        isContinuousMode = false
        isSpeaking = false
        mainHandler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        externalSynthesizer?.stop()
        externalSynthesizer?.release()
        tts?.stop()
        tts?.shutdown()
    }

    private fun cleanForTts(raw: String): String {
        val noTags = raw.replace(Regex("""\[[A-Z_]+\]"""), "")
        val sb = StringBuilder()
        for (ch in noTags) {
            val type = Character.getType(ch)
            if (type != Character.OTHER_SYMBOL.toInt() && type != Character.SURROGATE.toInt()) {
                sb.append(ch)
            }
        }
        val cleaned = sb.toString().replace(Regex("""\s+"""), " ").trim()
        return if (cleaned.isNotEmpty()) cleaned else noTags.trim()
    }
}
