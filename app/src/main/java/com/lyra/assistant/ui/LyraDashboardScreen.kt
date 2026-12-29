package com.lyra.assistant.ui

import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.view.TextureView
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import kotlin.io.readText
import kotlin.io.writeText
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lyra.assistant.R
import com.lyra.assistant.actions.LyraAccessibilityService
import com.lyra.assistant.ai.EmotionParser
import com.lyra.assistant.ai.FocusMode
import com.lyra.assistant.ai.LyraEmotion
import com.lyra.assistant.ai.LyraPersonality
import com.lyra.assistant.ai.MoodState
import com.lyra.assistant.ai.WeatherInfo
import com.lyra.assistant.ai.YouTubeAgent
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
    onNoticeShown: () -> Unit,
    vm: LyraViewModel
) {
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(!hasKey) }
    var pendingOrbStart by remember { mutableStateOf(false) }
    var showJournal by remember { mutableStateOf(false) }
    var showYaadein by remember { mutableStateOf(false) }
    var showMausam by remember { mutableStateOf(false) }
    var showAaj by remember { mutableStateOf(false) }
    var showPadhai by remember { mutableStateOf(false) }
    var showScanNotes by remember { mutableStateOf(false) }
    var showCreator by remember { mutableStateOf(false) }

    // Pomodoro Focus Timer (25 min study / 5 min break)
    var pomodoroIsBreak by remember { mutableStateOf(false) }
    var pomodoroSecondsLeft by remember { mutableIntStateOf(25 * 60) }
    var pomodoroRunning by remember { mutableStateOf(false) }

    val emotion by vm.emotion.collectAsState()
    val mood by vm.mood.collectAsState()
    val personality by vm.personality.collectAsState()
    val focusMode by vm.focusMode.collectAsState()
    val weather by vm.weather.collectAsState()
    val memories by vm.memories.collectAsState()
    val journalEntries by vm.journalEntries.collectAsState()
    val journalSummarizing by vm.journalSummarizing.collectAsState()
    val aajTasks by vm.aajTasks.collectAsState()
    val studyTarget by vm.studyTarget.collectAsState()
    val pendingReminders by vm.pendingReminders.collectAsState()
    val scanNotes by vm.scanNotes.collectAsState()
    val scanLoading by vm.scanLoading.collectAsState()
    val quizQuestions by vm.quizQuestions.collectAsState()
    val quizIndex by vm.quizIndex.collectAsState()
    val quizScore by vm.quizScore.collectAsState()
    val quizActive by vm.quizActive.collectAsState()
    val quizLoading by vm.quizLoading.collectAsState()
    val quizFeedback by vm.quizFeedback.collectAsState()
    val activeReplyAgent by vm.activeReplyAgent.collectAsState()
    val creatorDrafts by vm.creatorDrafts.collectAsState()
    val creatorSelectedAgent by vm.creatorSelectedAgent.collectAsState()
    val creatorOutput by vm.creatorOutput.collectAsState()
    val creatorLastSummary by vm.creatorLastSummary.collectAsState()
    val creatorLoading by vm.creatorLoading.collectAsState()

    val now = Calendar.getInstance()
    val context = LocalContext.current
    val chatFocus = remember { FocusRequester() }

    LaunchedEffect(pomodoroRunning, pomodoroSecondsLeft, pomodoroIsBreak) {
        if (pomodoroRunning) {
            if (pomodoroSecondsLeft > 0) {
                delay(1000L)
                pomodoroSecondsLeft -= 1
            } else {
                pomodoroRunning = false
                val alert = if (pomodoroIsBreak) {
                    "Break khatam! Ab phir se focus study shuru karte hain."
                } else {
                    "Shabash! 25 minute focus complete hua — ab 5 minute ka break lo!"
                }
                vm.speakAlert(alert, LyraEmotion.HAPPY)
            }
        }
    }

    val pickImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { uri ->
            showScanNotes = true
            vm.scanImageToBulletNotes(uri)
        } ?: run {
            Toast.makeText(context, "Scan: koi image nahi chuni gayi", Toast.LENGTH_SHORT).show()
        }
    }
    val liveCaption by LyraOverlayBus.caption.collectAsState()
    val liveMuted by LyraOverlayBus.muted.collectAsState()
    val visionMode by LyraOverlayBus.visionMode.collectAsState()
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) LyraOverlayService.sendAction(context, LyraOverlayService.ACTION_TOGGLE_CAMERA)
        else Toast.makeText(context, "Camera permission denied", Toast.LENGTH_SHORT).show()
    }
    val screenShareLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            LyraOverlayService.startScreenShare(context, res.resultCode, data)
        }
    }

    val onGaaneClick = { onSendText("Spotify par gaana bajaao") }
    val onPadhaiClick = { showPadhai = true }
    val onJournalClick = { showJournal = true }
    val onYaadeinClick = { showYaadein = true }
    val onMausamClick = {
        vm.refreshWeather()
        showMausam = true
    }
    val onAajClick = { showAaj = true }
    val onMoodClick = { vm.cycleMood() }
    val onScanClick = {
        val pickIntent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
            type = "image/*"
        }
        pickImageLauncher.launch(pickIntent)
    }
    val onChatClick = { chatFocus.requestFocus() }
    val onBellClick = { openNotificationSettings(context) }

    var pendingWakeStart by remember { mutableStateOf(false) }
    val wakeWordRunning by LyraOverlayBus.wakeWordRunning.collectAsState()
    val wakeWordPrefEnabled = remember(wakeWordRunning) {
        com.lyra.assistant.voice.LyraWakeWordService.isEnabledPref(context)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (pendingWakeStart) {
            pendingWakeStart = false
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                com.lyra.assistant.voice.LyraWakeWordService.start(context)
                if (!granted) {
                    Toast.makeText(context, "Notifications off hain, par Hey Lyra active rahegi", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingWakeStart) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    pendingWakeStart = false
                    com.lyra.assistant.voice.LyraWakeWordService.start(context)
                }
            } else if (pendingOrbStart) {
                pendingOrbStart = false
                if (Settings.canDrawOverlays(context)) LyraOverlayService.start(context)
                else openOverlaySettings(context)
            } else onStartListening()
        } else {
            pendingOrbStart = false
            pendingWakeStart = false
            Toast.makeText(context, "Mic permission zaroori hai", Toast.LENGTH_SHORT).show()
        }
    }

    val onWakeWordToggle: (Boolean) -> Unit = { enabled ->
        if (!enabled) {
            pendingWakeStart = false
            com.lyra.assistant.voice.LyraWakeWordService.stop(context)
            Toast.makeText(context, "Background Hey Lyra band ho gayi", Toast.LENGTH_SHORT).show()
        } else {
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val needsNotif = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            when {
                !hasMic -> {
                    pendingWakeStart = true
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                needsNotif -> {
                    pendingWakeStart = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                else -> {
                    com.lyra.assistant.voice.LyraWakeWordService.start(context)
                    Toast.makeText(context, "Hey Lyra offline listener ON", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    var attachedMediaUri by remember { mutableStateOf<Uri?>(null) }
    var attachedIsVideo by remember { mutableStateOf(false) }

    val handlePickedMedia: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
            attachedMediaUri = uri
            attachedIsVideo = mime.startsWith("video/")
        }
    }

    val fallbackMediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            handlePickedMedia(result.data?.data)
        }
    }

    val pickVisualMediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        handlePickedMedia(uri)
    }

    val onAttachClick: () -> Unit = {
        runCatching {
            pickVisualMediaLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        }.onFailure {
            runCatching {
                val fallback = Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
                    addCategory(Intent.CATEGORY_OPENABLE)
                }
                fallbackMediaLauncher.launch(fallback)
            }.onFailure {
                Toast.makeText(context, "Gallery picker open nahi ho paaya", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val onScanScreenClick: () -> Unit = {
        if (state == LyraState.SPEAKING) {
            vm.interruptSpeaking()
        } else {
            vm.scanCurrentScreenAndExplain { msg ->
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                if (LyraAccessibilityService.instance == null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    openAccessibilitySettings(context)
                }
            }
        }
    }

    val onOrbToggleClick: () -> Unit = {
        if (state == LyraState.SPEAKING) {
            vm.interruptSpeaking()
        } else if (overlayRunning) {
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

    val keepIdleForFocus = pomodoroRunning && !pomodoroIsBreak && state != LyraState.SPEAKING
    val avatarState = if (keepIdleForFocus) LyraState.IDLE else state

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF080A12))
    ) {
        // Full-screen muted full-body avatar layer behind the UI (fit-center / no zoom).
        // Tap-to-Interrupt when Lyra is speaking!
        AvatarHero(
            state = avatarState,
            onTap = {
                if (state == LyraState.SPEAKING) vm.interruptSpeaking()
            }
        )

    Column(
        modifier = Modifier.fillMaxSize().imePadding()
    ) {
        TopBar(
            focusMode = focusMode,
            onSelectFocusMode = vm::setFocusMode,
            onMenuClick = { showSettings = true },
            onBellClick = onBellClick
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = greetingFor(now.get(Calendar.HOUR_OF_DAY)),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = LyraText
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (keepIdleForFocus) "Focus mode chal raha hai" else state.label(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state == LyraState.IDLE) LyraMuted else emotion.primaryColor
                    )
                    AnimatedContent(
                        targetState = emotion,
                        transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(200)) },
                        label = "emotionBadge"
                    ) { em ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xCC0D111A),
                            border = BorderStroke(1.dp, em.primaryColor.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = "${em.emoji} ${em.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = em.primaryColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            Surface(
                onClick = onOrbToggleClick,
                shape = RoundedCornerShape(50),
                color = Color(0xCC0D111A),
                border = BorderStroke(1.2.dp, Brush.horizontalGradient(listOf(emotion.primaryColor, emotion.secondaryColor)))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (state == LyraState.SPEAKING || overlayRunning) Icons.Filled.StopCircle else Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = if (overlayRunning || state == LyraState.SPEAKING) Color(0xFFFF4FD8) else emotion.primaryColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = when {
                            state == LyraState.SPEAKING -> "Stop"
                            overlayRunning -> "Stop Orb"
                            else -> "Live Orb"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = LyraText
                    )
                }
            }
        }

        // Open space so Lyra's full body (head to shoes) stays clearly visible & tappable to interrupt
        Spacer(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clickable(
                    enabled = state == LyraState.SPEAKING,
                    onClick = { vm.interruptSpeaking() }
                )
        )

        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val cleanReply = remember(lastReply) { EmotionParser.stripEmotionTagsPreservingCode(lastReply) }
            if (cleanReply.isNotBlank()) {
                ReplyCard(
                    text = cleanReply,
                    emotion = emotion,
                    agent = activeReplyAgent,
                    onSaveDraft = activeReplyAgent?.let { ag ->
                        { vm.saveCreatorDraft(ag, "${ag.badge} Draft", cleanReply) }
                    }
                )
                Spacer(Modifier.height(8.dp))
            }
            if (lastImage != null) { ImageCard(lastImage); Spacer(Modifier.height(8.dp)) }
            if (notice != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xCC0D111A),
                    border = BorderStroke(1.dp, emotion.primaryColor.copy(alpha = 0.6f))
                ) {
                    Text(EmotionParser.stripAllTags(notice), style = MaterialTheme.typography.bodyMedium, color = emotion.primaryColor, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                }
            }

            // Dock live caption & compact Live Orb controls just above the quick action pills
            // so they don't cover Lyra's waist and legs.
            val cleanCaption = remember(liveCaption) { EmotionParser.stripAllTags(liveCaption) }
            if (cleanCaption.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xB30D111A)
                ) {
                    Text(
                        text = cleanCaption,
                        style = MaterialTheme.typography.bodySmall,
                        color = emotion.primaryColor,
                        maxLines = 2,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            if (overlayRunning) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { LyraOverlayService.sendAction(context, LyraOverlayService.ACTION_TOGGLE_MUTE) },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xCC0D111A)),
                        border = BorderStroke(1.dp, if (liveMuted) Color(0xFFFF4FD8) else LyraSurfaceVariant),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) { Text(if (liveMuted) "Unmute" else "Mute", style = MaterialTheme.typography.labelSmall, color = LyraText) }
                    OutlinedButton(
                        onClick = {
                            if (visionMode == "CAMERA") {
                                LyraOverlayService.sendAction(context, LyraOverlayService.ACTION_STOP_VISION)
                            } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                LyraOverlayService.sendAction(context, LyraOverlayService.ACTION_TOGGLE_CAMERA)
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xCC0D111A)),
                        border = BorderStroke(1.dp, if (visionMode == "CAMERA") LyraCyan else LyraSurfaceVariant),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) { Text(if (visionMode == "CAMERA") "Cam OFF" else "Cam", style = MaterialTheme.typography.labelSmall, color = if (visionMode == "CAMERA") LyraCyan else LyraText) }
                    OutlinedButton(
                        onClick = {
                            if (visionMode == "SCREEN") {
                                LyraOverlayService.sendAction(context, LyraOverlayService.ACTION_STOP_VISION)
                            } else {
                                com.lyra.assistant.overlay.ScreenCapturePermissionActivity.launch(context)
                            }
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xCC0D111A)),
                        border = BorderStroke(1.dp, if (visionMode == "SCREEN") LyraCyan else LyraSurfaceVariant),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) { Text(if (visionMode == "SCREEN") "Share OFF" else "Screen", style = MaterialTheme.typography.labelSmall, color = if (visionMode == "SCREEN") LyraCyan else LyraText) }
                }
            }

            QuickActionRow(
                onGaane = onGaaneClick,
                onPadhai = onPadhaiClick,
                onJournal = onJournalClick,
                onCreator = { showCreator = true },
                onClipboard = { vm.checkClipboard() }
            )
            Spacer(Modifier.height(10.dp))
            InfoCardRow(
                now = now,
                weather = weather,
                mood = mood,
                aajPendingCount = aajTasks.count { !it.done },
                onMausam = onMausamClick,
                onAaj = onAajClick,
                onMood = onMoodClick
            )
            Spacer(Modifier.height(6.dp))
        }

        ChatInputBar(
            value = input,
            onValueChange = { input = it },
            attachedMediaUri = attachedMediaUri,
            attachedIsVideo = attachedIsVideo,
            onAttach = onAttachClick,
            onClearMedia = {
                attachedMediaUri = null
                attachedIsVideo = false
            },
            onSend = {
                val uri = attachedMediaUri
                if (uri != null) {
                    val prompt = input.trim()
                    attachedMediaUri = null
                    attachedIsVideo = false
                    input = ""
                    vm.sendMessageWithMedia(prompt, uri)
                } else if (input.isNotBlank()) {
                    onSendText(input)
                    input = ""
                }
            },
            focusRequester = chatFocus
        )
        BottomNavBar(
            state = state,
            emotion = emotion,
            onScanScreen = onScanScreenClick,
            onScan = onScanClick,
            onYaadein = onYaadeinClick,
            onChat = onChatClick
        )
    }
    NeonEdgeGlowOverlay(state = state, emotion = emotion)
    }

    if (showSettings) {
        val ctx = LocalContext.current
        SettingsDialog(
            overlayRunning = overlayRunning,
            accessibilityOn = LyraAccessibilityService.instance != null,
            hasElevenLabsKey = !ctx.getSharedPreferences("lyra_prefs", Context.MODE_PRIVATE)
                .getString("elevenlabs_api_key", "").isNullOrBlank(),
            currentPersonality = personality,
            onSelectPersonality = { vm.setPersonality(it) },
            onDismiss = { showSettings = false },
            onSaveKey = { key -> onSaveApiKey(key); showSettings = false },
            onSaveElevenLabsKey = { eleven ->
                ctx.getSharedPreferences("lyra_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putString("elevenlabs_api_key", eleven.trim())
                    .commit()
                com.lyra.assistant.ai.LyraVoiceManager.getSharedSynthesizer(ctx).clearAuthFailureCache()
                showSettings = false
            },
            onClearElevenLabsKey = {
                ctx.getSharedPreferences("lyra_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .remove("elevenlabs_api_key")
                    .commit()
                com.lyra.assistant.ai.LyraVoiceManager.getSharedSynthesizer(ctx).clearAuthFailureCache()
                Toast.makeText(ctx, "Switched to free phone female voice", Toast.LENGTH_SHORT).show()
                showSettings = false
            },
            onToggleOverlay = onOrbToggleClick,
            onOpenAccessibility = { openAccessibilitySettings(ctx) },
            onOpenCreator = { showSettings = false; showCreator = true },
            wakeWordEnabled = wakeWordRunning || wakeWordPrefEnabled,
            onToggleWakeWord = onWakeWordToggle
        )
    }

    if (showCreator) {
        CreatorStudioDialog(
            selectedAgent = creatorSelectedAgent,
            output = creatorOutput,
            lastSummary = creatorLastSummary,
            loading = creatorLoading,
            drafts = creatorDrafts,
            onSelectAgent = vm::selectCreatorAgent,
            onGenerate = vm::runCreatorAgent,
            onSaveDraft = vm::saveCreatorDraft,
            onDeleteDraft = vm::deleteCreatorDraft,
            onSpeakSummary = vm::speakCreatorSummary,
            onDismiss = { showCreator = false }
        )
    }

    if (showJournal) {
        VoiceJournalDialog(
            entries = journalEntries,
            summarizing = journalSummarizing,
            onSummarizeAndSave = { vm.summarizeAndSaveJournal(it) },
            onDeleteEntry = { vm.deleteJournalEntry(it) },
            onDismiss = { showJournal = false }
        )
    }
    if (showYaadein) {
        YaadeinManagerDialog(
            memories = memories,
            onAdd = { vm.addMemory(it) },
            onUpdate = { id, text -> vm.updateMemory(id, text) },
            onDelete = { vm.deleteMemory(it) },
            onDismiss = { showYaadein = false }
        )
    }
    if (showMausam) {
        LiveMausamDialog(
            weather = weather,
            onRefresh = { vm.refreshWeather() },
            onDismiss = { showMausam = false },
            onSearchWeather = {
                showMausam = false
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=Umrangso+Assam+weather"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        )
    }
    if (showAaj) {
        AajSummaryDialog(
            studyTarget = studyTarget,
            reminders = pendingReminders,
            tasks = aajTasks,
            onUpdateTarget = { vm.updateStudyTarget(it) },
            onUpdateReminders = { vm.updatePendingReminders(it) },
            onToggleTask = { vm.toggleAajTask(it) },
            onAddTask = { vm.addAajTask(it) },
            onDeleteTask = { vm.deleteAajTask(it) },
            onDismiss = { showAaj = false }
        )
    }
    if (showPadhai) {
        PadhaiDialog(
            secondsLeft = pomodoroSecondsLeft,
            running = pomodoroRunning,
            isBreak = pomodoroIsBreak,
            onToggleStart = { pomodoroRunning = !pomodoroRunning },
            onReset = {
                pomodoroRunning = false
                pomodoroSecondsLeft = if (pomodoroIsBreak) 5 * 60 else 25 * 60
            },
            onSwitchMode = { toBreak ->
                pomodoroIsBreak = toBreak
                pomodoroRunning = false
                pomodoroSecondsLeft = if (toBreak) 5 * 60 else 25 * 60
            },
            quizQuestions = quizQuestions,
            quizIndex = quizIndex,
            quizScore = quizScore,
            quizActive = quizActive,
            quizLoading = quizLoading,
            quizFeedback = quizFeedback,
            onStartQuiz = { vm.startQuickQuiz(it) },
            onAnswerQuiz = { vm.answerQuiz(it) },
            onCloseQuiz = { vm.closeQuiz() },
            onDismiss = { showPadhai = false }
        )
    }
    if (showScanNotes) {
        ScanNotesDialog(
            loading = scanLoading,
            notes = scanNotes,
            onDismiss = { showScanNotes = false; vm.clearScanNotes() }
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
private fun TopBar(
    focusMode: FocusMode,
    onSelectFocusMode: (FocusMode) -> Unit,
    onMenuClick: () -> Unit,
    onBellClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onMenuClick) { Icon(Icons.Filled.Menu, contentDescription = "Settings", tint = LyraText) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Lyra",
                style = MaterialTheme.typography.titleLarge.copy(brush = Brush.horizontalGradient(listOf(LyraCyan, LyraPurple))),
                fontWeight = FontWeight.Bold
            )
            FocusModeTogglePill(selected = focusMode, onSelect = onSelectFocusMode)
        }
        IconButton(onClick = onBellClick) { Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = LyraText) }
    }
}

@Composable
private fun FocusModeTogglePill(
    selected: FocusMode,
    onSelect: (FocusMode) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color(0xCC0D111A),
        border = BorderStroke(1.dp, LyraSurfaceVariant)
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            FocusMode.entries.forEach { mode ->
                val isActive = mode == selected
                val activeColor = if (mode == FocusMode.STUDY) Color(0xFF4ADE80) else Color(0xFFFF4F6D)
                Surface(
                    onClick = { onSelect(mode) },
                    shape = RoundedCornerShape(50),
                    color = if (isActive) activeColor.copy(alpha = 0.22f) else Color.Transparent,
                    border = if (isActive) BorderStroke(0.8.dp, activeColor.copy(alpha = 0.7f)) else null
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (isActive) activeColor else LyraMuted,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NeonEdgeGlowOverlay(state: LyraState, emotion: LyraEmotion = LyraEmotion.NEUTRAL) {
    val active = state != LyraState.IDLE
    val infiniteTransition = rememberInfiniteTransition(label = "edge_glow")
    val baseDuration = if (active) 2200 else 5000
    val duration = (baseDuration / emotion.speedMultiplier).toInt().coerceIn(900, 6800)
    val angle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(duration, easing = LinearEasing)),
        label = "edgeAngle"
    )
    val glowColors = remember(emotion) { emotion.hexColors() }
    val glowPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
        }
    }
    val corePaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
        }
    }
    val rect = remember { android.graphics.RectF() }
    val shaderMatrix = remember { android.graphics.Matrix() }
    val shaderState = remember(emotion) { arrayOfNulls<android.graphics.SweepGradient>(1) }
    val sizeState = remember(emotion) { FloatArray(2) }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        var shader = shaderState[0]
        if (shader == null || sizeState[0] != w || sizeState[1] != h) {
            shader = android.graphics.SweepGradient(w / 2f, h / 2f, glowColors, null)
            shaderState[0] = shader
            sizeState[0] = w
            sizeState[1] = h
        }
        shaderMatrix.setRotate(angle, w / 2f, h / 2f)
        shader.setLocalMatrix(shaderMatrix)

        val coreStroke = (if (active) 4.dp else 2.5.dp).toPx()
        val softStroke = coreStroke * 3f
        val corner = 26.dp.toPx()

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            glowPaint.shader = shader
            glowPaint.strokeWidth = softStroke
            glowPaint.alpha = if (active) (emotion.glowAlpha * 180f).toInt().coerceIn(60, 140) else 65
            rect.set(softStroke / 2f, softStroke / 2f, w - softStroke / 2f, h - softStroke / 2f)
            native.drawRoundRect(rect, corner, corner, glowPaint)

            corePaint.shader = shader
            corePaint.strokeWidth = coreStroke
            corePaint.alpha = if (active) 240 else 175
            rect.set(coreStroke / 2f, coreStroke / 2f, w - coreStroke / 2f, h - coreStroke / 2f)
            native.drawRoundRect(rect, corner, corner, corePaint)
        }
    }
}

