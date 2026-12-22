package com.shiney.ai

import org.json.JSONArray
import org.json.JSONObject

object ShineyTools {

    fun declarations(): JSONArray = JSONArray()
        .put(
            declaration(
                "open_app",
                "Open an installed app by visible name or package name (for example WhatsApp, Settings, YouTube, Camera, Chrome).",
                prop("STRING", "App name or package name."),
                listOf("app_name")
            )
        )
        .put(
            declaration(
                "open_website",
                "Open a website or URL in the default browser.",
                prop("STRING", "URL or domain, for example example.com."),
                listOf("url")
            )
        )
        .put(
            declaration(
                "web_search",
                "Search Google for any query.",
                prop("STRING", "Search query."),
                listOf("query")
            )
        )
        .put(
            declaration(
                "search_youtube",
                "Open YouTube search results for a query.",
                prop("STRING", "YouTube search query."),
                listOf("query")
            )
        )
        .put(
            declaration(
                "read_screen",
                "Read visible text, buttons, input fields and other UI elements on the current screen.",
                JSONObject(),
                emptyList()
            )
        )
        .put(
            declaration(
                "click_text",
                "Tap a button, link, or text by its visible label or content description.",
                prop("STRING", "Text or content description to tap."),
                listOf("text")
            )
        )
        .put(
            declaration(
                "type_text",
                "Type text into the focused input field or the first editable field on screen.",
                prop("STRING", "Text to type."),
                listOf("text")
            )
        )
        .put(
            declaration(
                "scroll_screen",
                "Scroll the current screen up or down.",
                prop("STRING", "Direction: up or down."),
                listOf("direction")
            )
        )
        .put(
            declaration(
                "press_back",
                "Press the Android Back button.",
                JSONObject(),
                emptyList()
            )
        )
        .put(
            declaration(
                "press_home",
                "Press the Android Home button.",
                JSONObject(),
                emptyList()
            )
        )
        .put(
            declaration(
                "take_screenshot",
                "Capture a screenshot using the accessibility service.",
                JSONObject(),
                emptyList()
            )
        )

    private fun prop(type: String, description: String): JSONObject =
        JSONObject().put("type", type).put("description", description)

    private fun declaration(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>
    ): JSONObject {
        val obj = JSONObject()
            .put("name", name)
            .put("description", description)
        if (properties.length() > 0) {
            val parameters = JSONObject()
                .put("type", "OBJECT")
                .put("properties", properties)
            if (required.isNotEmpty()) parameters.put("required", JSONArray(required))
            obj.put("parameters", parameters)
        }
        return obj
    }
}