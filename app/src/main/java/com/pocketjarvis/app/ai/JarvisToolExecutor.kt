package com.pocketjarvis.app.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.pocketjarvis.app.actions.LyraAccessibilityService
import com.pocketjarvis.app.automation.ReminderManager
import com.pocketjarvis.app.coding.CodeValidator
import com.pocketjarvis.app.coding.CodeWorkspace
import com.pocketjarvis.app.core.AgentTask
import com.pocketjarvis.app.agent.ApprovalPolicy
import com.pocketjarvis.app.core.StepStatus
import com.pocketjarvis.app.core.TaskStatus
import com.pocketjarvis.app.memory.MemoryStore
import com.pocketjarvis.app.offline.OfflineModelManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

/**
 * Single tool execution point for the agent.
 *
 * Sensitive tools go through ApprovalManager before side effects. Read-only
 * memory/workspace tools are local and do not need network access.
 */
class JarvisToolExecutor(
    private val context: Context,
    private val memory: MemoryStore,
    private val approvals: com.pocketjarvis.app.agent.ApprovalManager,
    private val workspace: CodeWorkspace,
    private val reminders: ReminderManager,
    private val models: OfflineModelManager
) : ToolExecutor {

    private val appContext = context.applicationContext

    override suspend fun execute(name: String, args: JSONObject): String {
        val map = args.toStringMap()
        return when (name) {
            "open_app" -> runTool("open_app", map) { openApp(map["app_name"].orEmpty()) }
            "open_website" -> runTool("open_website", map) { openWebsite(map["url"].orEmpty()) }
            "web_search" -> runTool("web_search", map) { webSearch(map["query"].orEmpty()) }
            "search_youtube" -> runTool("search_youtube", map) { searchYouTube(map["query"].orEmpty()) }
            "send_email" -> runTool("send_email", map) { sendEmail(map["to"].orEmpty(), map["subject"].orEmpty(), map["body"].orEmpty()) }
            "create_meeting" -> runTool("create_meeting", map) {
                createMeeting(map["title"].orEmpty(), map["description"].orEmpty(), map["location"].orEmpty(), map["start_minutes_from_now"]?.toIntOrNull() ?: 60)
            }
            "make_call" -> runTool("make_call", map) { makeCall(map["phoneOrName"].orEmpty().ifBlank { map["phone"].orEmpty() }) }
            "send_sms" -> runTool("send_sms", map) {
                sendSms(map["phoneOrName"].orEmpty().ifBlank { map["phone"].orEmpty() }, map["message"].orEmpty())
            }
            "read_recent_sms" -> runTool("read_recent_sms", map) { readRecentSms(map["count"]?.toIntOrNull() ?: 5) }
            "send_whatsapp" -> runTool("send_whatsapp", map) {
                sendWhatsApp(map["phoneOrName"].orEmpty().ifBlank { map["phone"].orEmpty() }, map["message"].orEmpty())
            }
            "open_video_editor" -> runTool("open_video_editor", map) { openVideoEditor(map["editor_name"].orEmpty()) }
            "generate_in_chatgpt" -> runTool("generate_in_chatgpt", map) { generateInChatGpt(map["prompt"].orEmpty()) }
            "take_screenshot" -> runTool("take_screenshot", map) { takeScreenshot() }

            "read_screen" -> runTool("read_screen", map) {
                LyraAccessibilityService.instance?.dumpScreenText() ?: "error: enable Lyra in Settings > Accessibility"
            }
            "click_text" -> runTool("click_text", map) {
                val target = map["text"].orEmpty()
                if (LyraAccessibilityService.instance?.clickByText(target) == true) "ok: tapped '$target'" else "error: '$target' not found on screen"
            }
            "type_text" -> runTool("type_text", map) {
                val target = map["text"].orEmpty()
                if (LyraAccessibilityService.instance?.typeText(target) == true) "ok: typed text" else "error: could not type into the focused field"
            }
            "scroll_screen" -> runTool("scroll_screen", map) {
                val dir = map["direction"].orEmpty().ifBlank { "down" }
                if (LyraAccessibilityService.instance?.scroll(dir.equals("up", true)) == true) "ok: scrolled $dir" else "error: nothing scrollable on screen"
            }
            "press_back" -> runTool("press_back", map) {
                if (LyraAccessibilityService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) == true) "ok: back pressed" else "error: global action failed"
            }
            "press_home" -> runTool("press_home", map) {
                if (LyraAccessibilityService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) == true) "ok: home pressed" else "error: global action failed"
            }
            "answer_call" -> runTool("answer_call", map) { com.pocketjarvis.app.calls.CallManager.answerCall(appContext) }
            "end_call" -> runTool("end_call", map) { com.pocketjarvis.app.calls.CallManager.endCall(appContext) }

            "remember_fact" -> runTool("remember_fact", map) {
                val key = map["key"].orEmpty().ifBlank { map["value"].orEmpty().take(24) }
                val value = map["value"].orEmpty()
                if (memory.rememberFact(key, value)) {
                    val stored = memory.facts().firstOrNull { it.first == key }
                    if (stored?.second == value) "ok: remembered $key = $value" else "error: fact was written but could not be verified"
                } else {
                    "error: empty key/value or storage write failed"
                }
            }
            "recall_memory" -> runTool("recall_memory", map) {
                val q = map["query"].orEmpty().ifBlank { map["value"].orEmpty() }
                val hits = memory.recallFacts(q, 10)
                if (hits.isEmpty()) "No local memory matches '$q'." else hits.joinToString("\n") { "${it.first} = ${it.second}" }
            }
            "list_memory" -> runTool("list_memory", map) {
                val facts = memory.facts()
                if (facts.isEmpty()) "Local memory is empty." else facts.joinToString("\n") { "${it.first} = ${it.second}" }
            }
            "clear_memory" -> runTool("clear_memory", map) {
                memory.clearAll()
                val empty = memory.messageCount() == 0 && memory.facts().isEmpty()
                if (empty) "ok: memory cleared" else "error: memory clear could not be verified"
            }

            "create_task" -> runTool("create_task", map) { createTask(map["goal"].orEmpty()) }
            "run_task" -> runTool("run_task", map) { runTask(map["task_id"].orEmpty()) }
            "list_tasks" -> runTool("list_tasks", map) {
                val tasks = memory.allTasks()
                if (tasks.isEmpty()) "No saved tasks." else tasks.joinToString("\n") { t ->
                    "• ${t.id.take(8)} [${t.status}] ${t.title} — ${t.summary()}"
                }
            }

            "code_create" -> runTool("code_create", map) {
                val prompt = map["prompt"].orEmpty().ifBlank { map["topic"].orEmpty() }
                val kind = map["kind"].orEmpty().ifBlank { if ("python" in prompt.lowercase()) "python" else "html" }
                val scaffold = workspace.scaffold(kind, prompt)
                val verdict = if (scaffold.ok) "no errors" else "${scaffold.issues.count { it.severity == "ERROR" }} error(s)"
                "ok: created ${scaffold.project.name} at ${scaffold.project.absolutePath}\nFiles: ${scaffold.files.keys.joinToString(", ")}\nStatic checks: $verdict"
            }
            "code_validate" -> runTool("code_validate", map) {
                val project = map["project"].orEmpty()
                val path = map["path"].orEmpty()
                if (project.isBlank()) return@runTool "error: project name required"
                val dir = workspace.projectFolder(project)
                val file = if (path.isBlank()) dir.listFiles().firstOrNull() ?: return@runTool "error: no files in project" else File(dir, path)
                val content = if (file.isFile) file.readText().take(512 * 1024) else return@runTool "error: file not found"
                val result = CodeValidator.validateFile(file.name, content)
                if (result.ok) "ok: ${file.name} passed static checks (${result.warnings} warning(s))" else buildString {
                    append("error: ${file.name} has ${result.errors} error(s)\n")
                    result.issues.take(20).forEach { append("• line ${it.line} [${it.severity}] ${it.message}\n") }
                }.trimEnd()
            }
            "list_workspace" -> runTool("list_workspace", map) {
                val project = map["project"].orEmpty()
                val dir = if (project.isBlank()) workspace.root else workspace.projectFolder(project)
                val files = workspace.list(dir)
                if (files.isEmpty()) "Workspace is empty: ${dir.absolutePath}" else files.joinToString("\n") { "${it.name} (${it.length()} bytes)" }
            }
            "read_workspace_file" -> runTool("read_workspace_file", map) {
                val project = map["project"].orEmpty()
                val path = map["path"].orEmpty()
                if (project.isBlank() || path.isBlank()) return@runTool "error: project and path required"
                val content = workspace.read(workspace.projectFolder(project), path) ?: return@runTool "error: file not found or too large"
                content.take(8000)
            }
            "export_workspace" -> runTool("export_workspace", map) {
                val project = map["project"].orEmpty()
                if (project.isBlank()) return@runTool "error: project name required"
                val zip = workspace.exportZip(workspace.projectFolder(project)) ?: return@runTool "error: export failed"
                "ok: exported ${zip.absolutePath} (${zip.length()} bytes)"
            }
            "delete_workspace_project" -> runTool("delete_workspace_project", map) {
                val project = map["project"].orEmpty()
                if (project.isBlank()) return@runTool "error: project name required"
                val dir = workspace.projectFolder(project)
                val deleted = workspace.deleteProject(dir)
                if (deleted && !dir.exists()) "ok: deleted project $project" else "error: could not delete project $project"
            }

            "set_reminder" -> runTool("set_reminder", map) {
                val minutes = (map["minutes"]?.toIntOrNull() ?: 10).coerceIn(1, 24 * 60 * 30)
                val title = map["title"].orEmpty().ifBlank { "Jarvis reminder" }
                reminders.schedule(title, minutes)
            }
            "offline_status" -> runTool("offline_status", map) {
                val scanned = models.scan()
                buildString {
                    append(models.storageNote()).append(' ')
                    append(models.describeRuntime())
                    if (scanned.isEmpty()) append("\nNo GGUF models found.") else append("\nModels: ${scanned.size}")
                }.trimEnd()
            }
            "model_status" -> runTool("model_status", map) {
                val scanned = models.scan()
                if (scanned.isEmpty()) "No GGUF models found. Place one in app files/models or app-specific external models/."
                else scanned.joinToString("\n") {
                    "${it.name} — ${it.sizeBytes / 1024 / 1024} MB, ${if (it.appExternal) "SD/external" else "internal"}, benchmark ${it.benchmarkMs ?: -1} ms, ${it.note}"
                }
            }
            else -> "error: unknown tool '$name'"
        }
    }

    private suspend fun runTool(tool: String, args: Map<String, String>, block: suspend () -> String): String {
        val approval = ApprovalPolicy.requestFor(tool, args)
        if (approval != null) {
            val approved = approvals.request(approval)
            if (!approved) {
                memory.logEvent("approval_denied", "$tool by user", approved = false)
                return "error: action cancelled by user ($tool)"
            }
        }
        val result = try {
            block()
        } catch (e: SecurityException) {
            "error: permission denied: ${e.message ?: "Android permission"}"
        } catch (e: Exception) {
            "error: ${e.message ?: e.javaClass.simpleName}"
        }
        memory.logEvent(if (result.startsWith("ok:")) "tool:$tool" else "tool_error:$tool", result.take(500))
        return result
    }

    private suspend fun createTask(goal: String): String {
        val steps = com.pocketjarvis.app.agent.TaskPlanner.plan(goal)
        if (steps.size < 2) {
            return "error: no multi-step plan matched. Try a clearer sequence, or ask me directly."
        }
        val taskSteps = steps.mapIndexed { i, s ->
            com.pocketjarvis.app.core.TaskStep(
                index = i + 1,
                title = s.title,
                tool = s.tool,
                args = s.args,
                status = StepStatus.PENDING
            )
        }
        val task = AgentTask(
            id = UUID.randomUUID().toString(),
            title = goal.take(60),
            goal = goal,
            status = TaskStatus.PENDING,
            steps = taskSteps
        )
        memory.saveTask(task)
        return buildString {
            append("ok: task saved (${task.id.take(8)}) with ${task.steps.size} steps:\n")
            task.steps.forEachIndexed { i, s -> append("${i + 1}. ${s.title} [${s.tool}]\n") }
            append("Say run task ${task.id.take(8)} to execute it.")
        }
    }

    private suspend fun runTask(taskId: String): String {
        val task = memory.task(taskId) ?: return "error: task not found: $taskId"
        if (task.status == TaskStatus.DONE) return "ok: task already done — ${task.result ?: ""}"
        var current = task.copy(status = TaskStatus.RUNNING, updatedAt = System.currentTimeMillis())
        memory.saveTask(current)

        val results = mutableListOf<String>()
        for (step in current.steps) {
            if (step.status == StepStatus.DONE) {
                results.add("${step.index}. done: ${step.result ?: step.title}")
                continue
            }
            if (step.status == StepStatus.SKIPPED) {
                results.add("${step.index}. skipped")
                continue
            }
            val started = current.copy(
                steps = current.steps.map { if (it.index == step.index) it.copy(status = StepStatus.RUNNING, error = null) else it },
                updatedAt = System.currentTimeMillis()
            )
            memory.saveTask(started)
            val output = try {
                val json = JSONObject()
                step.args.forEach { (k, v) -> json.put(k, v) }
                execute(step.tool.orEmpty(), json)
            } catch (e: Exception) {
                "error: ${e.message}"
            }
            val success = !output.startsWith("error:")
            val updated = current.copy(
                steps = current.steps.map {
                    if (it.index == step.index) {
                        it.copy(
                            status = if (success) StepStatus.DONE else StepStatus.FAILED,
                            result = output.take(2000),
                            error = if (success) null else output.take(1000)
                        )
                    } else it
                },
                updatedAt = System.currentTimeMillis()
            )
            memory.saveTask(updated)
            results.add("${step.index}. ${if (success) "ok" else "FAILED"}: ${output.take(800)}")
            current = updated
            if (!success) {
                val failed = updated.copy(
                    status = TaskStatus.FAILED,
                    result = "Task stopped at step ${step.index}: ${output.take(600)}",
                    updatedAt = System.currentTimeMillis()
                )
                memory.saveTask(failed)
                return buildString {
                    append("error: task failed at step ${step.index} (${step.title}).\n")
                    append(output.take(1200)).append("\n")
                    append("Recovery: fix the cause and say 'resume task ${task.id.take(8)}'; completed steps will be skipped.")
                }
            }
        }
        val done = current.copy(
            status = TaskStatus.DONE,
            result = results.joinToString("\n").take(4000),
            updatedAt = System.currentTimeMillis()
        )
        memory.saveTask(done)
        return "ok: task complete\n" + done.result
    }

    private fun JSONObject.toStringMap(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val iterator = keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            out[key] = optString(key)
        }
        return out
    }

    // ---------- App / intent tools ----------

    private fun openApp(rawQuery: String): String {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return "error: app name missing"
        val pm = appContext.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PackageManager.MATCH_ALL
        ).mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
            if (label.isEmpty()) null else Triple(label, label.lowercase(Locale.ROOT), pkg)
        }
        val normalized = q.replace(Regex("[^a-z0-9]"), "")
        val match = apps.firstOrNull { (_, label, pkg) ->
            label == q || pkg.lowercase(Locale.ROOT) == q
        } ?: apps.firstOrNull { (_, label, _) ->
            label.replace(Regex("[^a-z0-9]"), "") == normalized
        } ?: apps.firstOrNull { (_, label, _) -> label.startsWith(q) }
            ?: apps.firstOrNull { (_, label, pkg) ->
                label.contains(q) || pkg.lowercase(Locale.ROOT).contains(normalized)
            }
            ?: return "error: app '$rawQuery' is not installed on this device"
        val launch = pm.getLaunchIntentForPackage(match.third)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return "error: cannot launch '${match.first}'"
        return runCatching {
            appContext.startActivity(launch)
            "ok: opened ${match.first}"
        }.getOrElse { "error: failed to open ${match.first}: ${it.message}" }
    }

    private fun openWebsite(rawUrl: String): String {
        val url = rawUrl.trim()
        if (url.isEmpty()) return "error: website URL missing"
        val full = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        return runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(full)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "ok: opened website $full"
        }.getOrElse { "error: could not open website: ${it.message}" }
    }

    private fun webSearch(query: String): String =
        if (query.isBlank()) "error: search query missing"
        else openWebsite("https://www.google.com/search?q=${URLEncoder.encode(query.trim(), "UTF-8")}")

    private fun searchYouTube(rawQuery: String): String {
        val query = rawQuery.trim()
        if (query.isEmpty()) return openApp("YouTube")
        val url = "https://www.youtube.com/results?search_query=${URLEncoder.encode(query, "UTF-8")}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .setPackage("com.google.android.youtube")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(intent)
            "ok: searching YouTube for $query"
        }.getOrElse { openWebsite(url) }
    }

    private fun sendEmail(to: String, subject: String, body: String): String {
        val address = to.trim()
        if (address.isEmpty()) return "error: recipient email missing"
        if (!address.contains('@')) return "error: invalid email address"
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(address))
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject.trim())
            if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body.trim())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            "ok: email draft opened for $address — review and press Send in your email app"
        }.getOrElse { "error: no email app found: ${it.message}" }
    }

    private fun createMeeting(title: String, description: String, location: String, startMinutes: Int): String {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return "error: meeting title missing"
        val start = System.currentTimeMillis() + startMinutes.coerceAtLeast(1) * 60_000L
        val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
            putExtra(CalendarContract.Events.TITLE, cleanTitle)
            if (description.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, description.trim())
            if (location.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, location.trim())
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 30 * 60_000L)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            "ok: calendar event draft opened for $cleanTitle at ${android.text.format.DateFormat.getTimeFormat(appContext).format(start)}"
        }.getOrElse { "error: could not open calendar: ${it.message}" }
    }

    private fun makeCall(phoneOrName: String): String {
        val input = phoneOrName.trim()
        if (input.isEmpty()) return "error: contact name or phone number missing"
        val phone = resolvePhoneNumber(input)
            ?: return "error: no contact found matching '$input' (grant Contacts permission or type a number)"
        val canDirect = hasPerm(Manifest.permission.CALL_PHONE)
        val action = if (canDirect) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return runCatching {
            appContext.startActivity(
                Intent(action, Uri.parse("tel:${Uri.encode(phone)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            if (canDirect) "ok: calling $input ($phone)" else "ok: dialer opened for $input ($phone) — press Call; grant CALL_PHONE for direct calling"
        }.getOrElse { "error: could not place call: ${it.message}" }
    }

    private fun sendSms(phoneOrName: String, message: String): String {
        val input = phoneOrName.trim()
        val body = message.trim()
        if (input.isEmpty() || body.isEmpty()) return "error: contact/phone or message missing"
        val phone = resolvePhoneNumber(input)
            ?: return "error: no contact found matching '$input'"
        if (!hasPerm(Manifest.permission.SEND_SMS)) {
            return "error: SEND_SMS permission not granted — grant SMS permission in Settings, or send manually"
        }
        return runCatching {
            val manager = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                appContext.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION") SmsManager.getDefault()
            }
            val parts = manager.divideMessage(body)
            if (parts.size > 1) manager.sendMultipartTextMessage(phone, null, parts, null, null)
            else manager.sendTextMessage(phone, null, body, null, null)
            "ok: SMS sent to $input ($phone) — delivery not guaranteed"
        }.getOrElse { "error: could not send SMS: ${it.message}" }
    }

    private fun readRecentSms(count: Int): String {
        if (!hasPerm(Manifest.permission.READ_SMS)) {
            return "error: READ_SMS permission not granted — grant SMS permission in Settings"
        }
        val limit = count.coerceIn(1, 25)
        val rows = mutableListOf<String>()
        return runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                null, null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val a = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val b = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
                while (cursor.moveToNext() && rows.size < limit) {
                    rows.add(
                        "From ${cursor.getString(a) ?: "Unknown"}: " +
                            (cursor.getString(b)?.replace("\n", " ")?.take(160).orEmpty())
                    )
                }
            }
            if (rows.isEmpty()) "no recent SMS found" else rows.joinToString("\n")
        }.getOrElse { "error: could not read SMS: ${it.message}" }
    }

    private fun sendWhatsApp(phoneOrName: String, message: String): String {
        val input = phoneOrName.trim()
        val body = message.trim()
        if (input.isEmpty() || body.isEmpty()) return "error: contact/phone or message missing"
        val phone = resolvePhoneNumber(input) ?: return "error: no contact found matching '$input'"
        val digits = phone.replace(Regex("[^0-9]"), "")
        if (digits.isEmpty()) return "error: could not resolve a phone number"
        val url = "https://wa.me/$digits?text=${URLEncoder.encode(body, "UTF-8")}"
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .setPackage("com.whatsapp")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            "ok: WhatsApp chat opened for $input ($digits) with a pre-filled draft — press Send in WhatsApp"
        }.getOrElse {
            appContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "ok: WhatsApp web/draft opened for $input — press Send"
        }
    }

    private fun openVideoEditor(preferred: String): String {
        if (preferred.isNotBlank()) {
            val direct = openApp(preferred)
            if (!direct.startsWith("error:")) return direct
        }
        for (name in listOf("CapCut", "VN", "InShot", "KineMaster", "YouTube Create", "Filmora", "Alight Motion")) {
            val result = openApp(name)
            if (!result.startsWith("error:")) return result
        }
        return "error: no video editor app found (install CapCut, VN, or InShot)"
    }

    private fun generateInChatGpt(prompt: String): String {
        if (prompt.isBlank()) return "error: prompt missing"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, prompt)
            setPackage("com.openai.chatgpt")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            "ok: ChatGPT opened with your prompt"
        }.getOrElse {
            openWebsite("https://chatgpt.com/?q=${URLEncoder.encode(prompt, "UTF-8")}")
        }
    }

    private fun takeScreenshot(): String =
        if (LyraAccessibilityService.captureScreenshot()) "ok: screenshot captured"
        else "error: enable Lyra in Settings > Accessibility to take screenshots"

    // ---------- Helpers ----------

    private fun hasPerm(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private fun resolvePhoneNumber(nameOrNumber: String): String? {
        val raw = nameOrNumber.trim()
        if (raw.isEmpty()) return null
        val cleaned = raw.replace(Regex("[^+0-9]"), "")
        val digits = cleaned.replace("+", "")
        val nonSpaceLen = raw.replace(" ", "").length
        if (digits.length >= 7 && digits.length * 10 >= nonSpaceLen * 7) return cleaned
        if (!hasPerm(Manifest.permission.READ_CONTACTS)) return null

        val needle = raw.lowercase(Locale.ROOT)
        var exact: String? = null
        var starts: String? = null
        var contains: String? = null
        runCatching {
            appContext.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIndex)?.trim().orEmpty()
                    val number = cursor.getString(numberIndex)?.replace(Regex("[^+0-9]"), "").orEmpty()
                    if (name.isEmpty() || number.isEmpty()) continue
                    val lower = name.lowercase(Locale.ROOT)
                    when {
                        lower == needle && exact == null -> exact = number
                        lower.startsWith(needle) && starts == null -> starts = number
                        lower.contains(needle) && contains == null -> contains = number
                    }
                    if (exact != null) break
                }
            }
        }
        return exact ?: starts ?: contains
    }
}