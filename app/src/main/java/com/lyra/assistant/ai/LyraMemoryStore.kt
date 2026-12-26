package com.lyra.assistant.ai

import android.content.Context

/**
 * Lightweight local persistent memory store ("Yaadein" / Capability #9).
 * Stores a JSON array of {id, text, timestamp} in SharedPreferences via [LyraLocalStore]
 * so existing saved memories stay intact with zero migration overhead on 4GB RAM devices.
 */
class LyraMemoryStore(context: Context) {

    private val localStore = LyraLocalStore(context.applicationContext)

    fun loadAll(): List<MemoryItem> = localStore.loadMemories()

    fun recent(limit: Int = DEFAULT_PROMPT_LIMIT): List<MemoryItem> =
        localStore.loadMemories().take(limit.coerceIn(1, 20))

    fun add(text: String): List<MemoryItem> = localStore.addMemory(text)

    fun update(id: String, newText: String): List<MemoryItem> = localStore.updateMemory(id, newText)

    fun delete(id: String): List<MemoryItem> = localStore.deleteMemory(id)

    /** Formats the top recent memories for injection into LyraBrain's system prompt. */
    fun buildPromptBlock(limit: Int = DEFAULT_PROMPT_LIMIT): String {
        val items = recent(limit)
        if (items.isEmpty()) return ""
        return buildString {
            appendLine("Saved user memories (Yaadein — remember across restarts):")
            items.forEach { appendLine("- ${it.text}") }
        }.trimEnd()
    }

    companion object {
        const val DEFAULT_PROMPT_LIMIT = 10

        fun extractMemoryCommand(text: String): String? =
            LyraLocalStore.extractMemoryCommand(text)
    }
}
