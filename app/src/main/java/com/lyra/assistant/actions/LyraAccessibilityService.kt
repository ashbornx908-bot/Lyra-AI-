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
        private const val TAG = "LYRA_YT"
        private const val YOUTUBE_PKG = "com.google.android.youtube"
        const val YOUTUBE_AUTO_PLAY_TIMEOUT_MS = 10_000L
        private const val AUTO_PLAY_POLL_DELAY_MS = 1_500L
        private const val AUTO_PLAY_MAX_RETRIES = 3

        private val AD_WORD_REGEX = Regex("""\b(sponsored|advertisement|promoted|paid promotion|ads?)\b""", RegexOption.IGNORE_CASE)
        private val SKIP_ID_TOKENS = listOf("chip", "filter", "search_box", "search_edit", "search_plate", "toolbar", "tab", "menu", "overflow", "voice_search", "avatar", "subscribe")
        private val SKIP_DESC_PHRASES = listOf(
            "sponsored", "advertisement", "promoted", "paid promotion",
            "search youtube", "search box", "navigate up", "more options",
            "action menu", "filter", "clear search", "voice search",
            "subscriptions", "shorts", "home", "library", "you", "create",
            "notifications", "cast", "more actions", "share", "subscribe"
        )
        private val PLAYER_ID_TOKENS = listOf("player_view", "watch_player", "player_control_play_pause", "youtube_controls", "reel_player")
        private val PLAYER_DESC_PHRASES = listOf("pause video", "replay video", "minimize player", "exit fullscreen", "enter fullscreen")

        var instance: LyraAccessibilityService? = null
            private set

        @Volatile
        var pendingYouTubeAutoPlay: Boolean = false
            private set

        @Volatile
        private var pendingYouTubeDeadlineMs: Long = 0L

        /**
         * Arms a short-lived YouTube auto-play trigger (default 10s timeout).
         * Polls up to 3 times (1.5s delay) once YouTube is visible to click the first real video result.
         */
        fun armYouTubeAutoPlay(timeoutMs: Long = YOUTUBE_AUTO_PLAY_TIMEOUT_MS) {
            pendingYouTubeAutoPlay = true
            pendingYouTubeDeadlineMs = System.currentTimeMillis() + timeoutMs
            Log.d(TAG, "Armed pendingYouTubeAutoPlay for ${timeoutMs}ms")
            instance?.scheduleYouTubeAutoPlayPoll(attempt = 0, delayMs = AUTO_PLAY_POLL_DELAY_MS)
        }

        /** Immediately cancels any pending YouTube auto-play flag and polling callback. */
        fun clearYouTubeAutoPlay() {
            pendingYouTubeAutoPlay = false
            pendingYouTubeDeadlineMs = 0L
            instance?.cancelYouTubeAutoPlayPoll()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!pendingYouTubeAutoPlay) return
        if (System.currentTimeMillis() > pendingYouTubeDeadlineMs) {
            Log.d(TAG, "pendingYouTubeAutoPlay timed out — resetting")
            clearYouTubeAutoPlay()
            return
        }
        val pkg = event?.packageName?.toString()
        if (pkg == YOUTUBE_PKG && pendingAutoPlayRunnable == null) {
            Log.d(TAG, "Detected YouTube window event — scheduling auto-play check")
            scheduleYouTubeAutoPlayPoll(attempt = 0, delayMs = AUTO_PLAY_POLL_DELAY_MS)
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        cancelYouTubeAutoPlayPoll()
        if (instance === this) {
            pendingYouTubeAutoPlay = false
            pendingYouTubeDeadlineMs = 0L
            instance = null
        }
        super.onDestroy()
    }

    private fun cancelYouTubeAutoPlayPoll() {
        pendingAutoPlayRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingAutoPlayRunnable = null
    }

    private fun scheduleYouTubeAutoPlayPoll(attempt: Int, delayMs: Long) {
        cancelYouTubeAutoPlayPoll()
        val task = Runnable {
            pendingAutoPlayRunnable = null
            if (!pendingYouTubeAutoPlay) return@Runnable
            if (System.currentTimeMillis() > pendingYouTubeDeadlineMs) {
                Log.d(TAG, "pendingYouTubeAutoPlay expired before attempt $attempt")
                clearYouTubeAutoPlay()
                return@Runnable
            }
            val root = rootInActiveWindow
            if (root?.packageName?.toString() == YOUTUBE_PKG) {
                if (isYouTubePlayerVisible(root)) {
                    Log.d(TAG, "YouTube player already active — clearing pendingYouTubeAutoPlay")
                    clearYouTubeAutoPlay()
                    return@Runnable
                }
                val clicked = clickFirstYouTubeVideoResult(root)
                if (clicked) {
                    Log.d(TAG, "Clicked first YouTube video result on attempt ${attempt + 1}")
                    clearYouTubeAutoPlay()
                    return@Runnable
                }
                Log.d(TAG, "Attempt ${attempt + 1}/$AUTO_PLAY_MAX_RETRIES: no video card ready yet")
            } else {
                Log.d(TAG, "Attempt ${attempt + 1}/$AUTO_PLAY_MAX_RETRIES: active window is ${root?.packageName}")
            }

            if (attempt + 1 < AUTO_PLAY_MAX_RETRIES && System.currentTimeMillis() < pendingYouTubeDeadlineMs) {
                scheduleYouTubeAutoPlayPoll(attempt + 1, AUTO_PLAY_POLL_DELAY_MS)
            } else {
                Log.d(TAG, "Exhausted YouTube auto-play retries — resetting pendingYouTubeAutoPlay")
                clearYouTubeAutoPlay()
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

    /** Attempts to tap a Play button or first playable video/song result on screen. */
    fun playFirstMediaResult(packageName: String? = null): Boolean {
        val root = rootInActiveWindow ?: return false
        if (packageName != null && root.packageName?.toString() != packageName) return false
        if (packageName == YOUTUBE_PKG) {
            return clickFirstYouTubeVideoResult(root)
        }

        // 1. Prefer an explicit "Play" button first for non-YouTube apps (e.g. Spotify)
        val playLabels = listOf("Play", "Play all", "Shuffle play")
        for (label in playLabels) {
            val matches = root.findAccessibilityNodeInfosByText(label)
            for (node in matches) {
                if (node.isPassword || !node.isVisibleToUser) continue
                var cur: AccessibilityNodeInfo? = node
                while (cur != null) {
                    if (cur.isClickable) {
                        if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                        break
                    }
                    cur = cur.parent
                }
            }
        }

        // 2. Otherwise pick the first substantial clickable card in the content area (skip top search bar)
        val minY = (resources.displayMetrics.heightPixels * 0.16f).toInt()
        val maxY = (resources.displayMetrics.heightPixels * 0.85f).toInt()
        val minWidth = (resources.displayMetrics.widthPixels * 0.35f).toInt()
        val rect = Rect()
        fun findCard(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null || node.isPassword || !node.isVisibleToUser) return null
            if (node.isClickable && !node.isEditable) {
                node.getBoundsInScreen(rect)
                val height = rect.bottom - rect.top
                val width = rect.right - rect.left
                if (rect.top >= minY && rect.top <= maxY && width >= minWidth && height in 80..950) {
                    return node
                }
            }
            for (i in 0 until node.childCount) {
                findCard(node.getChild(i))?.let { return it }
            }
            return null
        }
        findCard(root)?.let { card ->
            if (card.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            card.getBoundsInScreen(rect)
            return if (!rect.isEmpty) tapScreen(rect.exactCenterX(), rect.exactCenterY()) else false
        }
        return false
    }

    /** Returns true if YouTube is already displaying the watch/video player UI. */
    private fun isYouTubePlayerVisible(root: AccessibilityNodeInfo): Boolean {
        fun scan(node: AccessibilityNodeInfo?, depth: Int): Boolean {
            if (node == null || depth > 14 || !node.isVisibleToUser) return false
            val resId = node.viewIdResourceName?.lowercase().orEmpty()
            if (PLAYER_ID_TOKENS.any { resId.contains(it) }) return true
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            if (PLAYER_DESC_PHRASES.any { desc.contains(it) }) return true
            for (i in 0 until node.childCount) {
                if (scan(node.getChild(i), depth + 1)) return true
            }
            return false
        }
        return scan(root, 0)
    }

    /**
     * Finds the first clickable YouTube video result card and performs ACTION_CLICK.
     * Skips Sponsored/Ad cards, filter chips, horizontal carousels, and the search bar.
     */
    private fun clickFirstYouTubeVideoResult(root: AccessibilityNodeInfo): Boolean {
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val minY = (screenH * 0.16f).toInt()
        val maxY = (screenH * 0.88f).toInt()
        val minWidth = (screenW * 0.45f).toInt()
        val minHeight = (screenH * 0.06f).toInt().coerceAtLeast(120)
        val maxHeight = (screenH * 0.55f).toInt()
        val rect = Rect()

        fun findVideoCard(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
            if (node == null || depth > 18 || node.isPassword || !node.isVisibleToUser) return null
            if (isSkippableYouTubeNode(node)) return null

            if (node.isClickable && !node.isEditable && !isInsideHorizontalScroll(node)) {
                node.getBoundsInScreen(rect)
                val width = rect.right - rect.left
                val height = rect.bottom - rect.top
                val inContentBand = rect.top in minY..maxY
                val isCardSized = width >= minWidth && height in minHeight..maxHeight
                if (inContentBand && isCardSized) {
                    val subtreeText = collectSubtreeLabels(node, maxChars = 400)
                    val isAd = AD_WORD_REGEX.containsMatchIn(subtreeText)
                    val isNavOrEmpty = subtreeText.isBlank() ||
                        SKIP_DESC_PHRASES.any { subtreeText.equals(it, ignoreCase = true) }
                    if (!isAd && !isNavOrEmpty) {
                        Log.d(TAG, "Candidate YouTube video card bounds=$rect label=${subtreeText.take(80)}")
                        return node
                    } else if (isAd) {
                        Log.d(TAG, "Skipping Sponsored/Ad YouTube card: ${subtreeText.take(60)}")
                        return null
                    }
                }
            }

            for (i in 0 until node.childCount) {
                findVideoCard(node.getChild(i), depth + 1)?.let { return it }
            }
            return null
        }

        val card = findVideoCard(root, 0) ?: return false
        if (card.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        card.getBoundsInScreen(rect)
        return if (!rect.isEmpty) tapScreen(rect.exactCenterX(), rect.exactCenterY()) else false
    }

    private fun isSkippableYouTubeNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isEditable) return true
        val cls = node.className?.toString().orEmpty()
        if (cls.contains("EditText", ignoreCase = true) ||
            cls.contains("SearchView", ignoreCase = true) ||
            cls.contains("Chip", ignoreCase = true) ||
            cls.contains("HorizontalScrollView", ignoreCase = true) ||
            cls.contains("Switch", ignoreCase = true)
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
