package com.lyra.assistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.lyra.assistant.ai.ApiKeyStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class LyraUiState(
    val hasApiKey: Boolean = false,
    val statusText: String = "No API key saved",
    val isSaveSuccess: Boolean = false,
    val isSaveError: Boolean = false,
    val saveMessage: String? = null
)

class LyraViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val apiKeyStore = ApiKeyStore(application)

    private val _uiState = MutableStateFlow(
        initialState(apiKeyStore.hasKey())
    )
    val uiState: StateFlow<LyraUiState> = _uiState.asStateFlow()

    fun saveApiKey(rawKey: String) {
        val trimmedKey = rawKey.trim()
        if (trimmedKey.isEmpty()) {
            _uiState.update {
                it.copy(
                    isSaveSuccess = false,
                    isSaveError = true,
                    saveMessage = "Please enter a valid Gemini API key."
                )
            }
            return
        }

        val saved = apiKeyStore.saveKey(trimmedKey)
        if (saved) {
            _uiState.update {
                it.copy(
                    hasApiKey = true,
                    statusText = "Gemini API key saved",
                    isSaveSuccess = true,
                    isSaveError = false,
                    saveMessage = "API key saved successfully."
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    hasApiKey = apiKeyStore.hasKey(),
                    statusText = "Failed to save API key",
                    isSaveSuccess = false,
                    isSaveError = true,
                    saveMessage = "Could not save the API key. Please try again."
                )
            }
        }
    }

    fun clearApiKey() {
        if (apiKeyStore.clearKey()) {
            _uiState.update {
                LyraUiState(
                    hasApiKey = false,
                    statusText = "No API key saved",
                    saveMessage = "API key removed."
                )
            }
        }
    }

    fun refreshKeyStatus() {
        val hasKey = apiKeyStore.hasKey()
        _uiState.update {
            it.copy(
                hasApiKey = hasKey,
                statusText = if (hasKey) "Gemini API key saved" else "No API key saved"
            )
        }
    }

    fun clearSaveMessage() {
        _uiState.update {
            it.copy(saveMessage = null, isSaveSuccess = false, isSaveError = false)
        }
    }

    private fun initialState(hasKey: Boolean): LyraUiState {
        return LyraUiState(
            hasApiKey = hasKey,
            statusText = if (hasKey) "Gemini API key saved" else "No API key saved"
        )
    }
}
