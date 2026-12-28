package com.lyra.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

object LyraTools {
    fun declarations(): JSONArray = JSONArray()
        .put(def("open_app", "Launch ANY installed Android app by name or package name.", JSONObject().put("app_name", prop("STRING", "Visible app name or package name.")), listOf("app_name")))
        .put(def("open_website", "Open any URL or website in the default browser.", JSONObject().put("url", prop("STRING", "URL or domain.")), listOf("url")))
        .put(def("web_search", "Search Google for any topic or query.", JSONObject().put("query", prop("STRING", "Search query.")), listOf("query")))
        .put(def("search_youtube", "Search and open YouTube for a video, song, or creator.", JSONObject().put("query", prop("STRING", "YouTube search query.")), listOf("query")))
        .put(def("play_youtube", "Play a YouTube video or song matching the query ONLY when the user explicitly asks for YouTube or a video.", JSONObject().put("query", prop("STRING", "Video or song title to play on YouTube.")), listOf("query")))
        .put(def("play_spotify", "Play a song, artist, or playlist on Spotify ONLY when the user explicitly asks for Spotify.", JSONObject().put("query", prop("STRING", "Song, artist, or playlist name to play on Spotify.")), listOf("query")))
        .put(def("playMusic", "Play a song directly in the background from the Home screen WITHOUT opening Spotify or YouTube (checks local Music/Download .mp3/.m4a first, then Termux yt-dlp audio stream).", JSONObject().put("query", prop("STRING", "Song name to play in the background.")), listOf("query")))
        .put(def("pauseMusic", "Pause the currently playing background song.", JSONObject(), emptyList()))
        .put(def("resumeMusic", "Resume the paused background song.", JSONObject(), emptyList()))
        .put(def("stopMusic", "Stop the background song and close the background music player.", JSONObject(), emptyList()))
        .put(def("send_email", "Open Gmail/email composer with recipient, subject, and body.", JSONObject().put("to", prop("STRING", "Recipient email address.")).put("subject", prop("STRING", "Email subject.")).put("body", prop("STRING", "Email body text.")), listOf("to")))
        .put(def("create_meeting", "Create a Calendar/Meet meeting event.", JSONObject().put("title", prop("STRING", "Meeting title.")).put("description", prop("STRING", "Optional agenda or link.")).put("location", prop("STRING", "Optional place or Meet link.")).put("start_minutes_from_now", prop("INTEGER", "Minutes from now to start (default 60).")), listOf("title")))
        .put(def("make_call", "Place a phone call by contact name or phone number.", JSONObject().put("phoneOrName", prop("STRING", "Contact name or phone number.")), listOf("phoneOrName")))
        .put(def("send_sms", "Send an SMS message by contact name or phone number.", JSONObject().put("phoneOrName", prop("STRING", "Recipient contact name or phone number.")).put("message", prop("STRING", "SMS text.")), listOf("phoneOrName", "message")))
        .put(def("read_recent_sms", "Read recent incoming SMS messages.", JSONObject().put("count", prop("INTEGER", "Number of messages (1-25).")), listOf("count")))
        .put(def("send_whatsapp", "Open WhatsApp with a pre-filled message for a contact name or phone number.", JSONObject().put("phoneOrName", prop("STRING", "Contact name or phone number with country code.")).put("message", prop("STRING", "Message text.")), listOf("phoneOrName", "message")))
        .put(def("open_video_editor", "Open an installed video editing app (CapCut, VN, InShot, KineMaster, YouTube Create, etc.).", JSONObject().put("editor_name", prop("STRING", "Preferred video editor name (optional).")), emptyList()))
        .put(def("generate_in_chatgpt", "Open ChatGPT with a pre-filled prompt.", JSONObject().put("prompt", prop("STRING", "Prompt to send to ChatGPT.")), listOf("prompt")))
        .put(def("take_screenshot", "Capture a screenshot using Lyra Accessibility Service.", JSONObject(), emptyList()))
            .put(def("read_screen", "Read all visible text, buttons, links, and input fields on the current app or website screen.", JSONObject(), emptyList()))
            .put(def("click_text", "Click any button, link, or visible text on the current app or website screen.", JSONObject().put("text", prop("STRING", "Exact or partial text/label to click.")), listOf("text")))
            .put(def("type_text", "Type text into the currently focused input box or search field.", JSONObject().put("text", prop("STRING", "Text to type.")), listOf("text")))
            .put(def("scroll_screen", "Scroll the current app or website screen up or down.", JSONObject().put("direction", prop("STRING", "up or down")), listOf("direction")))
            .put(def("tap_screen", "Tap anywhere on the screen using percentage coordinates (0-100) for unlabeled buttons, videos, or song cards.", JSONObject().put("x_percent", prop("NUMBER", "Horizontal position 0-100.")).put("y_percent", prop("NUMBER", "Vertical position 0-100.")), listOf("x_percent", "y_percent")))
            .put(def("swipe_screen", "Swipe the screen in a direction (up, down, left, right) for reels, shorts, carousels, or lists.", JSONObject().put("direction", prop("STRING", "up, down, left, or right")), listOf("direction")))
            .put(def("media_control", "Control active music/video playback (play_pause, next, previous, stop).", JSONObject().put("action", prop("STRING", "play_pause, next, previous, or stop")), listOf("action")))
            .put(def("press_back", "Press the Android Back button.", JSONObject(), emptyList()))
            .put(def("press_home", "Press the Android Home button.", JSONObject(), emptyList()))
            .put(def("answer_call", "Answer an incoming ringing phone call.", JSONObject(), emptyList()))
            .put(def("end_call", "Reject or end the current phone call.", JSONObject(), emptyList()))

    private fun prop(type: String, desc: String) = JSONObject().put("type", type).put("description", desc)
    private fun def(name: String, desc: String, props: JSONObject, req: List<String>): JSONObject {
        val obj = JSONObject().put("name", name).put("description", desc)
        if (props.length() > 0) {
            val p = JSONObject().put("type", "OBJECT").put("properties", props)
            if (req.isNotEmpty()) p.put("required", JSONArray(req))
            obj.put("parameters", p)
        }
        return obj
    }
}
