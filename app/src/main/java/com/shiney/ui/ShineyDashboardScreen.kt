package com.shiney.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shiney.ShineyMessage
import com.shiney.ShineyState
import com.shiney.overlay.ShineyOverlayService
import java.util.Calendar
import kotlinx.coroutines.delay

@Composable
fun ShineyDashboardScreen(
    state: ShineyState,
    overlayRunning: Boolean,
    messages: List<ShineyMessage>,
    notice: String?,
    hasGeminiKey: Boolean,
    characterMode: Boolean,
    refreshKey: Int,
    onSendCommand: (String) -> Unit,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenYaadein: () -> Unit,
    onNoticeShown: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var pendingOverlayStart by remember { mutableStateOf(false) }
    var permissionsTick by remember { mutableStateOf(0) }
    val context = LocalContext.current
    val chatFocus = remember { FocusRequester() }

    val micGranted = remember(refreshKey + permissionsTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }
    val overlayGranted = remember(refreshKey + permissionsTick) { Settings.canDrawOverlays(context) }
    val accessibilityOn = remember(refreshKey + permissionsTick) { isAccessibilityEnabled(context) }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionsTick++
        if (granted) {
            if (pendingOverlayStart) {
                pendingOverlayStart = false
                if (Settings.canDrawOverlays(context)) ShineyOverlayService.start(context)
                else openOverlaySettings(context)
            } else if (state != ShineyState.LISTENING) {
                onStartListening()
            }
        }
    }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(4000)
            onNoticeShown()
        }
    }

    val onMicClick: () -> Unit = {
        if (micGranted) {
            if (state == ShineyState.LISTENING) onStopListening() else onStartListening()
        } else {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val onOverlayToggle: (Boolean) -> Unit = { enabled ->
        if (enabled) {
            when {
                !overlayGranted -> openOverlaySettings(context)
                !micGranted -> {
                    pendingOverlayStart = true
                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                else -> ShineyOverlayService.start(context)
            }
        } else {
            ShineyOverlayService.stop(context)
        }
    }

    val onAccessibilityToggle: (Boolean) -> Unit = {
        // Accessibility must be switched on/off in system settings.
        openAccessibilitySettings(context)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF070B18), Color(0xFF0C1222))))
    ) {
        TopBar(
            hasGeminiKey = hasGeminiKey,
            onOpenSetup = onOpenSetup,
            onNotifications = { openNotificationSettings(context) }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = greeting(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = ShineyText
            )
            Spacer(Modifier.height(14.dp))

            PreviewCard(
                state = state,
                characterMode = characterMode,
                overlayRunning = overlayRunning
            )

            Spacer(Modifier.height(14.dp))
            StatusCard(state = state)

            if (!hasGeminiKey) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0x33FFFFB020),
                    border = BorderStroke(1.dp, ShineyAmber.copy(alpha = 0.6f))
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Gemini API key missing", color = ShineyGold, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Add your Gemini key in Setup to unlock the AI brain and phone automation.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ShineyText
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onOpenSetup) { Text("Open Setup", color = ShineyCyan) }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = ShineySurface.copy(alpha = 0.86f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Quick controls", color = ShineyText, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    ToggleRow(
                        title = "Live overlay",
                        subtitle = if (overlayRunning) "Running — tap the orb to pause" else "Floating orb or character avatar",
                        checked = overlayRunning,
                        onCheckedChange = onOverlayToggle,
                        icon = Icons.Filled.Star
                    )
                    ToggleRow(
                        title = "Accessibility service",
                        subtitle = if (accessibilityOn) "Enabled — screen control ready" else "Turn on to tap, type and scroll apps",
                        checked = accessibilityOn,
                        onCheckedChange = onAccessibilityToggle,
                        icon = Icons.Filled.Settings
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickChip("Open WhatsApp", { onSendCommand("Open WhatsApp") }, Modifier.weight(1f))
                quickChip("Scroll down", { onSendCommand("Scroll down") }, Modifier.weight(1f))
                quickChip("Go home", { onSendCommand("Go home") }, Modifier.weight(1f))
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickChip("Yaadein", { onOpenYaadein() }, Modifier.weight(1f))
                quickChip("Screenshot", { onSendCommand("Take screenshot") }, Modifier.weight(1f))
            }

            Spacer(Modifier.height(20.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Conversation",
                    color = ShineyText,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { }
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${messages.size} messages",
                    color = ShineyMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(Modifier.height(8.dp))

            if (messages.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ShineySurface.copy(alpha = 0.7f)
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Text("No conversation yet", color = ShineyText, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Tap the mic or type a command. Shiney listens, thinks and replies in Hinglish.",
                            color = ShineyMuted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                messages.forEach { message ->
                    MessageBubble(message = message)
                }
            }

            if (notice != null) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x3338E1F5),
                    border = BorderStroke(1.dp, ShineyCyan.copy(alpha = 0.5f))
                ) {
                    Text(text = notice, color = ShineyCyan, modifier = Modifier.padding(14.dp))
                }
            }

            Spacer(Modifier.height(24.dp))
        }

        ChatInputBar(
            value = input,
            onValueChange = { input = it },
            onSend = {
                if (input.isNotBlank()) {
                    onSendCommand(input.trim())
                    input = ""
                }
            },
            onMicClick = onMicClick,
            isListening = state == ShineyState.LISTENING,
            focusRequester = chatFocus
        )
    }
}

