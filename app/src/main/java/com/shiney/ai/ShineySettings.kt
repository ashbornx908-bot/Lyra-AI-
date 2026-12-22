package com.shiney.ai

import android.content.Context

/**
 * Non-sensitive UI preferences (overlay style and neon glow). These intentionally use
 * plain private SharedPreferences because they contain no credentials.
 */
class ShineySettings(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("shiney_settings", Context.MODE_PRIVATE)

    var overlayStyle: String
        get() = prefs.getString(KEY_STYLE, null) ?: STYLE_ORB
        set(value) = prefs.edit().putString(KEY_STYLE, value).apply()

    var neonGlowEnabled: Boolean
        get() = prefs.getBoolean(KEY_GLOW, true)
        set(value) = prefs.edit().putBoolean(KEY_GLOW, value).apply()

    fun isOrbStyle(): Boolean = overlayStyle != STYLE_CHARACTER

    companion object {
        const val STYLE_ORB = "orb"
        const val STYLE_CHARACTER = "character"
        private const val KEY_STYLE = "overlay_style"
        private const val KEY_GLOW = "neon_glow"
    }
}