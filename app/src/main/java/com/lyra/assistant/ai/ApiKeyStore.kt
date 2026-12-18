package com.lyra.assistant.ai

import android.content.Context
import android.content.SharedPreferences

class ApiKeyStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("lyra_prefs", Context.MODE_PRIVATE)

    fun saveKey(apiKey: String) {
        prefs.edit().putString(KEY_GEMINI, apiKey.trim()).apply()
    }

    fun getKey(): String {
        return prefs.getString(KEY_GEMINI, "") ?: ""
    }

    fun hasKey(): Boolean = getKey().isNotBlank()

    fun clearKey() {
        prefs.edit().remove(KEY_GEMINI).apply()
    }

    companion object {
        private const val KEY_GEMINI = "gemini_api_key"
    }
}
