package com.shiney

sealed interface ShineyMessage {
    val text: String
    val timestamp: Long

    data class UserText(
        override val text: String,
        override val timestamp: Long = System.currentTimeMillis()
    ) : ShineyMessage

    data class ShineyReply(
        override val text: String,
        override val timestamp: Long = System.currentTimeMillis()
    ) : ShineyMessage
}