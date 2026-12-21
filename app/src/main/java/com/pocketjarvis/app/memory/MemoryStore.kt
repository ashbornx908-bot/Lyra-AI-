package com.pocketjarvis.app.memory

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import com.pocketjarvis.app.core.AgentTask
import com.pocketjarvis.app.core.StepStatus
import com.pocketjarvis.app.core.TaskStep
import com.pocketjarvis.app.core.TaskStatus
import org.json.JSONObject

class MemoryStore(context: Context) {
    private val helper = MemoryDatabase(context)
    private val db get() = helper.writableDatabase

    private inline fun <T> withCursor(cursor: Cursor, block: (Cursor) -> T): T =
        try {
            block(cursor)
        } finally {
            cursor.close()
        }

    fun addMessage(role: String, content: String) {
        if (content.isBlank()) return
        db.execSQL(
            "INSERT INTO messages(role, content, created_at) VALUES(?, ?, ?)",
            arrayOf(role, content, System.currentTimeMillis())
        )
    }

    fun recentMessages(limit: Int = 30): List<Pair<String, String>> {
        val rows = mutableListOf<Pair<String, String>>()
        withCursor(db.rawQuery("SELECT role, content FROM messages ORDER BY id DESC LIMIT ?", arrayOf(limit.toString()))) { c ->
            while (c.moveToNext()) rows.add(c.getString(0) to c.getString(1))
        }
        rows.reverse()
        return rows
    }

