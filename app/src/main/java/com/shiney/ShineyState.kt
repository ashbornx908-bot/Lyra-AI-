package com.shiney

enum class ShineyState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR;

    fun label(): String = when (this) {
        IDLE -> "Idle — ready"
        LISTENING -> "Listen kar rahi hoon..."
        THINKING -> "Soch rahi hoon..."
        SPEAKING -> "Bol rahi hoon..."
        ERROR -> "Thoda issue — dobara try karo"
    }
}