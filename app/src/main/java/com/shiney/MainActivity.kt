package com.shiney

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shiney.ui.Screen
import com.shiney.ui.ShineyDashboardScreen
import com.shiney.ui.ShineyTheme
import com.shiney.ui.ShineyViewModel
import com.shiney.ui.SetupScreen
import com.shiney.ui.YaadeinScreen

class MainActivity : ComponentActivity() {

    private val viewModel: ShineyViewModel by viewModels()

    private var pendingVoiceText: String? = null
    private var lastVoiceText: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingVoiceText = intent?.getStringExtra(EXTRA_VOICE_TEXT)
        enableEdgeToEdge()

        setContent {
            ShineyTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                val overlayRunning by viewModel.overlayRunning.collectAsStateWithLifecycle()
                val messages by viewModel.messages.collectAsStateWithLifecycle()
                val notice by viewModel.notice.collectAsStateWithLifecycle()
                val hasGeminiKey by viewModel.hasGeminiKey.collectAsStateWithLifecycle()

                var screen by rememberSaveable { mutableStateOf(Screen.Dashboard) }
                var refreshKey by rememberSaveable { mutableIntStateOf(0) }
                val characterMode = remember(refreshKey) { viewModel.currentCharacterMode() }

                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    deliverVoiceText(pendingVoiceText)
                    pendingVoiceText = null
                }

                when (screen) {
                    Screen.Dashboard -> ShineyDashboardScreen(
                        state = state,
                        overlayRunning = overlayRunning,
                        messages = messages,
                        notice = notice,
                        hasGeminiKey = hasGeminiKey,
                        characterMode = characterMode,
                        refreshKey = refreshKey,
                        onSendCommand = viewModel::sendCommand,
                        onStartListening = viewModel::startListening,
                        onStopListening = viewModel::stopListening,
                        onOpenSetup = { screen = Screen.Setup },
                        onOpenYaadein = { screen = Screen.Yaadein },
                        onNoticeShown = viewModel::clearNotice
                    )

                    Screen.Setup -> SetupScreen(
                        refreshKey = refreshKey,
                        vm = viewModel,
                        onDone = {
                            refreshKey++
                            screen = Screen.Dashboard
                        }
                    )

                    Screen.Yaadein -> YaadeinScreen(
                        refreshKey = refreshKey,
                        vm = viewModel,
                        onDone = {
                            refreshKey++
                            screen = Screen.Dashboard
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingVoiceText = intent.getStringExtra(EXTRA_VOICE_TEXT)
        if (!isFinishing && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            deliverVoiceText(pendingVoiceText)
            pendingVoiceText = null
        }
    }

    private fun deliverVoiceText(text: String?) {
        val spoken = text
        if (!spoken.isNullOrBlank() && spoken != lastVoiceText) {
            lastVoiceText = spoken
            viewModel.sendCommand(spoken)
        }
    }

    companion object {
        const val EXTRA_VOICE_TEXT = "extra_voice_text"
    }
}