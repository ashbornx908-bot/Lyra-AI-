package com.lyra.assistant.automation

import android.content.Context
import java.time.LocalDate

class SparkCounter(context: Context) {

    private val prefs = context.getSharedPreferences("lyra_sparks", Context.MODE_PRIVATE)

    fun remaining(): Int {
        rollover()
        return (DAILY_SPARKS - prefs.getInt(KEY_USED, 0)).coerceAtLeast(0)
    }

    fun tryUse(): Boolean {
        rollover()
        val used = prefs.getInt(KEY_USED, 0)
        if (used >= DAILY_SPARKS) return false
        prefs.edit().putInt(KEY_USED, used + 1).apply()
        return true
    }

    private fun rollover() {
        val today = LocalDate.now().toString()
        if (prefs.getString(KEY_DATE, "") != today) {
            prefs.edit().putString(KEY_DATE, today).putInt(KEY_USED, 0).apply()
        }
    }

    companion object {
        const val DAILY_SPARKS = 3
        private const val KEY_DATE = "date"
        private const val KEY_USED = "used"
    }
}
