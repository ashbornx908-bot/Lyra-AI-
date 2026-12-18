package com.lyra.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lyra.assistant.ui.LyraBackground
import com.lyra.assistant.ui.LyraDashboardScreen
import com.lyra.assistant.ui.LyraOverlayBus
import com.lyra.assistant.ui.LyraTheme
import com.lyra.assistant.ui.LyraViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LyraTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = LyraBackground
                ) {
                    val vm: LyraViewModel = viewModel()
                    val state by vm.state.collectAsState()
                    val hasKey by vm.hasKey.collectAsState()
                    val lastReply by vm.lastReply.collectAsState()
                    val notice by vm.notice.collectAsState()
                    val sparks by vm.sparks.collectAsState()
                    val overlayRunning by LyraOverlayBus.running.collectAsState()

                    LyraDashboardScreen(
                        state = state,
                        hasKey = hasKey,
                        lastReply = lastReply,
                        notice = notice,
                        sparks = sparks,
                        overlayRunning = overlayRunning,
                        onStartListening = vm::startListening,
                        onSendText = vm::sendText,
                        onSaveApiKey = vm::saveApiKey,
                        onNoticeShown = vm::clearNotice
                    )
                }
            }
        }
    }
}