@Composable
private fun AvatarHero(state: LyraState, onTap: () -> Unit = {}) {
    val isAudioPlaying by LyraOverlayBus.isAudioPlaying.collectAsState()
    val videoRes = if (isAudioPlaying) R.raw.lyra_explaining else R.raw.lyra_idle
    var hasRenderedFrame by remember { mutableStateOf(false) }
    val playerHolder = remember { mutableStateOf<MediaPlayer?>(null) }
    val surfaceHolder = remember { mutableStateOf<android.view.Surface?>(null) }
    val currentResHolder = remember { mutableIntStateOf(0) }

    fun releasePlayer() {
        runCatching { playerHolder.value?.stop() }
        runCatching { playerHolder.value?.release() }
        playerHolder.value = null
        runCatching { surfaceHolder.value?.release() }
        surfaceHolder.value = null
        currentResHolder.intValue = 0
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        runCatching {
            val mp = playerHolder.value
            if (mp != null && mp.isPlaying) mp.pause()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        runCatching {
            val mp = playerHolder.value
            if (mp != null && !mp.isPlaying && hasRenderedFrame) mp.start()
        }
    }

    /** Fit-center / contain scaling so her entire body (head to shoes) stays visible with zero zoom/crop. */
    fun applyFitCenterScale(view: TextureView, videoW: Int, videoH: Int) {
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        if (vw <= 0f || vh <= 0f || videoW <= 0 || videoH <= 0) return
        val scale = minOf(vw / videoW.toFloat(), vh / videoH.toFloat())
        val scaledW = videoW * scale
        val scaledH = videoH * scale
        val dx = (vw - scaledW) / 2f
        val dy = (vh - scaledH) * 0.20f
        val matrix = android.graphics.Matrix().apply {
            setScale(scaledW / vw, scaledH / vh)
            postTranslate(dx, dy)
        }
        view.setTransform(matrix)
    }

    fun startOrSwitchVideo(view: TextureView, st: SurfaceTexture, resId: Int) {
        val ctx = view.context
        if (currentResHolder.intValue == resId && playerHolder.value != null) return
        currentResHolder.intValue = resId
        val uri = Uri.parse("android.resource://${ctx.packageName}/$resId")
        val existingMp = playerHolder.value
        if (existingMp != null && surfaceHolder.value != null) {
            // Reuse the single MediaPlayer + Surface on 4 GB RAM devices for fast low-flicker switching
            runCatching {
                existingMp.reset()
                existingMp.setDataSource(ctx, uri)
                existingMp.setSurface(surfaceHolder.value)
                existingMp.isLooping = true
                existingMp.setVolume(0f, 0f)
                existingMp.prepareAsync()
                return
            }.onFailure {
                releasePlayer()
            }
        }
        val surface = android.view.Surface(st)
        surfaceHolder.value = surface
        val mp = MediaPlayer()
        playerHolder.value = mp
        runCatching {
            mp.setDataSource(ctx, uri)
            mp.setSurface(surface)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnVideoSizeChangedListener { _, w, h -> applyFitCenterScale(view, w, h) }
            mp.setOnPreparedListener { prepared ->
                applyFitCenterScale(view, prepared.videoWidth, prepared.videoHeight)
                prepared.start()
            }
            mp.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    hasRenderedFrame = true
                }
                false
            }
            mp.setOnErrorListener { _, _, _ -> true }
            mp.prepareAsync()
        }.onFailure {
            releasePlayer()
        }
    }

    DisposableEffect(Unit) {
        onDispose { releasePlayer() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF080A12))
            .clickable(enabled = state == LyraState.SPEAKING, onClick = onTap),
        contentAlignment = Alignment.Center
    ) {
        // Fallback image only visible until the very first video frame renders (zero white flash)
        if (!hasRenderedFrame) {
            Image(
                painter = painterResource(id = R.drawable.lyra_avatar),
                contentDescription = "Lyra",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
        AndroidView(
            modifier = Modifier.fillMaxSize().alpha(if (hasRenderedFrame) 1f else 0f),
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = false
                    tag = videoRes
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            startOrSwitchVideo(this@apply, st, (tag as? Int) ?: videoRes)
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                            playerHolder.value?.let { applyFitCenterScale(this@apply, it.videoWidth, it.videoHeight) }
                        }
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            releasePlayer()
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            },
            update = { view ->
                view.tag = videoRes
                val st = view.surfaceTexture
                if (st != null && currentResHolder.intValue != videoRes) {
                    startOrSwitchVideo(view, st, videoRes)
                }
            }
        )
        // Subtle bottom dark fade for clean legibility behind the overlaid controls (no heavy blur)
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.0f to Color(0x66080A12),
                    0.12f to Color.Transparent,
                    0.72f to Color.Transparent,
                    1.0f to Color(0xDD080A12)
                )
            )
        )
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
private fun ReplyCard(
    text: String,
    emotion: LyraEmotion = LyraEmotion.NEUTRAL,
    agent: YouTubeAgent? = null,
    onSaveDraft: (() -> Unit)? = null
) {
    val isCoder = agent == YouTubeAgent.LYRA_CODER
    val badgeAccent = if (isCoder) LyraCyan else Color(0xFFFF4F6D)
    val badgeTextColor = if (isCoder) LyraCyan else Color(0xFFFF8FA3)
    val borderColor = if (agent != null) badgeAccent.copy(alpha = 0.6f) else emotion.primaryColor.copy(alpha = 0.55f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xCC0D111A),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (agent != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = badgeAccent.copy(alpha = 0.2f),
                        border = BorderStroke(0.8.dp, badgeAccent.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "${agent.emoji} ${agent.badge}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeTextColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    if (onSaveDraft != null) {
                        TextButton(
                            onClick = onSaveDraft,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(26.dp)
                        ) {
                            Icon(Icons.Filled.BookmarkAdd, contentDescription = "Save Draft", tint = LyraCyan, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save Draft", style = MaterialTheme.typography.labelSmall, color = LyraCyan)
                        }
                    }
                }
            }
            FormattedMessageContent(
                text = text,
                proseStyle = MaterialTheme.typography.bodyLarge,
                proseColor = LyraText
            )
        }
    }
}

