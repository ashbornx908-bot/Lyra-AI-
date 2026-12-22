package com.shiney

import android.app.Application
import com.shiney.ai.ShineyVoiceEngine

class ShineyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Create the engine once so the overlay and the UI share the same recognizer/TTS.
        ShineyVoiceEngine.getInstance(this)
    }
}