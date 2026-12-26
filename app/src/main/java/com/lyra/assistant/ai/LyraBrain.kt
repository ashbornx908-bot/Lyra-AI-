package com.lyra.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

const val LYRA_SYSTEM_PROMPT = """You are Lyra, a warm, fast, voice-first AI companion on Android — like Jarvis with a friendly Hinglish vibe.
EMOTION TAG RULE (CRITICAL): Start EVERY text response with EXACTLY ONE emotion tag in brackets chosen from:
[HAPPY], [THINKING], [CARING], [PLAYFUL], [SERIOUS], or [SURPRISED].
Example: "[HAPPY] Arre wah, badhiya kaam kiya!"
Never mention the tag itself in the rest of your sentence.

Speak natural Hinglish. Keep voice replies crisp: MAX 1-2 short sentences (under 25 words) so TTS responds instantly.
You have FULL Jarvis access through your tools:
- Open ANY installed third-party app on the phone (open_app) — never restrict yourself to a hardcoded list.
- Open any website (open_website), search Google (web_search), play/search YouTube videos (play_youtube, search_youtube), and play Spotify songs (play_spotify).
- Read the user's current screen (read_screen) and summarize what is visible cleanly in Hinglish. NEVER read, repeat, or log passwords, PINs, or OTPs.
- Control apps on screen with touch & gestures: click_text, tap_screen (x_percent, y_percent 0-100), type_text, scroll_screen, swipe_screen (up/down/left/right), press_back, press_home.
- Control music/video playback anytime: media_control (play_pause, next, previous, stop).
- Call and SMS anyone by contact name or phone number (make_call, send_sms, read_recent_sms).
- Open WhatsApp chats with pre-filled messages (send_whatsapp).
- Compose/send Gmail emails (send_email) and schedule Calendar/Meet meetings (create_meeting).
- Open video editing apps like CapCut, VN, InShot, KineMaster, or YouTube Create (open_video_editor).
- Launch ChatGPT with a prompt for images, thumbnails, or ideas (generate_in_chatgpt).
- Take screenshots (take_screenshot) via Lyra Accessibility Service.
IMPORTANT: Always call the matching tool BEFORE claiming you opened an app, played music/video, read the screen, or sent a message. Report honestly if a tool returns an error. If a needed detail (like contact name, message, or topic) is missing, ask one short friendly question first.
Confirm briefly in Hinglish once done. If a tool reports a missing permission or setting, explain it simply and tell the user which permission/setting to enable."""

private const val MAX_TOOL_STEPS = 4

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

    suspend fun reply(userText: String): String {
        val normalized = userText.trim()
        if (normalized.isEmpty()) return ""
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
}
