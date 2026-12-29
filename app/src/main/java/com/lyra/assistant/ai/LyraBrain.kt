package com.lyra.assistant.ai

import android.content.Context
import android.util.Log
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

private const val ACTION_ROUTER_JSON_RULE = """
STRUCTURED JSON ACTION ROUTER (CRITICAL — override plain text format for this text endpoint):
Respond with EXACTLY ONE valid JSON object (no markdown fences, no text before or after):
{
  "emotion": "happy|caring|playful|blush|sleepy|thinking|serious|surprised",
  "reply": "Short, natural, sweet Hinglish girlfriend-style response (NO bracket tags like [happy] inside reply).",
  "action": "NONE|PLAY_MUSIC|PLAY_YOUTUBE|OPEN_APP|SCREEN_VISION|CLOSE_ORB|TERMUX_CMD",
  "params": {
    "query": "",
    "appName": "",
    "command": ""
  }
}

ACTION RULES:
- Use "NONE" for normal chatting, flirting, mood check-ins, coding/study answers, or advice.
- Use "PLAY_MUSIC" with params.query = song name whenever the user wants a song played in the background (without opening Spotify/YouTube UI).
- Use "PLAY_YOUTUBE" with params.query = video/song name ONLY when the user explicitly asks for YouTube or a video.
- Use "OPEN_APP" with params.appName = installed app name (e.g., "WhatsApp", "Instagram", "Camera", "Chrome").
- Use "SCREEN_VISION" with params.query = what to check/explain when the user asks what is on their screen or to inspect/read/solve something visible on screen.
- Use "CLOSE_ORB" when the user dismisses you or says goodbye ("ab jao", "bye", "goodnight", "band ho jao", "tumhara kaam ho gaya").
- Use "TERMUX_CMD" with params.command = shell command ONLY when the user explicitly asks to run a Termux/terminal command.
Keep params minimal; omit unused keys or leave them empty. Always keep reply warm, short (1–3 sentences), and safe for TTS."""

enum class LyraAction {
    NONE,
    PLAY_MUSIC,
    PLAY_YOUTUBE,
    OPEN_APP,
    SCREEN_VISION,
    CLOSE_ORB,
    TERMUX_CMD;

    companion object {
        fun fromString(raw: String?): LyraAction {
            val normalized = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_').orEmpty()
            return entries.firstOrNull { it.name == normalized } ?: NONE
        }
    }
}

data class LyraBrainResult(
    val text: String,
    val action: String? = null,
    val emotion: LyraEmotion = LyraEmotion.NEUTRAL,
    val params: Map<String, String> = emptyMap()
) {
    val resolvedAction: LyraAction
        get() = LyraAction.fromString(action)

    val shouldCloseOrb: Boolean
        get() = resolvedAction == LyraAction.CLOSE_ORB
}

