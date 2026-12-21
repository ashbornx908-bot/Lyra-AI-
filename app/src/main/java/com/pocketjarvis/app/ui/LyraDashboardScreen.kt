package com.pocketjarvis.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import kotlin.io.readText
import kotlin.io.writeText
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
import com.pocketjarvis.app.R
import com.pocketjarvis.app.actions.LyraAccessibilityService
import com.pocketjarvis.app.core.ApprovalRequest
import com.pocketjarvis.app.core.AgentTask
import com.pocketjarvis.app.core.TaskStatus
import com.pocketjarvis.app.overlay.LyraOverlayService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    pendingApproval: ApprovalRequest? = null,
    onApprove: (Boolean) -> Unit = {},
    memoryFacts: List<Pair<String, String>> = emptyList(),
    tasks: List<AgentTask> = emptyList(),
    recentEvents: List<Triple<Long, String, String>> = emptyList(),
    online: Boolean = false,
    onSaveApiKey: (String) -> Unit,
    onSaveElevenLabsKey: (String) -> Unit = {},
    onClearMemory: (Boolean) -> Unit = {},
    onResumeTask: (String) -> Unit = {},
    onRefreshMemory: () -> Unit = {},
    onStartListening: () -> Unit,
    onSendText: (String) -> Unit,
    onNoticeShown: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(!hasKey) }
    var pendingOrbStart by remember { mutableStateOf(false) }
    var showJournal by remember { mutableStateOf(false) }
    var showYaadein by remember { mutableStateOf(false) }
    var showMausam by remember { mutableStateOf(false) }
    var showMood by remember { mutableStateOf(false) }
    var journalText by remember { mutableStateOf("") }
    var yaadeinText by remember { mutableStateOf("") }
    val now = Calendar.getInstance()
    val context = LocalContext.current
    val noteScope = rememberCoroutineScope()
    val chatFocus = remember { FocusRequester() }

    val pickImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { uri ->
            Toast.makeText(context, "Scan: image selected ($uri)", Toast.LENGTH_LONG).show()
        } ?: run {
            Toast.makeText(context, "Scan: koi image nahi chuni gayi", Toast.LENGTH_SHORT).show()
        }
    }

    val onGaaneClick = { onSendText("Spotify par gaana bajaao") }
    val onPadhaiClick = { onSendText("Padhai (study mode) shuru karo aur mujhe guide karo") }
    val onJournalClick = { showJournal = true }
    val onYaadeinClick = { showYaadein = true }
    val onMausamClick = { showMausam = true }
    val onMoodClick = { showMood = true }
    val onScanClick = {
        val pickIntent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
            type = "image/*"
        }
        pickImageLauncher.launch(pickIntent)
    }
    val onChatClick = { chatFocus.requestFocus() }
    val onBellClick = { openNotificationSettings(context) }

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

    LaunchedEffect(Unit) {
        val journalFile = File(context.filesDir, "lyra_journal.txt")
        if (journalFile.exists()) {
            journalText = withContext(Dispatchers.IO) { journalFile.readText() }
        }
        val yaadeinFile = File(context.filesDir, "lyra_yaadein.txt")
        if (yaadeinFile.exists()) {
            yaadeinText = withContext(Dispatchers.IO) { yaadeinFile.readText() }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black).drawBehind { drawGrid() }
    ) {
        TopBar(onMenuClick = { showSettings = true }, onBellClick = onBellClick)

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
            val onlineText = if (online) "Online" else "Offline"
            Row(modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)) {
                Text(text = "Network: $onlineText", style = MaterialTheme.typography.bodyMedium, color = LyraMuted)
                Spacer(Modifier.width(8.dp))
                Text(text = "${memoryFacts.size} facts · ${tasks.size} tasks", style = MaterialTheme.typography.bodyMedium, color = LyraMuted)
            }
            Spacer(Modifier.height(4.dp))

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

            if (pendingApproval != null) {
                ApprovalDialog(request = pendingApproval, onApprove = onApprove)
            }

            QuickActionRow(onGaane = onGaaneClick, onPadhai = onPadhaiClick, onJournal = onJournalClick)
            Spacer(Modifier.height(16.dp))
            InfoCardRow(now, onMausam = onMausamClick, onMood = onMoodClick)
            Spacer(Modifier.height(16.dp))

            var showJarvisPanel by remember { mutableStateOf(false) }
            OutlinedButton(
                onClick = { showJarvisPanel = !showJarvisPanel },
                shape = RoundedCornerShape(50)
            ) { Text(if (showJarvisPanel) "Hide Jarvis Panel" else "Jarvis Panel") }
            Spacer(Modifier.height(8.dp))
            if (showJarvisPanel) {
                JarvisPanel(
                    online = online,
                    facts = memoryFacts,
                    tasks = tasks,
                    events = recentEvents,
                    onClose = { showJarvisPanel = false },
                    onResumeTask = onResumeTask,
                    onClearMemory = onClearMemory,
                    onRefresh = onRefreshMemory
                )
                Spacer(Modifier.height(16.dp))
            }
        }

        ChatInputBar(value = input, onValueChange = { input = it }, onSend = {
            if (input.isNotBlank()) { onSendText(input); input = "" }
        }, focusRequester = chatFocus)
        BottomNavBar(onMicClick = onMicClick, onScan = onScanClick, onYaadein = onYaadeinClick, onChat = onChatClick)
    }

    if (showSettings) {
        val ctx = LocalContext.current
        SettingsDialog(
            overlayRunning = overlayRunning,
            accessibilityOn = LyraAccessibilityService.instance != null,
            onDismiss = { showSettings = false },
            onSaveKey = { key -> onSaveApiKey(key); showSettings = false },
            onSaveElevenLabsKey = onSaveElevenLabsKey,
            onToggleOverlay = onOrbToggleClick,
            onOpenAccessibility = { openAccessibilitySettings(ctx) }
        )
    }

    if (showJournal) {
        LocalNoteDialog(
            title = "Journal", fileName = "lyra_journal.txt", initialText = journalText,
            onSave = { text ->
                journalText = text
                noteScope.launch {
                    withContext(Dispatchers.IO) {
                        File(context.filesDir, "lyra_journal.txt").writeText(text)
                    }
                }
            },
            onDismiss = { showJournal = false }
        )
    }
    if (showYaadein) {
        LocalNoteDialog(
            title = "Yaadein", fileName = "lyra_yaadein.txt", initialText = yaadeinText,
            onSave = { text ->
                yaadeinText = text
                noteScope.launch {
                    withContext(Dispatchers.IO) {
                        File(context.filesDir, "lyra_yaadein.txt").writeText(text)
                    }
                }
            },
            onDismiss = { showYaadein = false }
        )
    }
    if (showMausam) {
        MausamDialog(
            onDismiss = { showMausam = false },
            onSearchWeather = {
                showMausam = false
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=mausam+forecast"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        )
    }
    if (showMood) {
        MoodDialog(
            onDismiss = { showMood = false },
            onShare = { showMood = false; onSendText("Mujhe apna mood share karna hai, Lyra.") }
        )
    }
}

private fun openNotificationSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        Toast.makeText(context, "Notification settings nahi khuli", Toast.LENGTH_SHORT).show()
    }
}

