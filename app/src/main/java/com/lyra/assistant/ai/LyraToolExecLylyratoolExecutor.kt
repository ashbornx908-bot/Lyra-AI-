package com.lyra.assistant.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

class LyraToolExecutor(private val context: Context) : ToolExecutor {
    private val appContext = context.applicationContext

    override suspend fun execute(name: String, args: JSONObject): String = when (name) {
        "open_app" -> openApp(args.optString("app_name").ifBlank { args.optString("appName") })
        "open_website" -> openWebsite(args.optString("url"))
        "web_search" -> webSearch(args.optString("query"))
        "search_youtube" -> searchYouTube(args.optString("query"))
        "send_email" -> sendEmail(args.optString("to"), args.optString("subject"), args.optString("body"))
        "create_meeting" -> createMeeting(args.optString("title"), args.optString("description"), args.optString("location"), args.optInt("start_minutes_from_now", 60))
        "make_call" -> makeCall(args.optString("phoneOrName").ifBlank { args.optString("phone") })
        "send_sms" -> sendSms(args.optString("phoneOrName").ifBlank { args.optString("phone") }, args.optString("message"))
        "read_recent_sms" -> readRecentSms(args.optInt("count", 5))
        "send_whatsapp" -> sendWhatsApp(args.optString("phoneOrName").ifBlank { args.optString("phone") }, args.optString("message"))
        "open_video_editor" -> openVideoEditor(args.optString("editor_name"))
        "generate_in_chatgpt" -> generateInChatGpt(args.optString("prompt"))
        "take_screenshot" -> takeScreenshot()
        else -> "error: unknown tool '$name'"
    }

