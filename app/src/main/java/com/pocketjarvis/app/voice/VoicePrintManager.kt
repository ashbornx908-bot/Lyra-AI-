package com.pocketjarvis.app.voice

import android.content.Context
import kotlin.math.abs
import kotlin.math.sqrt

object VoicePrintManager {
    private const val PREFS = "lyra_voice_print"
    private const val KEY_VECTOR = "owner_vector"

    // Extract a lightweight acoustic fingerprint (energy, zero-crossing rate, band ratios)
    fun extractFeatures(samples: ShortArray): FloatArray {
        if (samples.isEmpty()) return FloatArray(4)
        var energy = 0.0
        var zcr = 0
        var low = 0.0
        var high = 0.0
        val mid = samples.size / 2

        for (i in samples.indices) {
            val s = samples[i].toDouble() / 32768.0
            energy += s * s
            if (i > 0 && ((samples[i] >= 0) != (samples[i - 1] >= 0))) zcr++
            if (i < mid) low += abs(s) else high += abs(s)
        }
        val rms = sqrt(energy / samples.size).toFloat()
        val zcrNorm = (zcr.toFloat() / samples.size)
        val lowAvg = (low / (mid.coerceAtLeast(1))).toFloat()
        val highAvg = (high / ((samples.size - mid).coerceAtLeast(1))).toFloat()
        return floatArrayOf(rms, zcrNorm, lowAvg, highAvg)
    }

    fun saveOwnerPrint(context: Context, samples: ShortArray) {
        val vec = extractFeatures(samples)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_VECTOR, vec.joinToString(",")).apply()
    }

    fun isRegistered(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return !prefs.getString(KEY_VECTOR, null).isNullOrEmpty()
    }

    fun isOwnerVoice(context: Context, samples: ShortArray, threshold: Float = 0.85f): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedStr = prefs.getString(KEY_VECTOR, null) ?: return true // allow if not trained yet
        val saved = savedStr.split(",").mapNotNull { it.toFloatOrNull() }.toFloatArray()
        if (saved.size != 4) return true
        val current = extractFeatures(samples)
        return cosineSimilarity(saved, current) >= threshold
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var magA = 0f
        var magB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            magA += a[i] * a[i]
            magB += b[i] * b[i]
        }
        val denom = sqrt(magA) * sqrt(magB)
        return if (denom == 0f) 0f else dot / denom
    }
}
