package com.lyra.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

object LyraTools {

    val declarations: JSONArray = JSONArray().put(
        JSONObject().put(
            "functionDeclarations",
            JSONArray()
                .put(
                    function(
                        name = "open_app",
                        description = "Open an app on the phone. Supported apps: whatsapp, chatgpt, youtube, chrome, gmail, maps, settings.",
                        properties = mapOf("app_name" to "Name of the app to open, for example WhatsApp"),
                        required = listOf("app_name")
                    )
                )
                .put(
                    function(
                        name = "send_whatsapp",
                        description = "Send a WhatsApp text message to a contact by name.",
                        properties = mapOf(
                            "contact" to "Contact name exactly as saved in WhatsApp",
                            "message" to "Text message to send"
                        ),
                        required = listOf("contact", "message")
                    )
                )
                .put(
                    function(
                        name = "take_screenshot",
                        description = "Take a screenshot of the current screen and save it to Pictures/Lyra.",
                        properties = emptyMap(),
                        required = emptyList()
                    )
                )
                .put(
                    function(
                        name = "generate_in_chatgpt",
                        description = "Write a detailed image prompt from the user's topic and generate the image in the ChatGPT app. Only call this once you know the topic.",
                        properties = mapOf(
                            "topic" to "Short topic from the user, for example 'a cricket match thumbnail for my channel'"
                        ),
                        required = listOf("topic")
                    )
                )
        )
    )

    private fun function(
        name: String,
        description: String,
        properties: Map<String, String>,
        required: List<String>
    ): JSONObject {
        val declaration = JSONObject()
            .put("name", name)
            .put("description", description)
        if (properties.isNotEmpty()) {
            val props = JSONObject()
            properties.forEach { (key, desc) ->
                props.put(key, JSONObject().put("type", "STRING").put("description", desc))
            }
            declaration.put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put("properties", props)
                    .put("required", JSONArray(required))
            )
        }
        return declaration
    }
}
