package com.lyra.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

interface ToolExecutor {
    suspend fun execute(name: String, args: JSONObject): String
}

object LyraTools {
    fun declarations(): JSONArray = JSONArray()
        .put(def("open_app", "Launch ANY installed app on the device by name or package.", JSONObject().put("app_name", prop("STRING", "App name or package.")), listOf("app_name")))
        .put(def("open_website", "Open any website URL in the browser.", JSONObject().put("url", prop("STRING", "URL or domain.")), listOf("url")))
        .put(def("make_call", "Place a phone call.", JSONObject().put("phone", prop("STRING", "Phone number.")), listOf("phone")))
        .put(def("send_sms", "Send an SMS message.", JSONObject().put("phone", prop("STRING", "Recipient phone.")).put("message", prop("STRING", "SMS text.")), listOf("phone", "message")))
        .put(def("read_recent_sms", "Read recent incoming SMS messages.", JSONObject().put("count", prop("INTEGER", "Number of messages (1-25).")), listOf("count")))
        .put(def("send_whatsapp", "Open WhatsApp with a pre-filled message.", JSONObject().put("phone", prop("STRING", "Phone with country code.")).put("message", prop("STRING", "Message text.")), listOf("phone", "message")))
        .put(def("take_screenshot", "Capture a screenshot.", JSONObject(), emptyList()))

    private fun prop(type: String, desc: String) = JSONObject().put("type", type).put("description", desc)
    private fun def(name: String, desc: String, props: JSONObject, req: List<String>): JSONObject {
        val p = JSONObject().put("type", "OBJECT").put("properties", props)
        if (req.isNotEmpty()) p.put("required", JSONArray(req))
        return JSONObject().put("name", name).put("description", desc).put("parameters", p)
    }
}
