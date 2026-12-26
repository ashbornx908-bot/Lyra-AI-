package com.lyra.assistant.ui

import com.lyra.assistant.ai.FocusMode
import com.lyra.assistant.ai.LyraEmotion
import com.lyra.assistant.ai.LyraPersonality
import com.lyra.assistant.ai.MoodState
import kotlinx.coroutines.flow.MutableStateFlow

object LyraOverlayBus {
    val state = MutableStateFlow(LyraState.IDLE)
    val isAudioPlaying = MutableStateFlow(false)
    val emotion = MutableStateFlow(LyraEmotion.NEUTRAL)
    val mood = MutableStateFlow(MoodState.BADHIYA)
    val personality = MutableStateFlow(LyraPersonality.FRIENDLY_HINGLISH)
    val focusMode = MutableStateFlow(FocusMode.STUDY)
    val running = MutableStateFlow(false)
    val wakeWordRunning = MutableStateFlow(false)
    val appMicActive = MutableStateFlow(false)
    val liveConnected = MutableStateFlow(false)
    val muted = MutableStateFlow(false)
    val caption = MutableStateFlow("")
    val visionMode = MutableStateFlow("OFF") // OFF, CAMERA, SCREEN
    val isLiveModeActive = MutableStateFlow(false)
    val continuousMode = MutableStateFlow(false)
    val stealthMode = MutableStateFlow(false) // #80 silent/stealth mode
    val stopAllCounter = MutableStateFlow(0) // #12 STOP_ALL kill-switch signal
}
