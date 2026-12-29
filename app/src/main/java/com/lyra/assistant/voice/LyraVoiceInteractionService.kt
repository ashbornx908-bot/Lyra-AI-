package com.lyra.assistant.voice

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.util.Log
import androidx.core.content.ContextCompat
import com.lyra.assistant.MainActivity
import com.lyra.assistant.overlay.LyraOverlayService

/**
 * Lightweight Android Digital Assistant role entry point.
 * Selecting Lyra as the Default Digital Assistant grants higher OS priority and
 * Android 14 background microphone/FGS exemptions on HyperOS / Poco C75 5G.
 */
class LyraVoiceInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        Log.d(TAG, "LyraVoiceInteractionService ready")
        if (LyraWakeWordService.isEnabledPref(this)) {
            WakeWordWatchdogWorker.schedule(this)
            if (!LyraWakeWordService.isRunning && LyraWakeWordService.hasMicPermission(this)) {
                runCatching {
                    ContextCompat.startForegroundService(
                        this,
                        Intent(this, LyraWakeWordService::class.java)
                    )
                }.onFailure {
                    Log.w(TAG, "Assistant onReady FGS start failed: ${it.message}")
                }
            }
        }
    }

    companion object {
        private const val TAG = "LYRA_WAKE"
    }
}

/**
 * Minimal VoiceInteractionSessionService that pops up the floating Live Orb
 * when the user invokes the system Digital Assistant gesture / button.
 */
class LyraVoiceInteractionSessionService : VoiceInteractionSessionService() {

    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        object : VoiceInteractionSession(this) {
            override fun onShow(args: Bundle?, showFlags: Int) {
                super.onShow(args, showFlags)
                if (Settings.canDrawOverlays(context)) {
                    runCatching {
                        ContextCompat.startForegroundService(
                            context,
                            Intent(context, LyraOverlayService::class.java).apply {
                                putExtra(LyraOverlayService.EXTRA_START_LIVE_MODE, true)
                            }
                        )
                    }
                } else {
                    runCatching {
                        context.startActivity(
                            Intent(context, MainActivity::class.java).apply {
                                action = Intent.ACTION_ASSIST
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                        )
                    }
                }
                hide()
            }
        }
}

/**
 * Minimal RecognitionService stub so OEM settings (including HyperOS) list Lyra
 * cleanly under Default Digital Assistant.
 */
class LyraRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        // Wake-word and Live Orb handle speech capture directly via Vosk / SpeechRecognizer.
    }

    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}
