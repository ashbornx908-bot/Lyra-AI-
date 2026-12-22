package com.shiney.ai

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale

/**
 * Android TextToSpeech used as the mandated fallback when ElevenLabs is unavailable.
 * Prefers a Hindi female neural voice, then Indian English, then US English.
 */
class AndroidTextToSpeech(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<String, () -> Unit>? = null
    private var currentCallback: (() -> Unit)? = null

    init {
        tts = TextToSpeech(context, TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                configureVoice()
                ready = true
                val waiting = pending
                pending = null
                if (waiting != null) {
                    currentCallback = waiting.second
                    tts?.speak(waiting.first, TextToSpeech.QUEUE_FLUSH, null, "shiney-${System.nanoTime()}")
                }
            } else {
                Log.w(TAG, "Android TTS init failed: $status")
                ready = false
                val waiting = pending
                pending = null
                waiting?.second?.invoke()
            }
        })
    }

    private fun configureVoice() {
        val engine = tts ?: return
        val hi = Locale.forLanguageTag("hi-IN")
        val enIn = Locale.forLanguageTag("en-IN")
        val hiResult = engine.setLanguage(hi)
        if (hiResult == TextToSpeech.LANG_MISSING_DATA || hiResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            val enResult = engine.setLanguage(enIn)
            if (enResult == TextToSpeech.LANG_MISSING_DATA || enResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.US)
            }
        }
        engine.setPitch(1.08f)
        engine.setSpeechRate(1.05f)
        pickBestFemaleVoice(engine.voices.orEmpty())?.let { engine.voice = it }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                finishUtterance()
            }

            override fun onError(utteranceId: String?) {
                Log.w(TAG, "Android TTS utterance error: $utteranceId")
                finishUtterance()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.w(TAG, "Android TTS utterance error: $utteranceId / $errorCode")
                finishUtterance()
            }
        })
    }

    private fun finishUtterance() {
        val callback = currentCallback
        currentCallback = null
        callback?.invoke()
    }

    private fun pickBestFemaleVoice(voices: Set<Voice>): Voice? {
        val candidates = voices.filter { voice ->
            val language = voice.locale?.language?.lowercase(Locale.ROOT).orEmpty()
            language == "hi" && !voice.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        if (candidates.isEmpty()) return null
        return candidates.maxByOrNull { voice ->
            val name = voice.name.lowercase(Locale.ROOT)
            var score = voice.quality
            if (name.contains("female") || name.contains("hia") || name.contains("hic") || name.contains("hie")) score += 400
            if (name.contains("neural") || name.contains("wavenet") || voice.isNetworkConnectionRequired) score += 150
            if (voice.locale?.country.equals("IN", ignoreCase = true)) score += 100
            score
        }
    }

    fun speak(text: String, onDone: () -> Unit) {
        val clean = cleanForTts(text)
        if (clean.isEmpty()) {
            onDone()
            return
        }
        if (!ready) {
            pending = clean to onDone
            return
        }
        val engine = tts ?: run {
            onDone()
            return
        }
        engine.stop()
        currentCallback = onDone
        engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "shiney-${System.nanoTime()}")
    }

    fun stop() {
        currentCallback = null
        runCatching { tts?.stop() }
    }

    fun release() {
        currentCallback = null
        pending = null
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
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
        private const val TAG = "ShineyAndroidTTS"
    }
}