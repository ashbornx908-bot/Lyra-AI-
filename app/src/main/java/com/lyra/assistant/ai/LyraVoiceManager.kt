package com.lyra.assistant.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import com.lyra.assistant.ElevenLabsSynthesizer
import java.util.Locale

/**
 * Single source of truth for Lyra's voice, pitch, speech rate, volume, audio routing,
 * and shared ElevenLabs synthesizer instance — used identically by the bottom Mic / chat
 * replies, Live Orb overlay, ElevenLabs, and Gemini Live.
 * Routes all speech through the main speaker (USAGE_MEDIA / STREAM_MUSIC) at full volume (1.0f).
 */
object LyraVoiceManager {
    private const val TAG = "LyraVoiceManager"

    const val PITCH = 1.08f
    const val SPEECH_RATE = 1.05f
    const val VOLUME = 1.0f
    const val ELEVENLABS_VOICE_ID = "zSmsjFGHDeq7I5MQEsJs" // Anika (female)
    const val GEMINI_LIVE_VOICE_NAME = "Kore"

    @Volatile
    private var sharedSynthesizer: ElevenLabsSynthesizer? = null

    @Volatile
    private var activeFocusRequest: AudioFocusRequest? = null

    /** Returns the single process-wide ElevenLabs synthesizer shared by bottom Mic and Live Orb. */
    fun getSharedSynthesizer(context: Context): ElevenLabsSynthesizer {
        return sharedSynthesizer ?: synchronized(this) {
            sharedSynthesizer ?: ElevenLabsSynthesizer(context.applicationContext).also {
                sharedSynthesizer = it
            }
        }
    }

    /** Always resolves the exact same ElevenLabs voice_id for both Live Orb and bottom Mic. */
    fun resolveVoiceId(context: Context): String {
        val saved = ApiKeyStore(context.applicationContext).getElevenLabsVoiceId()
        return saved.ifBlank { ELEVENLABS_VOICE_ID }
    }

    fun speechAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .setLegacyStreamType(AudioManager.STREAM_MUSIC)
        .build()

    /** Acquires transient speech audio focus so TTS/ElevenLabs doesn't stutter against the mic stream. */
    fun requestSpeechFocus(context: Context) {
        val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val req = activeFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(speechAudioAttributes())
            .setWillPauseWhenDucked(false)
            .build()
            .also { activeFocusRequest = it }
        runCatching { am.requestAudioFocus(req) }
    }

    /** Releases transient speech audio focus cleanly after TTS playback completes or stops. */
    fun abandonSpeechFocus(context: Context) {
        val req = activeFocusRequest ?: return
        val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching { am.abandonAudioFocusRequest(req) }
    }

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
        pickBestFemaleVoice(engine.voices.orEmpty())?.let { selected ->
            engine.voice = selected
            Log.d(TAG, "Selected female TTS fallback voice: name=${selected.name} locale=${selected.locale}")
        }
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

    /**
     * Filters installed Android TTS voices to strongly prefer an Indian/English female voice
     * (matching hi-in / en-in and female/sfg/tpd/hia/hic/hie/ena/enc/ene patterns) and
     * actively avoid known male voices (male/hib/hid/enb/end/iom/tpf).
     */
    fun pickBestFemaleVoice(voices: Set<Voice>): Voice? {
        val installed = voices.filter { v ->
            !v.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        if (installed.isEmpty()) return null

        val hiInPool = installed.filter {
            it.locale?.language.equals("hi", ignoreCase = true)
        }
        val enInPool = installed.filter {
            it.locale?.language.equals("en", ignoreCase = true) &&
                it.locale?.country.equals("IN", ignoreCase = true)
        }
        val enAnyPool = installed.filter {
            it.locale?.language.equals("en", ignoreCase = true)
        }
        val pool = when {
            hiInPool.isNotEmpty() -> hiInPool + enInPool
            enInPool.isNotEmpty() -> enInPool
            enAnyPool.isNotEmpty() -> enAnyPool
            else -> installed
        }

        val femaleTokens = listOf(
            "female", "woman", "girl",
            "hia", "hic", "hie",
            "ena", "enc", "ene",
            "sfg", "tpd", "tpc", "gba", "gbc", "iol", "iob"
        )
        val maleTokens = listOf(
            "male", "man", "boy",
            "hib", "hid",
            "enb", "end",
            "iom", "tpf", "gbb", "gbd"
        )

        return pool.maxByOrNull { v ->
            val name = v.name.lowercase(Locale.ROOT)
            val lang = v.locale?.language?.lowercase(Locale.ROOT).orEmpty()
            val country = v.locale?.country?.uppercase(Locale.ROOT).orEmpty()
            var score = v.quality

            val isFemale = femaleTokens.any { name.contains(it) }
            val isMale = maleTokens.any { name.contains(it) } && !name.contains("female")
            if (isFemale) score += 1000
            if (isMale) score -= 2000

            if (lang == "hi" && country == "IN") score += 250
            else if (lang == "en" && country == "IN") score += 200
            else if (lang == "en") score += 50

            if (name.contains("neural") || name.contains("wavenet")) score += 120
            if (!v.isNetworkConnectionRequired) score += 40
            score
        }
    }
}
