package com.lyra.assistant.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

class LyraToolExecutor(private val context: Context) : ToolExecutor {
    private val appContext = context.applicationContext

    override suspend fun execute(name: String, args: JSONObject): String = when (name) {
        "open_app" -> openApp(args.optString("app_name"))
        "open_website" -> openWebsite(args.optString("url"))
        "web_search" -> webSearch(args.optString("query"))
        "search_youtube" -> searchYouTube(args.optString("query"))
        "send_email" -> sendEmail(args.optString("to"), args.optString("subject"), args.optString("body"))
        "create_meeting" -> createMeeting(args.optString("title"), args.optString("description"), args.optString("location"), args.optInt("start_minutes_from_now", 60))
        "make_call" -> makeCall(args.optString("phone"))
        "send_sms" -> sendSms(args.optString("phone"), args.optString("message"))
        "read_recent_sms" -> readRecentSms(args.optInt("count", 5))
        "send_whatsapp" -> sendWhatsApp(args.optString("phone"), args.optString("message"))
        "open_video_editor" -> openVideoEditor(args.optString("editor_name"))
        "take_screenshot" -> takeScreenshot()
        else -> "error: unknown tool '$name'"
    }

    private fun openApp(rawQuery: String): String {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return "error: app name missing"
        val pm = appContext.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)
            .mapNotNull { i ->
                val pkg = i.activityInfo?.packageName ?: return@mapNotNull null
                val label = i.loadLabel(pm)?.toString()?.trim().orEmpty()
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
        return runCatching { appContext.startActivity(launch); "opened ${match.first}" }
            .getOrElse { "error: failed to open ${match.first}: ${it.message}" }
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
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.google.android.youtube").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { appContext.startActivity(intent); "searching YouTube for $q" }
            .getOrElse { openWebsite(url) }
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

    private fun makeCall(rawPhone: String): String {
        val phone = rawPhone.trim()
        if (phone.isEmpty()) return "error: phone number missing"
        val ok = ContextCompat.checkSelfPermission(appContext, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val act = if (ok) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return runCatching {
            appContext.startActivity(Intent(act, Uri.parse("tel:${Uri.encode(phone)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            if (ok) "calling $phone" else "opened dialer for $phone (grant Call permission for direct calls)"
        }.getOrElse { "error: could not place call: ${it.message}" }
    }

    private fun sendSms(rawPhone: String, rawMessage: String): String {
        val phone = rawPhone.trim(); val msg = rawMessage.trim()
        if (phone.isEmpty() || msg.isEmpty()) return "error: phone number or message missing"
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED)
            return "error: SEND_SMS permission not granted"
        return runCatching {
            val sm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) appContext.getSystemService(SmsManager::class.java)
            else @Suppress("DEPRECATION") SmsManager.getDefault()
            val parts = sm.divideMessage(msg)
            if (parts.size > 1) sm.sendMultipartTextMessage(phone, null, parts, null, null)
            else sm.sendTextMessage(phone, null, msg, null, null)
            "sms sent to $phone"
        }.getOrElse { "error: could not send sms: ${it.message}" }
    }

    private fun readRecentSms(rawCount: Int): String {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED)
            return "error: READ_SMS permission not granted"
        val limit = rawCount.coerceIn(1, 25)
        val rows = mutableListOf<String>()
        return runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                null, null, "${Telephony.Sms.DATE} DESC"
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

    private fun sendWhatsApp(rawPhone: String, rawMessage: String): String {
        val digits = rawPhone.replace(Regex("[^0-9]"), "")
        val msg = rawMessage.trim()
        if (digits.isEmpty() || msg.isEmpty()) return "error: phone number or message missing"
        val url = "https://wa.me/$digits?text=${URLEncoder.encode(msg, "UTF-8")}"
        return runCatching {
            appContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.whatsapp").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "opened WhatsApp chat for $digits"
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

    private fun takeScreenshot(): String {
        return if (LyraAccessibilityService.captureScreenshot()) {
            "screenshot captured"
        } else {
            "error: enable Lyra in Settings -> Accessibility to take screenshots"
        }
    }
}
