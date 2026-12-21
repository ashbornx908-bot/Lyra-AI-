package com.pocketjarvis.app.automation

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

class LyraAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen events are handled by the automation layer in Stage 3.
    }

    override fun onInterrupt() {
        // Required override; nothing to interrupt yet.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    companion object {
        @Volatile
        var instance: LyraAccessibilityService? = null
            private set
    }

    fun readVisibleScreen(): String {
        val root = rootInActiveWindow ?: return "error: no active window"
        val items = mutableListOf<String>()
        fun collect(node: android.view.accessibility.AccessibilityNodeInfo?) {
            if (node == null) return
            val label = (node.text ?: node.contentDescription)?.toString()?.trim()
            if (!label.isNullOrEmpty()) {
                val tag = when {
                    node.isEditable -> "[INPUT]"
                    node.isClickable -> "[BTN]"
                    else -> "[TXT]"
                }
                items.add("$tag $label")
            }
            for (i in 0 until node.childCount) collect(node.getChild(i))
        }
        collect(root)
        return if (items.isEmpty()) "Screen appears empty." else items.distinct().take(60).joinToString("\n")
    }

    fun clickByText(target: String): String {
        val root = rootInActiveWindow ?: return "error: no active window"
        val query = target.trim()
        if (query.isEmpty()) return "error: empty text"
        fun findAndClick(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            val text = node.text?.toString() ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            if (text.contains(query, ignoreCase = true) || desc.contains(query, ignoreCase = true)) {
                var current: android.view.accessibility.AccessibilityNodeInfo? = node
                while (current != null) {
                    if (current.isClickable) {
                        return current.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                    }
                    current = current.parent
                }
            }
            for (i in 0 until node.childCount) {
                if (findAndClick(node.getChild(i))) return true
            }
            return false
        }
        return if (findAndClick(root)) "ok: clicked '$query'" else "error: '$query' not found on screen"
    }

    fun typeIntoFocused(value: String): String {
        val root = rootInActiveWindow ?: return "error: no active window"
        val focused = root.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null) {
            val bundle = android.os.Bundle().apply {
                putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
            val ok = focused.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
            return if (ok) "ok: typed '$value'" else "error: failed to type"
        }
        return "error: no focused input field found"
    }

    fun scrollScreen(direction: String): String {
        val root = rootInActiveWindow ?: return "error: no active window"
        val action = if (direction.equals("up", ignoreCase = true))
            android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        else
            android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        fun scrollFirst(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.isScrollable && node.performAction(action)) return true
            for (i in 0 until node.childCount) {
                if (scrollFirst(node.getChild(i))) return true
            }
            return false
        }
        return if (scrollFirst(root)) "ok: scrolled $direction" else "error: nothing scrollable on screen"
    }

}
