package com.lyra.assistant.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.lyra.assistant.R
import com.lyra.assistant.overlay.LyraOverlayService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
    var pendingOrbStart by remember { mutableStateOf(false) }
    val now = Calendar.getInstance()
    val context = LocalContext.current

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingOrbStart) {
                pendingOrbStart = false
                if (Settings.canDrawOverlays(context)) LyraOverlayService.start(context)
                else openOverlaySettings(context)
            } else onStartListening()
        } else {
            pendingOrbStart = false
        }
    }

    val onMicClick: () -> Unit = {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasMic) onStartListening() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val onOrbToggleClick: () -> Unit = {
        if (overlayRunning) {
            LyraOverlayService.stop(context)
        } else {
            val hasOverlay = Settings.canDrawOverlays(context)
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            when {
                !hasOverlay -> openOverlaySettings(context)
                !hasMic -> { pendingOrbStart = true; micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                else -> LyraOverlayService.start(context)
            }
        }
    }

    LaunchedEffect(notice) {
        if (notice != null) { delay(4000); onNoticeShown() }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black).drawBehind { drawGrid() }
    ) {
        TopBar(onMenuClick = { showSettings = true })

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = greetingFor(now.get(Calendar.HOUR_OF_DAY)),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = LyraText,
                modifier = Modifier.padding(top = 4.dp)
            )
            AvatarHero(state = state)
            StatusPill(state.label())
            Spacer(Modifier.height(12.dp))

            Surface(
                onClick = onOrbToggleClick,
                shape = RoundedCornerShape(50),
                color = Color.Transparent,
                border = BorderStroke(1.5.dp, Brush.horizontalGradient(listOf(LyraCyan, LyraPurple)))
            ) {
                Row(
                    modifier = Modifier.background(
                        Brush.horizontalGradient(
                            if (overlayRunning) listOf(Color(0x55FF4FD8), Color(0x557C4DFF))
                            else listOf(Color(0x4400E5FF), Color(0x447C4DFF))
                        )
                    ).padding(horizontal = 22.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (overlayRunning) Icons.Filled.StopCircle else Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = if (overlayRunning) Color(0xFFFF4FD8) else LyraCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (overlayRunning) "Stop Live Orb" else "Launch Live Orb",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = LyraText
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            if (lastReply.isNotBlank()) { ReplyCard(lastReply); Spacer(Modifier.height(12.dp)) }
            if (lastImage != null) { ImageCard(lastImage); Spacer(Modifier.height(12.dp)) }
            if (notice != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = LyraSurface,
                    border = BorderStroke(1.dp, LyraCyan.copy(alpha = 0.6f))
                ) {
                    Text(notice, style = MaterialTheme.typography.bodyMedium, color = LyraCyan, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                }
            }

            QuickActionRow()
            Spacer(Modifier.height(16.dp))
            InfoCardRow(now)
            Spacer(Modifier.height(16.dp))
        }

        ChatInputBar(value = input, onValueChange = { input = it }, onSend = {
            if (input.isNotBlank()) { onSendText(input); input = "" }
        })
        BottomNavBar(onMicClick = onMicClick)
    }

    if (showSettings) {
        val ctx = LocalContext.current
        SettingsDialog(
            overlayRunning = overlayRunning,
            onDismiss = { showSettings = false },
            onSaveKey = { key -> onSaveApiKey(key); showSettings = false },
            onSaveElevenLabsKey = { eleven ->
                ctx.getSharedPreferences("lyra_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putString("elevenlabs_api_key", eleven.trim())
                    .commit()
                showSettings = false
            },
            onToggleOverlay = onOrbToggleClick
        )
    }
}

private fun openOverlaySettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

private fun DrawScope.drawGrid() {
    val step = 48.dp.toPx()
    val lineColor = LyraCyan.copy(alpha = 0.04f)
    var x = 0f
    while (x <= size.width) { drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
    var y = 0f
    while (y <= size.height) { drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 1f); y += step }
}

fun greetingFor(hour: Int): String = when {
    hour < 12 -> "Good morning"
    hour < 17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
private fun TopBar(onMenuClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onMenuClick) { Icon(Icons.Filled.Menu, contentDescription = "Settings", tint = LyraText) }
        Text(
            text = "Lyra",
            style = MaterialTheme.typography.headlineSmall.copy(brush = Brush.horizontalGradient(listOf(LyraCyan, LyraPurple))),
            fontWeight = FontWeight.Bold
        )
        IconButton(onClick = { }) { Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = LyraText) }
    }
}

@Composable
private fun AvatarHero(state: LyraState) {
    val isSpeaking = state == LyraState.SPEAKING
    val videoRes = if (isSpeaking) R.raw.lyra_talking else R.raw.lyra_idle

    val infiniteTransition = rememberInfiniteTransition(label = "lyra_alive")
    val floatY by infiniteTransition.animateFloat(-10f, 10f, infiniteRepeatable(tween(2800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "floatY")
    val breatheScale by infiniteTransition.animateFloat(1.0f, 1.09f, infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breatheScale")
    val glowAlpha by infiniteTransition.animateFloat(0.45f, 0.95f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glowAlpha")

    Box(modifier = Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.size(260.dp).graphicsLayer {
                scaleX = breatheScale * 1.15f; scaleY = breatheScale * 1.15f; alpha = glowAlpha
            }.background(
                brush = Brush.radialGradient(listOf(LyraCyan.copy(alpha = 0.85f), LyraPurple.copy(alpha = 0.5f), Color.Transparent)),
                shape = CircleShape
            )
        )
        Box(
            modifier = Modifier.size(260.dp).graphicsLayer {
                translationY = floatY.dp.toPx(); scaleX = breatheScale; scaleY = breatheScale
            }.clip(CircleShape).background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        setOnPreparedListener { mp ->
                            mp.isLooping = true
                            mp.setVolume(0f, 0f)
                            start()
                        }
                        setOnErrorListener { _, _, _ -> true }
                    }
                },
                update = { view ->
                    if (view.tag != videoRes) {
                        view.tag = videoRes
                        view.setVideoURI(Uri.parse("android.resource://${view.context.packageName}/$videoRes"))
                        view.start()
                    }
                }
            )
        }
    }
}

