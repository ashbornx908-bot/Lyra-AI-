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
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.lyra.assistant.actions.PhoneActions
import android.speech.SpeechRecognizer
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.os.Bundle
import android.view.animation.LinearInterpolator
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lyra.assistant.ElevenLabsSynthesizer
import com.lyra.assistant.MainActivity
import com.lyra.assistant.ai.ApiKeyStore
import com.lyra.assistant.ai.GeminiClient
import com.lyra.assistant.ai.LyraBrain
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
    private var keyStore: ApiKeyStore? = null
    private var toolExecutor: LyraToolExecutor? = null
    private var overlayVoice: VoiceManager? = null
    private var overlayBrain: LyraBrain? = null
    private var lastBrainKey: String? = null

    /** When true, the mic keeps reopening in a loop until the user stops the orb. */
    private var activeListening = false
    private var listeningJob: Job? = null
    private val sessionChannel = Channel<SessionOutcome>(Channel.BUFFERED)

    private sealed class SessionOutcome {
        object Spoken : SessionOutcome()
        data class Failed(val code: Int) : SessionOutcome()
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            LyraOverlayBus.state.value = LyraState.LISTENING
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            LyraOverlayBus.state.value = LyraState.IDLE
            sessionChannel.trySend(SessionOutcome.Failed(error))
        }

        override fun onResults(results: Bundle?) {
            LyraOverlayBus.state.value = LyraState.IDLE
            handleRecognizedResult(results)
            sessionChannel.trySend(SessionOutcome.Spoken)
        }

        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        addViews()
        keyStore = ApiKeyStore(applicationContext)
        toolExecutor = LyraToolExecutor(applicationContext) { keyStore?.getKey() }
        overlayVoice = VoiceManager(
            context = applicationContext,
            externalSynthesizer = ElevenLabsSynthesizer(applicationContext),
            onSpeechResult = {},
            onFailure = {},
            onSpeakingDone = {
                if (!LyraOverlayBus.appMicActive.value) {
                    LyraOverlayBus.state.value = LyraState.IDLE
                }
            }
        )
        LyraOverlayBus.running.value = true
        scope.launch {
            LyraOverlayBus.state.collect { state ->
                orbView?.setLyraState(state)
                glowView?.setLyraState(state)
                // Mute the mic while Lyra is speaking or the in-app mic is active.
                if (state == LyraState.SPEAKING || state == LyraState.THINKING || state == LyraState.AUTOMATING) {
                    runCatching { recognizer?.stopListening() }
                }
            }
        }
        scope.launch {
            LyraOverlayBus.appMicActive.collect { inApp ->
                if (inApp) {
                    stopRecognizerSession()
                    sessionChannel.trySend(SessionOutcome.Failed(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
                }
            }
        }
        startContinuousListening()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat()
        if (orbView == null && Settings.canDrawOverlays(this)) {
            addViews()
        }
        if (!activeListening) startContinuousListening()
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
        stopContinuousListening()
        runCatching { overlayVoice?.release() }
        overlayVoice = null
        overlayBrain = null
        scope.cancel()
        glowView?.stopAnim()
        orbView?.stopAnim()
        removeSafe(glowView)
        removeSafe(orbView)
        glowView = null
        orbView = null
        LyraOverlayBus.running.value = false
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
                            if (activeListening) {
                                stopContinuousListening()
                                Toast.makeText(this, "Live Orb mic paused (tap to resume)", Toast.LENGTH_SHORT).show()
                            } else {
                                startContinuousListening()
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
                val fgsType = if (hasMic) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            stopSelf()
        }
    }


    private fun startContinuousListening() {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            activeListening = false
            Toast.makeText(this, "Live Orb mic ke liye Microphone permission do", Toast.LENGTH_SHORT).show()
            return
        }
        activeListening = true
        listeningJob?.cancel()
        listeningJob = scope.launch {
            while (activeListening) {
                // Pause mic while Lyra is speaking/thinking/automating or the in-app mic owns the recognizer.
                while (activeListening && (
                    LyraOverlayBus.appMicActive.value ||
                        LyraOverlayBus.state.value == LyraState.SPEAKING ||
                        LyraOverlayBus.state.value == LyraState.THINKING ||
                        LyraOverlayBus.state.value == LyraState.AUTOMATING
                    )
                ) {
                    delay(300)
                }
                if (!activeListening) break
                drainSessionChannel()
                startRecognizerSession()
                val outcome = sessionChannel.receive()
                if (!activeListening) break
                if (!LyraOverlayBus.appMicActive.value && LyraOverlayBus.state.value == LyraState.LISTENING) {
                    LyraOverlayBus.state.value = LyraState.IDLE
                }
                when (outcome) {
                    is SessionOutcome.Spoken -> delay(900)
                    is SessionOutcome.Failed -> {
                        when (outcome.code) {
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                activeListening = false
                                Toast.makeText(this@LyraOverlayService, "Mic permission enable karo", Toast.LENGTH_SHORT).show()
                                break
                            }
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                            SpeechRecognizer.ERROR_NO_MATCH -> delay(500)
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> delay(1200)
                            SpeechRecognizer.ERROR_CLIENT -> delay(700)
                            else -> delay(1000)
                        }
                    }
                }
            }
        }
    }

    private fun drainSessionChannel() {
        while (sessionChannel.tryReceive().isSuccess) {
            // discard stale outcomes from prior sessions
        }
    }

    private fun stopContinuousListening() {
        activeListening = false
        listeningJob?.cancel()
        listeningJob = null
        sessionChannel.trySend(SessionOutcome.Spoken)
        stopRecognizerSession()
        if (!LyraOverlayBus.appMicActive.value) {
            LyraOverlayBus.state.value = LyraState.IDLE
        }
    }

    private fun startRecognizerSession() {
        stopRecognizerSession()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            sessionChannel.trySend(SessionOutcome.Failed(SpeechRecognizer.ERROR_CLIENT))
            return
        }
        if (LyraOverlayBus.appMicActive.value) {
            sessionChannel.trySend(SessionOutcome.Failed(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
            return
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(recognitionListener)
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }
        LyraOverlayBus.state.value = LyraState.LISTENING
        try {
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            LyraOverlayBus.state.value = LyraState.IDLE
            sessionChannel.trySend(SessionOutcome.Failed(SpeechRecognizer.ERROR_CLIENT))
        }
    }

    private fun stopRecognizerSession() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun getOrCreateBrain(): LyraBrain? {
        val key = keyStore?.getKey() ?: return null
        val tools = toolExecutor ?: return null
        if (overlayBrain == null || lastBrainKey != key) {
            lastBrainKey = key
            overlayBrain = LyraBrain(GeminiClient(key), tools) { running ->
                LyraOverlayBus.state.value = if (running) LyraState.AUTOMATING else LyraState.THINKING
            }
        }
        return overlayBrain
    }

    private fun speakFromOverlay(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        LyraOverlayBus.state.value = LyraState.SPEAKING
        overlayVoice?.speak(clean) ?: run {
            LyraOverlayBus.state.value = LyraState.IDLE
        }
    }

    /**
     * Handles voice commands directly inside the floating orb service WITHOUT bringing
     * MainActivity to the foreground, so AccessibilityService can read & tap the active app.
     */
    private fun handleRecognizedResult(results: Bundle?) {
        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (spoken.isNullOrEmpty()) return

        // 1. Direct instant actions (vague play, YouTube/Spotify, swipe, click, media keys, screenshot)
        val actionResult = PhoneActions.tryExecute(this@LyraOverlayService, spoken)
        if (actionResult != null) {
            Toast.makeText(this@LyraOverlayService, actionResult, Toast.LENGTH_SHORT).show()
            speakFromOverlay(actionResult)
            return
        }

        // 2. Ask Gemini right in the background — keep YouTube / target app in the foreground!
        val brain = getOrCreateBrain()
        if (brain == null) {
            Toast.makeText(this@LyraOverlayService, "Pehle Lyra app mein Gemini API key daalo", Toast.LENGTH_SHORT).show()
            return
        }
        LyraOverlayBus.state.value = LyraState.THINKING
        scope.launch {
            try {
                val reply = brain.reply(spoken)
                Toast.makeText(this@LyraOverlayService, reply.take(120), Toast.LENGTH_SHORT).show()
                speakFromOverlay(reply)
            } catch (e: Exception) {
                Toast.makeText(
                    this@LyraOverlayService,
                    "Error: ${e.message?.take(80) ?: "unknown"}",
                    Toast.LENGTH_SHORT
                ).show()
                LyraOverlayBus.state.value = LyraState.IDLE
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "lyra_overlay"
        private const val NOTIFICATION_ID = 4001
        const val ACTION_STOP = "com.lyra.assistant.overlay.STOP"
        const val EXTRA_TOGGLE_LISTEN = "com.lyra.assistant.TOGGLE_LISTEN"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, LyraOverlayService::class.java))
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
    private var angle = 0f
    private val colors = intArrayOf(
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
        animator.duration = if (state == LyraState.IDLE) 3200L else 1400L
        invalidate()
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
    private val ringColors = intArrayOf(
        Color.parseColor("#00E5FF"),
        Color.parseColor("#7C4DFF"),
        Color.parseColor("#FF4FD8"),
        Color.parseColor("#00E5FF")
    )
    private var currentState: LyraState = LyraState.IDLE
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
        animator.duration = when (state) {
            LyraState.LISTENING, LyraState.SPEAKING -> 1100L
            LyraState.THINKING, LyraState.AUTOMATING -> 1600L
            LyraState.IDLE -> 2400L
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = minOf(cx, cy)
        val pulse = 0.88f + 0.12f * sin(phase * Math.PI * 2).toFloat()

        haloPaint.shader = RadialGradient(
            cx, cy, r * pulse,
            intArrayOf(Color.argb(190, 0, 229, 255), Color.argb(135, 124, 77, 255), Color.TRANSPARENT),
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
        val coreOuter = when (currentState) {
            LyraState.LISTENING -> Color.parseColor("#00838F")
            LyraState.SPEAKING -> Color.parseColor("#880E4F")
            LyraState.THINKING, LyraState.AUTOMATING -> Color.parseColor("#E65100")
            LyraState.IDLE -> Color.parseColor("#4A148C")
        }
        corePaint.shader = RadialGradient(
            cx, cy, r * 0.56f,
            intArrayOf(coreInner, Color.parseColor("#00B8D4"), coreOuter),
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
