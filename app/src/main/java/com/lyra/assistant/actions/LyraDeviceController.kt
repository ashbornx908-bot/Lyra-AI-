package com.lyra.assistant.actions

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight local-first device controller (zero extra dependencies, 4GB RAM friendly).
 * Handles quick, safe Android actions directly offline before calling Gemini/LLM.
 */
object LyraDeviceController {

    private const val TAG = "LyraDeviceController"

    const val OFFLINE_FALLBACK_MESSAGE =
        "Abhi internet nahi hai, par main torch, alarm, battery ya app open kar sakti hoon."

    @Volatile
    private var torchOn: Boolean = false

    /**
     * Checks active internet connectivity via ConnectivityManager (requires ACCESS_NETWORK_STATE).
     * Fails open (returns true) on SecurityException or unexpected errors so API calls are never
     * falsely blocked as "no internet".
     */
    fun isOnline(context: Context): Boolean {
        return try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (se: SecurityException) {
            Log.w(TAG, "ACCESS_NETWORK_STATE missing/denied; assuming online", se)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Network check failed; assuming online", e)
            true
        }
    }

    /** Returns true only when the failure is a real DNS/connect/no-route outage (not HTTP/timeout/API errors). */
    fun isNoInternetError(throwable: Throwable): Boolean {
        var cur: Throwable? = throwable
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is UnknownHostException || cur is ConnectException || cur is NoRouteToHostException) {
                return true
            }
            cur = cur.cause
            depth += 1
        }
        return false
    }

    /**
     * Returns [OFFLINE_FALLBACK_MESSAGE] only when the device is truly offline or hit a DNS/connect error;
     * otherwise returns a concise real API/error reason so online failures are never disguised as offline.
     */
    fun formatApiError(context: Context, throwable: Throwable): String {
        if (!isOnline(context) || isNoInternetError(throwable)) {
            return OFFLINE_FALLBACK_MESSAGE
        }
        val raw = throwable.message?.trim().orEmpty()
        return if (raw.isNotEmpty()) {
            "API error: ${raw.take(140)}"
        } else {
            "API error: ${throwable.javaClass.simpleName}"
        }
    }

    private val APP_PACKAGE_ALIASES = mapOf(
        "youtube" to listOf("com.google.android.youtube"),
        "yt" to listOf("com.google.android.youtube"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "wa" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "instagram" to listOf("com.instagram.android"),
        "insta" to listOf("com.instagram.android"),
        "spotify" to listOf("com.spotify.music"),
        "chrome" to listOf("com.android.chrome"),
        "browser" to listOf("com.android.chrome"),
        "gmail" to listOf("com.google.android.gm"),
        "maps" to listOf("com.google.android.apps.maps"),
        "google maps" to listOf("com.google.android.apps.maps"),
        "telegram" to listOf("org.telegram.messenger"),
        "capcut" to listOf("com.lemon.lvoverseas"),
        "vn" to listOf("com.frontrow.vlog"),
        "inshot" to listOf("com.camerasideas.instashot"),
        "calculator" to listOf("com.google.android.calculator", "com.android.calculator2"),
        "clock" to listOf("com.google.android.deskclock", "com.android.deskclock"),
        "alarm" to listOf("com.google.android.deskclock", "com.android.deskclock"),
        "photos" to listOf("com.google.android.apps.photos"),
        "gallery" to listOf("com.google.android.apps.photos"),
        "play store" to listOf("com.android.vending"),
        "playstore" to listOf("com.android.vending"),
        "chatgpt" to listOf("com.openai.chatgpt"),
        "notes" to listOf("com.google.android.keep"),
        "keep" to listOf("com.google.android.keep")
    )

    private val NON_APP_WORDS = listOf(
        "script", "video", "song", "music", "error", "bug", "code", "coding",
        "draft", "message", "msg", "settings", "wifi", "wi-fi", "bluetooth",
        "screenshot", "notification", "recent", "quick settings", "accessibility",
        "alarm", "timer", "torch", "flashlight", "volume", "screen", "clipboard"
    )

    /**
     * Tries to execute a safe local Android action or offline query.
     * Returns a short Hinglish confirmation string if handled, or null to continue routing.
     */
    fun tryExecute(context: Context, rawText: String): String? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase(Locale.ROOT)

        // 0. Clipboard Helper (#37)
        if (lower.contains("clipboard") || lower.contains("copied text") || lower.contains("copy text dekho")) {
            return LyraUtilityHooks.readClipboardPreview(context)
        }

        // 1. Offline Time & Date (#16 / #18)
        handleTimeOrDate(lower)?.let { return it }

        // 2. Offline Battery, CPU & RAM status (#5)
        handleSystemStatus(context, lower)?.let { return it }

        // 3. Torch / Flashlight (#46)
        if (isTorchCommand(lower)) {
            return toggleTorch(context, lower)
        }

        // 4. Silent / Vibrate / Ring mode toggle (#46)
        handleRingerMode(context, lower)?.let { return it }

        // 5. Volume Control
        handleVolume(context, lower)?.let { return it }

        // 6. Alarm
        if (lower.contains("alarm") && !lower.contains("open alarm") && !lower.contains("alarm kholo")) {
            handleAlarm(context, lower)?.let { return it }
        }

        // 7. Timer
        if (lower.contains("timer")) {
            handleTimer(context, lower)?.let { return it }
        }

        // 8. WhatsApp Draft (never auto-sends — opens pre-filled chat/draft safely)
        if (lower.contains("whatsapp") && (
                lower.contains("draft") || lower.contains("message") ||
                    lower.contains("msg") || lower.contains("bhej") ||
                    lower.contains("likho") || lower.contains("send")
                )
        ) {
            return openWhatsAppDraft(context, text)
        }

        // 9. Open Apps (only pure app-open commands; play/search stays in PhoneActions/AI)
        extractAppQuery(text, lower)?.let { query ->
            if (NON_APP_WORDS.none { query.lowercase(Locale.ROOT).contains(it) }) {
                openApp(context, query)?.let { return it }
            }
        }

        return null
    }

    private fun handleTimeOrDate(lower: String): String? {
        val asksTime = lower.contains("time kya") || lower.contains("what time") ||
            lower.contains("time batao") || lower.contains("kitne baje") ||
            lower == "time" || lower.contains("current time")
        val asksDate = lower.contains("date kya") || lower.contains("aaj ki date") ||
            lower.contains("aaj date") || lower.contains("what date") ||
            lower.contains("today's date") || lower.contains("today date") ||
            lower == "date" || lower.contains("din kaunsa") || lower.contains("aaj kaunsa din")
        return when {
            asksTime && asksDate -> {
                val now = Date()
                val t = SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(now)
                val d = SimpleDateFormat("EEE, dd MMM yyyy", Locale.ENGLISH).format(now)
                "Abhi $t hain, aur aaj $d hai."
            }
            asksTime -> {
                val t = SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(Date())
                "Abhi $t hue hain."
            }
            asksDate -> {
                val d = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.ENGLISH).format(Date())
                "Aaj $d hai."
            }
            else -> null
        }
    }

    private fun handleSystemStatus(context: Context, lower: String): String? {
        val asksBattery = lower.contains("battery") || lower.contains("charge kitna")
        val asksRam = Regex("""\bram\b""").containsMatchIn(lower) || lower.contains("memory free")
        val asksCpu = Regex("""\bcpu\b""").containsMatchIn(lower) || lower.contains("processor")
        if (!asksBattery && !asksRam && !asksCpu) return null

        val parts = mutableListOf<String>()
        if (asksBattery || (!asksRam && !asksCpu)) {
            val batIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
            parts.add(
                if (pct >= 0) "Battery $pct%${if (charging) " (charging)" else ""} hai"
                else "Battery read nahi ho paayi"
            )
        }
        if (asksRam) {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                val freeMb = mi.availMem / (1024L * 1024L)
                val totalMb = mi.totalMem / (1024L * 1024L)
                parts.add("RAM $freeMb MB free / $totalMb MB total")
            }
        }
        if (asksCpu) {
            val cores = Runtime.getRuntime().availableProcessors()
            parts.add("CPU $cores cores active")
        }
        return parts.joinToString(", ") + "."
    }

    private fun handleRingerMode(context: Context, lower: String): String? {
        val target = when {
            lower.contains("vibrate mode") || lower == "vibrate" || lower.contains("vibrate pe") ->
                AudioManager.RINGER_MODE_VIBRATE to "Vibrate mode ON kar diya!"
            lower.contains("ring mode") || lower.contains("normal mode") || lower.contains("sound on") ||
                lower.contains("ringer on") || lower.contains("silent off") ->
                AudioManager.RINGER_MODE_NORMAL to "Normal ring mode ON kar diya!"
            lower.contains("silent mode") || lower == "silent" || lower.contains("silent kar") ->
                AudioManager.RINGER_MODE_SILENT to "Silent mode ON kar diya!"
            else -> return null
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "Ringer control available nahi hai."
        return runCatching {
            am.ringerMode = target.first
            target.second
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            "Silent/DND access ke liye Sound settings khol di hain."
        }
    }

    private fun isTorchCommand(lower: String): Boolean {
        if (lower.contains("torch") || lower.contains("flashlight")) return true
        return Regex("""\bflash\s+(on|off|chalu|band|jala)\b""").containsMatchIn(lower)
    }

    fun toggleTorch(context: Context, lower: String): String {
        val turnOff = lower.contains("off") || lower.contains("band") || lower.contains("close")
        val turnOn = lower.contains("on") || lower.contains("chalu") || lower.contains("jala")
        val target = when {
            turnOff -> false
            turnOn -> true
            else -> !torchOn
        }
        return runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Is phone mein flash available nahi hai."
            cm.setTorchMode(camId, target)
            torchOn = target
            if (target) "Torch on kar diya!" else "Torch off kar diya!"
        }.getOrElse { "Torch toggle nahi ho paaya: ${it.message}" }
    }

    private fun handleVolume(context: Context, lower: String): String? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val mentionsAudio = lower.contains("volume") || lower.contains("awaz") || lower.contains("sound") ||
            lower == "mute" || lower == "unmute" || lower == "mute karo" || lower == "unmute karo" ||
            lower == "louder" || lower == "quieter"
        if (!mentionsAudio) return null

        return runCatching {
            when {
                lower.contains("unmute") -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    } else {
                        @Suppress("DEPRECATION")
                        am.setStreamMute(AudioManager.STREAM_MUSIC, false)
                    }
                    "Volume unmute kar diya!"
                }
                lower.contains("mute") || lower.contains("awaz band") -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    } else {
                        @Suppress("DEPRECATION")
                        am.setStreamMute(AudioManager.STREAM_MUSIC, true)
                    }
                    "Phone mute kar diya!"
                }
                lower.contains("full") || lower.contains("max") || lower.contains("100") -> {
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
                    "Volume full kar diya!"
                }
                lower.contains("badhao") || lower.contains("badha") || lower.contains("up") ||
                    lower.contains("increase") || lower.contains("tez") || lower.contains("louder") ||
                    lower.contains("zyada") || lower.contains("jyada") -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    "Volume badha diya!"
                }
                lower.contains("kam") || lower.contains("down") || lower.contains("decrease") ||
                    lower.contains("low") || lower.contains("dheere") || lower.contains("quieter") -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    "Volume kam kar diya!"
                }
                else -> null
            }
        }.getOrElse { "Volume control nahi ho paaya." }
    }

    private fun handleAlarm(context: Context, lower: String): String? {
        val timeMatch = Regex("""\b(\d{1,2})(?:\s*[:.]\s*(\d{2}))?\s*(am|pm|a\.m\.|p\.m\.|baje)?\b""").find(lower)
            ?: return null
        var hour = timeMatch.groupValues[1].toIntOrNull() ?: return null
        val minute = timeMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
        val suffix = timeMatch.groupValues[3]
        if (hour !in 0..23) return null

        val isPm = suffix.startsWith("p") || lower.contains("shaam") || lower.contains("sham") ||
            lower.contains("raat") || lower.contains("dopahar") || lower.contains("afternoon") || lower.contains("evening")
        val isAm = suffix.startsWith("a") || lower.contains("subah") || lower.contains("morning")

        if (isPm && hour in 1..11) hour += 12
        if (isAm && hour == 12) hour = 0

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, "Lyra Alarm")
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val display = String.format(Locale.ENGLISH, "%d:%02d", hour, minute)
        return runCatching {
            context.startActivity(intent)
            "$display ka alarm set kar rahi hoon!"
        }.getOrElse { "Alarm app open nahi ho paaya." }
    }

    private fun handleTimer(context: Context, lower: String): String? {
        val match = Regex("""\b(\d+)\s*(seconds?|secs?|s|minutes?|mins?|m|hours?|hrs?|hr|ghante|ghanta|h)\b""").find(lower)
            ?: return null
        val value = match.groupValues[1].toIntOrNull() ?: return null
        if (value <= 0) return null
        val unit = match.groupValues[2]
        val (seconds, unitLabel) = when {
            unit.startsWith("h") || unit.startsWith("ghant") -> value * 3600 to (if (value == 1) "ghante" else "ghante")
            unit.startsWith("s") -> value to "second"
            else -> value * 60 to "minute"
        }
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, "Lyra Timer")
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            "$value $unitLabel ka timer laga rahi hoon!"
        }.getOrElse { "Timer set nahi ho paaya." }
    }

    private fun openWhatsAppDraft(context: Context, rawText: String): String {
        val draft = rawText
            .replace(Regex("""(?i)\b(whatsapp|wa|pe|par|on|mein|message|msg|draft|karo|bhejo|bhej|do|likho|send|to|ko|a|ek)\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim(':', '-', ',', '"', '\'')

        val pm = context.packageManager
        val waPkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { pkg ->
            pm.getLaunchIntentForPackage(pkg) != null
        }

        if (draft.isNotEmpty()) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, draft)
                if (waPkg != null) setPackage(waPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(sendIntent) }.isSuccess) {
                return "WhatsApp mein message draft kar diya!"
            }
            val viewIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://api.whatsapp.com/send?text=" + Uri.encode(draft))
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(viewIntent) }.isSuccess) {
                return "WhatsApp draft khol diya!"
            }
        }

        if (waPkg != null) {
            val launch = pm.getLaunchIntentForPackage(waPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launch != null && runCatching { context.startActivity(launch) }.isSuccess) {
                return "WhatsApp khol rahi hoon — message type kar sakte ho!"
            }
        }
        return "WhatsApp installed nahi mila."
    }

    private fun extractAppQuery(text: String, lower: String): String? {
        // Skip YouTube play/search commands so PhoneActions handles them cleanly
        if (lower.contains("youtube") && (
                lower.contains("play") || lower.contains("chalao") || lower.contains("bajao") ||
                    lower.contains("search") || lower.contains("dikhao") || lower.contains("lagao")
                )
        ) return null

        val query = when {
            lower.startsWith("open ") -> text.substring(5)
            lower.startsWith("launch ") -> text.substring(7)
            lower.startsWith("start ") -> text.substring(6)
            lower.endsWith(" khol do") -> text.substring(0, text.length - 8)
            lower.endsWith(" khol dena") -> text.substring(0, text.length - 10)
            lower.endsWith(" kholo") -> text.substring(0, text.length - 6)
            lower.endsWith(" open karo") -> text.substring(0, text.length - 10)
            lower.endsWith(" chalu karo") -> text.substring(0, text.length - 11)
            else -> return null
        }.trim().trimEnd('.', '!', '?')

        return query.takeIf { it.length in 2..32 && it.split(Regex("\\s+")).size <= 3 }
    }

    private fun openApp(context: Context, query: String): String? {
        val pm = context.packageManager
        val q = query.lowercase(Locale.ROOT).trim()

        // Special Camera intent fallback works across all Android OEMs
        if (q == "camera" || q == "cam") {
            val camIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(camIntent) }.isSuccess) {
                return "Camera khol rahi hoon!"
            }
        }

        // Fast alias lookup via getLaunchIntentForPackage
        APP_PACKAGE_ALIASES[q]?.forEach { pkg ->
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { context.startActivity(launch) }.isSuccess) {
                    val label = runCatching {
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    }.getOrDefault(query)
                    return "$label khol rahi hoon!"
                }
            }
        }

        // Fallback: scan installed launcher apps by display label
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = runCatching { pm.queryIntentActivities(mainIntent, 0) }.getOrDefault(emptyList())
        var bestPkg: String? = null
        var bestLabel: String? = null
        for (info in apps) {
            val label = info.loadLabel(pm).toString()
            val labelLower = label.lowercase(Locale.ROOT)
            val pkg = info.activityInfo.packageName
            if (labelLower == q) {
                bestPkg = pkg
                bestLabel = label
                break
            }
            if (labelLower.contains(q) && bestPkg == null) {
                bestPkg = pkg
                bestLabel = label
            }
        }
        if (bestPkg != null) {
            val launch = pm.getLaunchIntentForPackage(bestPkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { context.startActivity(launch) }.isSuccess) {
                    return "$bestLabel khol rahi hoon!"
                }
            }
        }
        return null
    }
}
