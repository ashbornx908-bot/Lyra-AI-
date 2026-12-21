package com.pocketjarvis.app.coding

data class ValidationIssue(
    val severity: String, // ERROR or WARNING
    val line: Int,
    val message: String
)

/**
 * Static sanity checks for generated code.
 *
 * These are deliberately conservative: balanced delimiters, HTML tag nesting,
 * basic comment/string awareness and Python indentation hygiene. They are not
 * a substitute for a real compiler/linter or for executing tests.
 */
object CodeValidator {

    data class Result(val issues: List<ValidationIssue>) {
        val ok: Boolean get() = issues.none { it.severity == "ERROR" }
        val errors: Int get() = issues.count { it.severity == "ERROR" }
        val warnings: Int get() = issues.count { it.severity == "WARNING" }
    }

    fun validateFile(path: String, content: String): Result {
        val name = path.substringAfterLast('/')
        val issues = when {
            name.endsWith(".html", true) || name.endsWith(".htm", true) -> validateHtml(content)
            name.endsWith(".css", true) -> validateDelimiters(content, hashComments = false, templates = false)
            name.endsWith(".js", true) || name.endsWith(".mjs", true) || name.endsWith(".jsx", true) ->
                validateDelimiters(content, hashComments = false, templates = true)
            name.endsWith(".py", true) -> validatePython(content)
            name.endsWith(".json", true) -> validateJson(content)
            name.endsWith(".md", true) -> emptyList()
            else -> validateDelimiters(content, hashComments = false, templates = false)
        }
        return Result(issues.sortedWith(Comparator { a, b ->
            if (a.line != b.line) a.line - b.line else a.severity.compareTo(b.severity)
        }))
    }

    fun validateProject(files: Map<String, String>): Result {
        val all = mutableListOf<ValidationIssue>()
        files.forEach { (path, content) -> all.addAll(validateFile(path, content).issues) }
        // Project-level warnings
        if (files.keys.none { it.endsWith(".html", true) || it.endsWith(".py", true) || it.endsWith(".js", true) }) {
            all.add(ValidationIssue("WARNING", 1, "No HTML, JavaScript or Python entry point found."))
        }
        return Result(all.sortedWith(compareBy({ it.line }, { it.severity })))
    }

    private fun validateHtml(content: String): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val withoutComments = Regex("(?s)<!--.*?-->").replace(content, "")
        if (!withoutComments.contains("<!DOCTYPE", ignoreCase = true)) {
            issues.add(ValidationIssue("WARNING", 1, "Missing <!DOCTYPE html>."))
        }
        val lower = withoutComments.lowercase()
        listOf("<html", "<head", "<body").forEach { tag ->
            if (!lower.contains(tag)) issues.add(ValidationIssue("WARNING", 1, "Missing <$tag> element."))
        }

