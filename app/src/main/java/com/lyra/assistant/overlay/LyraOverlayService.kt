package com.lyra.assistant.overlay

import android.Manifest
import android.animation.ValueAnimator
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.*
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.lyra.assistant.actions.CommandRouter
import com.lyra.assistant.actions.LyraDeviceController
import com.lyra.assistant.actions.LyraUtilityHooks
import com.lyra.assistant.actions.PhoneActions
import android.speech.SpeechRecognizer
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.os.Bundle
import android.view.animation.LinearInterpolator
import android.app.Activity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lyra.assistant.ElevenLabsSynthesizer
import com.lyra.assistant.MainActivity
import com.lyra.assistant.ai.ApiKeyStore
import com.lyra.assistant.ai.EmotionParser
import com.lyra.assistant.ai.GeminiClient
import com.lyra.assistant.ai.GeminiLiveClient
import com.lyra.assistant.ai.LyraBrain
import com.lyra.assistant.ai.LyraEmotion
import com.lyra.assistant.ai.LyraLocalStore
import com.lyra.assistant.ai.LyraMemoryStore
import com.lyra.assistant.ai.VoiceManager
import com.lyra.assistant.automation.LyraToolExecutor
import com.lyra.assistant.ui.LyraOverlayBus
import com.lyra.assistant.ui.LyraState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs
import kotlin.math.sin

class LyraOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var windowManager: WindowManager? = null
    private var recognizer: SpeechRecognizer? = null
    private var orbView: FloatingLiveOrbView? = null
    private var glowView: NeonEdgeGlowView? = null
    private var hudView: LinearLayout? = null
    private var hudBadgeView: TextView? = null
    private var hudCaptionView: TextView? = null
    private var hudMuteView: TextView? = null
    private var keyStore: ApiKeyStore? = null
    private var toolExecutor: LyraToolExecutor? = null
    private var overlayVoice: VoiceManager? = null
    private var overlayBrain: LyraBrain? = null
    private var lastBrainKey: String? = null
    private var liveClient: GeminiLiveClient? = null
    private var visionHelper: LiveVisionHelper? = null
    private var hasMediaProjectionFgs = false

    /** Gemini-Live-style hands-free loop flag (single source of truth synced with LyraOverlayBus). */
    @Volatile
    private var isLiveModeActive = false
    @Volatile
    private var activeListening = false
    /** True strictly while SpeechRecognizer has an active listening session (prevents overlapping calls). */
    @Volatile
    private var isListening = false
    /** Ensures each recognizer session delivers at most one fresh transcript to Gemini. */
    @Volatile
    private var sessionHandled = false
    @Volatile
    private var pendingTranscript = ""
    private var lastCallbackText = ""
    private var lastCallbackMs = 0L
    private var pendingSpeakRunnable: Runnable? = null
    @Volatile
    private var overlayTtsSpeaking = false
    private var lastTtsDoneMs = 0L
    private var listeningJob: Job? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionChannel = Channel<SessionOutcome>(Channel.BUFFERED)

    @Volatile
    private var pendingDismissClose = false

    private val dismissCloseRunnable = Runnable {
        closeOrbAfterDismiss()
    }

    private fun closeOrbAfterDismiss() {
        runOnMain {
            pendingDismissClose = false
            mainHandler.removeCallbacks(dismissCloseRunnable)
            mainHandler.removeCallbacks(ttsWatchdogRunnable)
            mainHandler.removeCallbacks(restartListenRunnable)
            setLiveMode(false)
            overlayTtsSpeaking = false
            LyraOverlayBus.isAudioPlaying.value = false
            pauseListening(destroyRecognizer = true)
            runCatching { liveClient?.disconnect() }
            com.lyra.assistant.ai.LyraVoiceManager.abandonSpeechFocus(applicationContext)
            // onDestroy() resets LyraOverlayBus.running=false, isLiveModeActive=false,
            // releases AudioRecord/SpeechRecognizer, and resumes Vosk after 800ms delay.
            stopSelf()
        }
    }

    private fun handleDismissFarewell(result: com.lyra.assistant.ai.LyraBrainResult) {
        val parsed = EmotionParser.parse(result.text)
        val effEmotion = if (result.emotion != LyraEmotion.NEUTRAL) result.emotion else parsed.emotion
        pendingDismissClose = true
        setLiveMode(false)
        mainHandler.removeCallbacks(restartListenRunnable)
        pauseListening(destroyRecognizer = false)
        LyraOverlayBus.emotion.value = effEmotion
        LyraOverlayBus.caption.value = parsed.cleanText.take(120)
        Toast.makeText(this@LyraOverlayService, parsed.cleanText, Toast.LENGTH_SHORT).show()
        // Safety fallback in case TTS never calls onDone
        mainHandler.removeCallbacks(dismissCloseRunnable)
        mainHandler.postDelayed(dismissCloseRunnable, 10_000L)
        speakFromOverlay(parsed.cleanText, effEmotion)
    }

    private val ttsWatchdogRunnable = Runnable {
        if (pendingDismissClose) {
            closeOrbAfterDismiss()
            return@Runnable
        }
        if (overlayTtsSpeaking || LyraOverlayBus.isAudioPlaying.value) {
            android.util.Log.w("LyraOverlayService", "TTS watchdog clearing stuck speaking flags")
            overlayTtsSpeaking = false
            LyraOverlayBus.isAudioPlaying.value = false
            lastTtsDoneMs = System.currentTimeMillis()
            com.lyra.assistant.ai.LyraVoiceManager.abandonSpeechFocus(applicationContext)
            if (isLiveModeActive && !LyraOverlayBus.muted.value && !LyraOverlayBus.appMicActive.value && liveClient?.isConnected() != true) {
                LyraOverlayBus.state.value = LyraState.IDLE
                scheduleListeningRestart(POST_PLAYBACK_COOLDOWN_MS)
            } else if (!LyraOverlayBus.appMicActive.value) {
                LyraOverlayBus.state.value = LyraState.IDLE
            }
        }
    }

    private sealed class SessionOutcome {
        object Spoken : SessionOutcome()
        data class Failed(val code: Int) : SessionOutcome()
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post(block)
    }

    private fun isOverlayBusy(): Boolean {
        val st = LyraOverlayBus.state.value
        return overlayTtsSpeaking ||
            LyraOverlayBus.isAudioPlaying.value ||
            LyraOverlayBus.appMicActive.value ||
            st == LyraState.SPEAKING ||
            st == LyraState.THINKING ||
            st == LyraState.AUTOMATING
    }

    private val restartListenRunnable = Runnable {
        if (isLiveModeActive &&
            !LyraOverlayBus.muted.value &&
            liveClient?.isConnected() != true &&
            !isOverlayBusy()
        ) {
            val sinceTts = System.currentTimeMillis() - lastTtsDoneMs
            if (lastTtsDoneMs > 0L && sinceTts < POST_PLAYBACK_COOLDOWN_MS) {
                scheduleListeningRestart(POST_PLAYBACK_COOLDOWN_MS - sinceTts)
            } else {
                startRecognizerSession()
            }
        }
    }

    private fun setLiveMode(active: Boolean) {
        isLiveModeActive = active
        activeListening = active
        LyraOverlayBus.isLiveModeActive.value = active
        LyraOverlayBus.continuousMode.value = active
    }

    private fun resetOverlayBusFlags() {
        isServiceRunning = false
        setLiveMode(false)
        overlayTtsSpeaking = false
        mainHandler.removeCallbacks(ttsWatchdogRunnable)
        LyraOverlayBus.running.value = false
        LyraOverlayBus.liveConnected.value = false
        LyraOverlayBus.isLiveModeActive.value = false
        LyraOverlayBus.continuousMode.value = false
        LyraOverlayBus.isAudioPlaying.value = false
        LyraOverlayBus.visionMode.value = "OFF"
        LyraOverlayBus.caption.value = ""
        if (!LyraOverlayBus.appMicActive.value) {
            LyraOverlayBus.state.value = LyraState.IDLE
        }
    }

    private fun scheduleListeningRestart(delayMs: Long = POST_PLAYBACK_COOLDOWN_MS) {
        runOnMain {
            mainHandler.removeCallbacks(restartListenRunnable)
            if (!isLiveModeActive || LyraOverlayBus.muted.value || liveClient?.isConnected() == true) return@runOnMain
            if (isOverlayBusy()) return@runOnMain
            mainHandler.postDelayed(restartListenRunnable, delayMs)
        }
    }

    /** Immediately pauses SpeechRecognizer and clears pending restarts (safe to call from any thread). */
    private fun pauseListening(destroyRecognizer: Boolean = false) {
        runOnMain {
            mainHandler.removeCallbacks(restartListenRunnable)
            sessionHandled = true
            pendingTranscript = ""
            if (destroyRecognizer) {
                stopRecognizerSession()
            } else {
                cancelRecognizerSession()
            }
        }
    }

    private fun stopLiveModeAndSpeech() {
        setLiveMode(false)
        overlayTtsSpeaking = false
        mainHandler.removeCallbacks(ttsWatchdogRunnable)
        pendingTranscript = ""
        lastCallbackText = ""
        lastCallbackMs = 0L
        pendingSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSpeakRunnable = null
        listeningJob?.cancel()
        listeningJob = null
        pauseListening(destroyRecognizer = true)
        runCatching { overlayVoice?.stopAll() }
        com.lyra.assistant.ai.LyraVoiceManager.abandonSpeechFocus(applicationContext)
        LyraOverlayBus.isAudioPlaying.value = false
        if (!LyraOverlayBus.appMicActive.value) {
            LyraOverlayBus.state.value = LyraState.IDLE
        }
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!overlayTtsSpeaking && isLiveModeActive) {
                isListening = true
                sessionHandled = false
                pendingTranscript = ""
                LyraOverlayBus.state.value = LyraState.LISTENING
            }
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            isListening = false
        }

        override fun onError(error: Int) {
            isListening = false
            // Strictly ignore mic errors while Lyra is speaking so TTS never triggers echo loops
            if (overlayTtsSpeaking) return
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    setLiveMode(false)
                    pauseListening(destroyRecognizer = true)
                    LyraOverlayBus.state.value = LyraState.IDLE
                    Toast.makeText(this@LyraOverlayService, "Mic permission enable karo", Toast.LENGTH_SHORT).show()
                }
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    // Silent recovery: no error toast and never exit Live Mode on silence
                    if (isLiveModeActive && !LyraOverlayBus.muted.value && !isOverlayBusy()) {
                        scheduleListeningRestart(400L)
                    } else if (!overlayTtsSpeaking && !LyraOverlayBus.appMicActive.value) {
                        LyraOverlayBus.state.value = LyraState.IDLE
                    }
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT -> {
                    // Cancel & reset cleanly before retrying after ~700ms on Android 14
                    pauseListening(destroyRecognizer = true)
                    if (isLiveModeActive && !LyraOverlayBus.muted.value && !isOverlayBusy()) {
                        scheduleListeningRestart(700L)
                    } else if (!overlayTtsSpeaking && !LyraOverlayBus.appMicActive.value) {
                        LyraOverlayBus.state.value = LyraState.IDLE
                    }
                }
                SpeechRecognizer.ERROR_AUDIO,
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER -> {
                    // Retry with short backoff instead of silently killing Live Mode
                    pauseListening(destroyRecognizer = false)
                    if (isLiveModeActive && !LyraOverlayBus.muted.value && !isOverlayBusy()) {
                        scheduleListeningRestart(1000L)
                    } else if (!overlayTtsSpeaking && !LyraOverlayBus.appMicActive.value) {
                        LyraOverlayBus.state.value = LyraState.IDLE
                    }
                }
                else -> {
                    pauseListening(destroyRecognizer = false)
                    if (isLiveModeActive && !LyraOverlayBus.muted.value && !isOverlayBusy()) {
                        scheduleListeningRestart(700L)
                    } else if (!overlayTtsSpeaking && !LyraOverlayBus.appMicActive.value) {
                        LyraOverlayBus.state.value = LyraState.IDLE
                    }
                }
            }
        }

        override fun onResults(results: Bundle?) {
            // Strictly ignore duplicate or speaking-state callbacks from the recognizer itself
            if (overlayTtsSpeaking || sessionHandled) return
            sessionHandled = true
            isListening = false
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            pendingTranscript = ""
            if (text.isEmpty()) {
                if (isLiveModeActive && !LyraOverlayBus.muted.value && !isOverlayBusy()) {
                    scheduleListeningRestart(400L)
                } else {
                    LyraOverlayBus.state.value = LyraState.IDLE
                }
                return
            }
            val now = System.currentTimeMillis()
            if (text.equals(lastCallbackText, ignoreCase = true) && now - lastCallbackMs < 1200L) {
                return
            }
            lastCallbackText = text
            lastCallbackMs = now
            // Cancel recognizer immediately BEFORE dispatching to Gemini so stale callbacks cannot double-send
            pauseListening(destroyRecognizer = false)
            handleRecognizedText(text)
        }

        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        if (!Settings.canDrawOverlays(this)) {
            resetOverlayBusFlags()
            com.lyra.assistant.voice.LyraWakeWordService.resume(applicationContext, com.lyra.assistant.voice.LyraWakeWordService.POST_OVERLAY_RESUME_DELAY_MS)
            stopSelf()
            return
        }
        addViews()
        keyStore = ApiKeyStore(applicationContext)
        toolExecutor = LyraToolExecutor(applicationContext) { keyStore?.getKey() }
        overlayVoice = VoiceManager(
            context = applicationContext,
            externalSynthesizer = com.lyra.assistant.ai.LyraVoiceManager.getSharedSynthesizer(applicationContext),
            onSpeechResult = {},
            onFailure = {},
            onSpeakingStart = {
                overlayTtsSpeaking = true
                mainHandler.removeCallbacks(ttsWatchdogRunnable)
                mainHandler.postDelayed(ttsWatchdogRunnable, TTS_WATCHDOG_TIMEOUT_MS)
                pauseListening(destroyRecognizer = false)
                LyraOverlayBus.isAudioPlaying.value = true
                LyraOverlayBus.state.value = LyraState.SPEAKING
            },
            onSpeakingDone = {
                runOnMain {
                    mainHandler.removeCallbacks(ttsWatchdogRunnable)
                    overlayTtsSpeaking = false
                    pendingTranscript = ""
                    lastCallbackText = ""
                    lastCallbackMs = 0L
                    LyraOverlayBus.isAudioPlaying.value = false
                    lastTtsDoneMs = System.currentTimeMillis()
                    if (pendingDismissClose) {
                        // Goodbye TTS finished — close Orb and let onDestroy() resume Vosk after 800ms
                        closeOrbAfterDismiss()
                        return@runOnMain
                    }
                    if (isLiveModeActive && !LyraOverlayBus.muted.value && !LyraOverlayBus.appMicActive.value && liveClient?.isConnected() != true) {
                        // Automatically restart listening after ~600ms post-playback cooldown inside TTS onDone
                        LyraOverlayBus.state.value = LyraState.IDLE
                        scheduleListeningRestart(POST_PLAYBACK_COOLDOWN_MS)
                    } else {
                        if (!LyraOverlayBus.appMicActive.value) {
                            LyraOverlayBus.state.value = LyraState.IDLE
                        }
                        if (!isLiveModeActive) {
                            com.lyra.assistant.voice.LyraWakeWordService.resume(applicationContext, com.lyra.assistant.voice.LyraWakeWordService.POST_OVERLAY_RESUME_DELAY_MS)
                        }
                    }
                }
            },
            moodProvider = { LyraOverlayBus.mood.value }
        )
        com.lyra.assistant.voice.LyraWakeWordService.pause(applicationContext)
        isServiceRunning = true
        LyraOverlayBus.running.value = true
        setLiveMode(true)
        visionHelper = LiveVisionHelper(applicationContext) { jpeg ->
            liveClient?.sendJpegFrame(jpeg)
        }
        ScreenCaptureService.frameListener = { jpeg ->
            liveClient?.sendJpegFrame(jpeg)
        }
        com.lyra.assistant.actions.LyraAccessibilityService.autoPlayStatusListener = { _, _, clicked, message ->
            runOnMain {
                if (!isServiceRunning) return@runOnMain
                Toast.makeText(this@LyraOverlayService, message, Toast.LENGTH_SHORT).show()
                // Only speak the honest status when not already speaking something else
                if (!overlayTtsSpeaking && !LyraOverlayBus.isAudioPlaying.value) {
                    speakFromOverlay(
                        message,
                        if (clicked) LyraEmotion.HAPPY else LyraEmotion.CARING
                    )
                }
            }
        }
        scope.launch {
            LyraOverlayBus.state.collect { state ->
                orbView?.setLyraState(state)
                glowView?.setLyraState(state)
                updateHud(state)
                // Pause the SpeechRecognizer immediately while Lyra is speaking, thinking, or acting.
                if (state == LyraState.SPEAKING || state == LyraState.THINKING || state == LyraState.AUTOMATING) {
                    pauseListening(destroyRecognizer = false)
                }
            }
        }
        scope.launch {
            LyraOverlayBus.emotion.collect { emotion ->
                orbView?.setEmotion(emotion)
                glowView?.setEmotion(emotion)
            }
        }
        scope.launch {
            LyraOverlayBus.caption.collect { text ->
                hudCaptionView?.let { tv ->
                    val clean = EmotionParser.stripAllTags(text)
                    if (clean.isBlank()) {
                        tv.visibility = View.GONE
                    } else {
                        tv.text = clean.take(120)
                        tv.visibility = View.VISIBLE
                    }
                }
            }
        }
        scope.launch {
            LyraOverlayBus.muted.collect { isMuted ->
                liveClient?.setMuted(isMuted)
                hudMuteView?.text = if (isMuted) "Muted" else "Mute"
                if (isMuted && liveClient?.isConnected() != true) {
                    pauseListening(destroyRecognizer = false)
                    if (!overlayTtsSpeaking && !LyraOverlayBus.appMicActive.value) {
                        LyraOverlayBus.state.value = LyraState.IDLE
                    }
                } else if (!isMuted && isLiveModeActive && liveClient?.isConnected() != true && !isOverlayBusy()) {
                    scheduleListeningRestart(250L)
                }
            }
        }
        scope.launch {
            LyraOverlayBus.appMicActive.collect { inApp ->
                if (inApp) {
                    pauseListening(destroyRecognizer = true)
                } else if (isLiveModeActive && !LyraOverlayBus.muted.value && liveClient?.isConnected() != true && !isOverlayBusy()) {
                    scheduleListeningRestart(400L)
                }
            }
        }
        scope.launch {
            LyraOverlayBus.stopAllCounter.collect { count ->
                if (count > 0) {
                    stopLiveModeAndSpeech()
                    runCatching { liveClient?.disconnect() }
                    runCatching { visionHelper?.stopAll() }
                    runCatching { ScreenCaptureService.stop(applicationContext) }
                    LyraOverlayBus.liveConnected.value = false
                    LyraOverlayBus.isAudioPlaying.value = false
                    LyraOverlayBus.visionMode.value = "OFF"
                    com.lyra.assistant.voice.LyraWakeWordService.resume(
                        applicationContext,
                        com.lyra.assistant.voice.LyraWakeWordService.POST_OVERLAY_RESUME_DELAY_MS
                    )
                }
            }
        }
        startLiveOrFallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_MUTE -> {
                val next = !LyraOverlayBus.muted.value
                LyraOverlayBus.muted.value = next
                if (!next && liveClient?.isConnected() != true && !activeListening) {
                    startContinuousListening()
                }
                return START_STICKY
            }
            ACTION_TOGGLE_CAMERA -> {
                val hasCam = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                if (LyraOverlayBus.visionMode.value == "CAMERA") {
                    visionHelper?.stopCamera()
                    LyraOverlayBus.visionMode.value = "OFF"
                } else if (hasCam) {
                    val ok = visionHelper?.startCamera() == true
                    LyraOverlayBus.visionMode.value = if (ok) "CAMERA" else "OFF"
                    Toast.makeText(this, if (ok) "Camera vision ON (1 FPS)" else "Camera start failed", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Grant Camera permission first", Toast.LENGTH_SHORT).show()
                }
                return START_STICKY
            }
            ACTION_REQUEST_SCREEN_SHARE -> {
                // Never call createScreenCaptureIntent() inside LyraOverlayService; delegate to transparent Activity
                ScreenCapturePermissionActivity.launch(this)
                return START_STICKY
            }
            ACTION_START_SCREEN_SHARE -> {
                val code = intent.getIntExtra(EXTRA_PROJECTION_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_PROJECTION_DATA)
                if (code == Activity.RESULT_OK && data != null) {
                    ScreenCaptureService.start(this, code, data)
                } else {
                    ScreenCapturePermissionActivity.launch(this)
                }
                return START_STICKY
            }
            ACTION_STOP_VISION -> {
                visionHelper?.stopAll()
                ScreenCaptureService.stop(this)
                LyraOverlayBus.visionMode.value = "OFF"
                return START_STICKY
            }
        }
        startForegroundCompat()
        isServiceRunning = true
        LyraOverlayBus.running.value = true
        if (orbView == null && Settings.canDrawOverlays(this)) {
            addViews()
        }
        val startLiveMode = intent?.getBooleanExtra(EXTRA_START_LIVE_MODE, false) == true
        if (startLiveMode) {
            android.util.Log.d("LYRA_WAKE", "LyraOverlayService received EXTRA_START_LIVE_MODE=true")
            LyraOverlayBus.muted.value = false
            if (liveClient?.isConnected() != true && !isLiveModeActive) {
                setLiveMode(true)
                startLiveOrFallback()
            } else if (liveClient == null && !isListening && !isOverlayBusy()) {
                startLiveOrFallback()
            }
        } else if (liveClient?.isConnected() != true && !isLiveModeActive) {
            setLiveMode(true)
            startLiveOrFallback()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val restartPi = PendingIntent.getService(
            applicationContext,
            4002,
            Intent(applicationContext, LyraOverlayService::class.java),
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = getSystemService(ALARM_SERVICE) as AlarmManager
        val triggerAt = SystemClock.elapsedRealtime() + 1500L
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, restartPi)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, restartPi)
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        stopLiveModeAndSpeech()
        mainHandler.removeCallbacksAndMessages(null)
        ScreenCaptureService.frameListener = null
        com.lyra.assistant.actions.LyraAccessibilityService.autoPlayStatusListener = null
        runCatching { ScreenCaptureService.stop(applicationContext) }
        runCatching { visionHelper?.release() }
        visionHelper = null
        runCatching { liveClient?.release() }
        liveClient = null
        runCatching { overlayVoice?.release() }
        overlayVoice = null
        overlayBrain = null
        scope.cancel()
        glowView?.stopAnim()
        orbView?.stopAnim()
        removeSafe(glowView)
        removeSafe(hudView)
        removeSafe(orbView)
        glowView = null
        hudView = null
        hudBadgeView = null
        hudCaptionView = null
        hudMuteView = null
        orbView = null
        resetOverlayBusFlags()
        com.lyra.assistant.voice.LyraWakeWordService.resume(
            applicationContext,
            com.lyra.assistant.voice.LyraWakeWordService.POST_OVERLAY_RESUME_DELAY_MS
        )
        super.onDestroy()
    }

    private fun addViews() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val glow = NeonEdgeGlowView(this)
        val glowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        runCatching {
            wm.addView(glow, glowParams)
            glowView = glow
        }

        val size = dp(84)
        val orb = FloatingLiveOrbView(this)
        val orbParams = WindowManager.LayoutParams(
            size,
            size,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - size - dp(16)
            y = resources.displayMetrics.heightPixels / 2 - size / 2
        }
        orb.setOnTouchListener(orbTouchListener(orbParams))
        runCatching {
            wm.addView(orb, orbParams)
            orbView = orb
        }

        // Compact floating status badge + live caption + Mute/Pause button
        val badge = TextView(this).apply {
            text = "● LIVE"
            setTextColor(Color.parseColor("#00E5FF"))
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        val muteBtn = TextView(this).apply {
            text = if (LyraOverlayBus.muted.value) "Muted" else "Mute"
            setTextColor(Color.WHITE)
            textSize = 10f
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setOnClickListener {
                val next = !LyraOverlayBus.muted.value
                LyraOverlayBus.muted.value = next
                if (!next && liveClient?.isConnected() != true && !activeListening) {
                    startContinuousListening()
                }
            }
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(badge)
            addView(muteBtn)
        }
        val captionTv = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#E6F1FF"))
            textSize = 11f
            maxLines = 2
            setPadding(dp(8), dp(2), dp(8), dp(4))
            visibility = View.GONE
        }
        val hud = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.argb(205, 11, 16, 32))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.argb(140, 0, 229, 255))
            }
            addView(topRow)
            addView(captionTv)
        }
        val hudParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(42)
        }
        runCatching {
            wm.addView(hud, hudParams)
            hudView = hud
            hudBadgeView = badge
            hudCaptionView = captionTv
            hudMuteView = muteBtn
        }
    }

    private fun updateHud(state: LyraState) {
        val badge = hudBadgeView ?: return
        val mode = if (LyraOverlayBus.liveConnected.value) "LIVE" else "VOICE"
        val (label, colorHex) = when (state) {
            LyraState.LISTENING -> "● $mode • Listening" to "#00E5FF"
            LyraState.SPEAKING -> "● $mode • Speaking" to "#FF4FD8"
            LyraState.THINKING -> "● $mode • Thinking" to "#FFC857"
            LyraState.AUTOMATING -> "● $mode • Acting" to "#4ADE80"
            LyraState.IDLE -> "● $mode • Ready" to "#9B5CFF"
        }
        badge.text = label
        badge.setTextColor(Color.parseColor(colorHex))
    }

    private fun startLiveOrFallback() {
        com.lyra.assistant.voice.LyraWakeWordService.pause(applicationContext)
        val key = keyStore?.getKey()
        val tools = toolExecutor
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!key.isNullOrBlank() && tools != null && hasMic) {
            pauseListening(destroyRecognizer = true)
            overlayTtsSpeaking = false
            LyraOverlayBus.isAudioPlaying.value = false
            mainHandler.removeCallbacks(ttsWatchdogRunnable)
            val oldClient = liveClient
            liveClient = null
            if (oldClient != null) {
                scope.launch(Dispatchers.IO) { runCatching { oldClient.release() } }
            }
            lateinit var client: GeminiLiveClient
            client = GeminiLiveClient(
                apiKey = key,
                tools = tools,
                onState = { st ->
                    scope.launch {
                        if (liveClient !== client) return@launch
                        val speaking = st == LyraState.SPEAKING
                        LyraOverlayBus.isAudioPlaying.value = speaking
                        if (speaking) {
                            com.lyra.assistant.ai.LyraVoiceManager.requestSpeechFocus(applicationContext)
                        } else {
                            com.lyra.assistant.ai.LyraVoiceManager.abandonSpeechFocus(applicationContext)
                        }
                        LyraOverlayBus.state.value = st
                    }
                },
                onCaption = { text ->
                    val clean = EmotionParser.stripAllTags(text)
                    scope.launch {
                        if (liveClient === client) LyraOverlayBus.caption.value = clean
                    }
                },
                onConnectionChanged = { ok ->
                    scope.launch {
                        if (liveClient !== client) return@launch
                        LyraOverlayBus.liveConnected.value = ok
                        if (!ok) {
                            overlayTtsSpeaking = false
                            LyraOverlayBus.isAudioPlaying.value = false
                            com.lyra.assistant.ai.LyraVoiceManager.abandonSpeechFocus(applicationContext)
                        }
                        updateHud(LyraOverlayBus.state.value)
                    }
                },
                onFallbackNeeded = { reason ->
                    scope.launch {
                        if (liveClient !== client) return@launch
                        liveClient = null
                        mainHandler.removeCallbacks(ttsWatchdogRunnable)
                        overlayTtsSpeaking = false
                        LyraOverlayBus.liveConnected.value = false
                        LyraOverlayBus.isAudioPlaying.value = false
                        com.lyra.assistant.ai.LyraVoiceManager.abandonSpeechFocus(applicationContext)
                        LyraOverlayBus.state.value = LyraState.IDLE
                        scope.launch(Dispatchers.IO) { runCatching { client.release() } }
                        if (LyraOverlayBus.running.value && !LyraOverlayBus.muted.value) {
                            Toast.makeText(
                                this@LyraOverlayService,
                                "Live API unavailable ($reason) — using hands-free voice",
                                Toast.LENGTH_SHORT
                            ).show()
                            setLiveMode(true)
                            startContinuousListening()
                        } else {
                            setLiveMode(false)
                            com.lyra.assistant.voice.LyraWakeWordService.resume(applicationContext, com.lyra.assistant.voice.LyraWakeWordService.POST_OVERLAY_RESUME_DELAY_MS)
                        }
                    }
                }
            )
            liveClient = client
            client.connect()
        } else {
            startContinuousListening()
        }
    }

    private fun orbTouchListener(params: WindowManager.LayoutParams): View.OnTouchListener {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var downTime = 0L
        var moved = false

        return View.OnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    downTime = SystemClock.uptimeMillis()
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = startX + dx.toInt()
                    params.y = startY + dy.toInt()
                    runCatching { windowManager?.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val heldMs = SystemClock.uptimeMillis() - downTime
                    when {
                        !moved && heldMs > 650L -> {
                            Toast.makeText(this, "Lyra Live Orb band ho gaya", Toast.LENGTH_SHORT).show()
                            stopSelf()
                        }
                        !moved -> {
                            val live = liveClient
                            val currentlySpeaking = overlayTtsSpeaking ||
                                LyraOverlayBus.state.value == LyraState.SPEAKING ||
                                LyraOverlayBus.isAudioPlaying.value
                            if (isLiveModeActive && currentlySpeaking) {
                                // Tap-to-Interrupt (Barge-In): halt TTS/audio immediately & jump to Listening after ~250ms
                                pendingSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
                                pendingSpeakRunnable = null
                                mainHandler.removeCallbacks(restartListenRunnable)
                                mainHandler.removeCallbacks(ttsWatchdogRunnable)
                                overlayTtsSpeaking = false
                                LyraOverlayBus.isAudioPlaying.value = false
                                lastCallbackText = ""
                                lastCallbackMs = 0L
                                com.lyra.assistant.ai.LyraVoiceManager.abandonSpeechFocus(applicationContext)
                                if (live != null && live.isConnected()) {
                                    live.bargeIn()
                                    LyraOverlayBus.state.value = LyraState.IDLE
                                    mainHandler.postDelayed({
                                        if (isLiveModeActive && live.isConnected() && !LyraOverlayBus.muted.value) {
                                            LyraOverlayBus.state.value = LyraState.LISTENING
                                        }
                                    }, 250L)
                                } else {
                                    runCatching { overlayVoice?.stopSpeaking() }
                                    LyraOverlayBus.state.value = LyraState.IDLE
                                    scheduleListeningRestart(250L)
                                }
                            } else if (live != null && live.isConnected()) {
                                val nextMute = !LyraOverlayBus.muted.value
                                LyraOverlayBus.muted.value = nextMute
                                Toast.makeText(
                                    this,
                                    if (nextMute) "Live mic muted (tap to unmute)" else "Live mic active",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else if (isLiveModeActive) {
                                stopLiveModeAndSpeech()
                                com.lyra.assistant.voice.LyraWakeWordService.resume(applicationContext, com.lyra.assistant.voice.LyraWakeWordService.POST_OVERLAY_RESUME_DELAY_MS)
                                Toast.makeText(this, "Live Mode paused (tap to resume)", Toast.LENGTH_SHORT).show()
                            } else {
                                LyraOverlayBus.muted.value = false
                                setLiveMode(true)
                                startLiveOrFallback()
                                Toast.makeText(this, "Sun rahi hoon...", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun removeSafe(view: View?) {
        if (view != null) runCatching { windowManager?.removeView(view) }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun startForegroundCompat() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(CHANNEL_ID) == null
        ) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Lyra Live Orb", NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) }
            )
        }
        val openPi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, LyraOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lyra Live Orb active hai")
            .setContentText("Tap orb to speak • Long-press to stop")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPi)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val hasMic = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                if (hasMic) fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                if (hasMediaProjectionFgs) fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            resetOverlayBusFlags()
            com.lyra.assistant.voice.LyraWakeWordService.resume(applicationContext, com.lyra.assistant.voice.LyraWakeWordService.POST_OVERLAY_RESUME_DELAY_MS)
            stopSelf()
        }
    }


    private fun startContinuousListening() {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            setLiveMode(false)
            com.lyra.assistant.voice.LyraWakeWordService.resume(applicationContext, com.lyra.assistant.voice.LyraWakeWordService.POST_OVERLAY_RESUME_DELAY_MS)
            Toast.makeText(this, "Live Orb mic ke liye Microphone permission do", Toast.LENGTH_SHORT).show()
            return
        }
        setLiveMode(true)
        listeningJob?.cancel()
        listeningJob = null
        mainHandler.removeCallbacks(restartListenRunnable)
        if (LyraOverlayBus.muted.value || isOverlayBusy()) {
            return
        }
        // Start listening immediately when Live Mode turns ON; honor a ~600ms cooldown right after TTS
        val sinceTts = System.currentTimeMillis() - lastTtsDoneMs
        if (lastTtsDoneMs > 0L && sinceTts < POST_PLAYBACK_COOLDOWN_MS) {
            scheduleListeningRestart(POST_PLAYBACK_COOLDOWN_MS - sinceTts)
        } else {
            runOnMain { startRecognizerSession() }
        }
    }

    private fun stopContinuousListening() {
        setLiveMode(false)
        listeningJob?.cancel()
        listeningJob = null
        pauseListening(destroyRecognizer = true)
        if (!LyraOverlayBus.appMicActive.value && !overlayTtsSpeaking) {
            LyraOverlayBus.state.value = LyraState.IDLE
        }
    }

    private fun startRecognizerSession() {
        runOnMain {
            if (!isLiveModeActive || LyraOverlayBus.muted.value || isOverlayBusy()) return@runOnMain
            if (LyraOverlayBus.appMicActive.value) return@runOnMain
            mainHandler.removeCallbacks(restartListenRunnable)

            // Guard against overlapping startListening() calls on Android 14
            if (isListening) {
                cancelRecognizerSession()
                scheduleListeningRestart(700L)
                return@runOnMain
            }

            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                setLiveMode(false)
                LyraOverlayBus.state.value = LyraState.IDLE
                Toast.makeText(this, "Speech recognition available nahi hai", Toast.LENGTH_SHORT).show()
                return@runOnMain
            }

            // Safely cancel any leftover session before starting a fresh one
            val active = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(recognitionListener)
            }.also { recognizer = it }
            runCatching { active.cancel() }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            }
            isListening = true
            sessionHandled = false
            pendingTranscript = ""
            LyraOverlayBus.state.value = LyraState.LISTENING
            try {
                active.startListening(intent)
            } catch (_: Exception) {
                isListening = false
                sessionHandled = true
                stopRecognizerSession()
                if (isLiveModeActive && !isOverlayBusy()) {
                    scheduleListeningRestart(700L)
                } else {
                    LyraOverlayBus.state.value = LyraState.IDLE
                }
            }
        }
    }

    private fun cancelRecognizerSession() {
        isListening = false
        sessionHandled = true
        val current = recognizer ?: return
        // Call cancel() only (never stopListening() before cancel()) so Android 14 won't emit a stale onResults()
        runCatching { current.cancel() }
    }

    private fun stopRecognizerSession() {
        isListening = false
        sessionHandled = true
        val current = recognizer ?: return
        recognizer = null
        runCatching {
            current.cancel()
            current.destroy()
        }
    }

    private fun getOrCreateBrain(): LyraBrain? {
        val key = keyStore?.getKey() ?: return null
        val tools = toolExecutor ?: return null
        if (overlayBrain == null || lastBrainKey != key) {
            lastBrainKey = key
            val memoryStore = LyraMemoryStore(applicationContext)
            overlayBrain = LyraBrain(
                client = GeminiClient(key),
                tools = tools,
                extraContextProvider = {
                    val focusMode = LyraOverlayBus.focusMode.value
                    val personality = LyraOverlayBus.personality.value
                    val mood = LyraOverlayBus.mood.value
                    val memoryBlock = memoryStore.buildPromptBlock(LyraMemoryStore.DEFAULT_PROMPT_LIMIT)
                    buildString {
                        appendLine(focusMode.promptInstruction)
                        appendLine("Active personality: ${personality.displayName}. ${personality.promptInstruction}")
                        appendLine("User current mood: ${mood.label} (${mood.subtitle}). ${mood.toneHint}")
                        if (memoryBlock.isNotEmpty()) {
                            appendLine(memoryBlock)
                        }
                    }
                }
            ) { running ->
                LyraOverlayBus.state.value = if (running) LyraState.AUTOMATING else LyraState.THINKING
            }
        }
        return overlayBrain
    }

    private fun speakFromOverlay(text: String, emotion: LyraEmotion = LyraEmotion.NEUTRAL) {
        val parsed = EmotionParser.parse(text)
        val effectiveEmotion = if (parsed.emotion != LyraEmotion.NEUTRAL) parsed.emotion else emotion
        val clean = parsed.cleanText.trim()
        if (clean.isEmpty()) {
            if (pendingDismissClose) {
                closeOrbAfterDismiss()
                return
            }
            if (isLiveModeActive && !LyraOverlayBus.muted.value && !LyraOverlayBus.appMicActive.value) {
                LyraOverlayBus.state.value = LyraState.IDLE
                scheduleListeningRestart(400L)
            }
            return
        }
        LyraOverlayBus.emotion.value = effectiveEmotion
        if (LyraOverlayBus.stealthMode.value) {
            LyraOverlayBus.caption.value = clean.take(120)
            LyraOverlayBus.state.value = LyraState.IDLE
            if (pendingDismissClose) {
                mainHandler.postDelayed({ closeOrbAfterDismiss() }, 600L)
                return
            }
            if (isLiveModeActive && !LyraOverlayBus.muted.value && !LyraOverlayBus.appMicActive.value) {
                scheduleListeningRestart(400L)
            }
            return
        }
        // Strictly cancel mic & wait ~160ms before requesting speech focus / starting TTS
        // so the mic and TTS audio streams never fight over audio focus on Android 14.
        overlayTtsSpeaking = true
        mainHandler.removeCallbacks(ttsWatchdogRunnable)
        mainHandler.postDelayed(ttsWatchdogRunnable, TTS_WATCHDOG_TIMEOUT_MS)
        pendingSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        pauseListening(destroyRecognizer = false)
        val startSpeak = Runnable {
            pendingSpeakRunnable = null
            if (!overlayTtsSpeaking) return@Runnable
            com.lyra.assistant.ai.LyraVoiceManager.requestSpeechFocus(applicationContext)
            overlayVoice?.speak(clean, effectiveEmotion) ?: run {
                mainHandler.removeCallbacks(ttsWatchdogRunnable)
                overlayTtsSpeaking = false
                LyraOverlayBus.isAudioPlaying.value = false
                lastTtsDoneMs = System.currentTimeMillis()
                com.lyra.assistant.ai.LyraVoiceManager.abandonSpeechFocus(applicationContext)
                LyraOverlayBus.state.value = LyraState.IDLE
                if (pendingDismissClose) {
                    closeOrbAfterDismiss()
                } else if (isLiveModeActive && !LyraOverlayBus.muted.value && !LyraOverlayBus.appMicActive.value) {
                    scheduleListeningRestart(POST_PLAYBACK_COOLDOWN_MS)
                }
            }
        }
        pendingSpeakRunnable = startSpeak
        mainHandler.postDelayed(startSpeak, 160L)
    }

    /**
     * Handles voice commands directly inside the floating orb service WITHOUT bringing
     * MainActivity to the foreground, so AccessibilityService can read & tap the active app.
     */
    private fun handleRecognizedText(rawSpoken: String) {
        val spoken = rawSpoken.trim()
        pendingTranscript = ""
        if (spoken.isEmpty()) {
            if (isLiveModeActive && !LyraOverlayBus.muted.value && !isOverlayBusy()) {
                scheduleListeningRestart(400L)
            }
            return
        }

        // -1. Voice dismiss / farewell command ("ab jao", "bye", "goodnight", "band ho jao", etc.)
        // Handled first so it works instantaneously both online and offline.
        val dismissResult = LyraBrain.detectDismissIntent(spoken)
        if (dismissResult != null && dismissResult.shouldCloseOrb) {
            handleDismissFarewell(dismissResult)
            return
        }

        // 0. Check "yaad rakhna ..." / "remember that ..." / "save this memory ..." shortcut
        val memoryFact = LyraMemoryStore.extractMemoryCommand(spoken)
        if (memoryFact != null) {
            LyraMemoryStore(applicationContext).add(memoryFact)
            val ack = "Theek hai, yaad rakh liya: $memoryFact"
            Toast.makeText(this@LyraOverlayService, ack, Toast.LENGTH_SHORT).show()
            speakFromOverlay(ack, LyraEmotion.HAPPY)
            return
        }

        // 0.5 Lightweight utility hooks (#39, #44, #51, #69)
        val lowerSpoken = spoken.lowercase()
        val isBuildStatus = lowerSpoken.contains("build status") || lowerSpoken.contains("github build") ||
            lowerSpoken.contains("ci status") || lowerSpoken.contains("actions status")
        val isConfirmDelete = lowerSpoken.contains("confirm delete duplicates") ||
            lowerSpoken.contains("approve cleanup") || lowerSpoken.contains("delete duplicates confirm")
        val isScanDownloads = lowerSpoken.contains("scan downloads") || lowerSpoken.contains("check duplicates") ||
            lowerSpoken.contains("duplicate files") || lowerSpoken.contains("temp files")
        val isSortDownloads = lowerSpoken.contains("sort downloads") || lowerSpoken.contains("organize downloads")
        val isSha256 = lowerSpoken.contains("sha256") || lowerSpoken.contains("sha-256") || lowerSpoken.contains("checksum")
        if (isBuildStatus || isConfirmDelete || isScanDownloads || isSortDownloads || isSha256) {
            LyraOverlayBus.state.value = LyraState.THINKING
            LyraOverlayBus.emotion.value = LyraEmotion.THINKING
            scope.launch {
                val (msg, speech) = when {
                    isBuildStatus -> {
                        val res = LyraUtilityHooks.fetchLatestBuildStatus()
                        res to EmotionParser.stripForSpeech(res)
                    }
                    isConfirmDelete -> {
                        val res = LyraUtilityHooks.confirmDeletePendingCleanup()
                        res to res
                    }
                    isScanDownloads -> {
                        val res = LyraUtilityHooks.scanDownloadsForCleanup()
                        val sp = if (res.startsWith("[PENDING_APPROVAL]")) {
                            "Downloads scan complete. Duplicate ya temp files mili hain. Delete karne ke liye confirm delete duplicates bolo."
                        } else {
                            res
                        }
                        res to sp
                    }
                    isSortDownloads -> {
                        val res = LyraUtilityHooks.sortDownloadsFolder()
                        res to res
                    }
                    else -> {
                        val res = LyraUtilityHooks.computeLatestDownloadApkSha256()
                        val sp = if (res.contains("SHA-256")) "APK ka SHA-256 checksum ready hai." else res
                        res to sp
                    }
                }
                Toast.makeText(this@LyraOverlayService, msg.take(140), Toast.LENGTH_LONG).show()
                speakFromOverlay(speech.ifBlank { "Done!" }, LyraEmotion.SERIOUS)
            }
            return
        }

        // 1. Local-first routing (0 ms AI latency): LyraDeviceController + CapabilityRegistry + PhoneActions
        val actionResult = CommandRouter.route(this@LyraOverlayService, spoken)
        if (actionResult != null) {
            Toast.makeText(this@LyraOverlayService, actionResult, Toast.LENGTH_SHORT).show()
            if (!actionResult.startsWith("Stopped all")) {
                val spokenResult = if (actionResult.startsWith("Clipboard preview:")) {
                    "Clipboard mein text mil gaya. Isse summarize karoon, code error fix karoon, ya simple Hinglish mein explain karoon?"
                } else {
                    actionResult
                }
                speakFromOverlay(spokenResult, LyraEmotion.HAPPY)
            }
            return
        }

        // 1.5 Offline fallback before calling Gemini / YouTubeAgentRouter
        if (!LyraDeviceController.isOnline(applicationContext)) {
            val offlineMsg = LyraDeviceController.OFFLINE_FALLBACK_MESSAGE
            Toast.makeText(this@LyraOverlayService, offlineMsg, Toast.LENGTH_SHORT).show()
            speakFromOverlay(offlineMsg, LyraEmotion.CARING)
            return
        }

        // 2. Check YouTube Creator Agent intents before standard chat
        val ytAgent = com.lyra.assistant.ai.YouTubeAgentRouter.detectIntent(spoken)
        if (ytAgent != null) {
            val key = keyStore?.getKey()
            if (key == null) {
                Toast.makeText(this@LyraOverlayService, "Pehle Lyra app mein Gemini API key daalo", Toast.LENGTH_SHORT).show()
                LyraOverlayBus.state.value = LyraState.IDLE
                if (isLiveModeActive) scheduleListeningRestart(500L)
                return
            }
            LyraOverlayBus.state.value = LyraState.THINKING
            LyraOverlayBus.emotion.value = LyraEmotion.THINKING
            scope.launch {
                try {
                    val store = LyraLocalStore(applicationContext)
                    val sysPrompt = com.lyra.assistant.ai.YouTubeAgentRouter.buildSystemPrompt(
                        agent = ytAgent,
                        personality = LyraOverlayBus.personality.value,
                        mood = LyraOverlayBus.mood.value,
                        memories = store.loadMemories(),
                        focusMode = LyraOverlayBus.focusMode.value
                    )
                    val contents = listOf(
                        org.json.JSONObject()
                            .put("role", "user")
                            .put("parts", org.json.JSONArray().put(org.json.JSONObject().put("text", spoken)))
                    )
                    val reply = GeminiClient(key).generate(
                        systemPrompt = sysPrompt,
                        contents = contents,
                        withTools = false,
                        maxOutputTokens = 1400
                    )
                    val raw = if (reply is com.lyra.assistant.ai.GeminiReply.Text) reply.text else ""
                    val parsed = EmotionParser.parse(raw)
                    val summary = com.lyra.assistant.ai.YouTubeAgentRouter.extractSpokenSummary(ytAgent, parsed.cleanText)
                    val display = com.lyra.assistant.ai.YouTubeAgentRouter.formatForDisplay(parsed.cleanText)
                    if (ytAgent.autoSaveDraft && display.isNotBlank()) {
                        val title = com.lyra.assistant.ai.YouTubeAgentRouter.buildDraftTitle(ytAgent, spoken)
                        store.addCreatorDraft(ytAgent, title, display)
                    }
                    LyraOverlayBus.emotion.value = parsed.emotion
                    Toast.makeText(this@LyraOverlayService, "${ytAgent.badge}: ${summary.take(90)}", Toast.LENGTH_SHORT).show()
                    speakFromOverlay(summary, parsed.emotion)
                } catch (e: Exception) {
                    android.util.Log.e("LyraOverlayService", "YouTube agent call failed", e)
                    val msg = LyraDeviceController.formatApiError(applicationContext, e)
                    Toast.makeText(this@LyraOverlayService, msg, Toast.LENGTH_SHORT).show()
                    speakFromOverlay(msg, LyraEmotion.SERIOUS)
                }
            }
            return
        }

        // 3. Ask Gemini right in the background — keep YouTube / target app in the foreground!
        val brain = getOrCreateBrain()
        if (brain == null) {
            Toast.makeText(this@LyraOverlayService, "Pehle Lyra app mein Gemini API key daalo", Toast.LENGTH_SHORT).show()
            LyraOverlayBus.state.value = LyraState.IDLE
            if (isLiveModeActive) scheduleListeningRestart(500L)
            return
        }
        pendingTranscript = ""
        LyraOverlayBus.state.value = LyraState.THINKING
        LyraOverlayBus.emotion.value = LyraEmotion.THINKING
        scope.launch {
            try {
                pendingTranscript = ""
                val brainResult = brain.replyWithAction(spoken)
                if (brainResult.text.isBlank() && brainResult.resolvedAction == com.lyra.assistant.ai.LyraAction.NONE) {
                    if (!brain.isBusy() && LyraOverlayBus.state.value == LyraState.THINKING) {
                        LyraOverlayBus.state.value = LyraState.IDLE
                        if (isLiveModeActive && !LyraOverlayBus.muted.value) scheduleListeningRestart(400L)
                    }
                    return@launch
                }
                val outcome = com.lyra.assistant.actions.LyraActionRouter.execute(
                    context = applicationContext,
                    result = brainResult,
                    apiKey = keyStore?.getKey()
                )
                val finalText = outcome.overrideReply ?: brainResult.text
                val finalEmotion = outcome.overrideEmotion ?: brainResult.emotion
                if (outcome.closeOrb) {
                    handleDismissFarewell(brainResult.copy(text = finalText, emotion = finalEmotion))
                    return@launch
                }
                val parsed = EmotionParser.parse(finalText)
                val effEmotion = if (finalEmotion != LyraEmotion.NEUTRAL) finalEmotion else parsed.emotion
                LyraOverlayBus.emotion.value = effEmotion
                Toast.makeText(this@LyraOverlayService, parsed.cleanText.take(120), Toast.LENGTH_SHORT).show()
                speakFromOverlay(parsed.cleanText, effEmotion)
            } catch (e: Exception) {
                android.util.Log.e("LyraOverlayService", "Gemini reply failed", e)
                val msg = LyraDeviceController.formatApiError(applicationContext, e)
                Toast.makeText(this@LyraOverlayService, msg, Toast.LENGTH_SHORT).show()
                speakFromOverlay(msg, LyraEmotion.SERIOUS)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "lyra_overlay"
        private const val NOTIFICATION_ID = 4001
        private const val POST_PLAYBACK_COOLDOWN_MS = 600L
        private const val TTS_WATCHDOG_TIMEOUT_MS = 25_000L
        const val ACTION_STOP = "com.lyra.assistant.overlay.STOP"
        const val ACTION_TOGGLE_MUTE = "com.lyra.assistant.overlay.TOGGLE_MUTE"
        const val ACTION_TOGGLE_CAMERA = "com.lyra.assistant.overlay.TOGGLE_CAMERA"
        const val ACTION_REQUEST_SCREEN_SHARE = "com.lyra.assistant.overlay.REQUEST_SCREEN_SHARE"
        const val ACTION_START_SCREEN_SHARE = "com.lyra.assistant.overlay.START_SCREEN_SHARE"
        const val ACTION_STOP_VISION = "com.lyra.assistant.overlay.STOP_VISION"
        const val EXTRA_TOGGLE_LISTEN = "com.lyra.assistant.TOGGLE_LISTEN"
        const val EXTRA_START_LIVE_MODE = "extra_start_live_mode"
        const val EXTRA_PROJECTION_CODE = "extra_projection_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, LyraOverlayService::class.java))
        }

        fun sendAction(context: Context, action: String) {
            ContextCompat.startForegroundService(context, Intent(context, LyraOverlayService::class.java).setAction(action))
        }

        fun startScreenShare(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, LyraOverlayService::class.java)
                .setAction(ACTION_START_SCREEN_SHARE)
                .putExtra(EXTRA_PROJECTION_CODE, resultCode)
                .putExtra(EXTRA_PROJECTION_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LyraOverlayService::class.java))
        }
    }
}

