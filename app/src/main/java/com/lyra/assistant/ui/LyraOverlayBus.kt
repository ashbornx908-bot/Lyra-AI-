package com.lyra.assistant.ui

import kotlinx.coroutines.flow.MutableStateFlow

object LyraOverlayBus {
    val state = MutableStateFlow(LyraState.IDLE)
    val running = MutableStateFlow(false)
    val appMicActive = MutableStateFlow(false)
}
