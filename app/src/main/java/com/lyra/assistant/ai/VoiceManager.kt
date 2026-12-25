package com.lyra.assistant.ai

import android.content.Context
import android.content.Intent
import android.os.Bundle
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
    private var ttsReady = false
    private var tts: TextToSpeech? = null

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) = onFailure("Sun nahi paayi, dobara bolo")
        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (text.isNullOrBlank()) onFailure("Sun nahi paayi, dobara bolo") else onSpeechResult(text)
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
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) = onSpeakingDone()
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) = onSpeakingDone()
                        override fun onError(utteranceId: String?, errorCode: Int) = onSpeakingDone()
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
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        speech.startListening(intent)
    }

    fun speak(text: String) {
        val clean = cleanForTts(text)
        val ext = externalSynthesizer
        if (ext != null) {
            ext.speak(
                text = clean,
                onDone = { onSpeakingDone() },
                onError = { speakWithAndroidTts(clean) }
            )
            return
        }
        speakWithAndroidTts(clean)
    }

    private fun speakWithAndroidTts(clean: String) {
        val engine = tts
        if (!ttsReady || engine == null) { onSpeakingDone(); return }
        engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "lyra-${System.nanoTime()}")
    }

    fun release() {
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
