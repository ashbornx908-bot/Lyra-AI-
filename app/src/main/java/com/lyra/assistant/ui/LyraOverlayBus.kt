package com.lyra.assistant.ui

import kotlinx.coroutines.flow.MutableStateFlow

object LyraOverlayBus {
    val state = MutableStateFlow(LyraState.IDLE)
    val running = MutableStateFlow(false)
    val appMicActive = MutableStateFlow(false)
    val liveConnected = MutableStateFlow(false)
    val muted = MutableStateFlow(false)
    val caption = MutableStateFlow("")
    val visionMode = MutableStateFlow("OFF") // OFF, CAMERA, SCREEN
    val continuousMode = MutableStateFlow(false)
}
