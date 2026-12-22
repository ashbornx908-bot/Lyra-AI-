package com.shiney.ui

import android.app.Application
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shiney.ShineyMessage
import com.shiney.ShineyOverlayBus
import com.shiney.ai.ShineyApiStore
import com.shiney.ai.ShineyMemory
import com.shiney.ai.ShineyMemoryStore
import com.shiney.ai.ShineySettings
import com.shiney.ai.ShineyVoiceEngine
import com.shiney.ai.VoiceEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class ShineyViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Application = application
    private val apiStore = ShineyApiStore(appContext)
    private val memoryStore = ShineyMemoryStore(appContext)
    private val engine = ShineyVoiceEngine.getInstance(appContext)

    private val _messages = MutableStateFlow<List<ShineyMessage>>(emptyList())
    val messages: StateFlow<List<ShineyMessage>> = _messages.asStateFlow()

    private val _memories = MutableStateFlow<List<ShineyMemory>>(emptyList())
    val memories: StateFlow<List<ShineyMemory>> = _memories.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _hasGeminiKey = MutableStateFlow(apiStore.hasGeminiKey())
    val hasGeminiKey: StateFlow<Boolean> = _hasGeminiKey.asStateFlow()

    val state = ShineyOverlayBus.state
    val overlayRunning = ShineyOverlayBus.running

    init {
        engine.events.onEach { event ->
            when (event) {
                is VoiceEvent.UserText -> _messages.update { messages -> messages + ShineyMessage.UserText(event.text) }
                is VoiceEvent.Reply -> _messages.update { messages -> messages + ShineyMessage.ShineyReply(event.text) }
                is VoiceEvent.Error -> _notice.value = event.message
            }
        }.launchIn(viewModelScope)

        viewModelScope.launch {
            _hasGeminiKey.value = apiStore.hasGeminiKey()
        }

        viewModelScope.launch {
            _memories.value = memoryStore.load()
        }
    }

    fun sendCommand(text: String) {
        engine.sendText(text)
    }

    fun startListening() {
        engine.startListening()
    }

    fun stopListening() {
        engine.stopListening()
    }

    fun toggleListening() {
        engine.toggleListening()
    }

    fun clearNotice() {
        _notice.value = null
    }

    fun refreshKeys() {
        _hasGeminiKey.value = apiStore.hasGeminiKey()
    }

    suspend fun refreshMemories() {
        _memories.value = memoryStore.load()
    }

    suspend fun addMemory(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        memoryStore.add(clean)
        _memories.value = memoryStore.load()
    }

    suspend fun updateMemory(id: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        memoryStore.update(id, clean)
        _memories.value = memoryStore.load()
    }

    suspend fun deleteMemory(id: String) {
        memoryStore.delete(id)
        _memories.value = memoryStore.load()
    }

    fun saveGeminiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) return
        apiStore.saveGeminiKey(trimmed)
        _hasGeminiKey.value = true
    }

    fun saveElevenLabsKey(apiKey: String) {
        apiStore.saveElevenLabsKey(apiKey)
    }

    fun saveVoiceId(voiceId: String) {
        apiStore.saveElevenLabsVoiceId(voiceId)
    }

    fun saveGeminiModel(model: String) {
        apiStore.saveGeminiModel(model)
    }

    fun saveElevenLabsModel(model: String) {
        apiStore.saveElevenLabsModel(model)
    }

    fun saveOverlayStyle(style: String) {
        ShineySettings(appContext).overlayStyle = style
    }

    fun saveNeonGlow(enabled: Boolean) {
        ShineySettings(appContext).neonGlowEnabled = enabled
    }

    fun currentGeminiKey(): String = apiStore.getGeminiKey() ?: ""
    fun currentElevenLabsKey(): String = apiStore.getElevenLabsKey() ?: ""
    fun currentVoiceId(): String = apiStore.getElevenLabsVoiceId()
    fun currentGeminiModel(): String = apiStore.getGeminiModel()
    fun currentElevenLabsModel(): String = apiStore.getElevenLabsModel()
    fun currentOverlayStyle(): String = ShineySettings(appContext).overlayStyle
    fun currentCharacterMode(): Boolean =
        ShineySettings(appContext).overlayStyle == ShineySettings.STYLE_CHARACTER
    fun currentNeonGlow(): Boolean = ShineySettings(appContext).neonGlowEnabled

    fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(appContext)

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
}