@Composable
private fun PillButton(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit = { }) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = Color(0xCC0D111A), border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))) {
        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = LyraText)
        }
    }
}

@Composable
private fun QuickActionRow(
    onGaane: () -> Unit,
    onPadhai: () -> Unit,
    onJournal: () -> Unit,
    onCreator: () -> Unit = {},
    onClipboard: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        PillButton(Icons.Filled.MusicNote, "Gaane", LyraPurple, onGaane)
        PillButton(Icons.Filled.MenuBook, "Padhai", Color(0xFF4ADE80), onPadhai)
        PillButton(Icons.Filled.Edit, "Journal", Color(0xFFF5A623), onJournal)
        PillButton(Icons.Filled.VideoLibrary, "Creator", Color(0xFFFF4F6D), onCreator)
        PillButton(Icons.Filled.ContentPaste, "Clipboard", LyraCyan, onClipboard)
    }
}

@Composable
private fun InfoCardRow(
    now: Calendar,
    weather: WeatherInfo?,
    mood: MoodState,
    aajPendingCount: Int,
    onMausam: () -> Unit,
    onAaj: () -> Unit,
    onMood: () -> Unit
) {
    val dateLabel = SimpleDateFormat("EEE, MMM", Locale.ENGLISH).format(now.time)
    val tempValue = weather?.tempLabel ?: "--°"
    val weatherSub = weather?.tip ?: "Umrangso • loading..."
    val aajSub = if (aajPendingCount > 0) "$dateLabel • $aajPendingCount left" else "$dateLabel • all done!"
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InfoCard("Mausam", Icons.Filled.WbCloudy, LyraCyan, tempValue, weatherSub, Modifier.weight(1f), onMausam)
        InfoCard("Aaj", Icons.Filled.CalendarToday, LyraCyan, now.get(Calendar.DAY_OF_MONTH).toString(), aajSub, Modifier.weight(1f), onAaj)
        InfoCard("Mood", Icons.Filled.Favorite, Color(0xFFFF5C7A), "${mood.emoji} ${mood.label}", mood.subtitle, Modifier.weight(1f), onMood)
    }
}

