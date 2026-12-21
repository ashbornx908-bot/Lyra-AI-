package com.lyra.assistant.ai

import android.content.Context
import android.content.SharedPreferences

class ApiKeyStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveKey(apiKey: String): Boolean {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) return false
        return prefs.edit()
            .putString(KEY_GEMINI, cleaned)
            .commit()
    }

    fun getKey(): String? {
        return prefs.getString(KEY_GEMINI, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun hasKey(): Boolean = getKey() != null

    fun clearKey(): Boolean {
        return prefs.edit()
            .remove(KEY_GEMINI)
            .commit()
    }

    fun saveElevenLabsKey(apiKey: String): Boolean {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) return false
        return prefs.edit()
            .putString(KEY_ELEVENLABS, cleaned)
            .commit()
    }

    fun getElevenLabsKey(): String? {
        return prefs.getString(KEY_ELEVENLABS, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun saveElevenLabsVoiceId(voiceId: String): Boolean {
        val cleaned = voiceId.trim()
        if (cleaned.isEmpty()) return false
        return prefs.edit()
            .putString(KEY_ELEVENLABS_VOICE, cleaned)
            .commit()
    }

    fun getElevenLabsVoiceId(): String {
        return prefs.getString(KEY_ELEVENLABS_VOICE, DEFAULT_ANIKA_VOICE_ID)
            ?.trim()
            ?.takeIf { it.isNotEmpty() } ?: DEFAULT_ANIKA_VOICE_ID
    }

    companion object {
        private const val PREFS_NAME = "lyra_prefs"
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_ELEVENLABS = "elevenlabs_api_key"
        private const val KEY_ELEVENLABS_VOICE = "elevenlabs_voice_id"
        const val DEFAULT_ANIKA_VOICE_ID = "zSmsjFGHDeq7I5MQEsJs"
    }
}
