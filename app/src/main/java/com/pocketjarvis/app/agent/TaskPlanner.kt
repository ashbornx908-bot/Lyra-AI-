package com.pocketjarvis.app.agent

import com.pocketjarvis.app.core.Risk

/**
 * Deterministic planner for common multi-step commands.
 *
 * Pocket Jarvis has no general natural-language parser, so this planner only
 * turns well-known templates into tool steps. Anything it does not recognise is
 * left to the online reasoning loop (or the offline engine) instead of guessing.
 */
object TaskPlanner {

    data class PlannedStep(
        val title: String,
        val tool: String,
        val args: Map<String, String> = emptyMap(),
        val risk: Risk = Risk.MEDIUM
    )

    private val clauseSplit = Regex("(?i)\\s+(?:aur|and|then|phir)\\s+")

    fun plan(goal: String): List<PlannedStep> {
        val clean = goal.trim().trim('.')
        if (clean.isEmpty()) return emptyList()
        val clauses = clauseSplit.split(clean).map { it.trim() }.filter { it.length > 2 }
        val steps = clauses.mapNotNull(::planClause)
        return steps.distinctBy { it.tool to it.args }
    }

    fun looksLikeTask(goal: String): Boolean {
        val lower = goal.lowercase()
        val explicit = lower.contains("multi-step") || lower.contains("multiple steps") ||
            lower.contains("plan se") || lower.contains("task banao") || lower.contains("karwao")
        return explicit || plan(goal).size >= 2
    }

    private fun planClause(clause: String): PlannedStep? {
        val text = clause.trim()
        val lower = text.lowercase()

        // Reminder: "remind me in 20 minutes"
        Regex("(?i)\\b(?:remind(?: me)?(?: to)?\\s+(?:me\\s+)?)\\s*(?:in|after)\\s+(\\d+)\\s*(minute|min|minutes|seconds?|sec|hours?|hr)s?\\b")
            .find(text)?.let { m ->
                val value = m.groupValues[1].toIntOrNull() ?: return null
                val unit = m.groupValues[2].lowercase()
                val minutes = when {
                    unit.startsWith("hour") -> value * 60
                    unit.startsWith("sec") -> (value / 60.0).toInt().coerceAtLeast(1)
                    else -> value
                }.coerceIn(1, 24 * 60 * 30)
                return PlannedStep(
                    "Set reminder for ${minutes} minute(s)",
                    "set_reminder",
                    mapOf("title" to "Jarvis reminder", "minutes" to minutes.toString()),
                    Risk.HIGH
                )
            }

        // Memory: "remember that X" / "my name is X"
        Regex("(?i)\\bremember\\s+(?:that\\s+)?(.+)").find(text)?.let { m ->
            val payload = m.groupValues[1].trim()
            val pair = extractMemoryPair(payload) ?: return null
            return PlannedStep(
                "Remember ${pair.first}",
                "remember_fact",
                mapOf("key" to pair.first, "value" to pair.second),
                Risk.LOW
            )
        }
        Regex("(?i)\\bmy\\s+(\\w+)\\s+(?:is|hai|equals)\\s+(.+?)[.?!]*$").find(text)?.let { m ->
            val key = m.groupValues[1].replace(Regex("(?i)\\b(is|hai)\\b"), "").trim()
            val value = m.groupValues[2].trim()
            if (key.isNotEmpty() && value.isNotEmpty()) {
                return PlannedStep("Remember my $key", "remember_fact", mapOf("key" to key, "value" to value), Risk.LOW)
            }
        }

        // Website/code generation
        val codePat = Regex("(?i)\\b(?:create|build|make|generate)\\b.*\\b(?:website|web\\s*page|webpage|page|landing\\s*page|html|css|javascript|python\\s*script|app)\\b")
        codePat.find(text)?.let { m ->
            val prompt = text.removePrefixMatching("create").removePrefixMatching("build").removePrefixMatching("make").removePrefixMatching("generate").trim()
            return PlannedStep(
                "Build a local project for: ${prompt.take(80)}",
                "code_create",
                mapOf("prompt" to prompt, "kind" to kindFor(prompt)),
                Risk.LOW
            )
        }

        // WhatsApp / SMS / email
        if (Regex("(?i)whatsapp").containsMatchIn(text) && Regex("(?i)\\b(?:send|message|msg|text|message|chat)\\b").containsMatchIn(text)) {
            val pair = extractRecipientAndMessage(text)
            if (pair != null) {
                val (to, msg) = pair
                return PlannedStep("Send WhatsApp message to $to", "send_whatsapp", mapOf("phoneOrName" to to, "message" to msg), Risk.HIGH)
            }
        }
        if (Regex("(?i)\\b(?:sms|text|message)\\b").containsMatchIn(text) && Regex("(?i)\\b(?:send|to)\\b").containsMatchIn(text)) {
            val pair = extractRecipientAndMessage(text)
            if (pair != null) {
                val (to, msg) = pair
                return PlannedStep("Send SMS to $to", "send_sms", mapOf("phoneOrName" to to, "message" to msg), Risk.HIGH)
            }
        }
        Regex("(?i)\\bemail\\b").find(text)?.let {
            val to = Regex("(?i)[\\w.+-]+@[\\w-]+\\.[\\w.]+").find(text)?.value
            if (to != null) {
                val body = text.substringAfter(to, "").trim(' ', ':', '-', '.', '?')
                val cleanBody = body.replace(Regex("^\\s*(?:for|about)\\b"), "")
                val subject = cleanBody.substringBefore(' ').ifBlank { "Message" }
                return PlannedStep(
                    "Open email draft for $to",
                    "send_email",
                    mapOf("to" to to, "subject" to subject, "body" to cleanBody),
                    Risk.MEDIUM
                )
            }
        }

        // Call
        Regex("(?i)\\b(?:call|phone|dial)\\s+(?:me\\s+)?(.+)").find(text)?.let { m ->
            val target = cleanTarget(m.groupValues[1])
            if (target.isNotEmpty() && !target.startsWith("me ")) {
                return PlannedStep("Call $target", "make_call", mapOf("phoneOrName" to target), Risk.HIGH)
            }
        }

        // Screen actions (require explicit approval per action)
        Regex("(?i)\\b(?:click|tap|press)\\s+(?:the\\s+)?(.+)").find(text)?.let { m ->
            val target = cleanTarget(m.groupValues[1])
            if (target.isNotEmpty()) return PlannedStep("Click '$target'", "click_text", mapOf("text" to target), Risk.HIGH)
        }
        Regex("(?i)\\btype\\b(.+)").find(text)?.let { m ->
            val value = cleanTarget(m.groupValues[1])
            if (value.isNotEmpty()) return PlannedStep("Type text", "type_text", mapOf("text" to value), Risk.HIGH)
        }
        if (Regex("(?i)\\bscroll\\b").containsMatchIn(text)) {
            val dir = if (Regex("(?i)up\\b").containsMatchIn(text)) "up" else "down"
            return PlannedStep("Scroll $dir", "scroll_screen", mapOf("direction" to dir), Risk.MEDIUM)
        }
        if (Regex("(?i)\\bgo\\s+back\\b|\\bpeeche\\b").containsMatchIn(text)) {
            return PlannedStep("Press back", "press_back", emptyMap(), Risk.LOW)
        }
        if (Regex("(?i)\\bgo\\s+home\\b|\\bhomescreen\\b|\\bhoma\\b").containsMatchIn(text)) {
            return PlannedStep("Press home", "press_home", emptyMap(), Risk.LOW)
        }

        // Search
        if (Regex("(?i)youtube").containsMatchIn(text) && Regex("(?i)\\b(?:search|find|bajao|play)\\b").containsMatchIn(text)) {
            val query = text.substringAfter("youtube", "").trim(' ', ':', '-', '.', '?')
                .replace(Regex("(?i)^\\s*(?:search|for|par|karo|bajao|play)\\b+"), "")
            if (query.isNotEmpty()) return PlannedStep("Search YouTube: $query", "search_youtube", mapOf("query" to query), Risk.LOW)
        }
        Regex("(?i)\\b(?:search|google|look\\s*up)\\b(?:\\s+(?:for|on|par))?\\s*(.+)").find(text)?.let { m ->
            val query = cleanTarget(m.groupValues[1])
            if (query.isNotEmpty()) return PlannedStep("Search: $query", "web_search", mapOf("query" to query), Risk.LOW)
        }

        // Launch an app / website
        Regex("(?i)\\b(?:open|launch|start|khol(?:o| deta| deti)?|karo)\\b(.+)").find(text)?.let { m ->
            val target = cleanTarget(m.groupValues[1])
            if (target.startsWith("http://") || target.startsWith("https://") || target.contains('.')) {
                return PlannedStep("Open $target", "open_website", mapOf("url" to target), Risk.LOW)
            }
            if (target.isNotEmpty()) return PlannedStep("Open $target", "open_app", mapOf("app_name" to target), Risk.LOW)
        }

        return null
    }

