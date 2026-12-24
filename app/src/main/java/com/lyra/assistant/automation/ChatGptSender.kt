package com.lyra.assistant.automation

import android.content.Context
import android.content.Intent
import com.lyra.assistant.actions.LyraAccessibilityService
import kotlinx.coroutines.delay

object ChatGptSender {

    private const val PACKAGE = "com.openai.chatgpt"
    private const val UI_TIMEOUT_MS = 8_000L
    private const val MAX_WAIT_MS = 240_000L
    private const val NO_STOP_GRACE_MS = 30_000L

    suspend fun generate(context: Context, prompt: String): String {
        if (LyraAccessibilityService.instance == null) {
            return "error: Lyra accessibility service is off. Enable it in Settings > Accessibility"
        }
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE)
            ?: return "error: ChatGPT is not installed"
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)

        val promptBox = UiHelpers.waitForNode(PACKAGE, UI_TIMEOUT_MS) { root ->
            UiHelpers.findFirstEditable(root)
        } ?: return "error: ChatGPT prompt box not found"
        UiHelpers.setText(promptBox, prompt)
        delay(500)

        val sendButton = UiHelpers.waitForNode(PACKAGE, UI_TIMEOUT_MS) { root ->
            UiHelpers.findByDescription(root, "Send")
        } ?: return "error: ChatGPT send button not found"
        UiHelpers.clickNode(sendButton)

        val start = System.currentTimeMillis()
        var sawGenerating = false
        while (System.currentTimeMillis() - start < MAX_WAIT_MS) {
            delay(2_000)
            val elapsed = System.currentTimeMillis() - start
            val root = LyraAccessibilityService.instance?.rootInActiveWindow
            val generating = root != null &&
                root.packageName?.toString() == PACKAGE &&
                UiHelpers.findByDescription(root, "Stop") != null
            if (generating) sawGenerating = true
            if (sawGenerating && !generating) {
                tapDownload()
                return "ok: ChatGPT finished generating the image"
            }
            if (!sawGenerating && elapsed > NO_STOP_GRACE_MS) {
                tapDownload()
                return "ok: prompt sent to ChatGPT, check the app for the result"
            }
        }
        return "error: ChatGPT was still generating after 4 minutes"
    }

    private suspend fun tapDownload() {
        val button = UiHelpers.waitForNode(PACKAGE, 6_000L) { root ->
            UiHelpers.findByDescription(root, "Download")
        } ?: return
        UiHelpers.clickNode(button)
        delay(1_500)
    }
}
