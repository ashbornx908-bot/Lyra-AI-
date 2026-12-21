package com.pocketjarvis.app.ai

import org.json.JSONObject

interface ToolExecutor {
    suspend fun execute(name: String, args: JSONObject): String
}
