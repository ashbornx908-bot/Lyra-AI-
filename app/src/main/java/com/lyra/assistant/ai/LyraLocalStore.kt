package com.lyra.assistant.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class MoodState(
    val label: String,
    val subtitle: String,
    val emoji: String,
    val toneHint: String,
    val pitchOffset: Float,
    val rateOffset: Float
) {
    BADHIYA(
        label = "Badhiya",
        subtitle = "High energy",
        emoji = "😄",
        toneHint = "User feels great and upbeat; keep your tone cheerful and encouraging.",
        pitchOffset = 0.03f,
        rateOffset = 0.03f
    ),
    THAKA_HUA(
        label = "Thaka hua",
        subtitle = "Take it easy",
        emoji = "😴",
        toneHint = "User feels tired; be extra gentle, calm, soothing, and brief.",
        pitchOffset = -0.04f,
        rateOffset = -0.06f
    ),
    FOCUSED(
        label = "Focused",
        subtitle = "Deep work",
        emoji = "🎯",
        toneHint = "User is in deep focus mode; be crisp, direct, and distraction-free.",
        pitchOffset = -0.02f,
        rateOffset = 0.02f
    ),
    CHILL(
        label = "Chill",
        subtitle = "Relaxed vibe",
        emoji = "😎",
        toneHint = "User is relaxed; keep it friendly, warm, and easygoing.",
        pitchOffset = 0.0f,
        rateOffset = -0.02f
    );

    fun next(): MoodState {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

enum class LyraPersonality(
    val id: String,
    val displayName: String,
    val promptInstruction: String
) {
    FRIENDLY_HINGLISH(
        id = "friendly",
        displayName = "Sweet GF Hinglish",
        promptInstruction = "Speak natural, affectionate, caring, slightly playful Hinglish like a sweet girlfriend who genuinely cares about Boss."
    ),
    FAST_DIRECT(
        id = "direct",
        displayName = "Fast & Direct",
        promptInstruction = "Be ultra-concise, sharp, and straight to the point in simple Hinglish/English. Zero fluff."
    ),
    STUDY_TUTOR(
        id = "tutor",
        displayName = "Study Tutor",
        promptInstruction = "Act like a patient, clear Indian study tutor. Explain concepts simply with quick memory tricks or examples."
    );

    companion object {
        fun fromId(id: String?): LyraPersonality = entries.firstOrNull { it.id == id } ?: FRIENDLY_HINGLISH
    }
}

enum class FocusMode(
    val id: String,
    val label: String,
    val emoji: String,
    val promptInstruction: String
) {
    STUDY(
        id = "study",
        label = "Study",
        emoji = "📚",
        promptInstruction = "FOCUS MODE: STUDY. Give concise, distraction-free, exam-ready answers with key formulas, bullet points, and clear step-by-step explanations. Skip unnecessary hype or tangents."
    ),
    CREATOR(
        id = "creator",
        label = "Creator",
        emoji = "🎬",
        promptInstruction = "FOCUS MODE: CREATOR. Prioritize scroll-stopping hooks, YouTube/Shorts scripts, viral content ideas, mobile edit blueprints, pacing, and channel growth strategy."
    );

    companion object {
        fun fromId(id: String?): FocusMode = entries.firstOrNull { it.id == id } ?: STUDY
    }
}

data class MemoryItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class JournalEntry(
    val id: String = UUID.randomUUID().toString(),
    val date: String,
    val summary: String,
    val rawText: String = ""
)

data class AajTask(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val done: Boolean = false
)

/**
 * Lightweight local JSON/SharedPreferences persistence for 4GB RAM devices.
 * Stores Mood, Personality, Aaj checklist/targets, Yaadein memories, Voice Journal entries,
 * and pre-cached offline Hinglish fallback phrases.
 */
class LyraLocalStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // --- Mood Tracker ---
    fun getMood(): MoodState {
        val saved = prefs.getString(KEY_MOOD, null) ?: return MoodState.BADHIYA
        return runCatching { MoodState.valueOf(saved) }.getOrDefault(MoodState.BADHIYA)
    }

    fun setMood(mood: MoodState) {
        prefs.edit().putString(KEY_MOOD, mood.name).apply()
    }

    // --- Personality Switcher ---
    fun getPersonality(): LyraPersonality =
        LyraPersonality.fromId(prefs.getString(KEY_PERSONALITY, null))

    fun setPersonality(personality: LyraPersonality) {
        prefs.edit().putString(KEY_PERSONALITY, personality.id).apply()
    }

    // --- Focus Mode (Study vs Creator) ---
    fun getFocusMode(): FocusMode =
        FocusMode.fromId(prefs.getString(KEY_FOCUS_MODE, null))

    fun setFocusMode(mode: FocusMode) {
        prefs.edit().putString(KEY_FOCUS_MODE, mode.id).apply()
    }

    // --- Aaj (Daily Summary) ---
    fun getStudyTarget(): String =
        prefs.getString(KEY_STUDY_TARGET, "2 hrs focused revision") ?: "2 hrs focused revision"

    fun setStudyTarget(target: String) {
        prefs.edit().putString(KEY_STUDY_TARGET, target.trim()).apply()
    }

    fun getPendingReminders(): String =
        prefs.getString(KEY_REMINDERS, "Paani piyo, 25-min Pomodoro karo") ?: "Paani piyo, 25-min Pomodoro karo"

    fun setPendingReminders(reminders: String) {
        prefs.edit().putString(KEY_REMINDERS, reminders.trim()).apply()
    }

    fun loadAajTasks(): List<AajTask> {
        val raw = prefs.getString(KEY_AAJ_TASKS, null) ?: return defaultAajTasks()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val text = o.optString("text").trim()
                    if (text.isEmpty()) continue
                    add(
                        AajTask(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            text = text,
                            done = o.optBoolean("done", false)
                        )
                    )
                }
            }.ifEmpty { defaultAajTasks() }
        } catch (_: Exception) {
            defaultAajTasks()
        }
    }

    fun saveAajTasks(tasks: List<AajTask>) {
        val arr = JSONArray()
        tasks.forEach { t ->
            arr.put(JSONObject().put("id", t.id).put("text", t.text).put("done", t.done))
        }
        prefs.edit().putString(KEY_AAJ_TASKS, arr.toString()).apply()
    }

    private fun defaultAajTasks(): List<AajTask> = listOf(
        AajTask(text = "Aaj ka main topic revise karo", done = false),
        AajTask(text = "Ek Pomodoro (25 min) complete karo", done = false),
        AajTask(text = "Raat ko 1-min voice journal save karo", done = false)
    )

    // --- Yaadein (Smart Memory Manager) ---
    fun loadMemories(): List<MemoryItem> {
        migrateLegacyYaadeinIfNeeded()
        val raw = prefs.getString(KEY_MEMORIES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val text = o.optString("text").trim()
                    if (text.isEmpty()) continue
                    add(
                        MemoryItem(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            text = text,
                            timestamp = o.optLong("timestamp", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveMemories(items: List<MemoryItem>) {
        val arr = JSONArray()
        items.forEach { m ->
            arr.put(JSONObject().put("id", m.id).put("text", m.text).put("timestamp", m.timestamp))
        }
        prefs.edit().putString(KEY_MEMORIES, arr.toString()).apply()
    }

    fun addMemory(text: String): List<MemoryItem> {
        val clean = text.trim()
        if (clean.isEmpty()) return loadMemories()
        val updated = listOf(MemoryItem(text = clean)) + loadMemories()
        saveMemories(updated)
        return updated
    }

    fun updateMemory(id: String, newText: String): List<MemoryItem> {
        val clean = newText.trim()
        if (clean.isEmpty()) return loadMemories()
        val updated = loadMemories().map {
            if (it.id == id) it.copy(text = clean, timestamp = System.currentTimeMillis()) else it
        }
        saveMemories(updated)
        return updated
    }

    fun deleteMemory(id: String): List<MemoryItem> {
        val updated = loadMemories().filterNot { it.id == id }
        saveMemories(updated)
        return updated
    }

    private fun migrateLegacyYaadeinIfNeeded() {
        if (prefs.getBoolean(KEY_MEMORIES_MIGRATED, false)) return
        prefs.edit().putBoolean(KEY_MEMORIES_MIGRATED, true).apply()
        val legacy = File(appContext.filesDir, "lyra_yaadein.txt")
        if (legacy.exists()) {
            val lines = runCatching { legacy.readLines() }.getOrDefault(emptyList())
                .map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isNotEmpty()) {
                saveMemories(lines.map { MemoryItem(text = it) })
            }
        }
    }

    // --- 1-Minute Voice Journal ---
    fun loadJournalEntries(): List<JournalEntry> {
        migrateLegacyJournalIfNeeded()
        val raw = prefs.getString(KEY_JOURNAL, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val summary = o.optString("summary").trim()
                    if (summary.isEmpty()) continue
                    add(
                        JournalEntry(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            date = o.optString("date").ifBlank { todayLabel() },
                            summary = summary,
                            rawText = o.optString("rawText")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveJournalEntries(entries: List<JournalEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("date", e.date)
                    .put("summary", e.summary)
                    .put("rawText", e.rawText)
            )
        }
        prefs.edit().putString(KEY_JOURNAL, arr.toString()).apply()
    }

    fun addJournalEntry(summary: String, rawText: String = ""): List<JournalEntry> {
        val clean = summary.trim()
        if (clean.isEmpty()) return loadJournalEntries()
        val updated = listOf(JournalEntry(date = todayLabel(), summary = clean, rawText = rawText.trim())) + loadJournalEntries()
        saveJournalEntries(updated)
        return updated
    }

    fun deleteJournalEntry(id: String): List<JournalEntry> {
        val updated = loadJournalEntries().filterNot { it.id == id }
        saveJournalEntries(updated)
        return updated
    }

    private fun migrateLegacyJournalIfNeeded() {
        if (prefs.getBoolean(KEY_JOURNAL_MIGRATED, false)) return
        prefs.edit().putBoolean(KEY_JOURNAL_MIGRATED, true).apply()
        val legacy = File(appContext.filesDir, "lyra_journal.txt")
        if (legacy.exists()) {
            val content = runCatching { legacy.readText().trim() }.getOrDefault("")
            if (content.isNotEmpty()) {
                saveJournalEntries(listOf(JournalEntry(date = todayLabel(), summary = content, rawText = content)))
            }
        }
    }

    // --- Weather Cache ---
    fun getCachedWeather(): WeatherInfo? {
        val raw = prefs.getString(KEY_WEATHER_CACHE, null) ?: return null
        return try {
            val o = JSONObject(raw)
            WeatherInfo(
                location = o.optString("location", "Umrangso"),
                tempC = o.optDouble("tempC", 0.0),
                humidity = o.optInt("humidity", 0),
                condition = o.optString("condition", "Clear"),
                tip = o.optString("tip", ""),
                updatedAt = o.optLong("updatedAt", 0L)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun saveCachedWeather(info: WeatherInfo) {
        val o = JSONObject()
            .put("location", info.location)
            .put("tempC", info.tempC)
            .put("humidity", info.humidity)
            .put("condition", info.condition)
            .put("tip", info.tip)
            .put("updatedAt", info.updatedAt)
        prefs.edit().putString(KEY_WEATHER_CACHE, o.toString()).apply()
    }

    // --- YouTube Creator Studio Saved Drafts ---
    fun loadCreatorDrafts(): List<CreatorDraft> {
        val raw = prefs.getString(KEY_CREATOR_DRAFTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val content = o.optString("content").trim()
                    if (content.isEmpty()) continue
                    val agentId = o.optString("agentId", YouTubeAgent.YT_SCRIPT.id)
                    add(
                        CreatorDraft(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            agentId = agentId,
                            agentBadge = o.optString("agentBadge", YouTubeAgent.fromId(agentId).badge),
                            title = o.optString("title", YouTubeAgent.fromId(agentId).badge),
                            content = content,
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveCreatorDrafts(drafts: List<CreatorDraft>) {
        val arr = JSONArray()
        drafts.take(50).forEach { d ->
            arr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("agentId", d.agentId)
                    .put("agentBadge", d.agentBadge)
                    .put("title", d.title)
                    .put("content", d.content)
                    .put("createdAt", d.createdAt)
            )
        }
        prefs.edit().putString(KEY_CREATOR_DRAFTS, arr.toString()).apply()
    }

    fun addCreatorDraft(agent: YouTubeAgent, title: String, content: String): List<CreatorDraft> {
        val clean = content.trim()
        if (clean.isEmpty()) return loadCreatorDrafts()
        val draft = CreatorDraft(
            agentId = agent.id,
            agentBadge = agent.badge,
            title = title.trim().ifBlank { agent.badge },
            content = clean
        )
        val updated = (listOf(draft) + loadCreatorDrafts()).take(50)
        saveCreatorDrafts(updated)
        return updated
    }

    fun deleteCreatorDraft(id: String): List<CreatorDraft> {
        val updated = loadCreatorDrafts().filterNot { it.id == id }
        saveCreatorDrafts(updated)
        return updated
    }

    companion object {
        private const val PREFS_NAME = "lyra_local_data"
        private const val KEY_MOOD = "mood_state"
        private const val KEY_PERSONALITY = "personality_id"
        private const val KEY_FOCUS_MODE = "focus_mode_id"
        private const val KEY_STUDY_TARGET = "aaj_study_target"
        private const val KEY_REMINDERS = "aaj_reminders"
        private const val KEY_AAJ_TASKS = "aaj_tasks_json"
        private const val KEY_MEMORIES = "yaadein_memories_json"
        private const val KEY_MEMORIES_MIGRATED = "yaadein_migrated"
        private const val KEY_JOURNAL = "journal_entries_json"
        private const val KEY_JOURNAL_MIGRATED = "journal_migrated"
        private const val KEY_WEATHER_CACHE = "weather_cache_json"
        private const val KEY_CREATOR_DRAFTS = "creator_drafts_json"

        private val MEMORY_PATTERNS = listOf(
            Regex("""(?i)\b(?:yaad\s+rakhna|yaad\s+rakho|yaad\s+karo|remember\s+that|remember|save\s+this\s+memory|save\s+memory)\s*[:,-]?\s*(.+)""")
        )

        /** Detects "yaad rakhna ..." / "remember ..." requests and returns the extracted fact. */
        fun extractMemoryCommand(text: String): String? {
            for (regex in MEMORY_PATTERNS) {
                val match = regex.find(text.trim()) ?: continue
                val fact = match.groupValues[1].trim().trimEnd('.', '!', '?')
                if (fact.length >= 3) return fact
            }
            return null
        }

        val OFFLINE_REPLIES = listOf(
            "Internet thoda slow lag raha hai, ek second...",
            "Abhi connection weak hai, thoda ruk kar phir bolo!",
            "Network break ho gaya lagta hai, par main yahin hoon.",
            "Signal thoda kam hai — local actions abhi bhi kaam karenge.",
            "Server se response nahi aaya, ek baar phir try karo.",
            "Wi-Fi ya data check kar lo, phir turant jawab doongi.",
            "Thoda hang ho gaya internet, par ghabrao mat!",
            "Abhi offline hoon, par Yaadein aur Timer ready hain.",
            "Timeout ho gaya — chhota sawaal dubara puchho.",
            "Connection slow hai aaj, thoda sabar karo!",
            "Bhai net atak gaya, ek pal baad phir try karte hain.",
            "Internet reconnect hote hi main wapas full speed mein hoon!"
        )

        fun randomOfflineReply(): String = OFFLINE_REPLIES.random()

        fun todayLabel(): String =
            SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH).format(Date())
    }
}
