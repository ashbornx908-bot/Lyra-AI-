package com.lyra.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

object LyraTools {
    fun declarations(): JSONArray = JSONArray()
        .put(def("open_app", "Launch ANY installed Android app by name or package name.", JSONObject().put("app_name", prop("STRING", "App name or package.")), listOf("app_name")))
        .put(def("open_website", "Open any URL or website in the default browser.", JSONObject().put("url", prop("STRING", "URL or domain.")), listOf("url")))
        .put(def("web_search", "Search Google for any topic or query.", JSONObject().put("query", prop("STRING", "Search query.")), listOf("query")))
        .put(def("search_youtube", "Search and open YouTube for a video, song, or creator.", JSONObject().put("query", prop("STRING", "YouTube search query.")), listOf("query")))
        .put(def("send_email", "Open Gmail/email composer with recipient, subject, and body.", JSONObject().put("to", prop("STRING", "Recipient email address.")).put("subject", prop("STRING", "Email subject.")).put("body", prop("STRING", "Email body text.")), listOf("to")))
        .put(def("create_meeting", "Create a Calendar/Meet meeting event.", JSONObject().put("title", prop("STRING", "Meeting title.")).put("description", prop("STRING", "Optional agenda or link.")).put("location", prop("STRING", "Optional place or Meet link.")).put("start_minutes_from_now", prop("INTEGER", "Minutes from now to start (default 60).")), listOf("title")))
        .put(def("make_call", "Place a phone call.", JSONObject().put("phone", prop("STRING", "Phone number.")), listOf("phone")))
        .put(def("send_sms", "Send an SMS message.", JSONObject().put("phone", prop("STRING", "Recipient phone.")).put("message", prop("STRING", "SMS text.")), listOf("phone", "message")))
        .put(def("read_recent_sms", "Read recent incoming SMS messages.", JSONObject().put("count", prop("INTEGER", "Number of messages (1-25).")), listOf("count")))
        .put(def("send_whatsapp", "Open WhatsApp with a pre-filled message.", JSONObject().put("phone", prop("STRING", "Phone with country code.")).put("message", prop("STRING", "Message text.")), listOf("phone", "message")))
        .put(def("open_video_editor", "Open an installed video editing app (CapCut, VN, InShot, KineMaster, YouTube Create, etc.).", JSONObject().put("editor_name", prop("STRING", "Preferred video editor name (optional).")), emptyList()))
        .put(def("take_screenshot", "Capture a screenshot using Lyra Accessibility Service.", JSONObject(), emptyList()))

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
