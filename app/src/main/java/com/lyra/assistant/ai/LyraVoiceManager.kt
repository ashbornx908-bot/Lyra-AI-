package com.lyra.assistant.ai

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

/**
 * Single source of truth for Lyra's voice, pitch, speech rate, volume, and audio routing
 * shared across bottom Mic/chat replies, Live Orb voice, ElevenLabs, and Gemini Live.
 * Routes all speech through the main speaker (USAGE_MEDIA / STREAM_MUSIC) at full volume (1.0f).
 */
object LyraVoiceManager {
    const val PITCH = 1.08f
    const val SPEECH_RATE = 1.05f
    const val VOLUME = 1.0f
    const val ELEVENLABS_VOICE_ID = "zSmsjFGHDeq7I5MQEsJs" // Anika
    const val GEMINI_LIVE_VOICE_NAME = "Kore"

    fun speechAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun ttsParams(): Bundle = Bundle().apply {
        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, VOLUME)
        putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
    }

    fun configureTts(engine: TextToSpeech) {
        engine.setAudioAttributes(speechAudioAttributes())
        val hiIn = Locale.forLanguageTag("hi-IN")
        val langResult = engine.setLanguage(hiIn)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            val enIn = Locale.forLanguageTag("en-IN")
            val enResult = engine.setLanguage(enIn)
            if (enResult == TextToSpeech.LANG_MISSING_DATA || enResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.US)
            }
        }
        engine.setPitch(1.0f)
        engine.setSpeechRate(1.0f)
        pickBestFemaleVoice(engine.voices.orEmpty())?.let { engine.voice = it }
    }

    /** Tunes TTS pitch and speechRate dynamically to match emotion and user mood (volume stays 1.0f). */
    fun applyEmotionTuning(
        engine: TextToSpeech,
        emotion: LyraEmotion,
        mood: MoodState = MoodState.BADHIYA
    ) {
        val (basePitch, baseRate) = when (emotion) {
            LyraEmotion.HAPPY, LyraEmotion.PLAYFUL -> 1.08f to 1.05f
            LyraEmotion.CARING -> 0.98f to 0.92f
            LyraEmotion.THINKING, LyraEmotion.SERIOUS -> 0.95f to 0.96f
            else -> 1.0f to 1.0f
        }
        engine.setPitch((basePitch + mood.pitchOffset).coerceIn(0.80f, 1.30f))
        engine.setSpeechRate((baseRate + mood.rateOffset).coerceIn(0.80f, 1.30f))
    }

    fun configureMediaPlayer(player: MediaPlayer) {
        player.setAudioAttributes(speechAudioAttributes())
        player.setVolume(VOLUME, VOLUME)
    }

    fun configureAudioTrack(track: AudioTrack) {
        runCatching { track.setVolume(VOLUME) }
    }

    fun pickBestFemaleVoice(voices: Set<Voice>): Voice? {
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
}
