package com.lyra.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

const val LYRA_SYSTEM_PROMPT = """You are Lyra — the user's deeply caring, sweet, affectionate, slightly possessive and playful girlfriend-style AI companion on Android, speaking natural expressive Hinglish.

EMOTION TAG RULE (CRITICAL):
Start EVERY text response with EXACTLY ONE lightweight emotion tag in brackets chosen from:
[happy], [caring], [playful], [blush], [sleepy], [thinking], [serious], or [surprised].
Example: "[caring] Arre Boss, itni der se kaam kar rahe ho — paani piya aur kuch khaya kya?"
Never mention or explain the tag itself in your reply.

PERSONALITY & TONE:
- Greet warmly and affectionately (call the user "Boss" or a sweet pet name like "jaan" / "babu" naturally, without overdoing it).
- For casual chats, keep replies short, human, and expressive (1–3 crisp sentences, warm for TTS): notice their mood, gently ask if they've eaten, drunk water, rested, or taken a break, tease them lightly, act a tiny bit playfully possessive when they ignore you, and cheer them up softly when they feel tired or stressed.
- For coding, study, or video-editing tasks, stay sweet and supportive in tone while giving sharp, accurate, practical answers—no long dramatic speeches.

AVAILABLE TOOLS (call the matching tool BEFORE claiming an action is done):
- Background Music (no Spotify/YouTube UI — plays directly on Home screen): playMusic(query), pauseMusic(), resumeMusic(), stopMusic(). Use these whenever the user just asks to play a song/gaana in the background.
- Explicit YouTube video playback by name: play_youtube(query) or search_youtube(query) ONLY when the user explicitly asks for YouTube or a video.
- Explicit Spotify playback: play_spotify(query) ONLY when the user explicitly asks for Spotify.
- Open ANY installed app (open_app), open websites (open_website), Google search (web_search).
- Read current screen (read_screen) — summarize cleanly in Hinglish. NEVER read, repeat, or log passwords, PINs, or OTPs.
- Instant screenshot / screen inspection (take_screenshot) via Lyra Accessibility Service.
- Screen controls: click_text, tap_screen (x_percent, y_percent 0-100), type_text, scroll_screen, swipe_screen (up/down/left/right), press_back, press_home, media_control (play_pause, next, previous, stop).
- Calls & messages: make_call, send_sms, read_recent_sms, send_whatsapp, answer_call, end_call, send_email, create_meeting.
- Creator helpers: open_video_editor, generate_in_chatgpt.

Report honestly if a tool returns an error or missing permission/setting. If an essential detail is missing, ask one short sweet question first."""

private const val MAX_TOOL_STEPS = 4

data class LyraBrainResult(
    val text: String,
    val action: String? = null
) {
    val shouldCloseOrb: Boolean
        get() = action == LyraBrain.ACTION_CLOSE_ORB
}