private class NeonEdgeGlowView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val matrix = Matrix()
    private var activeState: LyraState = LyraState.IDLE
    private var activeEmotion: LyraEmotion = LyraEmotion.NEUTRAL
    private var angle = 0f
    private var colors = intArrayOf(
        Color.parseColor("#00E5FF"),
        Color.parseColor("#7C4DFF"),
        Color.parseColor("#FF4FD8"),
        Color.parseColor("#00FFA3"),
        Color.parseColor("#00E5FF")
    )
    private var shader: SweepGradient? = null

    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { angle = it.animatedValue as Float; invalidate() }
        start()
    }

    init { setWillNotDraw(false) }

    fun setLyraState(state: LyraState) {
        activeState = state
        updateDuration()
        invalidate()
    }

    fun setEmotion(emotion: LyraEmotion) {
        activeEmotion = emotion
        colors = emotion.hexColors()
        if (width > 0 && height > 0) {
            shader = SweepGradient(width / 2f, height / 2f, colors, null)
        }
        updateDuration()
        invalidate()
    }

    private fun updateDuration() {
        val base = if (activeState == LyraState.IDLE) 3200L else 1400L
        animator.duration = (base / activeEmotion.speedMultiplier).toLong().coerceIn(700L, 5200L)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shader = SweepGradient(w / 2f, h / 2f, colors, null)
    }

    override fun onDraw(canvas: Canvas) {
        val current = shader ?: return
        val d = resources.displayMetrics.density
        matrix.reset()
        matrix.postRotate(angle, width / 2f, height / 2f)
        current.setLocalMatrix(matrix)

        val pulse = (0.75f + 0.25f * sin(Math.toRadians(angle.toDouble() * 2))).toFloat()
        val coreStroke = (if (activeState == LyraState.IDLE) 4f else 6f) * d
        val softStroke = coreStroke * 3f
        val corner = 34f * d

        glowPaint.shader = current
        glowPaint.strokeWidth = softStroke
        glowPaint.alpha = (if (activeState == LyraState.IDLE) 75f * pulse else 120f * pulse).toInt().coerceIn(30, 160)
        rect.set(softStroke / 2f, softStroke / 2f, width - softStroke / 2f, height - softStroke / 2f)
        canvas.drawRoundRect(rect, corner, corner, glowPaint)

        paint.shader = current
        paint.strokeWidth = coreStroke
        paint.alpha = if (activeState == LyraState.IDLE) 195 else 245
        rect.set(coreStroke / 2f, coreStroke / 2f, width - coreStroke / 2f, height - coreStroke / 2f)
        canvas.drawRoundRect(rect, corner, corner, paint)
    }

    fun stopAnim() { animator.cancel() }
}

