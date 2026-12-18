package com.lyra.assistant.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lyra.assistant.overlay.LyraOverlayService
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class LyraState { IDLE, THINKING, AUTOMATING, LISTENING, SPEAKING }

fun LyraState.label(): String = when (this) {
    LyraState.IDLE -> "Hello, main yahin hoon"
    LyraState.THINKING -> "Soch rahi hai..."
    LyraState.AUTOMATING -> "Kaam kar rahi hoon..."
    LyraState.LISTENING -> "Sun rahi hai..."
    LyraState.SPEAKING -> "Bol rahi hai..."
}

@Composable
fun LyraDashboardScreen(
    state: LyraState,
    hasKey: Boolean,
    lastReply: String,
    notice: String?,
    sparks: Int,
    overlayRunning: Boolean,
    onStartListening: () -> Unit,
    onSendText: (String) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onNoticeShown: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(!hasKey) }
    val now = Calendar.getInstance()
    val context = LocalContext.current

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartListening()
    }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(4000)
            onNoticeShown()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LyraBackground)
    ) {
        TopBar(sparks = sparks, onMenuClick = { showSettings = true })

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = greetingFor(now.get(Calendar.HOUR_OF_DAY)),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = LyraText,
                modifier = Modifier.padding(vertical = 16.dp)
            )
            AvatarPlaceholder()
            Spacer(Modifier.height(16.dp))
            StatusPill(state.label())
            Spacer(Modifier.height(16.dp))

            if (lastReply.isNotBlank()) {
                ReplyCard(lastReply)
                Spacer(Modifier.height(16.dp))
            }
            if (notice != null) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LyraCyan,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            QuickActionRow()
            Spacer(Modifier.height(16.dp))
            InfoCardRow(now)
            Spacer(Modifier.height(16.dp))
        }

        ChatInputBar(
            value = input,
            onValueChange = { input = it },
            onSend = {
                if (input.isNotBlank()) {
                    onSendText(input)
                    input = ""
                }
            },
            onMicClick = {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    onStartListening()
                } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        )
    }

    if (showSettings) {
        SettingsDialog(
            overlayRunning = overlayRunning,
            onDismiss = { showSettings = false },
            onSaveKey = { key ->
                onSaveApiKey(key)
                showSettings = false
            },
            onToggleOverlay = { toggleOverlay(context, overlayRunning) }
        )
    }
}

private fun toggleOverlay(context: Context, running: Boolean) {
    if (!Settings.canDrawOverlays(context)) {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        )
    } else if (running) {
        LyraOverlayService.stop(context)
    } else {
        LyraOverlayService.start(context)
    }
}

fun greetingFor(hour: Int): String = when {
    hour < 12 -> "Good morning"
    hour < 17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
private fun TopBar(sparks: Int, onMenuClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onMenuClick) {
            Icon(Icons.Filled.Menu, contentDescription = "Settings", tint = LyraText)
        }
        Text(
            text = "Lyra",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = LyraCyan
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { }) {
                Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = LyraText)
            }
            SparksBadge(count = sparks)
        }
    }
}

@Composable
private fun SparksBadge(count: Int) {
    Surface(
        shape = RoundedCornerShape(50),
        color = LyraSurfaceVariant,
        border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.6f))
    ) {
        Text(
            text = "✨ $count Sparks",
            style = MaterialTheme.typography.labelLarge,
            color = LyraText,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun AvatarPlaceholder() {
    Box(
        modifier = Modifier
            .size(200.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(LyraPurple.copy(alpha = 0.6f), LyraBackground)
                )
            )
            .border(2.dp, LyraCyan, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "LYRA",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = LyraText
        )
    }
}

@Composable
private fun StatusPill(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = LyraSurfaceVariant,
        border = BorderStroke(1.dp, LyraCyan.copy(alpha = 0.4f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = LyraText,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun ReplyCard(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = LyraSurface,
        border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = LyraText,
            modifier = Modifier.padding(14.dp)
        )
    }
}

@Composable
private fun QuickActionRow() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        listOf("🎵 Gaane", "📚 Padhai", "✍️ Journal").forEach { label ->
            OutlinedButton(onClick = { }, shape = RoundedCornerShape(50)) {
                Text(text = label, color = LyraText)
            }
        }
    }
}

@Composable
private fun InfoCardRow(now: Calendar) {
    val dateLabel = SimpleDateFormat("EEE, MMM", Locale.ENGLISH).format(now.time)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        InfoCard(
            title = "Mausam",
            value = "--°",
            subtitle = "Coming soon",
            modifier = Modifier.weight(1f)
        )
        InfoCard(
            title = "Aaj",
            value = now.get(Calendar.DAY_OF_MONTH).toString(),
            subtitle = dateLabel,
            modifier = Modifier.weight(1f)
        )
        InfoCard(
            title = "Mood",
            value = "Sab badhiya",
            subtitle = "Coming soon",
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InfoCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = LyraSurface,
        border = BorderStroke(1.dp, LyraSurfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelMedium, color = LyraMuted)
            Spacer(Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = LyraText
            )
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = LyraMuted)
        }
    }
}

@Composable
private fun ChatInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onMicClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Lyra se kuch bhi poochho...", color = LyraMuted) },
            shape = RoundedCornerShape(50),
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = onSend) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = LyraCyan)
                }
            }
        )
        Spacer(Modifier.width(8.dp))
        FilledIconButton(onClick = onMicClick) {
            Icon(Icons.Filled.Mic, contentDescription = "Voice input")
        }
    }
}

@Composable
private fun SettingsDialog(
    overlayRunning: Boolean,
    onDismiss: () -> Unit,
    onSaveKey: (String) -> Unit,
    onToggleOverlay: () -> Unit
) {
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column {
                Text(
                    text = "Gemini API key Google AI Studio se lo aur yahan paste karo. Ye phone par encrypted save hogi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LyraMuted
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    singleLine = true,
                    label = { Text("API key") }
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onToggleOverlay, shape = RoundedCornerShape(50)) {
                    Text(
                        text = if (overlayRunning) "Floating avatar band karo" else "Floating avatar chalu karo",
                        color = LyraText
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (key.isNotBlank()) onSaveKey(key) }) {
                Text("Save key")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
