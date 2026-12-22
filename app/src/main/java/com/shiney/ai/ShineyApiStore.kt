package com.shiney.ai

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores API keys in EncryptedSharedPreferences (with a private-preferences fallback
 * for devices where keystore-backed encryption is unavailable). Every write and read
 * trims whitespace so a pasted key with newlines can never break the HTTP request.
 */
class ShineyApiStore(context: Context) {

    private val prefs: SharedPreferences = createPreferences(context)

    private fun createPreferences(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "shiney_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.w(TAG, "Encrypted prefs unavailable, falling back to private prefs", e)
            context.getSharedPreferences("shiney_prefs", Context.MODE_PRIVATE)
        }
    }

    fun saveGeminiKey(apiKey: String): Boolean {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) return false
        return prefs.edit().putString(KEY_GEMINI, cleaned).commit()
    }

    fun getGeminiKey(): String? = prefs.getString(KEY_GEMINI, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun hasGeminiKey(): Boolean = getGeminiKey() != null

    fun clearGeminiKey(): Boolean = prefs.edit().remove(KEY_GEMINI).commit()

    fun saveElevenLabsKey(apiKey: String): Boolean {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) return false
        return prefs.edit().putString(KEY_ELEVENLABS, cleaned).commit()
    }

    fun getElevenLabsKey(): String? =
        prefs.getString(KEY_ELEVENLABS, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun saveElevenLabsVoiceId(voiceId: String): Boolean {
        val cleaned = voiceId.trim()
        if (cleaned.isEmpty()) return false
        return prefs.edit().putString(KEY_ELEVENLABS_VOICE, cleaned).commit()
    }

    fun getElevenLabsVoiceId(): String {
        val saved = prefs.getString(KEY_ELEVENLABS_VOICE, null)?.trim()?.takeIf { it.isNotEmpty() }
        return saved ?: DEFAULT_FEMALE_VOICE_ID
    }

    fun saveGeminiModel(model: String): Boolean {
        val cleaned = model.trim()
        if (cleaned.isEmpty()) return false
        return prefs.edit().putString(KEY_GEMINI_MODEL, cleaned).commit()
    }

    fun getGeminiModel(): String {
        val saved = prefs.getString(KEY_GEMINI_MODEL, null)?.trim()?.takeIf { it.isNotEmpty() }
        return saved ?: DEFAULT_GEMINI_MODEL
    }

    fun saveElevenLabsModel(model: String): Boolean {
        val cleaned = model.trim()
        if (cleaned.isEmpty()) return false
        return prefs.edit().putString(KEY_ELEVENLABS_MODEL, cleaned).commit()
    }

    fun getElevenLabsModel(): String {
        val saved = prefs.getString(KEY_ELEVENLABS_MODEL, null)?.trim()?.takeIf { it.isNotEmpty() }
        return saved ?: DEFAULT_ELEVENLABS_MODEL
    }

    companion object {
        private const val TAG = "ShineyApiStore"
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_ELEVENLABS = "elevenlabs_api_key"
        private const val KEY_ELEVENLABS_VOICE = "elevenlabs_voice_id"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_ELEVENLABS_MODEL = "elevenlabs_model"

        const val DEFAULT_FEMALE_VOICE_ID = "zSmsjFGHDeq7I5MQEsJs"
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
        const val FALLBACK_GEMINI_MODEL = "gemini-2.0-flash"
        const val ELEVENLABS_MULTILINGUAL = "eleven_multilingual_v2"
        const val ELEVENLABS_FLASH = "eleven_flash_v2_5"
        const val DEFAULT_ELEVENLABS_MODEL = ELEVENLABS_MULTILINGUAL
    }
}