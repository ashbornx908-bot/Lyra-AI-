package com.lyra.assistant.ui

import com.lyra.assistant.actions.CommandRouter
import com.lyra.assistant.actions.PhoneActions
import com.lyra.assistant.actions.ScreenAgent

import com.lyra.assistant.ElevenLabsSynthesizer

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.assistant.ai.ApiKeyStore
import com.lyra.assistant.ai.GeminiClient
import com.lyra.assistant.ai.LyraBrain
import com.lyra.assistant.ai.VoiceManager
import com.lyra.assistant.automation.LastImageStore
import com.lyra.assistant.automation.LyraToolExecutor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LyraViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Application = application
    private val keyStore = ApiKeyStore(application)
    private val toolExecutor = LyraToolExecutor(application) { keyStore.getKey() }

    private val _state = MutableStateFlow(LyraState.IDLE)
    val state: StateFlow<LyraState> = _state.asStateFlow()


    private val _lastImage = MutableStateFlow(LastImageStore.get(application))
    val lastImage: StateFlow<String?> = _lastImage.asStateFlow()

    private var brain: LyraBrain? = keyStore.getKey()?.let { makeBrain(it) }

    private val _hasKey = MutableStateFlow(brain != null)
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()

    private val _lastReply = MutableStateFlow("")
    val lastReply: StateFlow<String> = _lastReply.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val voice = VoiceManager(
        context = application,
        externalSynthesizer = ElevenLabsSynthesizer(application),
        onSpeechResult = { text ->
            LyraOverlayBus.appMicActive.value = false
            handleUserText(text)
        },
        onFailure = { message ->
            LyraOverlayBus.appMicActive.value = false
            _notice.value = message
            setState(LyraState.IDLE)
        },
        onSpeakingDone = { setState(LyraState.IDLE) }
    )

    fun startListening() {
        if (voice.isContinuousMode || _state.value == LyraState.LISTENING) {
            voice.stopContinuousListening()
            LyraOverlayBus.continuousMode.value = false
            LyraOverlayBus.appMicActive.value = false
            setState(LyraState.IDLE)
            return
        }
        if (_state.value != LyraState.IDLE) return
        voice.isContinuousMode = true
        LyraOverlayBus.continuousMode.value = true
        LyraOverlayBus.appMicActive.value = true
        setState(LyraState.LISTENING)
        voice.startListening()
    }

    fun sendText(text: String) {
        handleUserText(text.trim())
    }

    fun saveApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return
        keyStore.saveKey(trimmed)
        brain = makeBrain(trimmed)
        _hasKey.value = true
    }

    fun saveElevenLabsKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return
        keyStore.saveElevenLabsKey(trimmed)
    }

    fun getElevenLabsKey(): String = keyStore.getElevenLabsKey() ?: ""

    fun clearNotice() {
        _notice.value = null
    }

    private fun setState(newState: LyraState) {
        _state.value = newState
        LyraOverlayBus.state.value = newState
    }

    private fun makeBrain(key: String): LyraBrain =
        LyraBrain(GeminiClient(key), toolExecutor) { running ->
            setState(if (running) LyraState.AUTOMATING else LyraState.THINKING)
            if (!running) {
                _lastImage.value = LastImageStore.get(appContext)
            }
        }

    private fun handleUserText(text: String) {
        if (text.isBlank()) {
            setState(LyraState.IDLE)
            return
        }
        val actionReply = CommandRouter.route(appContext, text)
        if (actionReply != null) {
            _lastReply.value = actionReply
            if (actionReply.startsWith("Stopped all") || LyraOverlayBus.stealthMode.value) {
                if (actionReply.startsWith("Stopped all")) voice.stopAll()
                setState(LyraState.IDLE)
                return
            }
            setState(LyraState.SPEAKING)
            voice.speak(actionReply)
            return
        }
        val currentBrain = brain
        if (currentBrain == null) {
            _notice.value = "Pehle Gemini API key daalo"
            setState(LyraState.IDLE)
            return
        }
        setState(LyraState.THINKING)
        viewModelScope.launch {
            try {
                val lowerText = text.lowercase()
                val isMultiStepTask = (lowerText.contains(" and ") || lowerText.contains(" aur ") || lowerText.contains(" phir ")) &&
                    (lowerText.contains("open ") || lowerText.contains("play ") || lowerText.contains("send ") || lowerText.contains("search ") || lowerText.contains("tap ") || lowerText.contains("click ") || lowerText.contains("scroll "))
                val reply = if (isMultiStepTask) {
                    ScreenAgent.runGoal(appContext, text) { prompt -> currentBrain.reply(prompt) }
                } else {
                    currentBrain.reply(text)
                }
                _lastReply.value = reply
                _lastImage.value = LastImageStore.get(appContext)
                if (LyraOverlayBus.stealthMode.value) {
                    setState(LyraState.IDLE)
                } else {
                    setState(LyraState.SPEAKING)
                    voice.speak(reply)
                }
            } catch (e: Exception) {
                _notice.value = "Kuch gadbad ho gayi: ${e.message ?: "unknown error"}"
                setState(LyraState.IDLE)
            }
        }
    }

    override fun onCleared() {
        LyraOverlayBus.appMicActive.value = false
        voice.release()
        super.onCleared()
    }
}