private fun openOverlaySettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

private fun openAccessibilitySettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
private fun TopBar(onMenuClick: () -> Unit, onBellClick: () -> Unit) {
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
        IconButton(onClick = onBellClick) { Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = LyraText) }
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
private fun PillButton(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit = { }) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = LyraSurface, border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))) {
        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge, color = LyraText)
        }
    }
}

@Composable
private fun QuickActionRow(onGaane: () -> Unit, onPadhai: () -> Unit, onJournal: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        PillButton(Icons.Filled.MusicNote, "Gaane", LyraPurple, onGaane)
        PillButton(Icons.Filled.MenuBook, "Padhai", Color(0xFF4ADE80), onPadhai)
        PillButton(Icons.Filled.Edit, "Journal", Color(0xFFF5A623), onJournal)
    }
}

@Composable
private fun InfoCardRow(now: Calendar, onMausam: () -> Unit, onMood: () -> Unit) {
    val dateLabel = SimpleDateFormat("EEE, MMM", Locale.ENGLISH).format(now.time)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InfoCard("Mausam", Icons.Filled.WbCloudy, LyraCyan, "--°", "Coming soon", Modifier.weight(1f), onMausam)
        InfoCard("Aaj", Icons.Filled.CalendarToday, LyraCyan, now.get(Calendar.DAY_OF_MONTH).toString(), dateLabel, Modifier.weight(1f))
        InfoCard("Mood", Icons.Filled.Favorite, Color(0xFFFF5C7A), "Sab badhiya", "Coming soon", Modifier.weight(1f), onMood)
    }
}

