package com.pocketjarvis.app.ai

import org.json.JSONArray
import org.json.JSONObject

object LyraTools {
    fun declarations(): JSONArray = JSONArray()
        .put(def("open_app", "Launch ANY installed Android app by name or package name.", JSONObject().put("app_name", prop("STRING", "Visible app name or package name.")), listOf("app_name")))
        .put(def("open_website", "Open any URL or website in the default browser.", JSONObject().put("url", prop("STRING", "URL or domain.")), listOf("url")))
        .put(def("web_search", "Search Google for any topic or query.", JSONObject().put("query", prop("STRING", "Search query.")), listOf("query")))
        .put(def("search_youtube", "Search and open YouTube for a video, song, or creator.", JSONObject().put("query", prop("STRING", "YouTube search query.")), listOf("query")))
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
            .put(def("press_back", "Press the Android Back button.", JSONObject(), emptyList()))
            .put(def("press_home", "Press the Android Home button.", JSONObject(), emptyList()))
            .put(def("answer_call", "Answer an incoming ringing phone call.", JSONObject(), emptyList()))
            .put(def("end_call", "Reject or end the current phone call.", JSONObject(), emptyList()))
            .put(def("remember_fact", "Save a user fact/preference locally (key and value).", JSONObject().put("key", prop("STRING", "Short fact name, e.g. city or name.")).put("value", prop("STRING", "Fact value.")), listOf("key", "value")))
            .put(def("recall_memory", "Search local persistent memory.", JSONObject().put("query", prop("STRING", "What to recall.")), listOf("query")))
            .put(def("list_memory", "List stored local facts/memory.", JSONObject(), emptyList()))
            .put(def("clear_memory", "Delete all local messages, facts, events and tasks. Destructive and user-approved.", JSONObject(), emptyList()))
            .put(def("create_task", "Create a persistent multi-step task from a goal using Jarvis' deterministic planner.", JSONObject().put("goal", prop("STRING", "The multi-step goal.")), listOf("goal")))
            .put(def("run_task", "Execute a previously saved task by id. Completed steps are skipped.", JSONObject().put("task_id", prop("STRING", "Task id from create_task/list_tasks.")), listOf("task_id")))
            .put(def("list_tasks", "List saved tasks and progress.", JSONObject(), emptyList()))
            .put(def("code_create", "Create a local HTML/CSS/JS or Python project inside the controlled workspace.", JSONObject().put("prompt", prop("STRING", "What the project should do.")).put("kind", prop("STRING", "html or python (optional).")), listOf("prompt")))
            .put(def("code_validate", "Run static checks on a workspace file.", JSONObject().put("project", prop("STRING", "Project folder name.")).put("path", prop("STRING", "Optional file path; defaults to first file.")), listOf("project")))
            .put(def("list_workspace", "List files in the coding workspace or a project.", JSONObject().put("project", prop("STRING", "Optional project folder name.")), emptyList()))
            .put(def("read_workspace_file", "Read a text file from the workspace (max 8 KB returned).", JSONObject().put("project", prop("STRING", "Project folder name.")).put("path", prop("STRING", "File path inside project.")), listOf("project", "path")))
            .put(def("export_workspace", "ZIP a project for sharing/backup.", JSONObject().put("project", prop("STRING", "Project folder name.")), listOf("project")))
            .put(def("delete_workspace_project", "Delete a project folder. Destructive and user-approved.", JSONObject().put("project", prop("STRING", "Project folder name.")), listOf("project")))
            .put(def("set_reminder", "Schedule a local reminder after N minutes.", JSONObject().put("title", prop("STRING", "Reminder title.")).put("minutes", prop("INTEGER", "Minutes from now (1-43200).")), listOf("minutes")))
            .put(def("offline_status", "Show offline capability, storage and model runtime status.", JSONObject(), emptyList()))
            .put(def("model_status", "List detected GGUF models, sizes and read benchmarks.", JSONObject(), emptyList()))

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