        val stack = ArrayDeque<Pair<String, Int>>()
        var i = 0
        var line = 1
        val void = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")
        while (i < withoutComments.length) {
            val c = withoutComments[i]
            if (c == '\n') { line++; i++; continue }
            if (c != '<') { i++; continue }
            val end = findTagEnd(withoutComments, i)
            if (end < 0) { issues.add(ValidationIssue("ERROR", line, "Unclosed '<' or tag.")); break }
            val raw = withoutComments.substring(i + 1, end)
            i = end + 1
            if (raw.startsWith("!--") || raw.startsWith("?") || raw.startsWith("!")) continue
            val closing = raw.startsWith("/")
            val body = if (closing) raw.removePrefix("/") else raw
            val space = body.indexOfFirst { it.isWhitespace() }
            val name = (if (space < 0) body else body.substring(0, space)).lowercase()
            if (name.isEmpty()) continue
            val selfClosing = body.trimEnd().endsWith("/")
            if (!closing) {
                if (name in void || selfClosing) {
                    // void/self-closing: nothing to push
                } else {
                    stack.addLast(name to line)
                }
            } else {
                val expected = stack.removeLastOrNull()
                if (expected == null) {
                    issues.add(ValidationIssue("ERROR", line, "Closing </$name> has no matching opening tag."))
                } else if (expected.first != name) {
                    issues.add(ValidationIssue("ERROR", line, "Mismatched closing </$name>; expected </${expected.first}> from line ${expected.second}."))
                }
            }
        }
        while (stack.isNotEmpty()) {
            val (name, startLine) = stack.removeLastOrNull()!!
            issues.add(ValidationIssue("ERROR", startLine, "Opening <$name> is never closed."))
        }
        return issues
    }

    private fun findTagEnd(code: String, start: Int): Int {
        var inSingle = false
        var inDouble = false
        var i = start + 1
        while (i < code.length) {
            val c = code[i]
            when {
                inSingle -> if (c == '\\') i++ else if (c == '\'') inSingle = false
                inDouble -> if (c == '\\') i++ else if (c == '"') inDouble = false
                c == '\'' -> inSingle = true
                c == '"' -> inDouble = true
                c == '>' -> return i
            }
            i++
        }
        return -1
    }

    private fun validateDelimiters(content: String, hashComments: Boolean, templates: Boolean): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val stack = ArrayDeque<Char>()
        val lines = ArrayDeque<Int>()
        var i = 0
        var line = 1
        while (i < content.length) {
            val c = content[i]
            when {
                c == '\n' -> { line++; i++ }
                c == '/' && i + 1 < content.length && content[i + 1] == '/' -> {
                    while (i < content.length && content[i] != '\n') i++
                }
                c == '/' && i + 1 < content.length && content[i + 1] == '*' -> {
                    val startLine = line
                    i += 2
                    var closed = false
                    while (i < content.length) {
                        if (content[i] == '*' && i + 1 < content.length && content[i + 1] == '/') { i += 2; closed = true; break }
                        if (content[i] == '\n') line++
                        i++
                    }
                    if (!closed) issues.add(ValidationIssue("ERROR", startLine, "Unclosed block comment."))
                }
                hashComments && c == '#' -> {
                    while (i < content.length && content[i] != '\n') i++
                }
                c == '"' -> {
                    i++
                    while (i < content.length) {
                        if (content[i] == '\\') { i += 2; continue }
                        if (content[i] == '"') { i++; break }
                        if (content[i] == '\n') { issues.add(ValidationIssue("ERROR", line + 1, "Unterminated string.")); i = content.length; break }
                        i++
                    }
                }
                c == '\'' -> {
                    i++
                    while (i < content.length) {
                        if (content[i] == '\\') { i += 2; continue }
                        if (content[i] == '\'') { i++; break }
                        if (content[i] == '\n') { issues.add(ValidationIssue("ERROR", line + 1, "Unterminated string.")); i = content.length; break }
                        i++
                    }
                }
                templates && c == '`' -> {
                    i++
                    while (i < content.length) {
                        if (content[i] == '\\') { i += 2; continue }
                        if (content[i] == '`') { i++; break }
                        if (content[i] == '\n') line++
                        i++
                    }
                }
                c in openers -> { stack.addLast(c); lines.addLast(line); i++ }
                c in closers -> {
                    val expected = when (c) { ')' -> '('; ']' -> '['; else -> '{' }
                    val open = stack.removeLastOrNull()
                    if (open != expected) {
                        issues.add(ValidationIssue("ERROR", line, "Unmatched '$c'."))
                    } else {
                        lines.removeLast()
                    }
                    i++
                }
                else -> i++
            }
        }
        while (stack.isNotEmpty()) {
            val open = stack.removeLastOrNull()!!
            val at = lines.removeLastOrNull() ?: line
            issues.add(ValidationIssue("ERROR", at, "Opening '$open' is never closed."))
        }
        if (content.isBlank()) issues.add(ValidationIssue("WARNING", 1, "File is empty."))
        return issues
    }

    private fun validatePython(content: String): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val lines = content.split("\n")
        lines.forEachIndexed { index, raw ->
            val lineNo = index + 1
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachIndexed
            val indent = raw.substring(0, raw.length - raw.trimStart().length)
            if (indent.contains('\t') && indent.contains(' ')) {
                issues.add(ValidationIssue("ERROR", lineNo, "Mixed tabs and spaces in indentation."))
            }
            if (indent.isNotEmpty() && indent.contains('\t') && indent.contains(' ')) {
                // reported above
            }
        }
        // Brackets and strings are checked with the same conservative scanner,
        // but Python uses # comments; braces/parens still matter in f-strings.
        issues.addAll(validateDelimiters(content, hashComments = true, templates = false))
        return issues
    }

    private fun validateJson(content: String): List<ValidationIssue> {
        val issues = validateDelimiters(content, hashComments = false, templates = false).toMutableList()
        if (!content.trimStart().startsWith("{") && !content.trimStart().startsWith("[")) {
            issues.add(ValidationIssue("ERROR", 1, "JSON must start with '{' or '['."))
        }
        return issues
    }

    private val openers = charArrayOf('(', '[', '{')
    private val closers = charArrayOf(')', ']', '}')
}