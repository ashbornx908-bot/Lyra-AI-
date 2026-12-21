package com.pocketjarvis.app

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
import com.pocketjarvis.app.ui.LyraBackground
import com.pocketjarvis.app.ui.LyraDashboardScreen
import com.pocketjarvis.app.ui.LyraOverlayBus
import com.pocketjarvis.app.ui.LyraTheme
import com.pocketjarvis.app.ui.LyraViewModel
import com.pocketjarvis.app.ui.SetupScreen
import com.pocketjarvis.app.ui.allPermissionsGranted

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                val wakeIntent = android.content.Intent(this, com.pocketjarvis.app.voice.WakeWordService::class.java)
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

                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                        refreshKey += 1
                    }

                    val vm: LyraViewModel = viewModel()
                    val state by vm.state.collectAsState()
                    val hasKey by vm.hasKey.collectAsState()
                    val lastReply by vm.lastReply.collectAsState()
                    val notice by vm.notice.collectAsState()
                    val lastImage by vm.lastImage.collectAsState()
                    val overlayRunning by LyraOverlayBus.running.collectAsState()
                    val pendingApproval by vm.pendingApproval.collectAsState()
                    val memoryFacts by vm.facts.collectAsState()
                    val tasks by vm.tasks.collectAsState()
                    val recentEvents by vm.recentEvents.collectAsState()
                    val online by vm.online.collectAsState()
                    var lastVoiceText by remember { mutableStateOf<String?>(null) }

                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                        refreshKey += 1
                        val spoken = intent.getStringExtra("extra_voice_text")?.trim()?.takeIf { it.isNotBlank() }
                        if (spoken != null && spoken != lastVoiceText) {
                            lastVoiceText = spoken
                            intent.removeExtra("extra_voice_text")
                            vm.sendText(spoken)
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
                            pendingApproval = pendingApproval,
                            onApprove = vm::approvePending,
                            memoryFacts = memoryFacts,
                            tasks = tasks,
                            recentEvents = recentEvents,
                            online = online,
                            onSaveApiKey = vm::saveApiKey,
                            onSaveElevenLabsKey = vm::saveElevenLabsKey,
                            onClearMemory = { vm.clearMemory(it) },
                            onResumeTask = { vm.resumeTask(it) },
                            onRefreshMemory = vm::refreshMemory,
                            onStartListening = vm::startListening,
                            onSendText = vm::sendText,
                            onNoticeShown = vm::clearNotice
                        )
                    }
                }
            }
        }
    }
}
