package com.lyra.assistant.automation

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.lyra.assistant.actions.LyraAccessibilityService
import kotlinx.coroutines.delay

object WhatsAppSender {

    private const val PACKAGE = "com.whatsapp"
    private const val STEP_TIMEOUT_MS = 8_000L
    private const val POLL_MS = 400L

    suspend fun send(context: Context, contact: String, message: String): String {
        if (contact.isBlank() || message.isBlank()) {
            return "error: contact or message is empty"
        }
        val service = LyraAccessibilityService.instance
            ?: return "error: Lyra accessibility service is off. Enable it in Settings > Accessibility"
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE)
            ?: return "error: WhatsApp is not installed"
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)

        val searchButton = waitForNode { root -> findByDescription(root, "Search") }
            ?: return "error: WhatsApp search button not found"
        clickNode(searchButton)

        val searchBox = waitForNode { root -> findFirstEditable(root) }
            ?: return "error: WhatsApp search box not found"
        setText(searchBox, contact)

        val contactRow = waitForNode { root -> findByExactText(root, contact) }
        if (contactRow == null) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            return "error: contact '$contact' not found in WhatsApp"
        }
        clickNode(contactRow)
        delay(800)

        val messageBox = waitForNode { root -> findFirstEditable(root) }
            ?: return "error: WhatsApp message box not found"
        setText(messageBox, message)
        delay(300)

        val sendButton = waitForNode { root -> findByDescription(root, "Send") }
            ?: return "error: WhatsApp send button not found"
        clickNode(sendButton)
        delay(800)

        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        return "ok: message sent to $contact on WhatsApp"
    }

    private suspend fun waitForNode(
        finder: (AccessibilityNodeInfo) -> AccessibilityNodeInfo?
    ): AccessibilityNodeInfo? {
        val deadline = System.currentTimeMillis() + STEP_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val root = LyraAccessibilityService.instance?.rootInActiveWindow
            if (root != null && root.packageName?.toString() == PACKAGE) {
                finder(root)?.let { return it }
            }
            delay(POLL_MS)
        }
        return null
    }

    private fun findNode(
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

    private fun findByDescription(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? =
        findNode(root) { node ->
            node.contentDescription?.toString()?.contains(text, ignoreCase = true) == true
        }

    private fun findByExactText(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? =
        findNode(root) { node ->
            node.text?.toString()?.trim()?.equals(text.trim(), ignoreCase = true) == true
        }

    private fun findFirstEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        findNode(root) { node ->
            node.className?.toString()?.contains("EditText") == true
        }

    private fun clickNode(node: AccessibilityNodeInfo) {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) {
            target = target.parent
        }
        (target ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun setText(node: AccessibilityNodeInfo, text: String) {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }
}
