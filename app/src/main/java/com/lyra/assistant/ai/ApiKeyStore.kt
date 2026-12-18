package com.lyra.assistant.ai

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class ApiKeyStore(context: Context) {

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "lyra_secure_prefs",
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun getKey(): String? =
        prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() }

    fun saveKey(key: String) {
        prefs.edit().putString(KEY_NAME, key.trim()).apply()
    }

    private companion object {
        const val KEY_NAME = "gemini_api_key"
    }
}