class LyraBrain(
    private val client: GeminiClient,
    private val tools: ToolExecutor,
    context: Context? = null,
    private val extraContextProvider: () -> String = { "" },
    private val onToolRunning: (Boolean) -> Unit
) {
    private val baseSkillPrompt: String = loadSkillPrompt(context)
    private val history = mutableListOf<JSONObject>()
    private val isRequestInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var lastSentUserKey = ""
    @Volatile
    private var lastSentUserMs = 0L

    /** True while a Gemini request initiated by this brain instance is still in flight. */
    fun isBusy(): Boolean = isRequestInFlight.get()

    /**
     * Autonomous Tool-Calling / Action Router entry point.
     * Checks instant local dismiss phrases first, then calls Gemini requesting structured JSON
     * (`emotion`, `reply`, `action`, `params`), falling back safely if plain text is returned.
     */
    suspend fun replyWithAction(userText: String): LyraBrainResult {
        val normalized = userText.trim()
        if (normalized.isEmpty()) return LyraBrainResult("")
        detectDismissIntent(normalized)?.let { return it }

        val compareKey = normalized.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), "").replace(Regex("""\s+"""), " ").trim()
        val now = System.currentTimeMillis()
        // Atomically drop overlapping calls so two coroutines can never append duplicate user turns.
        if (!isRequestInFlight.compareAndSet(false, true)) return LyraBrainResult("")
        if (compareKey.isNotEmpty() && compareKey == lastSentUserKey && now - lastSentUserMs < 3_000L) {
            isRequestInFlight.set(false)
            return LyraBrainResult("")
        }
        lastSentUserKey = compareKey
        lastSentUserMs = now
        val mark = history.size
        history.add(textContent("user", normalized))
        val systemPrompt = buildSystemPrompt()
        try {
            repeat(MAX_TOOL_STEPS) {
                when (val result = client.generate(systemPrompt, window())) {
                    is GeminiReply.Text -> {
                        history.add(result.content)
                        return parseStructuredReply(result.text)
                    }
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
            return LyraBrainResult(
                text = "Ye kaam abhi complete nahi ho paaya Boss, phir se try karo.",
                action = LyraAction.NONE.name,
                emotion = LyraEmotion.CARING
            )
        } catch (e: Exception) {
            while (history.size > mark) history.removeAt(history.lastIndex)
            lastSentUserKey = ""
            lastSentUserMs = 0L
            throw e
        } finally {
            isRequestInFlight.set(false)
        }
    }

    /** Plain-string wrapper kept for backwards compatibility with ScreenAgent and legacy callers. */
    suspend fun reply(userText: String): String {
        val result = replyWithAction(userText)
        if (result.text.isBlank()) return ""
        return "[${result.emotion.tag}] ${result.text}"
    }

    private fun buildSystemPrompt(): String {
        val extra = runCatching { extraContextProvider() }.getOrDefault("").trim()
        return buildString {
            append(baseSkillPrompt)
            if (extra.isNotEmpty()) {
                append("\n\n")
                append(extra)
            }
        }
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
        private const val TAG = "LyraBrain"
        private const val SKILL_ASSET_PATH = "lyra_skill.md"
        const val ACTION_CLOSE_ORB = "CLOSE_ORB"

        private val FALLBACK_SKILL_PROMPT: String = "$LYRA_SYSTEM_PROMPT\n\n$ACTION_ROUTER_JSON_RULE"

        @Volatile
        private var cachedSkillPrompt: String? = null

        /**
         * Loads `assets/lyra_skill.md` once (using `applicationContext` to prevent leaks) and
         * caches it in memory. Falls back safely to [FALLBACK_SKILL_PROMPT] if missing/blank.
         */
        fun loadSkillPrompt(context: Context?): String {
            cachedSkillPrompt?.takeIf { it.isNotBlank() }?.let { return it }
            if (context == null) {
                Log.w(TAG, "No Context supplied for $SKILL_ASSET_PATH — using fallback system prompt")
                return FALLBACK_SKILL_PROMPT
            }
            val loaded = runCatching {
                context.applicationContext.assets
                    .open(SKILL_ASSET_PATH)
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                    .trim()
            }.onFailure { err ->
                Log.w(TAG, "Failed to load assets/$SKILL_ASSET_PATH — using fallback prompt", err)
            }.getOrNull()

            return if (!loaded.isNullOrBlank()) {
                cachedSkillPrompt = loaded
                Log.d(TAG, "Loaded assets/$SKILL_ASSET_PATH (${loaded.length} chars)")
                loaded
            } else {
                Log.w(TAG, "assets/$SKILL_ASSET_PATH was empty — using fallback system prompt")
                FALLBACK_SKILL_PROMPT
            }
        }

        private val JSON_FENCE_REGEX = Regex("""^\s*```(?:json)?\s*([\s\S]*?)\s*```\s*$""", RegexOption.IGNORE_CASE)

        /**
         * Safely parses Gemini's structured JSON response `{emotion, reply, action, params}`.
         * Falls back gracefully to plain-text [EmotionParser.parse] if the model returns prose/code.
         */
        fun parseStructuredReply(raw: String): LyraBrainResult {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return LyraBrainResult("")

            val unwrapped = JSON_FENCE_REGEX.find(trimmed)?.groupValues?.get(1)?.trim() ?: trimmed
            val jsonCandidate = if (unwrapped.startsWith("{") && unwrapped.endsWith("}")) {
                unwrapped
            } else {
                val start = unwrapped.indexOf('{')
                val end = unwrapped.lastIndexOf('}')
                if (start >= 0 && end > start) unwrapped.substring(start, end + 1) else null
            }

            if (jsonCandidate != null) {
                val obj = runCatching { JSONObject(jsonCandidate) }.getOrNull()
                if (obj != null && (obj.has("reply") || obj.has("action"))) {
                    val emotionRaw = obj.optString("emotion", "")
                    val rawReply = obj.optString("reply", "").trim()
                    val parsedEmotion = if (emotionRaw.isNotBlank()) {
                        LyraEmotion.fromTag(emotionRaw)
                    } else {
                        EmotionParser.parse(rawReply).emotion
                    }
                    val cleanReply = if (rawReply.contains("```")) {
                        EmotionParser.stripEmotionTagsPreservingCode(rawReply)
                    } else {
                        EmotionParser.stripAllTags(rawReply)
                    }
                    val action = LyraAction.fromString(obj.optString("action", "NONE"))
                    val paramsMap = mutableMapOf<String, String>()
                    obj.optJSONObject("params")?.let { pObj ->
                        val keys = pObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            if (!pObj.isNull(k)) {
                                val v = pObj.opt(k)?.toString()?.trim().orEmpty()
                                if (v.isNotEmpty()) paramsMap[k] = v
                            }
                        }
                    }
                    return LyraBrainResult(
                        text = cleanReply.ifBlank { defaultReplyForAction(action, paramsMap) },
                        action = action.name,
                        emotion = parsedEmotion,
                        params = paramsMap
                    )
                }
            }

            val parsed = EmotionParser.parse(trimmed)
            return LyraBrainResult(
                text = parsed.cleanText,
                action = LyraAction.NONE.name,
                emotion = parsed.emotion
            )
        }

        private fun defaultReplyForAction(action: LyraAction, params: Map<String, String>): String = when (action) {
            LyraAction.PLAY_MUSIC -> {
                val q = params["query"].orEmpty()
                if (q.isNotEmpty()) "Background mein '$q' chala rahi hoon Boss!" else "Gaana chala rahi hoon Boss!"
            }
            LyraAction.PLAY_YOUTUBE -> {
                val q = params["query"].orEmpty()
                if (q.isNotEmpty()) "YouTube par '$q' chala rahi hoon!" else "YouTube khol rahi hoon Boss!"
            }
            LyraAction.OPEN_APP -> {
                val app = params["appName"].orEmpty()
                if (app.isNotEmpty()) "$app khol rahi hoon Boss!" else "App khol rahi hoon Boss!"
            }
            LyraAction.SCREEN_VISION -> "Ek second Boss, screen dekh rahi hoon!"
            LyraAction.CLOSE_ORB -> "Theek hai Boss, main ja rahi hoon... 'Hey Lyra' bolte hi aa jaungi!"
            LyraAction.TERMUX_CMD -> "Termux command chala rahi hoon Boss!"
            LyraAction.NONE -> ""
        }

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

            val isNight = NIGHT_REGEX.containsMatchIn(cleaned)
            val farewell = if (isNight) {
                "Goodnight Boss, achhe se so jao... jab bhi zaroorat ho bas 'Hey Lyra' bol dena, main turant aa jaungi! 💕"
            } else {
                "Theek hai Boss, main ja rahi hoon... par jab bhi zaroorat ho bas 'Hey Lyra' bol dena, main turant aa jaungi! 💕"
            }
            return LyraBrainResult(
                text = farewell,
                action = ACTION_CLOSE_ORB,
                emotion = if (isNight) LyraEmotion.SLEEPY else LyraEmotion.CARING
            )
        }
    }
}
