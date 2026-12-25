package com.lyra.assistant.actions

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class LyraAccessibilityService : AccessibilityService() {

    companion object {
        var instance: LyraAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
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

        // 1. Prefer an explicit "Play" button first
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
}
