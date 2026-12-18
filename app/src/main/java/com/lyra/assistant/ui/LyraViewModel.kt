package com.lyra.assistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.assistant.ai.ApiKeyStore
import com.lyra.assistant.ai.GeminiClient
import com.lyra.assistant.ai.LyraBrain
import com.lyra.assistant.automation.LyraToolExecutor
import com.lyra.assistant.ai.VoiceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LyraViewModel(application: Application) : AndroidViewModel(application) {

    private val keyStore = ApiKeyStore(application)
    private val tools = LyraToolExecutor(application)
    private var brain: LyraBrain? = keyStore.getKey()
        ?.takeIf { it.isNotBlank() }
        ?.let {
            LyraBrain(
                client = GeminiClient(it),
                tools = tools,
                onToolRunning = { running -> handleToolRunning(running) }
            )
        }

    private val _state = MutableStateFlow(LyraState.IDLE)
    val state: StateFlow<LyraState> = _state.asStateFlow()

    private val _lastReply = MutableStateFlow("")
    val lastReply: StateFlow<String> = _lastReply.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _hasKey = MutableStateFlow(brain != null)
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()

    private val _statusText = MutableStateFlow(
        if (brain != null) "Gemini API key saved" else "API key required"
    )
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val voice = VoiceManager(
        context = application,
        onSpeechResult = { text -> handleUserText(text) },
        onFailure = { message ->
            _notice.value = message
            _state.value = LyraState.IDLE
            _statusText.value = LyraState.IDLE.label()
        },
        onSpeakingDone = {
            _state.value = LyraState.IDLE
            _statusText.value = LyraState.IDLE.label()
        }
    )

    fun startListening() {
        if (_state.value != LyraState.IDLE) return
        _state.value = LyraState.LISTENING
        _statusText.value = LyraState.LISTENING.label()
        voice.startListening()
    }

    fun sendText(text: String) {
        handleUserText(text.trim())
    }

    fun saveApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            _notice.value = "Please paste a valid Gemini API key."
            return
        }

        val saved = keyStore.saveKey(trimmed)
        if (saved && keyStore.hasKey()) {
            brain = LyraBrain(
                client = GeminiClient(trimmed),
                tools = tools,
                onToolRunning = { running -> handleToolRunning(running) }
            )
            _hasKey.value = true
            _statusText.value = "Gemini API key saved"
            _notice.value = "API key saved successfully!"
        } else {
            val stillHasKey = keyStore.hasKey()
            _hasKey.value = stillHasKey
            _statusText.value = if (stillHasKey) "Gemini API key saved" else "API key not saved"
            _notice.value = "API key save nahi ho payi. Dobara try karo."
        }
    }

    fun clearApiKey() {
        if (keyStore.clearKey()) {
            brain = null
            _hasKey.value = false
            _statusText.value = "API key required"
            _notice.value = "API key removed."
        }
    }

    fun clearNotice() {
        _notice.value = null
    }

    private fun handleToolRunning(running: Boolean) {
        if (running) {
            _state.value = LyraState.THINKING
            _statusText.value = "Kaam kar rahi hoon..."
        } else if (_state.value == LyraState.THINKING) {
            _statusText.value = LyraState.THINKING.label()
        }
    }

    private fun handleUserText(text: String) {
        if (text.isBlank()) {
            _state.value = LyraState.IDLE
            _statusText.value = LyraState.IDLE.label()
            return
        }
        val currentBrain = brain ?: keyStore.getKey()
            ?.takeIf { it.isNotBlank() }
            ?.let {
                LyraBrain(
                    client = GeminiClient(it),
                    tools = tools,
                    onToolRunning = { running -> handleToolRunning(running) }
                )
            }
            ?.also {
                brain = it
                _hasKey.value = true
            }
        if (currentBrain == null) {
            _hasKey.value = false
            _statusText.value = "API key required"
            _notice.value = "Pehle Gemini API key daalo"
            _state.value = LyraState.IDLE
            return
        }
        _state.value = LyraState.THINKING
        _statusText.value = LyraState.THINKING.label()
        viewModelScope.launch {
            try {
                val reply = currentBrain.reply(text)
                _lastReply.value = reply
                _state.value = LyraState.SPEAKING
                _statusText.value = LyraState.SPEAKING.label()
                voice.speak(reply)
            } catch (e: Exception) {
                _notice.value = "Kuch gadbad ho gayi: ${e.message ?: "unknown error"}"
                _state.value = LyraState.IDLE
                _statusText.value = LyraState.IDLE.label()
            }
        }
    }

    override fun onCleared() {
        voice.release()
        super.onCleared()
    }
}