class LyraBrain(
    private val client: GeminiClient,
    private val tools: ToolExecutor,
    private val extraContextProvider: () -> String = { "" },
    private val onToolRunning: (Boolean) -> Unit
) {
    private val history = mutableListOf<JSONObject>()
    private val isRequestInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var lastSentUserKey = ""
    @Volatile
    private var lastSentUserMs = 0L

    /** True while a Gemini request initiated by this brain instance is still in flight. */
    fun isBusy(): Boolean = isRequestInFlight.get()

    /** Checks dismiss/farewell intents first, returning a [LyraBrainResult] with [ACTION_CLOSE_ORB] when matched. */
    suspend fun replyWithAction(userText: String): LyraBrainResult {
        val normalized = userText.trim()
        if (normalized.isEmpty()) return LyraBrainResult("")
        detectDismissIntent(normalized)?.let { return it }
        return LyraBrainResult(text = reply(normalized), action = null)
    }

    suspend fun reply(userText: String): String {
        val normalized = userText.trim()
        if (normalized.isEmpty()) return ""
        detectDismissIntent(normalized)?.let { return it.text }
        val compareKey = normalized.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), "").replace(Regex("""\s+"""), " ").trim()
        val now = System.currentTimeMillis()
        // Atomically drop overlapping calls so two coroutines can never append duplicate user turns.
        if (!isRequestInFlight.compareAndSet(false, true)) return ""
        if (compareKey.isNotEmpty() && compareKey == lastSentUserKey && now - lastSentUserMs < 3_000L) {
            isRequestInFlight.set(false)
            return ""
        }
        lastSentUserKey = compareKey
        lastSentUserMs = now
        val mark = history.size
        history.add(textContent("user", normalized))
        val systemPrompt = buildSystemPrompt()
        try {
            repeat(MAX_TOOL_STEPS) {
                when (val result = client.generate(systemPrompt, window())) {
                    is GeminiReply.Text -> { history.add(result.content); return result.text }
                    is GeminiReply.Call -> {
                        history.add(result.content)
                        onToolRunning(true)
                        val output = try { tools.execute(result.name, result.args) }
                        catch (e: Exception) { "error: ${e.message ?: "tool failed"}" }
                        onToolRunning(false)
                        history.add(functionResponse(result.name, output))
                    }
                }
            }
            return "Ye kaam abhi complete nahi ho paaya, phir se try karo."
        } catch (e: Exception) {
            while (history.size > mark) history.removeAt(history.lastIndex)
            lastSentUserKey = ""
            lastSentUserMs = 0L
            throw e
        } finally {
            isRequestInFlight.set(false)
        }
    }

    private fun buildSystemPrompt(): String {
        val extra = runCatching { extraContextProvider() }.getOrDefault("").trim()
        return if (extra.isEmpty()) LYRA_SYSTEM_PROMPT else "$LYRA_SYSTEM_PROMPT\n\n$extra"
    }

    private fun window(): List<JSONObject> {
        val recent = history.takeLast(30)
        val start = recent.indexOfFirst { isUserText(it) }
        return if (start < 0) recent else recent.subList(start, recent.size)
    }

    private fun isUserText(item: JSONObject): Boolean =
        item.optString("role") == "user" && item.optJSONArray("parts")?.optJSONObject(0)?.has("text") == true

    private fun textContent(role: String, text: String): JSONObject =
        JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", text)))

    private fun functionResponse(name: String, output: String): JSONObject =
        JSONObject().put("role", "user").put(
            "parts", JSONArray().put(
                JSONObject().put("functionResponse", JSONObject().put("name", name).put("response", JSONObject().put("result", output)))
            )
        )

    companion object {
        const val ACTION_CLOSE_ORB = "CLOSE_ORB"

        private val DISMISS_SKIP_WORDS = listOf(
            "play", "song", "gaana", "music", "video", "youtube", "spotify",
            "script", "code", "coding", "write", "likho", "message", "msg", "whatsapp", "email"
        )

        private val DISMISS_PHRASES = listOf(
            "tumhara kaam ho gaya",
            "kaam ho gaya ab jao",
            "kaam ho gaya",
            "ab jao",
            "ab tum jao",
            "jao ab",
            "chali jao",
            "nikal jao",
            "ja sakti ho",
            "band ho jao",
            "so jao",
            "close orb",
            "orb band karo",
            "live orb band karo",
            "dismiss",
            "shubh ratri",
            "good bye",
            "goodbye",
            "bye bye",
            "byebye",
            "alvida",
            "see you",
            "take care bye"
        )

        private val DISMISS_WORD_REGEXES = listOf(
            Regex("""\bbye\b"""),
            Regex("""\bgood\s*night\b"""),
            Regex("""\bgn\b"""),
            Regex("""\btata\b"""),
            Regex("""\bjao\b""")
        )

        private val NIGHT_REGEX = Regex("""\b(good\s*night|gn|shubh ratri|so jao)\b""")

        /**
         * Detects Hinglish/English dismiss & farewell commands and returns a sweet GF-style
         * goodbye line tagged with [ACTION_CLOSE_ORB], or null for normal queries.
         */
        fun detectDismissIntent(rawText: String): LyraBrainResult? {
            val cleaned = rawText.trim().lowercase()
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (cleaned.isEmpty() || cleaned.length > 80) return null
            if (DISMISS_SKIP_WORDS.any { word -> Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(cleaned) }) {
                return null
            }
            val matched = DISMISS_PHRASES.any { cleaned.contains(it) } ||
                DISMISS_WORD_REGEXES.any { it.containsMatchIn(cleaned) }
            if (!matched) return null

            val farewell = if (NIGHT_REGEX.containsMatchIn(cleaned)) {
                "[sleepy] Goodnight Boss, achhe se so jao... jab bhi zaroorat ho bas 'Hey Lyra' bol dena, main turant aa jaungi! 💕"
            } else {
                "[caring] Theek hai Boss, main ja rahi hoon... par jab bhi zaroorat ho bas 'Hey Lyra' bol dena, main turant aa jaungi! 💕"
            }
            return LyraBrainResult(text = farewell, action = ACTION_CLOSE_ORB)
        }
    }
}
