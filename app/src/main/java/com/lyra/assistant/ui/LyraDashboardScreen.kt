package com.lyra.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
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
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class LyraState { IDLE, THINKING, LISTENING, SPEAKING }

fun LyraState.label(): String = when (this) {
    LyraState.IDLE -> "Hello, main yahin hoon"
    LyraState.THINKING -> "Soch rahi hai..."
    LyraState.LISTENING -> "Sun rahi hai..."
    LyraState.SPEAKING -> "Bol rahi hai..."
}

@Composable
fun LyraDashboardScreen(
    state: LyraState,
    hasKey: Boolean,
    lastReply: String,
    notice: String?,
    onStartListening: () -> Unit,
    onSendText: (String) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onNoticeShown: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var showKeyDialog by remember { mutableStateOf(!hasKey) }
    var pendingSaveCheck by remember { mutableStateOf(false) }
    var localNotice by remember { mutableStateOf<String?>(null) }
    var localNoticeIsError by remember { mutableStateOf(false) }

    val now = Calendar.getInstance()
    val context = LocalContext.current

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartListening()
    }

    // Open the API key dialog automatically if the key is missing or cleared.
    LaunchedEffect(hasKey) {
        if (!hasKey && !pendingSaveCheck) {
            showKeyDialog = true
        }
    }

    // Verify whether the save actually updated hasKey and show clear feedback.
    LaunchedEffect(pendingSaveCheck, hasKey) {
        if (!pendingSaveCheck) return@LaunchedEffect
        if (hasKey) {
            if (notice == null) {
                localNotice = "API key saved successfully!"
                localNoticeIsError = false
            }
            pendingSaveCheck = false
        } else {
            delay(350)
            if (notice == null) {
                localNotice = "API key save nahi ho payi. Dobara try karo."
                localNoticeIsError = true
                showKeyDialog = true
            }
            pendingSaveCheck = false
        }
    }

    // Clear parent notices after 4 seconds (and hide fallback localNotice when parent sends one).
    LaunchedEffect(notice) {
        if (notice != null) {
            localNotice = null
            delay(4000)
            onNoticeShown()
        }
    }

    LaunchedEffect(localNotice) {
        if (localNotice != null) {
            delay(4000)
            localNotice = null
        }
    }

    val activeNotice = notice ?: localNotice

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LyraBackground)
    ) {
        TopBar(onMenuClick = { showKeyDialog = true })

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
            StatusPill(
                label = if (hasKey) state.label() else "API key missing — tap menu to add"
            )
            Spacer(Modifier.height(16.dp))

            if (activeNotice != null) {
                NoticeBanner(
                    text = activeNotice,
                    isError = notice == null && localNoticeIsError
                )
                Spacer(Modifier.height(12.dp))
            }

            if (lastReply.isNotBlank()) {
                ReplyCard(lastReply)
                Spacer(Modifier.height(16.dp))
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

    if (showKeyDialog) {
        ApiKeyDialog(
            onDismiss = { showKeyDialog = false },
            onSave = { rawKey ->
                val cleaned = rawKey.trim()
                if (cleaned.isNotEmpty()) {
                    onSaveApiKey(cleaned)
                    pendingSaveCheck = true
                    showKeyDialog = false
                }
            }
        )
    }
}

fun greetingFor(hour: Int): String = when {
    hour < 12 -> "Good morning"
    hour < 17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
private fun TopBar(onMenuClick: () -> Unit) {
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
            SparksBadge(count = 3)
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
private fun NoticeBanner(text: String, isError: Boolean) {
    val borderColor = if (isError) MaterialTheme.colorScheme.error else LyraCyan
    val textColor = if (isError) MaterialTheme.colorScheme.error else LyraCyan
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = LyraSurface,
        border = BorderStroke(1.dp, borderColor.copy(alpha = 0.7f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = textColor,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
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
private fun ApiKeyDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var key by remember { mutableStateOf("") }
    val trimmedKey = key.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gemini API key") },
        text = {
            Column {
                Text(
                    text = "Google AI Studio se free key lo aur yahan paste karo. Ye phone ke private app storage mein save hogi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LyraMuted
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("API key") },
                    placeholder = { Text("AIza...") }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(trimmedKey) },
                enabled = trimmedKey.isNotEmpty()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