@Composable
private fun StatusPill(label: String) {
    Surface(shape = RoundedCornerShape(50), color = LyraSurfaceVariant, border = BorderStroke(1.dp, LyraCyan.copy(alpha = 0.4f))) {
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = LyraCyan, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge, color = LyraText)
        }
    }
}

@Composable
private fun ReplyCard(text: String) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = LyraSurface, border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))) {
        Text(text = text, style = MaterialTheme.typography.bodyLarge, color = LyraText, modifier = Modifier.padding(14.dp))
    }
}

@Composable
private fun PillButton(icon: ImageVector, label: String, tint: Color) {
    Surface(onClick = { }, shape = RoundedCornerShape(50), color = LyraSurface, border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))) {
        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge, color = LyraText)
        }
    }
}

@Composable
private fun QuickActionRow() {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        PillButton(Icons.Filled.MusicNote, "Gaane", LyraPurple)
        PillButton(Icons.Filled.MenuBook, "Padhai", Color(0xFF4ADE80))
        PillButton(Icons.Filled.Edit, "Journal", Color(0xFFF5A623))
    }
}

@Composable
private fun InfoCardRow(now: Calendar) {
    val dateLabel = SimpleDateFormat("EEE, MMM", Locale.ENGLISH).format(now.time)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InfoCard("Mausam", Icons.Filled.WbCloudy, LyraCyan, "--°", "Coming soon", Modifier.weight(1f))
        InfoCard("Aaj", Icons.Filled.CalendarToday, LyraCyan, now.get(Calendar.DAY_OF_MONTH).toString(), dateLabel, Modifier.weight(1f))
        InfoCard("Mood", Icons.Filled.Favorite, Color(0xFFFF5C7A), "Sab badhiya", "Coming soon", Modifier.weight(1f))
    }
}

@Composable
private fun InfoCard(title: String, icon: ImageVector, iconTint: Color, value: String, subtitle: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(18.dp), color = LyraSurface, border = BorderStroke(1.dp, LyraSurfaceVariant)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(text = title, style = MaterialTheme.typography.labelMedium, color = LyraMuted)
            }
            Spacer(Modifier.height(8.dp))
            Text(text = value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = LyraText)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = LyraMuted)
        }
    }
}

@Composable
private fun ChatInputBar(value: String, onValueChange: (String) -> Unit, onSend: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(50), color = LyraSurface, border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.3f))
    ) {
        Row(modifier = Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { }) { Icon(Icons.Filled.AttachFile, contentDescription = "Attach", tint = LyraMuted) }
            TextField(
                value = value, onValueChange = onValueChange, modifier = Modifier.weight(1f),
                placeholder = { Text("Lyra se kuch bhi poochho...", color = LyraMuted) }, singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent, focusedTextColor = LyraText,
                    unfocusedTextColor = LyraText, cursorColor = LyraCyan
                )
            )
            IconButton(onClick = onSend) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = LyraCyan) }
        }
    }
}

@Composable
private fun BottomNavBar(onMicClick: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), color = LyraSurface, border = BorderStroke(1.dp, LyraSurfaceVariant)) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically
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
        modifier = Modifier.size(64.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(LyraCyan, LyraPurple))).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(Icons.Filled.Mic, contentDescription = "Voice input", tint = Color.White, modifier = Modifier.size(30.dp)) }
}

@Composable
private fun SettingsDialog(overlayRunning: Boolean, onDismiss: () -> Unit, onSaveKey: (String) -> Unit, onSaveElevenLabsKey: (String) -> Unit = {}, onToggleOverlay: () -> Unit) {
    var key by remember { mutableStateOf("") }
    var elevenKey by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Settings") },
        text = {
            Column {
                Text("Gemini API key Google AI Studio se lo aur yahan paste karo. Ye phone ke private app storage mein save hogi.", style = MaterialTheme.typography.bodyMedium, color = LyraMuted)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = key, onValueChange = { key = it }, singleLine = true, label = { Text("Gemini API key") })
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = elevenKey, onValueChange = { elevenKey = it }, singleLine = true, label = { Text("ElevenLabs API key (Anika)") })
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onToggleOverlay, shape = RoundedCornerShape(50)) {
                    Text(if (overlayRunning) "Stop Live Orb" else "Launch Live Orb", color = LyraText)
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (key.isNotBlank()) onSaveKey(key.trim()); if (elevenKey.isNotBlank()) onSaveElevenLabsKey(elevenKey.trim()) }) { Text("Save key") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun ImageCard(uriString: String) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, uriString) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(Uri.parse(uriString))?.use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
        }
    }
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = LyraSurface, border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("Lyra ki banayi image", style = MaterialTheme.typography.labelLarge, color = LyraText)
            Spacer(Modifier.height(8.dp))
            val loaded = bitmap
            if (loaded != null) Image(bitmap = loaded, contentDescription = "Generated image", modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
            else Text("Image load ho rahi hai...", style = MaterialTheme.typography.bodyMedium, color = LyraMuted)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
        type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Image bhejo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