@Composable
private fun InfoCard(title: String, icon: ImageVector, iconTint: Color, value: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit = { }) {
    Surface(modifier = modifier, onClick = onClick, shape = RoundedCornerShape(18.dp), color = Color(0xCC0D111A), border = BorderStroke(1.dp, LyraSurfaceVariant)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(text = title, style = MaterialTheme.typography.labelMedium, color = LyraMuted)
            }
            Spacer(Modifier.height(6.dp))
            Text(text = value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = LyraText, maxLines = 1)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = LyraMuted, maxLines = 2)
        }
    }
}

@Composable
private fun ChatInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    attachedMediaUri: Uri? = null,
    attachedIsVideo: Boolean = false,
    onAttach: () -> Unit = {},
    onClearMedia: () -> Unit = {},
    onSend: () -> Unit,
    focusRequester: FocusRequester = FocusRequester()
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (attachedMediaUri != null) {
            AttachmentPreviewChip(
                uri = attachedMediaUri,
                isVideo = attachedIsVideo,
                onRemove = onClearMedia
            )
            Spacer(Modifier.height(6.dp))
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(50),
            color = Color(0xCC0D111A),
            border = BorderStroke(1.dp, if (attachedMediaUri != null) LyraCyan.copy(alpha = 0.55f) else LyraPurple.copy(alpha = 0.3f))
        ) {
            Row(modifier = Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onAttach) {
                    Icon(
                        imageVector = Icons.Filled.AttachFile,
                        contentDescription = "Attach image or video",
                        tint = if (attachedMediaUri != null) LyraCyan else LyraMuted
                    )
                }
                TextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.weight(1f).focusRequester(focusRequester),
                    placeholder = {
                        Text(
                            if (attachedMediaUri != null) "Iske baare mein poochho ya Send dabao..." else "Lyra se kuch bhi poochho...",
                            color = LyraMuted
                        )
                    },
                    singleLine = true,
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
}

