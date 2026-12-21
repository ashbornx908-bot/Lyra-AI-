package com.pocketjarvis.app.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/**
 * Stores API keys in Android Keystore-backed EncryptedSharedPreferences.
 *
 * The old plaintext SharedPreferences file is deleted on startup if it exists so
 * keys are not left behind in cleartext.
 */
class ApiKeyStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = securePreferences(appContext)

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
        return prefs.getString(KEY_ELEVENLABS_VOICE, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() } ?: DEFAULT_ANIKA_VOICE_ID
    }

    private fun securePreferences(context: Context): SharedPreferences {
        val alias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        return EncryptedSharedPreferences.create(
            PREFS_NAME,
            alias,
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    companion object {
        private const val PREFS_NAME = "lyra_secure_prefs"
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_ELEVENLABS = "elevenlabs_api_key"
        private const val KEY_ELEVENLABS_VOICE = "elevenlabs_voice_id"
        const val DEFAULT_ANIKA_VOICE_ID = "zSmsjFGHDeq7I5MQEsJs"
    }
}