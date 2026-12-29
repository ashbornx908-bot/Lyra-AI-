package com.lyra.assistant.actions

import android.app.SearchManager
import android.content.Context
import android.media.AudioManager
import android.provider.MediaStore
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent
import android.accessibilityservice.AccessibilityService
import android.os.Build

object PhoneActions {

    /**
     * Tries to execute a phone action for the given user command.
     * Returns a Hinglish confirmation message if handled, or null to let Gemini reply normally.
     */
    fun tryExecute(context: Context, rawText: String): String? {
        val text = rawText.trim()
        val lower = text.lowercase()

        // --- Accessibility Global Actions (works across ANY app) ---
        val acc = LyraAccessibilityService.instance
        if (lower.contains("screenshot") || lower.contains("screen shot")) {
            if (acc != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                return "Screenshot le liya!"
            }
            return "Screenshot lene ke liye pehle Settings > Accessibility mein Lyra enable karo."
        }
        if (lower == "go back" || lower == "back" || lower.contains("wapas jao") || lower.contains("peeche jao")) {
            if (acc != null) {
                acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                return "Back kar diya."
            }
            return "Back karne ke liye Accessibility mein Lyra enable karo."
        }
        if (lower == "go home" || lower == "home" || lower.contains("home screen")) {
            if (acc != null) {
                acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                return "Home screen par aa gaye."
            }
            return "Home screen ke liye Accessibility mein Lyra enable karo."
        }
        if (lower.contains("recent apps") || lower == "recents") {
            if (acc != null) {
                acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
                return "Recent apps khol diye."
            }
            return "Recent apps ke liye Accessibility mein Lyra enable karo."
        }
        if (lower.contains("notification") && (lower.contains("open") || lower.contains("show") || lower.contains("kholo"))) {
            if (acc != null) {
                acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                return "Notifications khol diye."
            }
            return "Notifications ke liye Accessibility mein Lyra enable karo."
        }
        if (lower.contains("quick settings") || lower.contains("control center")) {
            if (acc != null) {
                acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
                return "Quick settings khol diya."
            }
            return "Quick settings ke liye Accessibility mein Lyra enable karo."
        }

        // --- System Settings Panels ---
        if (lower.contains("wifi") || lower.contains("wi-fi")) {
            return openIntent(context, Intent(Settings.ACTION_WIFI_SETTINGS), "Wi-Fi settings khol diya.")
        }
        if (lower.contains("bluetooth")) {
            return openIntent(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "Bluetooth settings khol diya.")
        }
        if (lower == "open settings" || lower == "settings" || lower.contains("settings kholo")) {
            return openIntent(context, Intent(Settings.ACTION_SETTINGS), "Settings khol diya.")
        }
        if (lower.contains("accessibility")) {
            return openIntent(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "Accessibility settings khol diya. Wahan Lyra enable kar do.")
        }

        // --- Instant Media Playback Controls (BackgroundMusicService first, then YouTube/Spotify) ---
        if (lower == "pause" || lower == "pause music" || lower == "pause song" || lower == "pause video" ||
            lower == "gaana roko" || lower == "music pause"
        ) {
            if (com.lyra.assistant.music.BackgroundMusicService.isPlaying) {
                com.lyra.assistant.music.BackgroundMusicService.pause(context)
                return "Gaana pause kar diya Boss!"
            }
            return sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Media play/pause kar diya!")
        }
        if (lower == "resume" || lower == "resume music" || lower == "resume song" ||
            lower == "gaana chalu karo" || lower == "gaana resume"
        ) {
            if (com.lyra.assistant.music.BackgroundMusicService.hasTrack) {
                com.lyra.assistant.music.BackgroundMusicService.resume(context)
                return "Gaana phir se chala diya!"
            }
            return sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Media play/pause kar diya!")
        }
        if (lower == "stop music" || lower == "stop song" || lower == "gaana band" || lower == "gaana band karo" || lower == "music band karo") {
            if (com.lyra.assistant.music.BackgroundMusicService.hasTrack || com.lyra.assistant.music.BackgroundMusicService.isPlaying) {
                com.lyra.assistant.music.BackgroundMusicService.stop(context)
                return "Background gaana band kar diya!"
            }
            return sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_STOP, "Media stop kar diya!")
        }
        if (lower == "play" || lower == "video roko") {
            return sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Media play/pause kar diya!")
        }
        if (lower == "next song" || lower == "next video" || lower == "next" || lower.contains("agla gaana") || lower.contains("next track")) {
            return sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT, "Next track par skip kar diya!")
        }
        if (lower == "previous song" || lower == "previous video" || lower == "previous" || lower.contains("pichhla gaana") || lower.contains("pichla gaana")) {
            return sendMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous track chala diya!")
        }
        if (lower.startsWith("swipe ")) {
            val dir = lower.removePrefix("swipe ").trim()
            if (acc != null) {
                val ok = acc.swipe(dir)
                return if (ok) "Screen $dir swipe kar diya." else "Swipe nahi ho paaya."
            }
            ScreenAgent.ensureAccessibilityEnabled(context)
            return "Swipe karne ke liye Accessibility settings mein Lyra enable karo."
        }

        // --- Vague "play one / first video / koi play karo" directly on current screen ---
        val isVaguePlay = (
            lower.contains("inmein se") || lower.contains("inme se") ||
                lower.contains("koi video") || lower.contains("koi bhi video") ||
                lower.contains("koi song") || lower.contains("koi bhi song") ||
                lower.contains("ek video") || lower.contains("ek song") ||
                lower.contains("first video") || lower.contains("first song") ||
                lower.contains("play first") || lower.contains("play one") ||
                lower.contains("play any") || lower.contains("ek play") ||
                lower.contains("ye video") || lower.contains("yeh video") ||
                lower.contains("is video")
            ) && (
            lower.contains("play") || lower.contains("chalao") || lower.contains("chala") ||
                lower.contains("bajao") || lower.contains("lagao") || lower.contains("open")
            )
        if (isVaguePlay) {
            if (acc != null) {
                val activePkg = acc.rootInActiveWindow?.packageName?.toString()
                val ok = acc.playFirstMediaResult(activePkg)
                return if (ok) "Pehla video/song play kar diya!" else "Screen par koi playable video/song card nahi mila."
            }
            ScreenAgent.ensureAccessibilityEnabled(context)
            return "Video play karne ke liye Accessibility settings mein Lyra enable karo."
        }

        // --- Screen Reader (let Gemini summarize when Accessibility is ON) ---
        if (lower.contains("read screen") || lower.contains("screen padh") ||
            lower.contains("kya dikh raha") || lower.contains("screen par kya") || lower.contains("screen pe kya")
        ) {
            if (acc == null) {
                ScreenAgent.ensureAccessibilityEnabled(context)
                return "Screen read karne ke liye Accessibility settings khol diye — wahan Lyra enable karo, phir dobara bolo."
            }
            return null
        }

        // --- Explicit YouTube Play / Search (uses INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH + Accessibility fallback) ---
        if (com.lyra.assistant.ai.YouTubeAgentRouter.isDirectYouTubePlaybackRequest(text)) {
            val query = com.lyra.assistant.ai.YouTubeAgentRouter.extractYouTubePlayQuery(text)
            if (query.isNotEmpty()) {
                return com.lyra.assistant.ai.YouTubeAgentRouter.launchYouTubeDirectPlay(context, query)
            }
        }

        // --- Explicit Spotify Play ---
        if (lower.contains("spotify")) {
            val isRandom = lower.contains("random") || lower.contains("any song") || lower.contains("koi bhi")
            val query = if (isRandom) {
                "top hits"
            } else {
                text.replaceFirst(Regex("(?i).*?(play|bajao|chalao|sunao)\\s+"), "")
                    .replace(Regex("(?i)\\b(spotify|on|in|par|pe)\\b"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .ifEmpty { "top hits" }
            }
            val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage("com.spotify.music")
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                putExtra(SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                context.startActivity(intent)
                "Spotify par '$query' play kar rahi hoon!"
            } catch (e: Exception) {
                val searchIntent = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(query)))
                if (runCatching { context.startActivity(searchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) {
                    "Spotify par '$query' khol diya."
                } else {
                    openIntent(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/search/" + Uri.encode(query))),
                        "Spotify browser mein '$query' khol diya."
                    )
                }
            }
        }

        // --- Background Music Play (no Spotify or YouTube UI opened!) ---
        if ((lower.contains("gaana") || lower.contains("song") || lower.contains("music")) &&
            (lower.contains("play") || lower.contains("bajao") || lower.contains("chalao") || lower.contains("sunao") || lower.contains("lagao"))
        ) {
            val query = text.replace(Regex("(?i)\\b(play|bajao|chalao|sunao|lagao|gaana|song|music|in background|background mein|background pe|koi|ek)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (query.isNotEmpty()) {
                com.lyra.assistant.music.BackgroundMusicService.play(context, query)
                return "Background mein '$query' chala rahi hoon Boss!"
            }
        }
        if (lower.startsWith("search google for ") || lower.startsWith("google par search ") || lower.startsWith("search for ")) {
            val query = text.replaceFirst(Regex("(?i)(search google for|google par search|search for)\\s+"), "").trim()
            if (query.isNotEmpty()) {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
                return openIntent(context, i, "Google par '$query' search kar rahi hoon.")
            }
        }

        // --- Accessibility UI Click by Text (works in ANY app) ---
        if (lower.startsWith("click ") || lower.startsWith("tap ") || lower.startsWith("press ")) {
            val target = text.replaceFirst(Regex("(?i)(click|tap|press)\\s+"), "").trim()
            if (target.isNotEmpty()) {
                if (acc != null) {
                    val ok = acc.clickByText(target)
                    return if (ok) "'$target' par click kar diya." else "Screen par '$target' nahi mila."
                }
                // Service not enabled: open settings and tell the user exactly what to do
                ScreenAgent.ensureAccessibilityEnabled(context)
                return "Click karne ke liye Accessibility service chahiye. Maine Accessibility settings khol diye — wahan Lyra enable karo, phir dobara try karo."
            }
        }

        // --- Universal Dynamic App Launcher (scans ALL installed apps) ---
        val appQuery = when {
            lower.startsWith("open ") -> text.substring(5).trim()
            lower.startsWith("launch ") -> text.substring(7).trim()
            lower.startsWith("start ") -> text.substring(6).trim()
            lower.endsWith(" kholo") -> text.substring(0, text.length - 6).trim()
            lower.endsWith(" open karo") -> text.substring(0, text.length - 10).trim()
            else -> null
        }

        if (!appQuery.isNullOrBlank()) {
            val launched = launchAppByName(context, appQuery)
            if (launched != null) return "$launched khol diya!"
        }

        return null
    }

    private fun sendMediaKey(context: Context, keyCode: Int, successMsg: String): String {
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            successMsg
        } catch (e: Exception) {
            "Media control nahi chal paaya: ${e.message}"
        }
    }

    private fun openIntent(context: Context, intent: Intent, successMsg: String): String {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            successMsg
        } catch (e: Exception) {
            "Sorry, yeh action open nahi ho paaya: ${e.message}"
        }
    }

    internal fun launchAppByName(context: Context, query: String): String? {
        val pm = context.packageManager
        val q = query.lowercase().trim()
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, 0)

        var bestMatchPkg: String? = null
        var bestMatchLabel: String? = null

        for (info in apps) {
            val label = info.loadLabel(pm).toString()
            val labelLower = label.lowercase()
            val pkg = info.activityInfo.packageName

            if (labelLower == q) {
                bestMatchPkg = pkg
                bestMatchLabel = label
                break
            }
            if (labelLower.contains(q) && bestMatchPkg == null) {
                bestMatchPkg = pkg
                bestMatchLabel = label
            }
        }

        if (bestMatchPkg != null) {
            val launchIntent = pm.getLaunchIntentForPackage(bestMatchPkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                return bestMatchLabel
            }
        }
        return null
    }
}
