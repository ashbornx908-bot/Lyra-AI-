package com.pocketjarvis.app.offline

import android.content.Context
import com.pocketjarvis.app.coding.CodeWorkspace
import com.pocketjarvis.app.memory.MemoryStore
import java.io.File

/**
 * Offline capability set that does not require a cloud LLM.
 *
 * Honest scope: memory, notes, local project scaffolding/validation/export and
 * device status. No browsing, no general reasoning, no GGUF inference unless
 * the user later supplies a llama.cpp runtime.
 */
class OfflineEngine(
    private val context: Context,
    private val memory: MemoryStore,
    private val workspace: CodeWorkspace,
    private val models: OfflineModelManager
) {
    private val notesFile: File by lazy { File(context.filesDir, "jarvis_notes.txt") }

    fun respond(input: String): String {
        val text = input.trim()
        val lower = text.lowercase()

        if (lower.contains("my name is") || Regex("(?i)\\bmy\\s+\\w+\\s+(?:is|hai)\\b").containsMatchIn(text)) {
            val pair = extractMemoryPair(text)
            return if (pair != null) {
                val saved = memory.rememberFact(pair.first, pair.second)
                if (saved) "Saved offline: ${pair.first} = ${pair.second}." else "Could not save that locally."
            } else {
                "I can save it offline as a fact. Try: remember that my city is Delhi."
            }
        }

        if (lower.contains("remember that") || lower.contains("remember this")) {
            val payload = text.substringAfter("remember that", text.substringAfter("remember this", ""))
                .trim(' ', ':', '-')
            val pair = extractMemoryPair(payload)
            return if (pair != null && memory.rememberFact(pair.first, pair.second)) {
                "Saved offline: ${pair.first} = ${pair.second}."
            } else {
                "Tell me the fact name and value, e.g. remember that my city is Delhi."
            }
        }

        val memoryQuestion = listOf(
            "what do you remember", "what do i remember", "what do i know", "kya yaad",
            "kahan hai", "my name", "my city", "my favorite", "recall", "memory"
        ).any { lower.contains(it) }
        if (memoryQuestion) {
            val hits = memory.recallFacts(text, 10)
            return if (hits.isEmpty()) {
                "Nothing stored locally matches that yet. Save a fact with: remember that my city is Delhi."
            } else {
                buildString {
                    append("From local memory:\n")
                    hits.forEach { (k, v) -> append("• $k = $v\n") }
                }.trimEnd()
            }
        }

        if (lower.contains("status") || lower.contains("offline mode")) {
            val scanned = models.scan()
            return buildString {
                append("Offline mode. ")
                append(models.storageNote())
                append(' ')
                append(models.describeRuntime())
                if (scanned.isEmpty()) append("\nNo GGUF models found in internal/app-external models/ folders.")
                else scanned.take(3).forEach { append("\n• ${it.name} (${"%.2f".format(it.sizeBytes / 1048576.0)} MB, ${it.note})") }
                append("\nLocal tools available: memory, notes, HTML/Python project creation, static validation, ZIP export, reminders.")
            }.trimEnd()
        }

        if (lower.contains("note")) {
            return if (lower.contains("show") || lower.contains("read") || lower.contains("list")) {
                val notes = if (notesFile.exists()) notesFile.readText().trim() else ""
                if (notes.isBlank()) "No notes stored yet." else "Local notes:\n$notes"
            } else {
                val body = text.substringAfter("note", "").trim(' ', ':', '-', '.')
                if (body.isBlank()) "What should I note? Say: note buy milk on Friday."
                else {
                    notesFile.appendText("[${System.currentTimeMillis()}] $body\n")
                    "Saved locally in Jarvis notes."
                }
            }
        }

        val codeIntent = Regex("(?i)\\b(?:create|build|make|generate|write)\\b.*\\b(?:website|web\\s*page|page|html|css|javascript|python|script|app|calculator|todo|notes|dashboard)\\b").containsMatchIn(lower)
        if (codeIntent) {
            val kind = if (Regex("(?i)python").containsMatchIn(text)) "python" else "html"
            val prompt = text
                .replace(Regex("(?i)^\\s*(create|build|make|generate|write)\\b"), "")
                .trim(' ', ':', '-', '.', '?')
                .replace(Regex("(?i)\\s+(offline|locally)$"), "")
                .ifEmpty { "offline helper" }
            val scaffold = workspace.scaffold(kind, prompt)
            val issues = scaffold.issues
            val header = if (scaffold.ok) "Created offline project" else "Created offline project with issues"
            return buildString {
                append("$header: ${scaffold.project.name}\n")
                append("Location: ${scaffold.project.absolutePath}\n")
                append("Files: ${scaffold.files.keys.joinToString(", ")}\n")
                if (issues.isNotEmpty()) {
                    append("Static checks:\n")
                    issues.take(10).forEach { append("• ${it.severity} line ${it.line}: ${it.message}\n") }
                } else append("Static checks: no errors found (not a real compiler run).\n")
                append("Export it from the project/Tasks screen, or open it in a browser. Tests for Python need python3 on the device/Termux.")
            }.trimEnd()
        }

        return buildString {
            append("Offline mode is active, so I am using local tools instead of a cloud model.\n")
            append("I can: recall/save memory facts, take notes, create and validate local HTML/Python projects, export ZIPs, and check model/storage status.\n")
            append("I cannot browse the web or do general reasoning offline right now. Try: \"what do you remember\", \"note buy milk\", or \"create a simple offline landing page\".\n")
            append("When connectivity returns, switch to online mode for research, coding help and automation.")
        }.trimEnd()
    }

    private fun extractMemoryPair(text: String): Pair<String, String>? {
        val my = Regex("(?i)\\bmy\\s+(\\w+)\\s+(?:is|hai)\\s+(.+?)[.?!]*$").find(text)
        if (my != null) return my.groupValues[1] to my.groupValues[2].trim()
        val key = text.substringAfter("remember that", text.substringAfter("remember this", ""))
            .take(24).replace(Regex("[^a-zA-Z0-9]+"), " ").trim().ifEmpty { "note" }
        return key to text
    }
}