    fun messageCount(): Int =
        withCursor(db.rawQuery("SELECT COUNT(*) FROM messages", null)) { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    fun clearMessages() {
        db.execSQL("DELETE FROM messages")
    }

    fun rememberFact(key: String, value: String): Boolean {
        val k = key.trim().take(80)
        val v = value.trim().take(2000)
        if (k.isEmpty() || v.isEmpty()) return false
        return runCatching {
            db.beginTransaction()
            try {
                val values = ContentValues().apply {
                    put("value", v)
                    put("updated_at", System.currentTimeMillis())
                }
                val updated = db.update("facts", values, "key = ?", arrayOf(k))
                if (updated == 0) {
                    db.execSQL(
                        "INSERT INTO facts(key, value, updated_at) VALUES(?, ?, ?)",
                        arrayOf(k, v, System.currentTimeMillis())
                    )
                }
                db.setTransactionSuccessful()
                true
            } finally {
                db.endTransaction()
            }
        }.getOrElse { false }
    }

    fun facts(): List<Pair<String, String>> {
        val rows = mutableListOf<Pair<String, String>>()
        withCursor(db.rawQuery("SELECT key, value FROM facts ORDER BY updated_at DESC", null)) { c ->
            while (c.moveToNext()) rows.add(c.getString(0) to c.getString(1))
        }
        return rows
    }

    fun recallFacts(query: String, limit: Int = 8): List<Pair<String, String>> =
        MemorySearch.rank(query, facts(), limit).map { it.key to it.value }

    fun saveTask(task: AgentTask) {
        db.beginTransaction()
        try {
            db.execSQL(
                "INSERT OR REPLACE INTO tasks(id, title, goal, status, result, created_at, updated_at) VALUES(?, ?, ?, ?, ?, ?, ?)",
                arrayOf(
                    task.id, task.title, task.goal, task.status.name, task.result,
                    task.createdAt, task.updatedAt
                )
            )
            task.steps.forEach { step ->
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO task_steps
                    (task_id, step_index, title, tool, params, status, result, error, updated_at)
                    VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                    arrayOf(
                        task.id, step.index, step.title, step.tool,
                        step.argsJson(), step.status.name, step.result, step.error,
                        task.updatedAt
                    )
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun task(id: String): AgentTask? {
        val meta = queryTaskMeta(id) ?: return null
        val steps = mutableListOf<TaskStep>()
        withCursor(
            db.rawQuery(
                "SELECT step_index, title, tool, params, status, result, error FROM task_steps WHERE task_id = ? ORDER BY step_index",
                arrayOf(id)
            )
        ) { c ->
            while (c.moveToNext()) {
                steps.add(
                    TaskStep.fromRow(
                        c.getInt(0), c.getString(1), c.getString(2), c.getString(3),
                        c.getString(4), c.getString(5), c.getString(6)
                    )
                )
            }
        }
        return AgentTask(
            meta.id, meta.title, meta.goal, meta.status, steps, meta.result,
            meta.createdAt, meta.updatedAt
        )
    }

    fun allTasks(): List<AgentTask> {
        val metas = mutableListOf<TaskMeta>()
        withCursor(db.rawQuery("SELECT id, title, goal, status, result, created_at, updated_at FROM tasks ORDER BY updated_at DESC", null)) { c ->
            while (c.moveToNext()) {
                metas.add(
                    TaskMeta(
                        c.getString(0), c.getString(1), c.getString(2),
                        TaskStatus.values().firstOrNull { it.name == c.getString(3) } ?: TaskStatus.PENDING,
                        c.getString(4), c.getLong(5), c.getLong(6)
                    )
                )
            }
        }
        return metas.mapNotNull { task(it.id) }
    }

    fun deleteTask(id: String) {
        db.beginTransaction()
        try {
            db.delete("task_steps", "task_id = ?", arrayOf(id))
            db.delete("tasks", "id = ?", arrayOf(id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun markResumable(id: String): AgentTask? {
        val current = task(id) ?: return null
        val updated = current.copy(
            status = TaskStatus.PENDING,
            steps = current.steps.map {
                if (it.status == StepStatus.RUNNING) it.copy(status = StepStatus.PENDING, result = null) else it
            }
        )
        saveTask(updated)
        return updated
    }

    fun logEvent(kind: String, detail: String, approved: Boolean = false) {
        db.execSQL(
            "INSERT INTO events(ts, kind, detail, approved) VALUES(?, ?, ?, ?)",
            arrayOf(System.currentTimeMillis(), kind, detail.take(2000), if (approved) 1 else 0)
        )
    }

    fun recentEvents(limit: Int = 30): List<Triple<Long, String, String>> {
        val rows = mutableListOf<Triple<Long, String, String>>()
        withCursor(db.rawQuery("SELECT ts, kind, detail FROM events ORDER BY id DESC LIMIT ?", arrayOf(limit.toString()))) { c ->
            while (c.moveToNext()) rows.add(Triple(c.getLong(0), c.getString(1), c.getString(2)))
        }
        return rows
    }

    fun buildSummary(maxMessages: Int = 24): String {
        val recent = recentMessages(maxMessages)
        val memory = facts().take(12)
        val text = buildString {
            append("Conversation so far: ")
            append(recent.takeLast(12).joinToString(" | ") { "${it.first}: ${it.second.take(220)}" })
            if (memory.isNotEmpty()) {
                append(". Known facts: ")
                append(memory.joinToString("; ") { "${it.first}=${it.second}" })
            }
        }
        db.execSQL(
            "INSERT OR REPLACE INTO summaries(scope, summary, updated_at) VALUES('conversation', ?, ?)",
            arrayOf(text.take(6000), System.currentTimeMillis())
        )
        return text
    }

    fun getSummary(): String? =
        withCursor(db.rawQuery("SELECT summary FROM summaries WHERE scope = 'conversation'", null)) { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    fun clearMemory(keepTasks: Boolean = false) {
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM messages")
            db.execSQL("DELETE FROM facts")
            db.execSQL("DELETE FROM summaries")
            if (!keepTasks) {
                db.execSQL("DELETE FROM task_steps")
                db.execSQL("DELETE FROM tasks")
            }
            db.execSQL("DELETE FROM events")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearAll() = clearMemory(keepTasks = false)

    private fun queryTaskMeta(id: String): TaskMeta? =
        withCursor(
            db.rawQuery(
                "SELECT id, title, goal, status, result, created_at, updated_at FROM tasks WHERE id = ?",
                arrayOf(id)
            )
        ) { c ->
            if (!c.moveToFirst()) return null
            TaskMeta(
                c.getString(0), c.getString(1), c.getString(2),
                TaskStatus.values().firstOrNull { it.name == c.getString(3) } ?: TaskStatus.PENDING,
                c.getString(4), c.getLong(5), c.getLong(6)
            )
        }

    private data class TaskMeta(
        val id: String,
        val title: String,
        val goal: String,
        val status: TaskStatus,
        val result: String?,
        val createdAt: Long,
        val updatedAt: Long
    )
}