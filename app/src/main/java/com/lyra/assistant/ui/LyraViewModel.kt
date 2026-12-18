package com.lyra.assistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.assistant.ai.ApiKeyStore
import com.lyra.assistant.ai.GeminiClient
import com.lyra.assistant.ai.LyraBrain
import com.lyra.assistant.ai.VoiceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LyraViewModel(application: Application) : AndroidViewModel(application) {

    private val keyStore = ApiKeyStore(application)
    private var brain: LyraBrain? = keyStore.getKey()?.let { LyraBrain(GeminiClient(it)) }

    private val _state = MutableStateFlow(LyraState.IDLE)
    val state: StateFlow<LyraState> = _state.asStateFlow()

    private val _lastReply = MutableStateFlow("")
    val lastReply: StateFlow<String> = _lastReply.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _hasKey = MutableStateFlow(brain != null)
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()

    private val voice = VoiceManager(
        context = application,
        onSpeechResult = { text -> handleUserText(text) },
        onFailure = { message ->
            _notice.value = message
            _state.value = LyraState.IDLE
        },
        onSpeakingDone = { _state.value = LyraState.IDLE }
    )

    fun startListening() {
        if (_state.value != LyraState.IDLE) return
        _state.value = LyraState.LISTENING
        voice.startListening()
    }

    fun sendText(text: String) {
        handleUserText(text.trim())
    }

    fun saveApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return
        keyStore.saveKey(trimmed)
        brain = LyraBrain(GeminiClient(trimmed))
        _hasKey.value = true
    }

    fun clearNotice() {
        _notice.value = null
    }

    private fun handleUserText(text: String) {
        if (text.isBlank()) {
            _state.value = LyraState.IDLE
            return
        }
        val currentBrain = brain
        if (currentBrain == null) {
            _notice.value = "Pehle Gemini API key daalo"
            _state.value = LyraState.IDLE
            return
        }
        _state.value = LyraState.THINKING
        viewModelScope.launch {
            try {
                val reply = currentBrain.reply(text)
                _lastReply.value = reply
                _state.value = LyraState.SPEAKING
                voice.speak(reply)
            } catch (e: Exception) {
                _notice.value = "Kuch gadbad ho gayi: ${e.message ?: "unknown error"}"
                _state.value = LyraState.IDLE
            }
        }
    }

    override fun onCleared() {
        voice.release()
        super.onCleared()
    }
}