@Composable
private fun AttachmentPreviewChip(
    uri: Uri,
    isVideo: Boolean,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val thumb by produceState<ImageBitmap?>(initialValue = null, uri, isVideo) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (isVideo) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        val frame = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: retriever.frameAtTime
                        frame?.let {
                            val small = android.graphics.Bitmap.createScaledBitmap(it, 96, 96, true)
                            if (small !== it) it.recycle()
                            small.asImageBitmap()
                        }
                    } finally {
                        runCatching { retriever.release() }
                    }
                } else {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    var sample = 1
                    while (opts.outWidth / sample > 160 || opts.outHeight / sample > 160) sample *= 2
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                        ?.asImageBitmap()
                }
            }.getOrNull()
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xCC0D111A),
        border = BorderStroke(1.dp, LyraCyan.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF141A29)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumb
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (isVideo) Icons.Filled.Videocam else Icons.Filled.Image,
                        contentDescription = null,
                        tint = LyraCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = if (isVideo) "Video attached" else "Image attached",
                style = MaterialTheme.typography.labelMedium,
                color = LyraText
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Remove attachment",
                    tint = LyraMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun BottomNavBar(
    state: LyraState,
    emotion: LyraEmotion = LyraEmotion.NEUTRAL,
    onScanScreen: () -> Unit,
    onScan: () -> Unit,
    onYaadein: () -> Unit,
    onChat: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxWidth(), color = Color(0xCC0D111A), border = BorderStroke(1.dp, LyraSurfaceVariant)) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(Icons.Filled.Home, "Home", selected = true)
            NavItem(Icons.Filled.CameraAlt, "Scan", onClick = onScan)
            ScanScreenOrb(state = state, emotion = emotion, onClick = onScanScreen)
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
private fun ScanScreenOrb(state: LyraState, emotion: LyraEmotion = LyraEmotion.NEUTRAL, onClick: () -> Unit) {
    val busy = state == LyraState.THINKING || state == LyraState.SPEAKING
    Box(
        modifier = Modifier.size(64.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(emotion.primaryColor, emotion.secondaryColor))).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (state == LyraState.SPEAKING) Icons.Filled.Stop else Icons.Filled.Visibility,
            contentDescription = "Scan Screen",
            tint = Color.White,
            modifier = Modifier.size(30.dp)
        )
        if (busy && state == LyraState.THINKING) {
            CircularProgressIndicator(
                modifier = Modifier.size(56.dp),
                color = Color.White.copy(alpha = 0.7f),
                strokeWidth = 2.dp
            )
        }
    }
}