private class FloatingLiveOrbView(context: Context) : View(context) {
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val matrix = Matrix()
    private var ringColors = intArrayOf(
        Color.parseColor("#00E5FF"),
        Color.parseColor("#7C4DFF"),
        Color.parseColor("#FF4FD8"),
        Color.parseColor("#00E5FF")
    )
    private var currentState: LyraState = LyraState.IDLE
    private var currentEmotion: LyraEmotion = LyraEmotion.NEUTRAL
    private var phase = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
        start()
    }

    fun setLyraState(state: LyraState) {
        currentState = state
        updateDuration()
        invalidate()
    }

    fun setEmotion(emotion: LyraEmotion) {
        currentEmotion = emotion
        ringColors = emotion.hexColors()
        updateDuration()
        invalidate()
    }

    private fun updateDuration() {
        val base = when (currentState) {
            LyraState.LISTENING, LyraState.SPEAKING -> 1100L
            LyraState.THINKING, LyraState.AUTOMATING -> 1600L
            LyraState.IDLE -> 2400L
        }
        animator.duration = (base / currentEmotion.speedMultiplier).toLong().coerceIn(550L, 4000L)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = minOf(cx, cy)
        val pulse = 0.88f + 0.12f * sin(phase * Math.PI * 2).toFloat()

        val c0 = ringColors[0]
        val c1 = ringColors[1]
        haloPaint.shader = RadialGradient(
            cx, cy, r * pulse,
            intArrayOf(
                Color.argb(190, Color.red(c0), Color.green(c0), Color.blue(c0)),
                Color.argb(135, Color.red(c1), Color.green(c1), Color.blue(c1)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.2f, 0.65f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * pulse, haloPaint)

        val sweep = SweepGradient(cx, cy, ringColors, null)
        matrix.setRotate(phase * 360f, cx, cy)
        sweep.setLocalMatrix(matrix)
        ringPaint.shader = sweep
        ringPaint.strokeWidth = r * 0.11f
        canvas.drawCircle(cx, cy, r * 0.65f, ringPaint)

        val coreInner = when (currentState) {
            LyraState.LISTENING -> Color.parseColor("#B2EBF2")
            LyraState.SPEAKING -> Color.parseColor("#F8BBD0")
            LyraState.THINKING, LyraState.AUTOMATING -> Color.parseColor("#FFE0B2")
            LyraState.IDLE -> Color.parseColor("#E0F7FA")
        }
        corePaint.shader = RadialGradient(
            cx, cy, r * 0.56f,
            intArrayOf(coreInner, c0, c1),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 0.54f * (0.94f + 0.06f * pulse), corePaint)

        wavePaint.strokeWidth = r * 0.075f
        val barAmp = if (currentState == LyraState.IDLE) 0.13f else 0.24f
        for (i in -2..2) {
            val x = cx + i * r * 0.13f
            val h = r * (0.09f + barAmp * abs(sin(phase * Math.PI * 2 + i * 0.9)).toFloat())
            canvas.drawLine(x, cy - h, x, cy + h, wavePaint)
        }
    }

    fun stopAnim() { animator.cancel() }
}