    private fun extractMemoryPair(payload: String): Pair<String, String>? {
        val my = Regex("(?i)^\\s*(?:my\\s+)?(\\w+)\\s+(?:is|hai|hota\\s+hai|hoti\\s+hai)\\s+(.+)$").find(payload)
        if (my != null) return my.groupValues[1] to my.groupValues[2].trim()
        val key = payload.take(24).replace(Regex("[^a-zA-Z0-9]+"), " ").trim().ifEmpty { "note" }
        return key to payload
    }

    private fun extractRecipientAndMessage(text: String): Pair<String, String>? {
        val toMatch = Regex("(?i)(?:to|on|for)\\s+([^,;:]+?)(?:\\s+(?:that|saying|msg|message|bol|bolo|batao|with\\s+this)\\s+|$)").find(text)
        val to = toMatch?.groupValues?.getOrNull(1)?.let { cleanTarget(it) }
        var cutIndex: Int? = null
        var cutLength = 0
        listOf("that", "saying", "msg", "message", "bol", "bolo", "batao", "with this").forEach { marker ->
            Regex("(?i)\\b${Regex.escape(marker)}\\b").find(text)?.let { m ->
                if (cutIndex == null || m.range.first < cutIndex!!) {
                    cutIndex = m.range.first
                    cutLength = marker.length
                }
            }
        }
        val msg = cutIndex?.let { text.substring(it + cutLength) }
        if (to.isNullOrBlank()) return null
        val cleanMsg = (msg ?: text).trim(' ', ':', '-', '.')
        return to to (cleanMsg.ifBlank { text })
    }

    private fun cleanTarget(value: String): String {
        var out = value.trim()
        out = out.trim(' ', ':', '-', '.', '?', '!')
        out = out.replace(Regex("(?:\\s+(?:karo|please|ab\\s*hi\\s*karo|do\\s*ab\\s*hi))$"), "")
        out = out.trim(' ', ':', '-', '.', '?', '!')
        return out
    }

    private fun String.removePrefixMatching(prefix: String): String =
        if (startsWith(prefix, ignoreCase = true)) substring(prefix.length).trim() else this

    private fun kindFor(prompt: String): String = when {
        Regex("(?i)python").containsMatchIn(prompt) -> "python"
        Regex("(?i)(?:website|web\\s*page|page|html|css|javascript|landing)").containsMatchIn(prompt) -> "html"
        else -> "html"
    }

    private fun slugify(input: String): String =
        input.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(48).ifEmpty { "project" }
}