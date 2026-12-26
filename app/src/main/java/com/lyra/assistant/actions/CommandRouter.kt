package com.lyra.assistant.actions

import android.content.Context

/**
 * Local-first command router: checks CapabilityRegistry, LyraDeviceController & PhoneActions
 * (0 ms API latency) before falling back to LyraAgentRouter / Gemini (returns null).
 */
object CommandRouter {
    fun route(context: Context, rawText: String): String? {
        CapabilityRegistry.dispatch(context, rawText)?.let { return it }
        LyraDeviceController.tryExecute(context, rawText)?.let { return it }
        return PhoneActions.tryExecute(context, rawText)
    }
}
