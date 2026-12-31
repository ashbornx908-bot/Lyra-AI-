package com.lyra.assistant.actions

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class LyraAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingAutoPlayRunnable: Runnable? = null

    companion object {
        private const val TAG = "LYRA_AUTOPLAY"
        const val PKG_YOUTUBE = "com.google.android.youtube"
        const val PKG_YOUTUBE_MUSIC = "com.google.android.apps.youtube.music"
        const val PKG_SPOTIFY = "com.spotify.music"

        const val AUTO_PLAY_TIMEOUT_MS = 12_000L
        private const val AUTO_PLAY_POLL_DELAY_MS = 1_200L
        private const val AUTO_PLAY_MAX_RETRIES = 5

        const val HONEST_TAP_FAILED_MESSAGE =
            "Search khol diya hai, par slow net ki wajah se tap nahi hua—ek baar aur bolna."

        private val AD_WORD_REGEX = Regex(
            """\b(sponsored|advertisement|promoted|paid promotion|ads?)\b""",
            RegexOption.IGNORE_CASE
        )
        private val EXACT_FILTER_CHIPS = setOf(
            "all", "songs", "song", "videos", "video", "shorts", "short",
            "albums", "album", "playlists", "playlist", "artists", "artist",
            "podcasts", "podcast", "episodes", "profiles", "audiobooks",
            "top", "channels", "genres", "moods", "live", "watched",
            "unwatched", "recently uploaded", "new to you", "music", "movies",
            "explore", "filters", "top results", "more", "see all", "show all"
        )
        private val SKIP_ID_TOKENS = listOf(
            "chip", "filter", "search_box", "search_edit", "search_plate",
            "search_bar", "query", "toolbar", "tab", "menu", "overflow",
            "voice_search", "avatar", "subscribe", "clear_button", "back_button",
            "bottom_nav", "navigation_bar", "action_bar"
        )
        private val SKIP_DESC_PHRASES = listOf(
            "sponsored", "advertisement", "promoted", "paid promotion",
            "search youtube", "search spotify", "search box", "navigate up",
            "more options", "action menu", "clear search", "voice search",
            "subscriptions", "shorts", "home", "library", "you", "create",
            "notifications", "cast", "more actions", "share", "subscribe",
            "context menu", "options", "go back"
        )
        private val PLAYER_ID_TOKENS = listOf(
            "player_view", "watch_player", "player_control_play_pause",
            "youtube_controls", "reel_player", "now_playing_bar",
            "track_info_view", "play_pause_button"
        )
        private val PLAYER_DESC_PHRASES = listOf(
            "pause video", "replay video", "minimize player", "exit fullscreen",
            "pause track", "pause song", "now playing"
        )

        var instance: LyraAccessibilityService? = null
            private set

        @Volatile
        var pendingAutoPlayTarget: String? = null
            private set

        @Volatile
        var pendingAutoPlayQuery: String? = null
            private set

        @Volatile
        var lastAutoPlayQuery: String? = null
            private set

        @Volatile
        private var pendingAutoPlayDeadlineMs: Long = 0L

        @Volatile
        private var pendingAutoPlayCallback: ((clicked: Boolean, message: String) -> Unit)? = null

        /** Optional process-level listener (wired by LyraOverlayService while active) for honest spoken feedback. */
        @Volatile
        var autoPlayStatusListener: ((pkg: String?, query: String?, clicked: Boolean, message: String) -> Unit)? = null

        /**
         * Arms universal media auto-play across Spotify, YouTube, YouTube Music, or any media app.
         * Polls every 1.2s (max 5 retries) within a 12-second timeout.
         * Pending state is cleared on successful ACTION_CLICK or when retries/timeout exhaust.
         */
        fun armAutoPlay(
            targetPackage: String?,
            query: String?,
            timeoutMs: Long = AUTO_PLAY_TIMEOUT_MS,
            onResult: ((clicked: Boolean, message: String) -> Unit)? = null
        ) {
            val cleanQuery = query?.trim()?.takeIf { it.isNotEmpty() }
            pendingAutoPlayTarget = targetPackage?.trim()?.takeIf { it.isNotEmpty() }
            pendingAutoPlayQuery = cleanQuery
            if (cleanQuery != null) lastAutoPlayQuery = cleanQuery
            pendingAutoPlayDeadlineMs = System.currentTimeMillis() + timeoutMs
            pendingAutoPlayCallback = onResult
            Log.d(TAG, "Armed autoPlay target=$pendingAutoPlayTarget query='$pendingAutoPlayQuery' timeout=${timeoutMs}ms")
            instance?.scheduleAutoPlayPoll(attempt = 0, delayMs = AUTO_PLAY_POLL_DELAY_MS)
        }

        /** Clears pending universal auto-play state and cancels any queued polling runnable. */
        fun clearAutoPlay() {
            pendingAutoPlayTarget = null
            pendingAutoPlayQuery = null
            pendingAutoPlayDeadlineMs = 0L
            pendingAutoPlayCallback = null
            instance?.cancelAutoPlayPoll()
        }

        private fun finishAutoPlay(targetPkg: String?, query: String?, clicked: Boolean, message: String) {
            val cb = pendingAutoPlayCallback
            val listener = autoPlayStatusListener
            clearAutoPlay()
            Log.d(TAG, "Finished autoPlay target=$targetPkg query='$query' clicked=$clicked msg='$message'")
            if (cb != null) {
                cb(clicked, message)
            } else if (listener != null) {
                listener(targetPkg, query, clicked, message)
            } else {
                instance?.let { svc ->
                    svc.mainHandler.post {
                        runCatching {
                            android.widget.Toast.makeText(svc.applicationContext, message, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val deadline = pendingAutoPlayDeadlineMs
        if (deadline == 0L) return
        if (System.currentTimeMillis() > deadline) {
            finishAutoPlay(pendingAutoPlayTarget, pendingAutoPlayQuery, false, HONEST_TAP_FAILED_MESSAGE)
            return
        }
        val eventPkg = event?.packageName?.toString() ?: return
        val target = pendingAutoPlayTarget
        val isTargetMatch = if (target != null) eventPkg == target else eventPkg != packageName
        if (isTargetMatch && pendingAutoPlayRunnable == null) {
            Log.d(TAG, "Detected target app window ($eventPkg) — scheduling universal auto-play poll")
            scheduleAutoPlayPoll(attempt = 0, delayMs = AUTO_PLAY_POLL_DELAY_MS)
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        cancelAutoPlayPoll()
        if (instance === this) {
            pendingAutoPlayTarget = null
            pendingAutoPlayQuery = null
            pendingAutoPlayDeadlineMs = 0L
            pendingAutoPlayCallback = null
            instance = null
        }
        super.onDestroy()
    }

    private fun cancelAutoPlayPoll() {
        pendingAutoPlayRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingAutoPlayRunnable = null
    }

    private fun scheduleAutoPlayPoll(attempt: Int, delayMs: Long) {
        cancelAutoPlayPoll()
        val task = Runnable {
            pendingAutoPlayRunnable = null
            val deadline = pendingAutoPlayDeadlineMs
            if (deadline == 0L) return@Runnable
            val target = pendingAutoPlayTarget
            val query = pendingAutoPlayQuery
            if (System.currentTimeMillis() > deadline) {
                finishAutoPlay(target, query, false, HONEST_TAP_FAILED_MESSAGE)
                return@Runnable
            }
            val root = rootInActiveWindow
            val activePkg = root?.packageName?.toString()
            val matchesTarget = if (target != null) {
                activePkg == target
            } else {
                activePkg != null && activePkg != packageName
            }
            if (root != null && matchesTarget) {
                val clicked = clickFirstMediaResultUniversal(root, activePkg, query)
                if (clicked) {
                    val label = query?.let { "'$it' " }.orEmpty()
                    val msg = "${label}shuru ho gaya!"
                    Log.d(TAG, "ACTION_CLICK succeeded on attempt ${attempt + 1} pkg=$activePkg query='$query'")
                    finishAutoPlay(activePkg, query, true, msg)
                    return@Runnable
                }
                if (isMediaPlayerAlreadyActive(root, activePkg, query)) {
                    val label = query?.let { "'$it' " }.orEmpty()
                    Log.d(TAG, "Media player already active on attempt ${attempt + 1} pkg=$activePkg")
                    finishAutoPlay(activePkg, query, true, "${label}shuru ho gaya!")
                    return@Runnable
                }
                Log.d(TAG, "Attempt ${attempt + 1}/$AUTO_PLAY_MAX_RETRIES: no matching result row ready in $activePkg")
            } else {
                Log.d(TAG, "Attempt ${attempt + 1}/$AUTO_PLAY_MAX_RETRIES: active window is $activePkg (waiting for $target)")
            }

            if (attempt + 1 < AUTO_PLAY_MAX_RETRIES && System.currentTimeMillis() < deadline) {
                scheduleAutoPlayPoll(attempt + 1, AUTO_PLAY_POLL_DELAY_MS)
            } else {
                Log.d(TAG, "Exhausted $AUTO_PLAY_MAX_RETRIES retries for target=$target query='$query'")
                finishAutoPlay(target, query, false, HONEST_TAP_FAILED_MESSAGE)
            }
        }
        pendingAutoPlayRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    /** Returns a compact summary of visible clickable/text/input elements on screen. */
    fun dumpScreenText(maxItems: Int = 60): String {
        val root = rootInActiveWindow ?: return "(empty screen)"
        if (CapabilityRegistry.isBlockedBankingPackage(root.packageName?.toString())) {
            return "[BLOCKED] Banking/payment app screen reading is disabled for your security."
        }
        val items = mutableListOf<String>()

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || items.size >= maxItems) return
            if (node.isPassword) {
                items.add("[HIDDEN sensitive field]")
                return
            }
            val text = node.text?.toString()?.trim()
            val desc = node.contentDescription?.toString()?.trim()
            val label = when {
                !text.isNullOrEmpty() -> text
                !desc.isNullOrEmpty() -> desc
                else -> null
            }
            if (label != null) {
                val lower = label.lowercase()
                val sensitive = lower.contains("password") || lower.contains("passcode") ||
                    lower.contains("otp") || lower.contains("one-time") || lower.contains("cvv")
                val safeLabel = if (sensitive) "[redacted sensitive text]" else label.take(60)
                val tag = when {
                    node.isEditable -> "[INPUT]"
                    node.isClickable -> "[BTN]"
                    else -> "[TXT]"
                }
                val entry = "$tag $safeLabel"
                if (!items.contains(entry)) items.add(entry)
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i))
            }
        }
        walk(root)
        return if (items.isEmpty()) "(no readable elements)" else items.joinToString("\n")
    }

    fun clickByText(target: String): Boolean = clickNodeByText(target)

    /**
     * Searches rootInActiveWindow for a visible non-password node matching [text] by
     * text or contentDescription, performs ACTION_CLICK on it (or its clickable parent),
     * and falls back to tapping the center of its bounding box via dispatchGesture().
     */
    fun clickNodeByText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val query = text.trim()
        if (query.isEmpty()) return false
        val rect = Rect()

        fun findMatch(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null || node.isPassword || !node.isVisibleToUser) return null
            val nodeText = node.text?.toString().orEmpty()
            val nodeDesc = node.contentDescription?.toString().orEmpty()
            if (nodeText.contains(query, ignoreCase = true) || nodeDesc.contains(query, ignoreCase = true)) {
                return node
            }
            for (i in 0 until node.childCount) {
                findMatch(node.getChild(i))?.let { return it }
            }
            return null
        }

        val target = findMatch(root) ?: return false
        var current: AccessibilityNodeInfo? = target
        while (current != null) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
        }
        target.getBoundsInScreen(rect)
        return if (!rect.isEmpty) tapScreen(rect.exactCenterX(), rect.exactCenterY()) else false
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = focused ?: findFirstEditable(root) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    fun scroll(down: Boolean = true): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (down) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        fun tryScroll(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.isScrollable) return node.performAction(action)
            for (i in 0 until node.childCount) {
                if (tryScroll(node.getChild(i))) return true
            }
            return false
        }
        return tryScroll(root)
    }

    fun readVisibleScreen(): String {
        val text = dumpScreenText(60)
        return if (text == "(empty screen)") "error: no active window" else text
    }

    fun clickByTextResult(target: String): String {
        val query = target.trim()
        if (query.isEmpty()) return "error: empty text"
        return if (clickByText(query)) "ok: clicked '$query'" else "error: '$query' not found on screen"
    }

    fun typeIntoFocused(value: String): String =
        if (typeText(value)) "ok: typed '$value'" else "error: no editable field found"

    fun scrollScreen(direction: String): String {
        val down = !direction.equals("up", ignoreCase = true)
        return if (scroll(down)) "ok: scrolled ${if (down) "down" else "up"}" else "error: nothing scrollable on screen"
    }

    /** Dispatches a single touch tap at absolute screen pixel coordinates. */
    fun tapScreen(x: Float, y: Float): Boolean = tapAt(x, y)

    /** Dispatches a single touch tap at absolute screen pixel coordinates. */
    fun tapAt(x: Float, y: Float): Boolean {
        val dm = resources.displayMetrics
        val safeX = x.coerceIn(1f, (dm.widthPixels - 1).coerceAtLeast(1).toFloat())
        val safeY = y.coerceIn(1f, (dm.heightPixels - 1).coerceAtLeast(1).toFloat())
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    /** Dispatches a tap using 0–100 screen percentages (works on any resolution). */
    fun tapPercent(xPercent: Float, yPercent: Float): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * (xPercent.coerceIn(1f, 99f) / 100f)
        val y = dm.heightPixels * (yPercent.coerceIn(1f, 99f) / 100f)
        return tapAt(x, y)
    }

    /** Dispatches a touch swipe gesture in the requested direction (up/down/left/right). */
    fun swipe(direction: String, durationMs: Long = 320L): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val (x1, y1, x2, y2) = when (direction.lowercase().trim()) {
            "up" -> listOf(w * 0.5f, h * 0.75f, w * 0.5f, h * 0.25f)
            "down" -> listOf(w * 0.5f, h * 0.30f, w * 0.5f, h * 0.78f)
            "left" -> listOf(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f)
            "right" -> listOf(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f)
            else -> listOf(w * 0.5f, h * 0.75f, w * 0.5f, h * 0.25f)
        }
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(100L, 1000L))
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    /**
     * Universal media result clicker for Spotify, YouTube, YouTube Music, and any other media app.
     * Returns true ONLY if ACTION_CLICK actually succeeded on a valid non-ad, non-chip result row.
     */
    fun playFirstMediaResult(packageName: String? = null, query: String? = null): Boolean {
        val root = rootInActiveWindow ?: return false
        val activePkg = root.packageName?.toString()
        if (packageName != null && activePkg != packageName) return false
        return clickFirstMediaResultUniversal(root, activePkg, query)
    }

    /** Returns true if a video/music player appears to already be active for this query. */
    private fun isMediaPlayerAlreadyActive(
        root: AccessibilityNodeInfo,
        activePkg: String?,
        query: String?
    ): Boolean {
        val queryTokens = tokenizeQuery(query)
        val isYouTubeFamily = activePkg == PKG_YOUTUBE || activePkg == PKG_YOUTUBE_MUSIC
        fun scan(node: AccessibilityNodeInfo?, depth: Int): Boolean {
            if (node == null || depth > 14 || !node.isVisibleToUser) return false
            val resId = node.viewIdResourceName?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            if (isYouTubeFamily) {
                if (PLAYER_ID_TOKENS.any { resId.contains(it) }) return true
                if (PLAYER_DESC_PHRASES.any { desc.contains(it) }) return true
            } else if (resId.contains("now_playing_bar") || resId.contains("track_info_view")) {
                // On Spotify/music apps, confirm the mini-player actually matches the requested query if provided
                val barText = collectSubtreeLabels(node, maxChars = 240).lowercase()
                if (queryTokens.isEmpty() || queryTokens.any { barText.contains(it) }) {
                    if (barText.contains("pause") || desc.contains("pause")) return true
                }
            }
            for (i in 0 until node.childCount) {
                if (scan(node.getChild(i), depth + 1)) return true
            }
            return false
        }
        return scan(root, 0)
    }

    private fun tokenizeQuery(query: String?): List<String> =
        query.orEmpty()
            .lowercase()
            .split(Regex("""\s+"""))
            .map { it.replace(Regex("""[^\p{L}\p{N}]"""), "") }
            .filter { it.length >= 2 }

    /**
     * Finds the best clickable media result row across Spotify, YouTube, YouTube Music, or any app,
     * walking up to the clickable parent if needed, and strictly returns true ONLY if ACTION_CLICK succeeds.
     */
    private fun clickFirstMediaResultUniversal(
        root: AccessibilityNodeInfo,
        activePkg: String?,
        query: String?
    ): Boolean {
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val minY = (screenH * 0.15f).toInt()
        val maxY = (screenH * 0.89f).toInt()
        val minWidth = (screenW * 0.40f).toInt()
        val minHeight = (screenH * 0.055f).toInt().coerceAtLeast(96)
        val maxHeight = (screenH * 0.55f).toInt()
        val queryTokens = tokenizeQuery(query)
        val isSpotify = activePkg == PKG_SPOTIFY
        val rect = Rect()

        data class Candidate(
            val node: AccessibilityNodeInfo,
            val score: Int,
            val top: Int,
            val label: String
        )

        val candidates = mutableListOf<Candidate>()
        val seenBounds = mutableSetOf<String>()

        fun scoreLabel(rawLabel: String, tokenMatches: Int): Int {
            val lower = rawLabel.lowercase()
            var score = tokenMatches * 100
            if (isSpotify) {
                // Strongly prefer actual Song/Track rows over Artist/Playlist/Album rows on Spotify
                if (lower.contains("song") || lower.contains("track")) score += 60
                if (lower.contains("artist") && !lower.contains("song")) score -= 35
                if (lower.contains("playlist") && !lower.contains("song")) score -= 25
                if (lower.contains("profile")) score -= 50
            } else {
                if (lower.contains("official") || lower.contains("song") || lower.contains("video") || lower.contains("music")) {
                    score += 20
                }
            }
            return score
        }

        fun scan(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 20 || candidates.size >= 16 || node.isPassword || !node.isVisibleToUser) return
            if (isSkippableMediaNode(node)) return

            if (!node.isEditable && !isInsideHorizontalScroll(node)) {
                val ownText = node.text?.toString()?.trim().orEmpty()
                val ownDesc = node.contentDescription?.toString()?.trim().orEmpty()
                val clickableTarget = if (node.isClickable) node else findClickableAncestor(node, maxHops = 3)
                if (clickableTarget != null &&
                    !clickableTarget.isEditable &&
                    !isSkippableMediaNode(clickableTarget) &&
                    !isInsideHorizontalScroll(clickableTarget)
                ) {
                    clickableTarget.getBoundsInScreen(rect)
                    val width = rect.right - rect.left
                    val height = rect.bottom - rect.top
                    val inContentBand = rect.top in minY..maxY
                    val isRowSized = width >= minWidth && height in minHeight..maxHeight
                    val boundsKey = "${rect.left},${rect.top},${rect.right},${rect.bottom}"
                    if (inContentBand && isRowSized && boundsKey !in seenBounds) {
                        val subtreeLabel = collectSubtreeLabels(clickableTarget, maxChars = 420)
                        val primaryLabel = ownText.ifBlank { ownDesc }.ifBlank { subtreeLabel }
                        val isChip = isExactFilterChip(primaryLabel) || isExactFilterChip(subtreeLabel)
                        val isAd = AD_WORD_REGEX.containsMatchIn(subtreeLabel)
                        val isNavOrEmpty = subtreeLabel.isBlank() ||
                            SKIP_DESC_PHRASES.any { subtreeLabel.equals(it, ignoreCase = true) }
                        if (!isChip && !isAd && !isNavOrEmpty) {
                            val lowerSubtree = subtreeLabel.lowercase()
                            val tokenMatches = queryTokens.count { lowerSubtree.contains(it) }
                            val score = scoreLabel(subtreeLabel, tokenMatches)
                            seenBounds.add(boundsKey)
                            candidates.add(Candidate(clickableTarget, score, rect.top, subtreeLabel.take(90)))
                        }
                    }
                }
            }

            for (i in 0 until node.childCount) {
                scan(node.getChild(i), depth + 1)
            }
        }

        scan(root, 0)
        if (candidates.isEmpty()) {
            Log.d(TAG, "No eligible media result rows found in $activePkg (query='$query')")
            return false
        }

        // Prefer highest score (query match + Song/Track boost), breaking ties by topmost row on screen
        val ordered = if (queryTokens.isNotEmpty()) {
            val matched = candidates.filter { c ->
                val lower = c.label.lowercase()
                queryTokens.any { lower.contains(it) }
            }
            (if (matched.isNotEmpty()) matched else candidates)
                .sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.top })
        } else {
            candidates.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.top })
        }

        for (candidate in ordered.take(3)) {
            val clicked = runCatching {
                candidate.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }.getOrDefault(false)
            if (clicked) {
                Log.d(TAG, "ACTION_CLICK=true pkg=$activePkg score=${candidate.score} label='${candidate.label}'")
                return true
            }
            Log.d(TAG, "ACTION_CLICK=false on candidate label='${candidate.label}' — trying next")
        }
        return false
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo, maxHops: Int): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = node.parent
        var hops = 0
        while (cur != null && hops < maxHops) {
            if (cur.isClickable) return cur
            cur = cur.parent
            hops++
        }
        return null
    }

    private fun isExactFilterChip(label: String): Boolean {
        val cleaned = label.trim().lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), "").trim()
        if (cleaned.isEmpty()) return false
        return cleaned in EXACT_FILTER_CHIPS
    }

    private fun isSkippableMediaNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isEditable) return true
        val cls = node.className?.toString().orEmpty()
        if (cls.contains("EditText", ignoreCase = true) ||
            cls.contains("SearchView", ignoreCase = true) ||
            cls.contains("Chip", ignoreCase = true) ||
            cls.contains("HorizontalScrollView", ignoreCase = true) ||
            cls.contains("Switch", ignoreCase = true) ||
            cls.contains("TabWidget", ignoreCase = true)
        ) {
            return true
        }
        val resId = node.viewIdResourceName?.lowercase().orEmpty()
        if (SKIP_ID_TOKENS.any { resId.contains(it) }) return true
        return false
    }

    private fun isInsideHorizontalScroll(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node.parent
        var steps = 0
        while (cur != null && steps < 5) {
            val cls = cur.className?.toString().orEmpty()
            val resId = cur.viewIdResourceName?.lowercase().orEmpty()
            if (cls.contains("HorizontalScrollView", ignoreCase = true) ||
                resId.contains("chip") || resId.contains("filter")
            ) {
                return true
            }
            cur = cur.parent
            steps++
        }
        return false
    }

    private fun collectSubtreeLabels(node: AccessibilityNodeInfo, maxChars: Int): String {
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 5 || sb.length >= maxChars || n.isPassword) return
            n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(it)
            }
            n.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(it)
            }
            for (i in 0 until n.childCount) {
                if (sb.length >= maxChars) break
                walk(n.getChild(i), depth + 1)
            }
        }
        walk(node, 0)
        return sb.toString().take(maxChars)
    }
}
