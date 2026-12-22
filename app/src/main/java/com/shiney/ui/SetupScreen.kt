package com.shiney.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shiney.ShineyOverlayBus
import com.shiney.ai.ShineyApiStore
import com.shiney.ai.ShineySettings

@Composable
fun SetupScreen(
    refreshKey: Int,
    vm: ShineyViewModel,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    var permissionsTick by remember { mutableStateOf(0) }
    var micDenied by remember { mutableStateOf(false) }
    var notificationsDenied by remember { mutableStateOf(false) }

    var geminiInput by remember(refreshKey + permissionsTick) { mutableStateOf(vm.currentGeminiKey()) }
    var elevenLabsInput by remember(refreshKey + permissionsTick) { mutableStateOf(vm.currentElevenLabsKey()) }
    var voiceInput by remember(refreshKey + permissionsTick) { mutableStateOf(vm.currentVoiceId()) }
    var geminiModel by remember(refreshKey + permissionsTick) { mutableStateOf(vm.currentGeminiModel()) }
    var elevenLabsModel by remember(refreshKey + permissionsTick) { mutableStateOf(vm.currentElevenLabsModel()) }
    var style by remember(refreshKey + permissionsTick) { mutableStateOf(vm.currentOverlayStyle()) }
    var glow by remember(refreshKey + permissionsTick) { mutableStateOf(vm.currentNeonGlow()) }

    val micGranted = remember(refreshKey + permissionsTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }
    val notificationsGranted = remember(refreshKey + permissionsTick) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }
    val overlayGranted = remember(refreshKey + permissionsTick) { Settings.canDrawOverlays(context) }
    val accessibilityOn = remember(refreshKey + permissionsTick) { isAccessibilityEnabled(context) }
    val overlayRunning by ShineyOverlayBus.running.collectAsState()

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionsTick++
        micDenied = !granted
    }
    val notificationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionsTick++
        notificationsDenied = !granted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF070B18), Color(0xFF0C1222))))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Setup & Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = ShineyText
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDone) { Text("Done", color = ShineyCyan) }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "Permissions aur API keys. Sabse pehle permissions allow karo, phir keys paste karo.",
            color = ShineyMuted,
            style = MaterialTheme.typography.bodyMedium
        )

        Spacer(Modifier.height(20.dp))
        Text("Permissions", color = ShineyText, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))

        PermissionCard(
            icon = Icons.Filled.Notifications,
            title = "Microphone",
            subtitle = "Voice input aur live listening",
            granted = micGranted,
            actionText = when {
                micGranted -> "Open app settings"
                micDenied -> "Open settings"
                else -> "Allow microphone"
            },
            onClick = {
                when {
                    micGranted || micDenied -> openAppDetails(context)
                    else -> micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        )
        Spacer(Modifier.height(10.dp))

        PermissionCard(
            icon = Icons.Filled.Star,
            title = "Display over other apps",
            subtitle = "Floating orb / character avatar + neon glow",
            granted = overlayGranted,
            actionText = if (overlayGranted) "Open overlay settings" else "Enable overlay",
            onClick = { openOverlaySettings(context) }
        )
        Spacer(Modifier.height(10.dp))

        PermissionCard(
            icon = Icons.Filled.Settings,
            title = "Accessibility service",
            subtitle = "Read screen, tap, type, scroll, back/home",
            granted = accessibilityOn,
            actionText = if (accessibilityOn) "Open accessibility settings" else "Enable accessibility",
            onClick = { openAccessibilitySettings(context) }
        )
        Spacer(Modifier.height(10.dp))

        PermissionCard(
            icon = Icons.Filled.Notifications,
            title = "Notifications",
            subtitle = "Overlay and service status",
            granted = notificationsGranted,
            actionText = when {
                notificationsGranted -> "Open notification settings"
                notificationsDenied -> "Open settings"
                else -> "Allow notifications"
            },
            onClick = {
                when {
                    notificationsGranted || notificationsDenied -> openNotificationSettings(context)
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                        notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else -> openNotificationSettings(context)
                }
            }
        )

        Spacer(Modifier.height(24.dp))
        Text("Gemini AI brain", color = ShineyText, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = ShineySurface.copy(alpha = 0.86f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
        ) {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = geminiInput,
                    onValueChange = { geminiInput = it },
                    label = { Text("Gemini API key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = {
                        Text(
                            text = "Paste key, trim hoke save hoga. Default model: ${ShineyApiStore.DEFAULT_GEMINI_MODEL}.",
                            color = ShineyMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                Text("Model", color = ShineyMuted, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = geminiModel == ShineyApiStore.DEFAULT_GEMINI_MODEL,
                        onClick = { geminiModel = ShineyApiStore.DEFAULT_GEMINI_MODEL },
                        label = { Text("gemini-2.5-flash") }
                    )
                    FilterChip(
                        selected = geminiModel == ShineyApiStore.FALLBACK_GEMINI_MODEL,
                        onClick = { geminiModel = ShineyApiStore.FALLBACK_GEMINI_MODEL },
                        label = { Text("gemini-2.0-flash") }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "2.0-flash fallback hai; 404/400 par brain usay try karta hai.",
                    color = ShineyMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("ElevenLabs voice", color = ShineyText, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = ShineySurface.copy(alpha = 0.86f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
        ) {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = elevenLabsInput,
                    onValueChange = { elevenLabsInput = it },
                    label = { Text("ElevenLabs API key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = {
                        Text(
                            text = "Primary voice; blank key par Android TTS fallback use hota hai.",
                            color = ShineyMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
                Spacer(Modifier.height(12.dp))
                Text("Voice ID", color = ShineyMuted, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = voiceInput == ShineyApiStore.DEFAULT_FEMALE_VOICE_ID,
                        onClick = { voiceInput = ShineyApiStore.DEFAULT_FEMALE_VOICE_ID },
                        label = { Text("Anika (default female)") }
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = voiceInput,
                        onValueChange = { voiceInput = it },
                        label = { Text("Custom Voice ID") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text("Model", color = ShineyMuted, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = elevenLabsModel == ShineyApiStore.ELEVENLABS_MULTILINGUAL,
                        onClick = { elevenLabsModel = ShineyApiStore.ELEVENLABS_MULTILINGUAL },
                        label = { Text("multilingual v2") }
                    )
                    FilterChip(
                        selected = elevenLabsModel == ShineyApiStore.ELEVENLABS_FLASH,
                        onClick = { elevenLabsModel = ShineyApiStore.ELEVENLABS_FLASH },
                        label = { Text("flash v2.5") }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Default: eleven_multilingual_v2. Flash is faster/cheaper.",
                    color = ShineyMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Overlay appearance", color = ShineyText, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = ShineySurface.copy(alpha = 0.86f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Style", color = ShineyMuted, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StyleOption(
                        selected = style == ShineySettings.STYLE_ORB,
                        title = "Live Orb",
                        subtitle = "Draggable glowing orb",
                        modifier = Modifier.weight(1f),
                        onClick = { style = ShineySettings.STYLE_ORB }
                    )
                    StyleOption(
                        selected = style == ShineySettings.STYLE_CHARACTER,
                        title = "Character Avatar",
                        subtitle = "Compact animated avatar",
                        modifier = Modifier.weight(1f),
                        onClick = { style = ShineySettings.STYLE_CHARACTER }
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "Neon edge glow", color = ShineyText, modifier = Modifier.weight(1f))
                    Switch(checked = glow, onCheckedChange = { glow = it })
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Style/glow badalne ke liye overlay ko baar start karo.",
                    color = ShineyMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = {
                vm.saveGeminiKey(geminiInput)
                vm.saveElevenLabsKey(elevenLabsInput)
                vm.saveVoiceId(voiceInput)
                vm.saveGeminiModel(geminiModel)
                vm.saveElevenLabsModel(elevenLabsModel)
                vm.saveOverlayStyle(style)
                vm.saveNeonGlow(glow)
                Toast.makeText(context, "Shiney settings save ho gaye", Toast.LENGTH_SHORT).show()
                onDone()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ShineyPurple)
        ) {
            Text("Save settings", color = Color.White, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(12.dp))
        if (overlayRunning) {
            Text(
                text = "Overlay abhi running hai — nayi style lagane ke liye overlay ko stop/start karo.",
                color = ShineyGold,
                style = MaterialTheme.typography.labelSmall
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    actionText: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = ShineySurface.copy(alpha = 0.86f),
        border = BorderStroke(1.dp, if (granted) ShineyEmerald.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.08f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (granted) ShineyEmerald else ShineyCyan,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = ShineyText, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = ShineyMuted, style = MaterialTheme.typography.labelSmall)
                Text(actionText, color = if (granted) ShineyEmerald else ShineyGold, style = MaterialTheme.typography.labelSmall)
            }
            Surface(
                shape = CircleShape,
                color = if (granted) ShineyEmerald.copy(alpha = 0.15f) else ShineyGold.copy(alpha = 0.15f),
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Text(
                    text = if (granted) "On" else "Off",
                    color = if (granted) ShineyEmerald else ShineyGold,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun StyleOption(
    selected: Boolean,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) ShineyPurple.copy(alpha = 0.22f) else ShineySurfaceHigh.copy(alpha = 0.7f),
        border = BorderStroke(2.dp, if (selected) ShineyPurple else Color.White.copy(alpha = 0.08f))
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = ShineyText,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = ShineyEmerald)
            }
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = ShineyMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.contains(context.packageName, ignoreCase = true)
}

private fun openOverlaySettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "Overlay settings nahi khuli", Toast.LENGTH_SHORT).show() }
}

private fun openAccessibilitySettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun openAppDetails(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "App settings nahi khuli", Toast.LENGTH_SHORT).show() }
}

