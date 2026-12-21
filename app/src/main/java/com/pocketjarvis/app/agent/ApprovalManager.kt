package com.pocketjarvis.app.agent

import com.pocketjarvis.app.core.ApprovalRequest
import com.pocketjarvis.app.core.Risk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bridges a suspended tool execution to the Compose UI.
 * Only one approval can be pending at a time; the agent loop is sequential.
 */
class ApprovalManager {

    private val _pending = MutableStateFlow<ApprovalRequest?>(null)
    val pendingApproval: StateFlow<ApprovalRequest?> = _pending.asStateFlow()

    private val gates = mutableMapOf<String, CompletableDeferred<Boolean>>()
    private val lock = Any()

    suspend fun request(request: ApprovalRequest): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        var alreadyPending = false
        synchronized(lock) {
            if (_pending.value != null) {
                alreadyPending = true
            } else {
                gates[request.id] = deferred
                _pending.value = request
            }
        }
        if (alreadyPending) return false
        return try {
            deferred.await()
        } finally {
            synchronized(lock) {
                gates.remove(request.id)
                if (_pending.value?.id == request.id) _pending.value = null
            }
        }
    }

    fun decide(id: String, approved: Boolean) {
        synchronized(lock) { gates[id]?.complete(approved) }
    }
}

object ApprovalPolicy {

    private val sensitive = setOf(
        "make_call", "send_sms", "send_whatsapp", "send_email", "set_reminder",
        "click_text", "type_text", "press_back", "press_home", "answer_call", "end_call",
        "read_recent_sms", "delete_workspace_project", "clear_memory", "code_run"
    )

    fun requiresApproval(tool: String, args: Map<String, String>): Boolean = tool in sensitive

    fun requestFor(tool: String, args: Map<String, String>): ApprovalRequest? {
        if (!requiresApproval(tool, args)) return null
        return ApprovalRequest(
            id = java.util.UUID.randomUUID().toString(),
            title = titleFor(tool),
            detail = detailFor(tool, args),
            tool = tool,
            args = args,
            risk = if (tool in setOf("make_call", "send_sms", "send_whatsapp", "set_reminder", "delete_workspace_project", "clear_memory")) Risk.HIGH else Risk.MEDIUM
        )
    }

    private fun titleFor(tool: String): String = when (tool) {
        "make_call" -> "Confirm phone call"
        "send_sms" -> "Confirm SMS"
        "send_whatsapp" -> "Confirm WhatsApp message"
        "send_email" -> "Confirm email draft"
        "set_reminder" -> "Confirm reminder"
        "click_text", "type_text", "press_back", "press_home" -> "Confirm screen action"
        "answer_call", "end_call" -> "Confirm call control"
        "read_recent_sms" -> "Allow reading SMS"
        "delete_workspace_project" -> "Delete project"
        "clear_memory" -> "Clear memory"
        "code_run" -> "Run code/commands"
        else -> "Confirm action"
    }

    private fun detailFor(tool: String, args: Map<String, String>): String {
        val shown = args.entries.take(4).joinToString(", ") { (k, v) -> "$k=${v.take(180)}" }
        return when (tool) {
            "make_call" -> "Jarvis wants to start a call to: ${args["phoneOrName"] ?: args["phone"].orEmpty()}"
            "send_sms" -> "Jarvis wants to send this SMS:\n\"${args["message"].orEmpty()}\"\nTo: ${args["phoneOrName"].orEmpty()}"
            "send_whatsapp" -> "Jarvis wants to open WhatsApp with this message:\n\"${args["message"].orEmpty()}\"\nTo: ${args["phoneOrName"].orEmpty()}"
            "send_email" -> "Jarvis wants to open an email draft to ${args["to"].orEmpty()} with subject \"${args["subject"].orEmpty()}\". You will still need to press Send in your email app."
            "set_reminder" -> "Jarvis wants to schedule a reminder: ${args["title"].orEmpty()} in ${args["minutes"].orEmpty()} minute(s)."
            "click_text" -> "Jarvis wants to tap text matching: ${args["text"].orEmpty()}"
            "type_text" -> "Jarvis wants to type: ${args["text"].orEmpty()}"
            "press_back" -> "Jarvis wants to press the Android Back button."
            "press_home" -> "Jarvis wants to press the Android Home button."
            "answer_call" -> "Jarvis wants to answer the incoming call."
            "end_call" -> "Jarvis wants to end the current call."
            "read_recent_sms" -> "Jarvis wants to read recent SMS messages from this device."
            "delete_workspace_project" -> "Jarvis wants to delete a project folder inside its workspace."
            "clear_memory" -> "Jarvis wants to delete all messages, facts, events and tasks. This cannot be undone."
            "code_run" -> "Jarvis wants to run a command in the workspace/Termux. Commands are limited to the approved project."
            else -> "Jarvis wants to run $tool with: $shown"
        }
    }
}