package com.pocketjarvis.app.core

import java.util.UUID

enum class TaskStatus { PENDING, RUNNING, NEEDS_APPROVAL, DONE, FAILED, BLOCKED }

enum class StepStatus { PENDING, RUNNING, DONE, FAILED, SKIPPED }

enum class Risk { LOW, MEDIUM, HIGH }

data class TaskStep(
    val index: Int,
    val title: String,
    val tool: String? = null,
    val args: Map<String, String> = emptyMap(),
    val status: StepStatus = StepStatus.PENDING,
    val result: String? = null,
    val error: String? = null
) {
    fun argsJson(): String = args.entries.joinToString("&") { (k, v) ->
        "${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}"
    }

    companion object {
        fun fromRow(index: Int, title: String, tool: String?, params: String?, status: String, result: String?, error: String?): TaskStep {
            val args = parseArgs(params)
            return TaskStep(index, title, tool, args, parseStatus(status), result, error)
        }

        private fun parseArgs(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                raw.split('&').mapNotNull { part ->
                    val kv = part.split('=', limit = 2)
                    if (kv.size == 2) {
                        val k = java.net.URLDecoder.decode(kv[0], "UTF-8")
                        val v = java.net.URLDecoder.decode(kv[1], "UTF-8")
                        k to v
                    } else null
                }.toMap()
            }.getOrElse { emptyMap() }
        }

        private fun parseStatus(raw: String): StepStatus =
            StepStatus.values().firstOrNull { it.name == raw } ?: StepStatus.PENDING
    }
}

data class AgentTask(
    val id: String,
    val title: String,
    val goal: String,
    val status: TaskStatus,
    val steps: List<TaskStep>,
    val result: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt
) {
    fun progress(): Int {
        if (steps.isEmpty()) return 0
        return steps.count { it.status == StepStatus.DONE } * 100 / steps.size
    }

    fun pendingSteps(): List<TaskStep> = steps.filter {
        it.status == StepStatus.PENDING || it.status == StepStatus.RUNNING
    }

    fun summary(): String =
        if (status == TaskStatus.DONE) result?.take(400) ?: "Task complete."
        else "${steps.count { it.status == StepStatus.DONE }}/${steps.size} steps done (${progress()}%)"
}

fun newTaskId(): String = UUID.randomUUID().toString()

data class ToolActivity(
    val ts: Long,
    val tool: String,
    val status: String, // OK, ERROR, SKIPPED, APPROVED, DENIED
    val detail: String
)

data class ApprovalRequest(
    val id: String,
    val title: String,
    val detail: String,
    val tool: String,
    val args: Map<String, String>,
    val risk: Risk
)