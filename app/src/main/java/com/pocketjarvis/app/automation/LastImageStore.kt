package com.pocketjarvis.app.automation

import android.content.Context

object LastImageStore {

    private const val PREFS = "lyra_images"
    private const val KEY = "last_image"

    fun get(context: Context): String? =
        prefs(context).getString(KEY, null)

    fun set(context: Context, uri: String) {
        prefs(context).edit().putString(KEY, uri).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
