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
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lyra.assistant.R
import android.graphics.BitmapFactory
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    lastImage: String?,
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

    val onMicClick: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) onStartListening() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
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
            .drawBehind { drawGrid() }
    ) {

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = greetingFor(now.get(Calendar.HOUR_OF_DAY)),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = LyraText,
                modifier = Modifier.padding(top = 8.dp)
            )
            AvatarHero(state)
            StatusPill(state.label())
            Spacer(Modifier.height(12.dp))

            if (lastReply.isNotBlank()) {
                ReplyCard(lastReply)
                Spacer(Modifier.height(12.dp))
            }
            if (lastImage != null) {
                ImageCard(lastImage)
                Spacer(Modifier.height(12.dp))
            }
            if (notice != null) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LyraCyan,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            Spacer(Modifier.height(12.dp))
            LiveOrb(
                state = state,
                size = 210.dp,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            }

            QuickActionRow()
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    if (Settings.canDrawOverlays(context)) {
                        LyraOverlayService.start(context)
                    } else {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
                shape = RoundedCornerShape(50)
            ) {
                Text(text = "✨ Launch Live Orb", color = LyraCyan)
            }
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
            }
        )
        BottomNavBar(onMicClick = onMicClick)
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

private fun DrawScope.drawGrid() {
    val step = 48.dp.toPx()
    val lineColor = LyraCyan.copy(alpha = 0.05f)
    var x = 0f
    while (x <= size.width) {
        drawLine(color = lineColor, start = Offset(x, 0f), end = Offset(x, size.height), strokeWidth = 1f)
        x += step
    }
    var y = 0f
    while (y <= size.height) {
        drawLine(color = lineColor, start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = 1f)
        y += step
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
            style = MaterialTheme.typography.headlineSmall.copy(
                brush = Brush.horizontalGradient(listOf(LyraCyan, LyraPurple))
            ),
            fontWeight = FontWeight.Bold
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { }) {
                Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = LyraText)
            }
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
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = Color(0xFFFFC857),
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "$count Sparks",
                style = MaterialTheme.typography.labelLarge,
                color = LyraText
            )
        }
    }
}

@Composable
private fun AvatarHero(state: LyraState) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val infiniteTransition = rememberInfiniteTransition(label = "lyra_alive")
        val floatY by infiniteTransition.animateFloat(
            initialValue = -10f,
            targetValue = 10f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "floatY"
        )
        val breatheScale by infiniteTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.09f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "breatheScale"
        )
        val glowAlpha by infiniteTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "glowAlpha"
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            // Dynamic glowing aura behind Lyra
            Box(
                modifier = Modifier
                    .size(260.dp)
                    .graphicsLayer {
                        scaleX = breatheScale * 1.15f
                        scaleY = breatheScale * 1.15f
                        alpha = glowAlpha
                    }
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(LyraCyan, LyraPurple.copy(alpha = 0.4f), androidx.compose.ui.graphics.Color.Transparent)
                        ),
                        shape = CircleShape
                    )
            )
            // Breathing + floating character
            Image(
                painter = painterResource(R.drawable.lyra_avatar),
                contentDescription = "Lyra avatar",
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationY = floatY
                        scaleX = breatheScale
                        scaleY = breatheScale
                    },
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center
            )
        }
    }
}

@Composable
private fun StatusPill(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = LyraSurfaceVariant,
        border = BorderStroke(1.dp, LyraCyan.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.GraphicEq,
                contentDescription = null,
                tint = LyraCyan,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = LyraText
            )
        }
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
private fun PillButton(icon: ImageVector, label: String, tint: Color) {
    Surface(
        onClick = { },
        shape = RoundedCornerShape(50),
        color = LyraSurface,
        border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge, color = LyraText)
        }
    }
}

@Composable
private fun QuickActionRow() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        PillButton(Icons.Filled.MusicNote, "Gaane", LyraPurple)
        PillButton(Icons.Filled.MenuBook, "Padhai", Color(0xFF4ADE80))
        PillButton(Icons.Filled.Edit, "Journal", Color(0xFFF5A623))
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
            icon = Icons.Filled.WbCloudy,
            iconTint = LyraCyan,
            value = "--°",
            subtitle = "Coming soon",
            modifier = Modifier.weight(1f)
        )
        InfoCard(
            title = "Aaj",
            icon = Icons.Filled.CalendarToday,
            iconTint = LyraCyan,
            value = now.get(Calendar.DAY_OF_MONTH).toString(),
            subtitle = dateLabel,
            modifier = Modifier.weight(1f)
        )
        InfoCard(
            title = "Mood",
            icon = Icons.Filled.Favorite,
            iconTint = Color(0xFFFF5C7A),
            value = "Sab badhiya",
            subtitle = "Coming soon",
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InfoCard(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = LyraSurface,
        border = BorderStroke(1.dp, LyraSurfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(text = title, style = MaterialTheme.typography.labelMedium, color = LyraMuted)
            }
            Spacer(Modifier.height(8.dp))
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
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(50),
        color = LyraSurface,
        border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { }) {
                Icon(Icons.Filled.AttachFile, contentDescription = "Attach", tint = LyraMuted)
            }
            TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Lyra se kuch bhi poochho...", color = LyraMuted) },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedTextColor = LyraText,
                    unfocusedTextColor = LyraText,
                    cursorColor = LyraCyan
                )
            )
            IconButton(onClick = onSend) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = LyraCyan)
            }
        }
    }
}

@Composable
private fun BottomNavBar(onMicClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = LyraSurface,
        border = BorderStroke(1.dp, LyraSurfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(Icons.Filled.Home, "Home", selected = true)
            NavItem(Icons.Filled.CameraAlt, "Scan")
            MicOrb(onClick = onMicClick)
            NavItem(Icons.Filled.MenuBook, "Yaadein")
            NavItem(Icons.Filled.ChatBubbleOutline, "Chat")
        }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean = false) {
    val tint = if (selected) LyraCyan else LyraMuted
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}

@Composable
private fun MicOrb(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(LyraCyan, LyraPurple)))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Filled.Mic,
            contentDescription = "Voice input",
            tint = Color.White,
            modifier = Modifier.size(30.dp)
        )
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

@Composable
private fun ImageCard(uriString: String) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, uriString) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(uriString))?.use {
                    BitmapFactory.decodeStream(it)
                }?.asImageBitmap()
            }.getOrNull()
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = LyraSurface,
        border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "Lyra ki banayi image",
                style = MaterialTheme.typography.labelLarge,
                color = LyraText
            )
            Spacer(Modifier.height(8.dp))
            val loaded = bitmap
            if (loaded != null) {
                Image(
                    bitmap = loaded,
                    contentDescription = "Generated image",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = "Image load ho rahi hai...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LyraMuted
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { shareImage(context, Uri.parse(uriString)) }) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share / WhatsApp", color = LyraCyan)
                }
            }
        }
    }
}

private fun shareImage(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(send, "Image bhejo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