@Composable
private fun TopBar(
    hasGeminiKey: Boolean,
    onOpenSetup: () -> Unit,
    onNotifications: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(ShineyCyan, ShineyPurple)))
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "Shiney",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = ShineyText
        )
        Spacer(Modifier.weight(1f))
        if (!hasGeminiKey) {
            Text(text = "Setup needed", color = ShineyGold, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.width(8.dp))
        }
        IconButton(onClick = onOpenSetup) {
            Icon(Icons.Filled.Settings, contentDescription = "Setup", tint = ShineyText)
        }
        IconButton(onClick = onNotifications) {
            Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = ShineyText)
        }
    }
}

@Composable
private fun PreviewCard(
    state: ShineyState,
    characterMode: Boolean,
    overlayRunning: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        color = ShineySurface.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().height(240.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(280.dp)
                        .clip(CircleShape)
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    stateColor(state).copy(alpha = 0.35f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                if (characterMode) {
                    ShineyCharacterAvatar(state = state, sizeDp = 220.dp)
                } else {
                    ShineyLiveOrb(state = state, sizeDp = 220.dp)
                }
            }
            Text(
                text = if (characterMode) "Character avatar" else "Live orb",
                color = ShineyMuted,
                style = MaterialTheme.typography.labelSmall
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (overlayRunning) "Overlay is live" else "Overlay is off",
                color = if (overlayRunning) ShineyEmerald else ShineyMuted,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun StatusCard(state: ShineyState) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = ShineySurface.copy(alpha = 0.8f),
        border = BorderStroke(1.dp, stateColor(state).copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(stateColor(state))
            )
            Spacer(Modifier.width(10.dp))
            Text(text = state.label(), color = ShineyText, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = if (state == ShineyState.LISTENING) Icons.Filled.Notifications else Icons.Filled.Star,
                contentDescription = null,
                tint = stateColor(state),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = ShineyCyan, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = ShineyText, fontWeight = FontWeight.SemiBold)
            Text(text = subtitle, color = ShineyMuted, style = MaterialTheme.typography.labelSmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun quickChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = ShineySurfaceHigh,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(text = label, color = ShineyText, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun MessageBubble(message: ShineyMessage) {
    val isUser = message is ShineyMessage.UserText
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.88f),
            shape = RoundedCornerShape(20.dp),
            color = if (isUser) ShineyCyan.copy(alpha = 0.16f) else ShineySurfaceHigh,
            border = BorderStroke(
                1.dp,
                if (isUser) ShineyCyan.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f)
            )
        ) {
            Text(text = message.text, color = ShineyText, modifier = Modifier.padding(14.dp))
        }
    }
}

@Composable
private fun ChatInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onMicClick: () -> Unit,
    isListening: Boolean,
    focusRequester: FocusRequester
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(50),
        color = ShineySurface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, ShineyPurple.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onMicClick) {
                Icon(
                    imageVector = if (isListening) Icons.Filled.Close else Icons.Filled.Star,
                    contentDescription = if (isListening) "Stop listening" else "Use microphone",
                    tint = if (isListening) ShineyRed else ShineyCyan
                )
            }
            TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                placeholder = { Text(text = "Shiney se kuch bhi poochho...", color = ShineyMuted) },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedTextColor = ShineyText,
                    unfocusedTextColor = ShineyText,
                    cursorColor = ShineyCyan
                )
            )
            IconButton(onClick = onSend) {
                Icon(Icons.Filled.Send, contentDescription = "Send", tint = ShineyCyan)
            }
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
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "Notification settings nahi khuli", Toast.LENGTH_SHORT).show() }
}

private fun greeting(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        else -> "Good evening"
    }
}

private fun stateColor(state: ShineyState): Color = when (state) {
    ShineyState.IDLE -> ShineyCyan
    ShineyState.LISTENING -> ShineyBlue
    ShineyState.THINKING -> ShineyPurple
    ShineyState.SPEAKING -> ShineyPink
    ShineyState.ERROR -> ShineyRed
}

