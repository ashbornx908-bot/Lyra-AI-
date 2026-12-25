package com.lyra.assistant.actions

import android.accessibilityservice.AccessibilityService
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

    fun clickByText(target: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(target)
        for (node in matches) {
            var current: AccessibilityNodeInfo? = node
            while (current != null) {
                if (current.isClickable) {
                    return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                current = current.parent
            }
        }
        return false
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
}