@Composable
private fun SettingsDialog(
    overlayRunning: Boolean,
    accessibilityOn: Boolean,
    hasElevenLabsKey: Boolean = false,
    currentPersonality: LyraPersonality = LyraPersonality.FRIENDLY_HINGLISH,
    onSelectPersonality: (LyraPersonality) -> Unit = {},
    onDismiss: () -> Unit,
    onSaveKey: (String) -> Unit,
    onSaveElevenLabsKey: (String) -> Unit = {},
    onClearElevenLabsKey: () -> Unit = {},
    onToggleOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenCreator: () -> Unit = {},
    wakeWordEnabled: Boolean = false,
    onToggleWakeWord: (Boolean) -> Unit = {}
) {
    var key by remember { mutableStateOf("") }
    var elevenKey by remember { mutableStateOf("") }
    AlertDialog(
        containerColor = Color(0xFF0D111A),
        onDismissRequest = onDismiss, title = { Text("Settings", color = LyraText) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedButton(
                    onClick = onOpenCreator,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFFFF4F6D)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = Color(0xFFFF4F6D), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Creator & Coder Suite (${YouTubeAgent.entries.size} Agents)", color = LyraText)
                }
                Spacer(Modifier.height(10.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF141A29),
                    border = BorderStroke(1.dp, if (wakeWordEnabled) LyraCyan else LyraSurfaceVariant)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Background Hey Lyra", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = LyraText)
                            Text(
                                text = if (wakeWordEnabled) "Offline Vosk listening ON" else "Say 'Hey Lyra' even in background",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (wakeWordEnabled) LyraCyan else LyraMuted
                            )
                        }
                        Switch(
                            checked = wakeWordEnabled,
                            onCheckedChange = onToggleWakeWord,
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = LyraCyan)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("Lyra Personality / Tone", style = MaterialTheme.typography.labelLarge, color = LyraCyan)
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LyraPersonality.entries.forEach { p ->
                        val selected = p == currentPersonality
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onSelectPersonality(p) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) LyraPurple.copy(alpha = 0.25f) else Color(0xFF141A29),
                            border = BorderStroke(1.dp, if (selected) LyraCyan else LyraSurfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(p.displayName, color = if (selected) LyraCyan else LyraText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = LyraCyan, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("Gemini API key Google AI Studio se lo aur yahan paste karo. Ye phone ke private app storage mein save hogi.", style = MaterialTheme.typography.bodySmall, color = LyraMuted)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = key, onValueChange = { key = it }, singleLine = true, label = { Text("Gemini API key") })
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = elevenKey,
                    onValueChange = { elevenKey = it },
                    singleLine = true,
                    label = { Text(if (hasElevenLabsKey) "Update ElevenLabs key (optional)" else "ElevenLabs API key (optional)") }
                )
                if (hasElevenLabsKey) {
                    TextButton(onClick = onClearElevenLabsKey) {
                        Text("Use free phone female voice (clear ElevenLabs key)", color = LyraCyan, style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    Text("Using free phone female voice (no ElevenLabs key needed).", style = MaterialTheme.typography.bodySmall, color = LyraMuted)
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onOpenAccessibility, shape = RoundedCornerShape(50)) {
                        Text("Accessibility", color = LyraText)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Service ${if (accessibilityOn) "ON" else "OFF"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (accessibilityOn) Color(0xFF4ADE80) else Color(0xFFFF8A65)
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onToggleOverlay, shape = RoundedCornerShape(50)) {
                    Text(if (overlayRunning) "Stop Live Orb" else "Launch Live Orb", color = LyraText)
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (key.isNotBlank()) onSaveKey(key.trim()); if (elevenKey.isNotBlank()) onSaveElevenLabsKey(elevenKey.trim()) }) { Text("Save key", color = LyraCyan) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close", color = LyraMuted) } }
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
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Color(0xCC0D111A), border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))) {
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
