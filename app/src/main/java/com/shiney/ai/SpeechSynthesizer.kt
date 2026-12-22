package com.shiney.ai

interface SpeechSynthesizer {
    fun speak(text: String, onDone: () -> Unit)
    fun stop()
    fun release()
}