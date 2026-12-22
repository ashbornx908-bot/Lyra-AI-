package com.shiney.actions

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

/**
 * Single accessibility front-end for all screen reading and phone automation.
 * Every public entry point is null-safe on [rootInActiveWindow] and never throws
 * when the service is disconnected or the active window has no content tree.
 */
class ShineyAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ShineyAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Returns a compact, de-duplicated list of readable nodes on the active screen. */
    fun dumpScreenText(maxItems: Int = 80): String {
        val root = rootInActiveWindow ?: return "(no active window)"
        val items = mutableListOf<String>()

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 40 || items.size >= maxItems) return
            val text = node.text?.toString()?.trim().orEmpty()
            val description = node.contentDescription?.toString()?.trim().orEmpty()
            val label = text.ifEmpty { description }
            if (label.isNotEmpty()) {
                val kind = when {
                    node.isEditable -> "[INPUT]"
                    node.isClickable -> "[BTN]"
                    else -> "[TXT]"
                }
                val entry = "$kind ${label.take(80)}"
                if (entry !in items) items.add(entry)
            }
            for (index in 0 until node.childCount) {
                walk(node.getChild(index), depth + 1)
            }
        }

        walk(root, 0)
        return if (items.isEmpty()) "(no readable elements)" else items.joinToString("\n")
    }

    /** Taps the first matching text or content-description node, climbing to a clickable parent. */
    fun clickByText(target: String): Boolean {
        val value = target.trim()
        if (value.isEmpty()) return false
        val root = rootInActiveWindow ?: return false

        val matches = root.findAccessibilityNodeInfosByText(value).toMutableList()
        collectByDescription(root, value, matches)

        for (match in matches) {
            var current: AccessibilityNodeInfo? = match
            while (current != null) {
                if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                current = current.parent
            }
        }
        return false
    }

    private fun collectByDescription(
        node: AccessibilityNodeInfo?,
        target: String,
        matches: MutableList<AccessibilityNodeInfo>
    ) {
        if (node == null || matches.size >= 40) return
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        if (description.isNotEmpty() && (description == target || description.contains(target, ignoreCase = true))) {
            matches.add(node)
        }
        for (index in 0 until node.childCount) {
            collectByDescription(node.getChild(index), target, matches)
        }
    }

    /** Types into the focused input field, or the first editable field when none is focused. */
    fun typeText(text: String): Boolean {
        if (text.isEmpty()) return false
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = focused ?: findFirstEditable(root) ?: return false
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (index in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(index))
            if (found != null) return found
        }
        return null
    }

    /** Scrolls the first scrollable node, falling back to a device gesture. */
    fun scroll(up: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (up) {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }
        if (findScrollable(root, action)) return true
        return gestureScroll(up)
    }

    private fun findScrollable(node: AccessibilityNodeInfo?, action: Int): Boolean {
        if (node == null) return false
        if (node.isScrollable && node.performAction(action)) return true
        for (index in 0 until node.childCount) {
            if (findScrollable(node.getChild(index), action)) return true
        }
        return false
    }

    private fun gestureScroll(up: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val bounds = Rect()
        root.getBoundsInWindow(bounds)
        if (bounds.width() <= 0 || bounds.height() <= 0) return false

        val centerX = bounds.centerX().toFloat()
        val startY = if (up) bounds.bottom.toFloat() - 120f else bounds.top.toFloat() + 120f
        val endY = if (up) bounds.top.toFloat() + 120f else bounds.bottom.toFloat() - 120f
        val path = Path().apply {
            moveTo(centerX, startY)
            lineTo(centerX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 320L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return runCatching { dispatchGesture(gesture, null, mainHandler) }.getOrDefault(false)
    }

    /** Wraps the accessibility global action so callers get a Boolean, never a throw. */
    fun performGlobal(action: Int): Boolean =
        runCatching { performGlobalAction(action) }.getOrDefault(false)

    fun takeScreenshot(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return false
        return performGlobal(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
    }

    fun openNotifications(): Boolean = performGlobal(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)

    fun openQuickSettings(): Boolean = performGlobal(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)

    fun goBack(): Boolean = performGlobal(AccessibilityService.GLOBAL_ACTION_BACK)

    fun goHome(): Boolean = performGlobal(AccessibilityService.GLOBAL_ACTION_HOME)

    fun openRecents(): Boolean = performGlobal(AccessibilityService.GLOBAL_ACTION_RECENTS)
}