package com.lyra.assistant.actions

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import com.lyra.assistant.ui.LyraOverlayBus

/**
 * Modular SENTRY Phase 1 Capability Registry (lightweight, zero external deps).
 * New capabilities can be plugged in without modifying the router or UI.
 */
data class Capability(
    val id: Int,
    val code: String,
    val requiresApproval: Boolean = false,
    val matches: (String) -> Boolean,
    val execute: (Context, String) -> String
)

object CapabilityRegistry {

    @Volatile
    private var torchOn: Boolean = false

    private val bankingKeywords = listOf(
        "paytm", "phonepe", "googlepay", "gpay", "bhim", "yono", "sbi",
        "hdfc", "icici", "axis", "kotak", "netbanking", "mobilebanking",
        "cred", "pnb", "bob", "canara", "indusind", "unionbank", "idfc"
    )

    /** Permanently excludes banking & payment apps from screen reading. */
    fun isBlockedBankingPackage(packageName: String?): Boolean {
        val pkg = packageName?.lowercase().orEmpty()
        if (pkg.isEmpty()) return false
        return bankingKeywords.any { pkg.contains(it) }
    }

    /** Marks destructive, messaging, or external-script actions for explicit approval. */
    fun isHighImpactAction(rawText: String): Boolean {
        val lower = rawText.lowercase().trim()
        return lower.contains("delete ") ||
            lower.contains("uninstall ") ||
            lower.contains("factory reset") ||
            lower.contains("format ") ||
            lower.contains("run script") ||
            lower.contains("execute script") ||
            lower.contains("delete all")
    }

    private val capabilities: List<Capability> = listOf(
        // #12 STOP_ALL kill-switch (highest priority)
        Capability(
            id = 12,
            code = "STOP_ALL",
            matches = { q ->
                q == "stop all" || q == "stop" || q == "abort" ||
                    q.contains("chup ho") || q.contains("emergency stop") ||
                    q.contains("sab band") || q.contains("band karo sab")
            },
            execute = { _, _ ->
                LyraOverlayBus.stopAllCounter.value += 1
                LyraOverlayBus.muted.value = true
                LyraOverlayBus.continuousMode.value = false
                "Stopped all active voice and tasks."
            }
        ),

        // #31 / #94 Screenshot (routed BEFORE media/Spotify fallback)
        Capability(
            id = 31,
            code = "SCREENSHOT",
            matches = { q ->
                q.contains("screenshot") || q.contains("screen shot") ||
                    q.contains("capture screen")
            },
            execute = { _, _ ->
                val acc = LyraAccessibilityService.instance
                if (acc != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val ok = acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                    if (ok) "Screenshot le liya!" else "Screenshot failed — check Accessibility settings."
                } else {
                    "Screenshot lene ke liye Settings > Accessibility mein Lyra enable karo."
                }
            }
        ),

        // #80 Toggle Voice Mode <-> Silent/Stealth Mode
        Capability(
            id = 80,
            code = "STEALTH_MODE",
            matches = { q ->
                q.contains("stealth mode") || q.contains("silent mode") ||
                    q.contains("voice mode") || q.contains("chup mode")
            },
            execute = { _, q ->
                val enableStealth = q.contains("stealth") || q.contains("silent") || q.contains("chup")
                LyraOverlayBus.stealthMode.value = enableStealth
                if (enableStealth) "Stealth mode ON — ab replies silent rahenge."
                else "Voice mode ON — ab bol kar reply dungi."
            }
        ),

        // #5 System health check (battery, RAM, storage, temperature)
        Capability(
            id = 5,
            code = "SYSTEM_HEALTH",
            matches = { q ->
                q.contains("battery") || q.contains("ram ") || q == "ram" ||
                    q.contains("storage") || q.contains("temperature") ||
                    q.contains("system health") || q.contains("phone status") ||
                    q.contains("device status")
            },
            execute = { ctx, _ -> buildSystemHealthSummary(ctx) }
        ),

        // #98 SENTRY_CORE status check
        Capability(
            id = 98,
            code = "SENTRY_CORE",
            matches = { q ->
                q.contains("sentry status") || q.contains("sentry core") ||
                    q.contains("node status") || q.contains("system check")
            },
            execute = { ctx, _ ->
                val acc = if (LyraAccessibilityService.instance != null) "ON" else "OFF"
                val live = if (LyraOverlayBus.liveConnected.value) "LIVE" else "VOICE"
                val mode = if (LyraOverlayBus.stealthMode.value) "Silent" else "Voice"
                "SENTRY OK • Accessibility: $acc • Mode: $live/$mode • ${buildSystemHealthSummary(ctx)}"
            }
        ),

        // #6 / #46 Flashlight quick toggle
        Capability(
            id = 46,
            code = "FLASHLIGHT",
            matches = { q ->
                q.contains("flashlight") || q.contains("torch") || q.contains("light ")
            },
            execute = { ctx, q -> LyraDeviceController.toggleTorch(ctx, q) }
        ),

        // #46 DND quick panel
        Capability(
            id = 46,
            code = "DND_PANEL",
            matches = { q ->
                q.contains("dnd") || q.contains("do not disturb")
            },
            execute = { ctx, _ ->
                runCatching {
                    ctx.startActivity(
                        Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    "Do Not Disturb settings khol diya."
                }.getOrElse { "DND settings nahi khul paayi." }
            }
        )
    )

    fun dispatch(context: Context, rawText: String): String? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()

        // Safety gate for high-impact actions
        if (isHighImpactAction(lower)) {
            return "[PENDING_APPROVAL] Yeh sensitive action hai ('$trimmed'). Confirm karne ke liye app se approve karo."
        }

        val cap = capabilities.firstOrNull { it.matches(lower) } ?: return null
        return if (cap.requiresApproval) {
            "[PENDING_APPROVAL] ${cap.code} needs approval before running."
        } else {
            cap.execute(context, lower)
        }
    }

    private fun buildSystemHealthSummary(context: Context): String {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempTenths / 10f

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val availMb = mi.availMem / (1024L * 1024L)
        val totalMb = mi.totalMem / (1024L * 1024L)

        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = stat.availableBytes / (1024L * 1024L * 1024L)

        val batLabel = if (pct >= 0) "$pct%${if (charging) " charging" else ""}" else "N/A"
        return "Battery $batLabel (${tempC}°C), RAM $availMb/$totalMb MB free, Storage $freeGb GB free."
    }

    private fun toggleFlashlight(context: Context, lower: String): String {
        val turnOff = lower.contains("off") || lower.contains("band") || lower.contains("close")
        val turnOn = lower.contains("on") || lower.contains("chalu") || lower.contains("jala")
        val target = when {
            turnOff -> false
            turnOn -> true
            else -> !torchOn
        }
        return runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Is phone par flash available nahi hai."
            cm.setTorchMode(camId, target)
            torchOn = target
            if (target) "Flashlight ON kar di!" else "Flashlight OFF kar di!"
        }.getOrElse { "Flashlight toggle nahi ho paayi: ${it.message}" }
    }
}
