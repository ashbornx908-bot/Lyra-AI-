package com.lyra.assistant.automation

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.lyra.assistant.actions.LyraAccessibilityService
import kotlinx.coroutines.delay

object UiHelpers {

    suspend fun waitForNode(
        packageName: String,
        timeoutMs: Long,
        finder: (AccessibilityNodeInfo) -> AccessibilityNodeInfo?
    ): AccessibilityNodeInfo? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val root = LyraAccessibilityService.instance?.rootInActiveWindow
            if (root != null && root.packageName?.toString() == packageName) {
                finder(root)?.let { return it }
            }
            delay(400L)
        }
        return null
    }

    fun findNode(
        node: AccessibilityNodeInfo?,
        match: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        if (match(node)) return node
        for (i in 0 until node.childCount) {
            val found = findNode(node.getChild(i), match)
            if (found != null) return found
        }
        return null
    }

    fun findByDescription(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? =
        findNode(root) { node ->
            node.contentDescription?.toString()?.contains(text, ignoreCase = true) == true
        }

    fun findFirstEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        findNode(root) { node ->
            node.className?.toString()?.contains("EditText") == true
        }

    fun clickNode(node: AccessibilityNodeInfo) {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) {
            target = target.parent
        }
        (target ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun setText(node: AccessibilityNodeInfo, text: String) {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }
}
