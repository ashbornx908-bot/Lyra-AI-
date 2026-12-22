package com.shiney.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ShineyMemory(
    val id: String,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Persistent Yaadein memory stored as a JSON array in private preferences.
 * The brain reads a synchronous snapshot so it can inject every saved fact into
 * Gemini's system instruction; the UI always mutates through suspend IO calls.
 */
class ShineyMemoryStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("shiney_memory", Context.MODE_PRIVATE)

    suspend fun load(): List<ShineyMemory> = withContext(Dispatchers.IO) { readMemory() }

    suspend fun add(text: String): ShineyMemory? = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) return@withContext null
        val now = System.currentTimeMillis()
        val memory = ShineyMemory(UUID.randomUUID().toString(), clean, now, now)
        val list = readMemory().toMutableList()
        list.add(0, memory)
        writeMemory(list)
        memory
    }

    suspend fun update(id: String, text: String): Boolean = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) return@withContext false
        val list = readMemory().toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return@withContext false
        val old = list[index]
        list[index] = old.copy(text = clean, updatedAt = System.currentTimeMillis())
        writeMemory(list)
        true
    }

    suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        val list = readMemory().toMutableList()
        val removed = list.removeAll { it.id == id }
        if (removed) writeMemory(list)
        removed
    }

    /** Synchronous, small read used by the AI brain when building its system prompt. */
    fun snapshot(): List<ShineyMemory> = readMemory()

    private fun readMemory(): List<ShineyMemory> {
        val raw = prefs.getString(KEY_MEMORIES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<ShineyMemory>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifEmpty { UUID.randomUUID().toString() }
                val text = obj.optString("text").trim()
                if (text.isEmpty()) continue
                result.add(
                    ShineyMemory(
                        id = id,
                        text = text,
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
            result
        } catch (e: Exception) {
            // Corrupted storage must never crash the assistant; start with an empty memory.
            emptyList()
        }
    }

    private fun writeMemory(memories: List<ShineyMemory>): Boolean {
        val array = JSONArray()
        memories.forEach { memory ->
            array.put(
                JSONObject()
                    .put("id", memory.id)
                    .put("text", memory.text)
                    .put("createdAt", memory.createdAt)
                    .put("updatedAt", memory.updatedAt)
            )
        }
        return prefs.edit().putString(KEY_MEMORIES, array.toString()).commit()
    }

    companion object {
        private const val KEY_MEMORIES = "memories"
    }
}