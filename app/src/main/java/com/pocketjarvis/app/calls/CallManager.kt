package com.pocketjarvis.app.calls

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telecom.TelecomManager

object CallManager {
    @SuppressLint("MissingPermission")
    fun answerCall(context: Context): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                tm.acceptRingingCall()
                "ok: call answered"
            } else {
                "error: requires Android 8.0 or higher"
            }
        } catch (e: Exception) {
            "error: ${e.message}"
        }
    }

    @SuppressLint("MissingPermission")
    fun endCall(context: Context): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                tm.endCall()
                "ok: call ended"
            } else {
                "error: requires Android 9.0 or higher"
            }
        } catch (e: Exception) {
            "error: ${e.message}"
        }
    }
}