    fun resolvePhoneNumber(context: Context, nameOrNumber: String): String? {
        val raw = nameOrNumber.trim()
        if (raw.isEmpty()) return null

        val cleaned = raw.replace(Regex("[^+0-9]"), "")
        val digitsOnly = cleaned.replace("+", "")
        val nonSpaceLen = raw.replace(" ", "").length
        if (digitsOnly.length >= 7 && digitsOnly.length * 10 >= nonSpaceLen * 7) {
            return cleaned
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }

        val needle = raw.lowercase(Locale.ROOT)
        var exactMatch: String? = null
        var startsWithMatch: String? = null
        var containsMatch: String? = null

        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val display = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.replace(Regex("[^+0-9]"), "").orEmpty()
                    if (display.isEmpty() || num.isEmpty()) continue
                    val lower = display.lowercase(Locale.ROOT)
                    when {
                        lower == needle && exactMatch == null -> exactMatch = num
                        lower.startsWith(needle) && startsWithMatch == null -> startsWithMatch = num
                        lower.contains(needle) && containsMatch == null -> containsMatch = num
                    }
                    if (exactMatch != null) break
                }
            }
        }
        return exactMatch ?: startsWithMatch ?: containsMatch
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private fun isLikelyName(value: String): Boolean {
        val digits = value.replace(Regex("[^0-9]"), "")
        return digits.length < 7
    }

    private fun openApp(rawQuery: String): String {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return "error: app name missing"
        val pm = appContext.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.isEmpty()) null else Triple(label, label.lowercase(Locale.ROOT), pkg)
            }
        val nq = q.replace(Regex("[^a-z0-9]"), "")
        val match = apps.firstOrNull { (_, l, p) -> l == q || p.lowercase(Locale.ROOT) == q }
            ?: apps.firstOrNull { (_, l, _) -> l.replace(Regex("[^a-z0-9]"), "") == nq }
            ?: apps.firstOrNull { (_, l, _) -> l.startsWith(q) }
            ?: apps.firstOrNull { (_, l, p) -> l.contains(q) || p.lowercase(Locale.ROOT).contains(nq) }
            ?: return "error: app '$rawQuery' is not installed on this device"
        val launch = pm.getLaunchIntentForPackage(match.third)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return "error: cannot launch '${match.first}'"
        return runCatching {
            appContext.startActivity(launch)
            "opened ${match.first}"
        }.getOrElse { "error: failed to open ${match.first}: ${it.message}" }
    }

    private fun openWebsite(rawUrl: String): String {
        val u = rawUrl.trim()
        if (u.isEmpty()) return "error: website URL missing"
        val full = if (u.startsWith("http://") || u.startsWith("https://")) u else "https://$u"
        return runCatching {
            appContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(full)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "opened website $full"
        }.getOrElse { "error: could not open website: ${it.message}" }
    }

    private fun webSearch(rawQuery: String): String {
        val q = rawQuery.trim()
        if (q.isEmpty()) return "error: search query missing"
        return openWebsite("https://www.google.com/search?q=${URLEncoder.encode(q, "UTF-8")}")
    }

    private fun searchYouTube(rawQuery: String): String {
        val q = rawQuery.trim()
        if (q.isEmpty()) return openApp("YouTube")
        val url = "https://www.youtube.com/results?search_query=${URLEncoder.encode(q, "UTF-8")}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .setPackage("com.google.android.youtube")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(intent)
            "searching YouTube for $q"
        }.getOrElse { openWebsite(url) }
    }

    private fun sendEmail(to: String, subject: String, body: String): String {
        val addr = to.trim()
        if (addr.isEmpty()) return "error: recipient email missing"
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(addr))
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject.trim())
            if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body.trim())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            "opened email draft to $addr"
        }.getOrElse { "error: no email app found: ${it.message}" }
    }

    private fun createMeeting(title: String, description: String, location: String, startMins: Int): String {
        val t = title.trim()
        if (t.isEmpty()) return "error: meeting title missing"
        val startMs = System.currentTimeMillis() + startMins.coerceAtLeast(1) * 60_000L
        val endMs = startMs + 30 * 60_000L
        val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
            putExtra(CalendarContract.Events.TITLE, t)
            if (description.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, description.trim())
            if (location.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, location.trim())
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            "opened calendar meeting '$t'"
        }.getOrElse { "error: could not open calendar: ${it.message}" }
    }

    private fun makeCall(phoneOrName: String): String {
        val input = phoneOrName.trim()
        if (input.isEmpty()) return "error: contact name or phone number missing"
        if (isLikelyName(input) && !hasPermission(Manifest.permission.READ_CONTACTS)) {
            return "error: READ_CONTACTS permission not granted — please grant Contacts permission in Settings"
        }
        val phone = resolvePhoneNumber(appContext, input)
            ?: return "error: no contact found matching '$input'"
        val canCallDirect = hasPermission(Manifest.permission.CALL_PHONE)
        val action = if (canCallDirect) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return runCatching {
            appContext.startActivity(Intent(action, Uri.parse("tel:${Uri.encode(phone)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            if (canCallDirect) "calling $input ($phone)"
            else "opened dialer for $input ($phone) — grant CALL_PHONE permission for direct calling"
        }.getOrElse { "error: could not place call: ${it.message}" }
    }

    private fun sendSms(phoneOrName: String, rawMessage: String): String {
        val input = phoneOrName.trim()
        val msg = rawMessage.trim()
        if (input.isEmpty() || msg.isEmpty()) return "error: contact/phone or message missing"
        if (isLikelyName(input) && !hasPermission(Manifest.permission.READ_CONTACTS)) {
            return "error: READ_CONTACTS permission not granted — please grant Contacts permission in Settings"
        }
        if (!hasPermission(Manifest.permission.SEND_SMS)) {
            return "error: SEND_SMS permission not granted — please grant SMS permission in Settings"
        }
        val phone = resolvePhoneNumber(appContext, input)
            ?: return "error: no contact found matching '$input'"
        return runCatching {
            val sm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appContext.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val parts = sm.divideMessage(msg)
            if (parts.size > 1) sm.sendMultipartTextMessage(phone, null, parts, null, null)
            else sm.sendTextMessage(phone, null, msg, null, null)
            "sms sent to $input ($phone)"
        }.getOrElse { "error: could not send sms: ${it.message}" }
    }

    private fun readRecentSms(rawCount: Int): String {
        if (!hasPermission(Manifest.permission.READ_SMS)) {
            return "error: READ_SMS permission not granted — please grant SMS permission in Settings"
        }
        val limit = rawCount.coerceIn(1, 25)
        val rows = mutableListOf<String>()
        return runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                val a = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val b = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
                while (c.moveToNext() && rows.size < limit) {
                    rows.add("From ${c.getString(a) ?: "Unknown"}: ${c.getString(b)?.replace("\n", " ")?.take(160).orEmpty()}")
                }
            }
            if (rows.isEmpty()) "no recent sms found" else rows.joinToString("\n")
        }.getOrElse { "error: could not read sms: ${it.message}" }
    }

    private fun sendWhatsApp(phoneOrName: String, rawMessage: String): String {
        val input = phoneOrName.trim()
        val msg = rawMessage.trim()
        if (input.isEmpty() || msg.isEmpty()) return "error: contact/phone or message missing"
        if (isLikelyName(input) && !hasPermission(Manifest.permission.READ_CONTACTS)) {
            return "error: READ_CONTACTS permission not granted — please grant Contacts permission in Settings"
        }
        val resolved = resolvePhoneNumber(appContext, input)
            ?: return "error: no contact found matching '$input'"
        val digits = resolved.replace(Regex("[^0-9]"), "")
        val url = "https://wa.me/$digits?text=${URLEncoder.encode(msg, "UTF-8")}"
        return runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .setPackage("com.whatsapp")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "opened WhatsApp chat for $input ($digits)"
        }.getOrElse { openWebsite(url) }
    }

    private fun openVideoEditor(preferred: String): String {
        val wanted = preferred.trim()
        if (wanted.isNotEmpty()) {
            val res = openApp(wanted)
            if (!res.startsWith("error:")) return res
        }
        val candidates = listOf("CapCut", "VN", "InShot", "KineMaster", "YouTube Create", "Filmora", "Alight Motion")
        for (name in candidates) {
            val res = openApp(name)
            if (!res.startsWith("error:")) return res
        }
        return "error: no video editor app found (install CapCut, VN, or InShot)"
    }

    private fun generateInChatGpt(rawPrompt: String): String {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty()) return "error: prompt missing"
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, prompt)
            setPackage("com.openai.chatgpt")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(shareIntent)
            "opened ChatGPT with your prompt"
        }.getOrElse {
            openWebsite("https://chatgpt.com/?q=${URLEncoder.encode(prompt, "UTF-8")}")
        }
    }

    private fun takeScreenshot(): String {
        return if (LyraAccessibilityService.captureScreenshot()) {
            "screenshot captured"
        } else {
            "error: enable Lyra in Settings -> Accessibility to take screenshots"
        }
