package com.lyra.assistant.ui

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
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class LyraState { IDLE, LISTENING, SPEAKING }

fun LyraState.label(): String = when (this) {
    LyraState.IDLE -> "Hello, main yahin hoon"
    LyraState.LISTENING -> "Sun rahi hai..."
    LyraState.SPEAKING -> "Bol rahi hai..."
}

@Composable
fun LyraDashboardScreen(state: LyraState = LyraState.IDLE) {
    var input by remember { mutableStateOf("") }
    val now = Calendar.getInstance()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LyraBackground)
    ) {
        TopBar()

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
            QuickActionRow()
            Spacer(Modifier.height(16.dp))
            InfoCardRow(now)
            Spacer(Modifier.height(16.dp))
        }

        ChatInputBar(
            value = input,
            onValueChange = { input = it },
            onSend = { input = "" } // Sending to LyraBrain is wired in Stage 3.
        )
    }
}

fun greetingFor(hour: Int): String = when {
    hour < 12 -> "Good morning"
    hour < 17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
private fun TopBar() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = { }) {
            Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = LyraText)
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
    onSend: () -> Unit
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
        FilledIconButton(onClick = { }) {
            Icon(Icons.Filled.Mic, contentDescription = "Voice input")
        }
    }
}
