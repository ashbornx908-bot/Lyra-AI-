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

    companion object {
        private const val PREFS_NAME = "lyra_prefs"
        private const val KEY_GEMINI = "gemini_api_key"
    }
}
