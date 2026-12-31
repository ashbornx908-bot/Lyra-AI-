package com.lyra.assistant.automation

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Telephony
import android.telephony.SmsManager
import android.view.KeyEvent
import android.net.Uri
import com.lyra.assistant.actions.LyraAccessibilityService
import com.lyra.assistant.ai.GeminiClient
import com.lyra.assistant.ai.PromptExpander
import com.lyra.assistant.ai.ToolExecutor
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.IOException

class LyraToolExecutor(
    private val context: Context,
    private val apiKey: () -> String?
) : ToolExecutor {


    override suspend fun execute(name: String, args: JSONObject): String {
        return when (name) {
            "open_app" -> openApp(args.optString("app_name"))
            "send_whatsapp" -> WhatsAppSender.send(
                context,
                args.optString("phoneOrName").ifBlank { args.optString("contact") },
                args.optString("message")
            )
            "take_screenshot" -> ScreenshotTool.capture(context)
            "generate_in_chatgpt" -> generateInChatGpt(
                args.optString("prompt").ifBlank { args.optString("topic") }
            )
            "open_website" -> openWebsite(args.optString("url"))
            "web_search" -> webSearch(args.optString("query"))
            "search_youtube", "play_youtube" -> playYouTube(args.optString("query"))
            "play_spotify" -> playSpotify(args.optString("query"))
            "playMusic", "play_music" -> com.lyra.assistant.music.BackgroundMusicService.play(context, args.optString("query"))
            "pauseMusic", "pause_music" -> com.lyra.assistant.music.BackgroundMusicService.pause(context)
            "resumeMusic", "resume_music" -> com.lyra.assistant.music.BackgroundMusicService.resume(context)
            "stopMusic", "stop_music" -> com.lyra.assistant.music.BackgroundMusicService.stop(context)
            "send_email" -> sendEmail(args.optString("to"), args.optString("subject"), args.optString("body"))
            "create_meeting" -> createMeeting(
                args.optString("title"),
                args.optString("description"),
                args.optString("location"),
                args.optInt("start_minutes_from_now", 60)
            )
            "open_video_editor" -> openVideoEditor(args.optString("editor_name"))
            "make_call" -> makeCall(args.optString("phoneOrName").ifBlank { args.optString("phone") })
            "send_sms" -> sendSms(
                args.optString("phoneOrName").ifBlank { args.optString("phone") },
                args.optString("message")
            )
            "read_recent_sms" -> readRecentSms(args.optInt("count", 5))
            "read_screen" -> LyraAccessibilityService.instance?.readVisibleScreen() ?: "error: Accessibility Service is not active"
            "click_text" -> LyraAccessibilityService.instance?.clickByTextResult(args.optString("text")) ?: "error: Accessibility Service is not active"
            "type_text" -> LyraAccessibilityService.instance?.typeIntoFocused(args.optString("text")) ?: "error: Accessibility Service is not active"
            "scroll_screen" -> LyraAccessibilityService.instance?.scrollScreen(args.optString("direction", "down")) ?: "error: Accessibility Service is not active"
            "tap_screen" -> {
                val x = args.optDouble("x_percent", 50.0).toFloat()
                val y = args.optDouble("y_percent", 50.0).toFloat()
                if (LyraAccessibilityService.instance?.tapPercent(x, y) == true) "ok: tapped at ($x%, $y%)"
                else "error: Accessibility Service is not active or gesture failed"
            }
            "swipe_screen" -> {
                val dir = args.optString("direction", "up")
                if (LyraAccessibilityService.instance?.swipe(dir) == true) "ok: swiped $dir"
                else "error: Accessibility Service is not active or gesture failed"
            }
            "media_control" -> controlMedia(args.optString("action", "play_pause"))
            "press_back" -> if (LyraAccessibilityService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) == true) "ok: pressed back" else "error: failed"
            "press_home" -> if (LyraAccessibilityService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) == true) "ok: pressed home" else "error: failed"
            "answer_call" -> com.lyra.assistant.calls.CallManager.answerCall(context)
            "end_call" -> com.lyra.assistant.calls.CallManager.endCall(context)
            else -> "error: unknown tool $name"
        }
    }

    private suspend fun generateInChatGpt(topic: String): String {
        if (topic.isBlank()) return "error: topic is missing"
        val key = apiKey() ?: return "error: Gemini API key is missing"
        val prompt = try {
            PromptExpander(GeminiClient(key)).expand(topic)
        } catch (e: Exception) {
            return "error: could not write the image prompt (${e.message})"
        }

        val startMs = System.currentTimeMillis()
        val result = ChatGptSender.generate(context, prompt)
        if (!result.startsWith("ok")) {
            return "$result. Prompt used: ${prompt.take(120)}"
        }
        val saved = try {
            ImageFinder.saveLatestDownload(context, startMs)
        } catch (e: IOException) {
            "error: image save failed (${e.message})"
        }
        return "$result. $saved. Prompt used: ${prompt.take(120)}"
    }

    private fun openApp(appName: String): String {
        val q = appName.lowercase().trim()
        if (q.isEmpty()) return "error: app name is missing"
        val knownPkg = APP_PACKAGES.entries.firstOrNull { q.contains(it.key) }?.value
        if (knownPkg != null) {
            val intent = context.packageManager.getLaunchIntentForPackage(knownPkg)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return "ok: opened $appName"
            }
        }
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val match = apps.firstOrNull { it.loadLabel(pm).toString().equals(q, ignoreCase = true) }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().contains(q, ignoreCase = true) }
            ?: apps.firstOrNull { it.activityInfo.packageName.contains(q, ignoreCase = true) }
            ?: return "error: app '$appName' is not installed"
        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return "error: could not launch '$appName'"
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return "ok: opened ${match.loadLabel(pm)}"
    }

    private fun webSearch(query: String): String {
        if (query.isBlank()) return "error: search query is missing"
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            "ok: searched Google for '$query'"
        } catch (e: Exception) {
            "error searching web: ${e.message}"
        }
    }

    private suspend fun playYouTube(query: String): String {
        val q = query.trim().ifEmpty { "trending music" }
        val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, q)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", q)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = when {
            runCatching { context.startActivity(playIntent) }.isSuccess -> "app"
            runCatching { context.startActivity(searchIntent) }.isSuccess -> "search"
            runCatching { context.startActivity(webIntent) }.isSuccess -> "web"
            else -> return "error: could not open YouTube"
        }
        if (launched != "web" && LyraAccessibilityService.instance != null) {
            val clicked = awaitUniversalAutoPlay(LyraAccessibilityService.PKG_YOUTUBE, q)
            return if (clicked) {
                "ok: clicked first result and started playing '$q' on YouTube"
            } else {
                "failed: ${LyraAccessibilityService.HONEST_TAP_FAILED_MESSAGE}"
            }
        }
        return when (launched) {
            "app", "search" -> "ok: opened YouTube search for '$q' (enable Accessibility Service for auto-play tap; do NOT claim it already started playing)"
            else -> "ok: opened YouTube in browser for '$q'"
        }
    }

    private suspend fun playSpotify(query: String): String {
        val q = query.trim().ifEmpty { "top hits" }
        val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            setPackage(LyraAccessibilityService.PKG_SPOTIFY)
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, q)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val uriIntent = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(q)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/search/" + Uri.encode(q)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = when {
            runCatching { context.startActivity(playIntent) }.isSuccess -> "app"
            runCatching { context.startActivity(uriIntent) }.isSuccess -> "search"
            runCatching { context.startActivity(webIntent) }.isSuccess -> "web"
            else -> return "error: could not open Spotify"
        }
        if (launched != "web" && LyraAccessibilityService.instance != null) {
            val clicked = awaitUniversalAutoPlay(LyraAccessibilityService.PKG_SPOTIFY, q)
            return if (clicked) {
                "ok: clicked first song result and started playing '$q' on Spotify"
            } else {
                "failed: ${LyraAccessibilityService.HONEST_TAP_FAILED_MESSAGE}"
            }
        }
        return when (launched) {
            "app", "search" -> "ok: opened Spotify search for '$q' (enable Accessibility Service for auto-play tap; do NOT claim it already started playing)"
            else -> "ok: opened Spotify in browser for '$q'"
        }
    }

    private suspend fun awaitUniversalAutoPlay(targetPackage: String, query: String): Boolean {
        val result = kotlinx.coroutines.CompletableDeferred<Boolean>()
        LyraAccessibilityService.armAutoPlay(
            targetPackage = targetPackage,
            query = query,
            timeoutMs = LyraAccessibilityService.AUTO_PLAY_TIMEOUT_MS,
            onResult = { clicked, _ -> result.complete(clicked) }
        )
        return kotlinx.coroutines.withTimeoutOrNull(LyraAccessibilityService.AUTO_PLAY_TIMEOUT_MS + 1_500L) {
            result.await()
        } ?: run {
            LyraAccessibilityService.clearAutoPlay()
            false
        }
    }

    private fun controlMedia(action: String): String {
        val keyCode = when (action.lowercase().trim()) {
            "play", "pause", "play_pause", "resume" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "prev", "previous", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return "error: unknown media action '$action'"
        }
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            "ok: media action '$action' sent"
        } catch (e: Exception) {
            "error controlling media: ${e.message}"
        }
    }

    private fun openVideoEditor(editorName: String): String {
        if (editorName.isNotBlank()) return openApp(editorName)
        for (candidate in listOf("capcut", "vn", "inshot", "kinemaster", "youtube create", "alight motion")) {
            val res = openApp(candidate)
            if (res.startsWith("ok:")) return res
        }
        return "error: no supported video editor found"
    }

    private companion object {
        val COSTED_TOOLS = setOf("open_app", "send_whatsapp", "take_screenshot", "generate_in_chatgpt")

        val APP_PACKAGES = linkedMapOf(
            "whatsapp" to "com.whatsapp",
            "chatgpt" to "com.openai.chatgpt",
            "youtube" to "com.google.android.youtube",
            "spotify" to "com.spotify.music",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "settings" to "com.android.settings"
        )
    }

    private fun openWebsite(rawUrl: String): String {
        if (rawUrl.isBlank()) return "error: url is missing"
        val url = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "opened website $url"
        } catch (e: Exception) {
            "error opening website: ${e.message}"
        }
    }

    private fun sendEmail(to: String, subject: String, body: String): String {
        if (to.isBlank()) return "error: recipient email is missing"
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(to.trim())}")).apply {
                if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
                if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "ok: opened email draft for $to"
        } catch (e: Exception) {
            "error opening email app: ${e.message}"
        }
    }

    private fun createMeeting(title: String, description: String, location: String, startMinutesFromNow: Int): String {
        if (title.isBlank()) return "error: meeting title is missing"
        return try {
            val startMs = System.currentTimeMillis() + startMinutesFromNow.coerceAtLeast(1) * 60_000L
            val endMs = startMs + 30 * 60_000L
            val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
                putExtra(CalendarContract.Events.TITLE, title)
                if (description.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, description)
                if (location.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, location)
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "ok: opened calendar to schedule '$title'"
        } catch (e: Exception) {
            "error opening calendar: ${e.message}"
        }
    }

    private fun resolvePhoneNumber(phoneOrName: String): String? {
        val trimmed = phoneOrName.trim()
        if (trimmed.isEmpty()) return null
        if (Regex("^[+0-9][0-9\\s\\-()]{2,}$").matches(trimmed)) {
            return trimmed.replace(Regex("[\\s\\-()]"), "")
        }
        return try {
            val cursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$trimmed%"),
                null
            ) ?: return null
            cursor.use {
                if (it.moveToFirst()) it.getString(0)?.replace(Regex("[\\s\\-()]"), "") else null
            }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun makeCall(phoneOrName: String): String {
        if (phoneOrName.isBlank()) return "error: phone number or contact name is missing"
        val number = resolvePhoneNumber(phoneOrName)
            ?: return "error: could not find phone number for '$phoneOrName' (check Contacts permission)"
        return try {
            val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "calling $phoneOrName"
        } catch (e: SecurityException) {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(dialIntent)
            "opened dialer for $phoneOrName (grant Phone permission for direct calling)"
        } catch (e: Exception) {
            "error making call: ${e.message}"
        }
    }

    private fun sendSms(phoneOrName: String, message: String): String {
        if (phoneOrName.isBlank() || message.isBlank()) return "error: phone/contact or message is missing"
        val number = resolvePhoneNumber(phoneOrName)
            ?: return "error: could not find phone number for '$phoneOrName' (check Contacts permission)"
        return try {
            val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            } ?: return "error: SMS service unavailable"
            smsManager.sendTextMessage(number, null, message, null, null)
            "sms sent to $phoneOrName"
        } catch (e: SecurityException) {
            "error: grant SMS permission to Lyra in Settings"
        } catch (e: Exception) {
            "error sending sms: ${e.message}"
        }
    }

    private fun readRecentSms(count: Int): String {
        return try {
            val limit = count.coerceIn(1, 10)
            val cursor = context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            ) ?: return "no sms found"
            val result = StringBuilder()
            cursor.use {
                var i = 0
                while (it.moveToNext() && i < limit) {
                    val sender = it.getString(0) ?: "unknown"
                    val body = it.getString(1) ?: ""
                    val lowerBody = body.lowercase()
                    val sensitive = lowerBody.contains("otp") || lowerBody.contains("one-time") ||
                        lowerBody.contains("verification code") || lowerBody.contains("passcode") ||
                        lowerBody.contains("password") || lowerBody.contains("cvv") ||
                        Regex("\\bm?pin\\b").containsMatchIn(lowerBody)
                    val safeBody = if (sensitive) "[redacted OTP/sensitive SMS]" else body
                    result.append("$sender: $safeBody\n")
                    i++
                }
            }
            if (result.isEmpty()) "no recent sms" else result.toString().trim()
        } catch (e: SecurityException) {
            "error: grant SMS permission to Lyra in Settings"
        } catch (e: Exception) {
            "error reading sms: ${e.message}"
        }
    }
}
