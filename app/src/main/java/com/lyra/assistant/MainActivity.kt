package com.lyra.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lyra.assistant.ui.LyraBackground
import com.lyra.assistant.ui.LyraDashboardScreen
import com.lyra.assistant.ui.LyraOverlayBus
import com.lyra.assistant.ui.LyraTheme
import com.lyra.assistant.ui.LyraViewModel
import com.lyra.assistant.ui.SetupScreen
import com.lyra.assistant.ui.allPermissionsGranted

class MainActivity : ComponentActivity() {
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                val wakeIntent = android.content.Intent(this, com.lyra.assistant.voice.WakeWordService::class.java)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    // startForegroundService(wakeIntent) // Paused to stop beep loop
                } else {
                    // startService(wakeIntent) // Paused to stop beep loop
                }
            }
        } catch (_: Exception) {}
        setContent {
            LyraTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = LyraBackground
                ) {
                    val context = LocalContext.current
                    var refreshKey by remember { mutableIntStateOf(0) }
                    var showSetup by remember { mutableStateOf(!allPermissionsGranted(context)) }

                    val vm: LyraViewModel = viewModel()
                    val state by vm.state.collectAsState()
                    val hasKey by vm.hasKey.collectAsState()
                    val lastReply by vm.lastReply.collectAsState()
                    val notice by vm.notice.collectAsState()
                    val lastImage by vm.lastImage.collectAsState()
                    val overlayRunning by LyraOverlayBus.running.collectAsState()
                    var lastVoiceText by remember { mutableStateOf<String?>(null) }

                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                        refreshKey += 1
                        if (com.lyra.assistant.voice.LyraWakeWordService.isEnabledPref(context)) {
                            com.lyra.assistant.voice.WakeWordWatchdogWorker.schedule(context)
                            if (!com.lyra.assistant.voice.LyraWakeWordService.isRunning &&
                                com.lyra.assistant.voice.LyraWakeWordService.hasMicPermission(context)
                            ) {
                                com.lyra.assistant.voice.LyraWakeWordService.start(context)
                            }
                        }
                        val spoken = intent.getStringExtra("extra_voice_text")?.trim()
                        if (!spoken.isNullOrBlank() && spoken != lastVoiceText) {
                            lastVoiceText = spoken
                            intent.removeExtra("extra_voice_text")
                            vm.sendText(spoken)
                        } else if (intent.getBooleanExtra(com.lyra.assistant.voice.LyraWakeWordService.EXTRA_WAKE_TRIGGER, false)) {
                            intent.removeExtra(com.lyra.assistant.voice.LyraWakeWordService.EXTRA_WAKE_TRIGGER)
                            showSetup = false
                            vm.triggerWakeWordCommand()
                        } else if (intent.action == Intent.ACTION_ASSIST) {
                            intent.action = Intent.ACTION_MAIN
                            showSetup = false
                            if (android.provider.Settings.canDrawOverlays(context)) {
                                com.lyra.assistant.voice.LyraWakeWordService.pause(context)
                                androidx.core.content.ContextCompat.startForegroundService(
                                    context,
                                    Intent(context, com.lyra.assistant.overlay.LyraOverlayService::class.java).apply {
                                        putExtra(com.lyra.assistant.overlay.LyraOverlayService.EXTRA_START_LIVE_MODE, true)
                                    }
                                )
                            } else {
                                vm.triggerWakeWordCommand()
                            }
                        }
                    }

                    if (showSetup) {
                        SetupScreen(
                            refreshKey = refreshKey,
                            onLaunch = { showSetup = false }
                        )
                    } else {
                        LyraDashboardScreen(
                            state = state,
                            hasKey = hasKey,
                            lastReply = lastReply,
                            notice = notice,
                            lastImage = lastImage,
                            overlayRunning = overlayRunning,
                            onStartListening = vm::startListening,
                            onSendText = vm::sendText,
                            onSaveApiKey = vm::saveApiKey,
                            onNoticeShown = vm::clearNotice,
                            vm = vm
                        )
                    }
                }
            }
        }
    }
}
