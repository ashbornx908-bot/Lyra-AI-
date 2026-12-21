package com.pocketjarvis.app.memory

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local, durable memory for Pocket Jarvis.
 *
 * Tables:
 *  - messages   : rolling conversation transcript
 *  - facts      : user-approved facts/preferences (key/value, upsert)
 *  - tasks      : persisted multi-step tasks and their execution state
 *  - task_steps : per-step progress for interruption recovery
 *  - events     : append-only audit log (actions, approvals, errors)
 *  - summaries  : rolling conversation summaries
 *
 * The database is app-private. It is not exported and is not included in
 * cloud backups (see AndroidManifest android:allowBackup="false").
 */
class MemoryDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "pocket_jarvis_memory.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_messages_created ON messages(created_at)")

        db.execSQL(
            """
            CREATE TABLE facts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                key TEXT NOT NULL UNIQUE,
                value TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE tasks (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                goal TEXT NOT NULL,
                status TEXT NOT NULL,
                result TEXT,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE task_steps (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                task_id TEXT NOT NULL,
                step_index INTEGER NOT NULL,
                title TEXT NOT NULL,
                tool TEXT,
                params TEXT,
                status TEXT NOT NULL,
                result TEXT,
                error TEXT,
                updated_at INTEGER NOT NULL,
                UNIQUE(task_id, step_index)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_task_steps_task ON task_steps(task_id, step_index)")

        db.execSQL(
            """
            CREATE TABLE events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                kind TEXT NOT NULL,
                detail TEXT NOT NULL,
                approved INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_events_ts ON events(ts)")

        db.execSQL(
            """
            CREATE TABLE summaries (
                scope TEXT PRIMARY KEY,
                summary TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Additive migration for the MVP. Task/event tables are rebuilt so
        // future schema changes do not corrupt older rows.
        if (oldVersion < 2) {
            db.execSQL("DROP TABLE IF EXISTS task_steps")
            db.execSQL("DROP TABLE IF EXISTS tasks")
            db.execSQL(
                """
                CREATE TABLE tasks (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    goal TEXT NOT NULL,
                    status TEXT NOT NULL,
                    result TEXT,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE task_steps (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    task_id TEXT NOT NULL,
                    step_index INTEGER NOT NULL,
                    title TEXT NOT NULL,
                    tool TEXT,
                    params TEXT,
                    status TEXT NOT NULL,
                    result TEXT,
                    error TEXT,
                    updated_at INTEGER NOT NULL,
                    UNIQUE(task_id, step_index)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX idx_task_steps_task ON task_steps(task_id, step_index)")
        }
    }
}