@Composable
private fun InfoCard(title: String, icon: ImageVector, iconTint: Color, value: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit = { }) {
    Surface(modifier = modifier, onClick = onClick, shape = RoundedCornerShape(18.dp), color = LyraSurface, border = BorderStroke(1.dp, LyraSurfaceVariant)) {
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
private fun ChatInputBar(value: String, onValueChange: (String) -> Unit, onSend: () -> Unit, focusRequester: FocusRequester = FocusRequester()) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(50), color = LyraSurface, border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.3f))
    ) {
        Row(modifier = Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { }) { Icon(Icons.Filled.AttachFile, contentDescription = "Attach", tint = LyraMuted) }
            TextField(
                value = value, onValueChange = onValueChange, modifier = Modifier.weight(1f).focusRequester(focusRequester),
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
private fun BottomNavBar(onMicClick: () -> Unit, onScan: () -> Unit, onYaadein: () -> Unit, onChat: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), color = LyraSurface, border = BorderStroke(1.dp, LyraSurfaceVariant)) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(Icons.Filled.Home, "Home", selected = true)
            NavItem(Icons.Filled.CameraAlt, "Scan", onClick = onScan)
            MicOrb(onClick = onMicClick)
            NavItem(Icons.Filled.MenuBook, "Yaadein", onClick = onYaadein)
            NavItem(Icons.Filled.ChatBubbleOutline, "Chat", onClick = onChat)
        }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean = false, onClick: () -> Unit = { }) {
    val tint = if (selected) LyraCyan else LyraMuted
    Column(modifier = Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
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
private fun SettingsDialog(
    overlayRunning: Boolean,
    accessibilityOn: Boolean,
    onDismiss: () -> Unit,
    onSaveKey: (String) -> Unit,
    onSaveElevenLabsKey: (String) -> Unit = {},
    onToggleOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit
) {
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
                Row(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onOpenAccessibility, shape = RoundedCornerShape(50)) {
                        Text("Accessibility Settings", color = LyraText)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Accessibility service ${if (accessibilityOn) "ON" else "OFF"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (accessibilityOn) Color(0xFF4ADE80) else Color(0xFFFF8A65)
                    )
                }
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
private fun ApprovalDialog(request: ApprovalRequest, onApprove: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onApprove(false) },
        title = { Text("Approval needed: ${request.title}") },
        text = { Text(request.detail) },
        confirmButton = { TextButton(onClick = { onApprove(true) }) { Text("Allow") } },
        dismissButton = { TextButton(onClick = { onApprove(false) }) { Text("Deny") } }
    )
}

@Composable
private fun JarvisPanel(
    online: Boolean,
    facts: List<Pair<String, String>>,
    tasks: List<AgentTask>,
    events: List<Triple<Long, String, String>>,
    onClose: () -> Unit,
    onResumeTask: (String) -> Unit,
    onClearMemory: (Boolean) -> Unit,
    onRefresh: () -> Unit
) {
    var clearConfirm by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = LyraSurface,
        border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row {
                Text(text = "Jarvis Panel", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = LyraText)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Close") }
            }
            Spacer(Modifier.height(10.dp))
            Text(text = "Network: ${if (online) "online" else "offline"}  ·  ${facts.size} facts  ·  ${tasks.size} tasks", style = MaterialTheme.typography.bodyMedium, color = LyraMuted)
            OutlinedButton(onClick = onRefresh) { Text("Refresh") }
            Spacer(Modifier.height(10.dp))
            Text(text = "Tasks", style = MaterialTheme.typography.labelLarge, color = LyraText)
            if (tasks.isEmpty()) Text("No saved tasks yet.", style = MaterialTheme.typography.bodySmall, color = LyraMuted)
            tasks.forEach { t ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(text = "${t.id.take(8)} [${t.status}] ${t.title}", style = MaterialTheme.typography.bodySmall, color = LyraText)
                    Spacer(Modifier.weight(1f))
                    Text(text = t.summary(), style = MaterialTheme.typography.bodySmall, color = LyraMuted)
                    if (t.status != TaskStatus.DONE && t.status != TaskStatus.FAILED) {
                        TextButton(onClick = { onResumeTask(t.id) }) { Text("Resume") }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(text = "Memory facts", style = MaterialTheme.typography.labelLarge, color = LyraText)
            if (facts.isEmpty()) Text("No facts stored yet.", style = MaterialTheme.typography.bodySmall, color = LyraMuted)
            facts.forEach { (k, v) -> Text(text = "$k = $v", style = MaterialTheme.typography.bodySmall, color = LyraText) }
            Spacer(Modifier.height(10.dp))
            Text(text = "Recent tool log", style = MaterialTheme.typography.labelLarge, color = LyraText)
            events.reversed().take(12).forEach { (ts, kind, detail) ->
                Text(text = "${SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(ts))} $kind — ${detail.take(100)}", style = MaterialTheme.typography.bodySmall, color = LyraMuted)
            }
            Spacer(Modifier.height(10.dp))
            Row {
                OutlinedButton(onClick = { if (!clearConfirm) clearConfirm = true else { onClearMemory(false); clearConfirm = false } }) {
                    Text(if (clearConfirm) "Clear again?" else "Clear memory")
                }
                Spacer(Modifier.width(8.dp))
                Text(text = if (clearConfirm) "This deletes messages/facts/events/tasks." else "", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFF8A65))
            }
        }
    }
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

@Composable
private fun LocalNoteDialog(title: String, fileName: String, initialText: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember(initialText) { mutableStateOf(initialText) }
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium, color = LyraText) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(200.dp).padding(horizontal = 8.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text(title) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    maxLines = 6
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun MausamDialog(onDismiss: () -> Unit, onSearchWeather: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mausam", style = MaterialTheme.typography.titleMedium, color = LyraText) },
        text = { Text("Live mausam abhi available nahi hai. Google par mausam forecast search karte hain?", style = MaterialTheme.typography.bodyMedium, color = LyraText) },
        confirmButton = { TextButton(onClick = onSearchWeather) { Text("Search") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun MoodDialog(onDismiss: () -> Unit, onShare: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mood", style = MaterialTheme.typography.titleMedium, color = LyraText) },
        text = { Text("Mood tracking jald aa raha hai. Abhi Lyra se apna mood share karte hain?", style = MaterialTheme.typography.bodyMedium, color = LyraText) },
        confirmButton = { TextButton(onClick = onShare) { Text("Share with Lyra") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
