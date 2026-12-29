package com.lyra.assistant.voice

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lyra.assistant.MainActivity
import com.lyra.assistant.overlay.LyraOverlayService
import com.lyra.assistant.ui.LyraOverlayBus
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.util.Locale

/**
 * Lightweight offline "Hey Lyra" wake-word Foreground Service backed by Vosk.
 * Uses a grammar-constrained recognizer (["hey lyra", "lyra", "[unk]"]) to keep
 * CPU & RAM minimal on 4GB RAM devices.
 *
 * Pauses/releases the microphone immediately on wake detection so MainActivity's
 * SpeechRecognizer can capture the user's command cleanly, and resumes automatically
 * when [resume] is called after Lyra finishes speaking.
 */
class LyraWakeWordService : Service(), RecognitionListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var recognizer: Recognizer? = null

    @Volatile
    private var isPaused = false

    @Volatile
    private var destroyed = false

    @Volatile
    private var lastTriggerMs = 0L

    private val safetyResumeRunnable: Runnable = Runnable {
        if (destroyed || !isPaused) return@Runnable
        clearStaleOverlayFlagsIfDead()
        if (!LyraOverlayBus.isAudioPlaying.value &&
            !LyraOverlayBus.appMicActive.value &&
            !LyraOverlayBus.isLiveModeActive.value &&
            !LyraOverlayBus.liveConnected.value
        ) {
            Log.d(TAG, "Safety timeout reached — resuming Vosk wake listener")
            resumeListening()
        } else {
            // Keep checking periodically instead of leaving Vosk permanently paused
            mainHandler.postDelayed(safetyResumeRunnable, SAFETY_POLL_MS)
        }
    }

    /** Clears stuck overlay bus flags if LyraOverlayService is no longer alive. */
    private fun clearStaleOverlayFlagsIfDead() {
        if (!LyraOverlayService.isServiceRunning && LyraOverlayBus.running.value) {
            Log.w(TAG, "Clearing stale LyraOverlayBus.running=true (overlay service not running)")
            LyraOverlayBus.running.value = false
            LyraOverlayBus.isLiveModeActive.value = false
            LyraOverlayBus.continuousMode.value = false
            LyraOverlayBus.liveConnected.value = false
            LyraOverlayBus.isAudioPlaying.value = false
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!hasMicPermission(this)) {
            Log.w(TAG, "RECORD_AUDIO permission missing — pausing LyraWakeWordService (keeping user toggle ON)")
            stopSelf()
            return
        }

        createNotificationChannel()
        val started = runCatching {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }.onFailure {
            Log.e(TAG, "startForeground failed for LyraWakeWordService", it)
        }.isSuccess

        if (!started) {
            stopSelf()
            return
        }

        isRunning = true
        LyraOverlayBus.wakeWordRunning.value = true
        setEnabledPref(this, true)
        WakeWordWatchdogWorker.schedule(this)
        Log.d(TAG, "Service started (foregroundServiceType=microphone)")
        unpackAndStartVosk()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // Only explicit user stop disables the SharedPreferences toggle and watchdog
                setEnabledPref(this, false)
                WakeWordWatchdogWorker.cancel(this)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                pauseListening()
                return START_STICKY
            }
            ACTION_RESUME -> {
                val delayMs = intent.getLongExtra(EXTRA_RESUME_DELAY_MS, 0L).coerceIn(0L, 5_000L)
                if (delayMs > 0L) {
                    mainHandler.removeCallbacks(safetyResumeRunnable)
                    Log.d(TAG, "Scheduling Vosk resume in ${delayMs}ms (letting Android release mic)")
                    mainHandler.postDelayed({ resumeListening() }, delayMs)
                } else {
                    resumeListening()
                }
                return START_STICKY
            }
        }
        if (model == null) {
            unpackAndStartVosk()
        } else if (isPaused) {
            resumeListening()
        }
        return START_STICKY
    }

    private fun unpackAndStartVosk() {
        if (destroyed) return
        runCatching { LibVosk.setLogLevel(LogLevel.WARNINGS) }
        StorageService.unpack(
            this,
            "vosk-model",
            "model",
            { unpackedModel ->
                mainHandler.post {
                    if (destroyed) {
                        runCatching { unpackedModel.close() }
                        return@post
                    }
                    model = unpackedModel
                    Log.d(TAG, "Vosk model unpacked successfully")
                    startVoskListening()
                }
            },
            { exception ->
                Log.e(TAG, "Failed to unpack Vosk model from assets/vosk-model — keeping service & toggle active", exception)
                mainHandler.post {
                    Toast.makeText(
                        this,
                        "Offline wake-word model load nahi hua, dobara try kar rahi hoon",
                        Toast.LENGTH_SHORT
                    ).show()
                    isPaused = true
                    mainHandler.removeCallbacks(safetyResumeRunnable)
                    mainHandler.postDelayed(safetyResumeRunnable, 5_000L)
                }
            }
        )
    }

    private fun startVoskListening() {
        val loadedModel = model ?: return
        if (destroyed || !hasMicPermission(this)) return
        stopVoskAudioOnly()
        try {
            val rec = Recognizer(loadedModel, SAMPLE_RATE, WAKE_GRAMMAR)
            recognizer = rec
            val service = SpeechService(rec, SAMPLE_RATE)
            speechService = service
            isPaused = false
            service.startListening(this)
            Log.d(TAG, "Mic listening ACTIVE (grammar=$WAKE_GRAMMAR)")
        } catch (e: Exception) {
            // Do NOT disable toggle or stop service on AudioRecord/mic errors — retry cleanly
            Log.e(TAG, "Could not start Vosk SpeechService — will retry", e)
            isPaused = true
            mainHandler.removeCallbacks(safetyResumeRunnable)
            mainHandler.postDelayed(safetyResumeRunnable, 1_000L)
        }
    }

    private fun pauseListening() {
        isPaused = true
        mainHandler.removeCallbacks(safetyResumeRunnable)
        stopVoskAudioOnly()
        // Keep foreground service & toggle ON; safety net polls until Live Orb closes
        mainHandler.postDelayed(safetyResumeRunnable, SAFETY_RESUME_DELAY_MS)
        Log.d(TAG, "Vosk wake-word listener PAUSED (AudioRecord released, toggle stays ON)")
    }

    private fun resumeListening() {
        if (destroyed || !hasMicPermission(this)) return
        mainHandler.removeCallbacks(safetyResumeRunnable)
        clearStaleOverlayFlagsIfDead()
        if (LyraOverlayBus.appMicActive.value ||
            LyraOverlayBus.isAudioPlaying.value ||
            LyraOverlayBus.isLiveModeActive.value ||
            LyraOverlayBus.liveConnected.value
        ) {
            // Wait until active command/speech/Live Orb finishes and keep checking
            mainHandler.postDelayed(safetyResumeRunnable, SAFETY_POLL_MS)
            return
        }
        if (model == null) {
            unpackAndStartVosk()
            return
        }
        if (!isPaused && speechService != null) return
        startVoskListening()
    }

    private fun stopVoskAudioOnly() {
        val svc = speechService
        speechService = null
        if (svc != null) {
            runCatching { svc.setPause(true) }
            runCatching { svc.stop() }
            runCatching { svc.shutdown() }
        }
        val rec = recognizer
        recognizer = null
        if (rec != null) {
            runCatching { rec.close() }
        }
    }

    // --- Vosk RecognitionListener callbacks ---
    override fun onPartialResult(hypothesis: String?) {
        if (isPaused || hypothesis.isNullOrBlank()) return
        val text = extractField(hypothesis, "partial")
        if (text.isNotEmpty() && text != "[unk]") {
            Log.d(TAG, "Partial heard: '$text'")
        }
        checkWakePhrase(text)
    }

    override fun onResult(hypothesis: String?) {
        if (isPaused || hypothesis.isNullOrBlank()) return
        val text = extractField(hypothesis, "text")
        if (text.isNotEmpty() && text != "[unk]") {
            Log.d(TAG, "Result heard: '$text'")
        }
        checkWakePhrase(text)
    }

    override fun onFinalResult(hypothesis: String?) {
        if (isPaused || hypothesis.isNullOrBlank()) return
        val text = extractField(hypothesis, "text")
        if (text.isNotEmpty() && text != "[unk]") {
            Log.d(TAG, "Final heard: '$text'")
        }
        checkWakePhrase(text)
    }

    override fun onError(exception: Exception?) {
        Log.w(TAG, "Vosk listener error: ${exception?.message}")
        if (!destroyed && !isPaused) {
            mainHandler.postDelayed({
                if (!destroyed && !isPaused) startVoskListening()
            }, 800L)
        }
    }

    override fun onTimeout() {
        if (!destroyed && !isPaused) {
            startVoskListening()
        }
    }

    private fun extractField(json: String, field: String): String =
        runCatching { JSONObject(json).optString(field, "").trim().lowercase(Locale.ROOT) }
            .getOrDefault("")

    private fun checkWakePhrase(heard: String) {
        if (heard.isEmpty() || heard == "[unk]") return
        val normalized = heard.replace(Regex("""\s+"""), " ").trim()
        val matched = WAKE_PHRASES.any { phrase ->
            normalized == phrase || normalized.contains(phrase)
        }
        if (!matched) return

        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < TRIGGER_COOLDOWN_MS) return
        lastTriggerMs = now

        Log.d(TAG, "Wake-word MATCHED: '$normalized'")
        mainHandler.post { handleWakeDetected() }
    }

    private fun handleWakeDetected() {
        // 1. Check overlay permission first so we can render Live Orb directly over Home screen
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Overlay permission missing (SYSTEM_ALERT_WINDOW) — cannot launch Live Orb")
            Toast.makeText(
                this,
                "Overlay permission enable karo 'Hey Lyra' Live Orb ke liye",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        // 2. Immediately pause & release AudioRecord so there is no mic clash with Live Orb
        pauseListening()

        // 3. Play soft acknowledgment chime on STREAM_MUSIC
        playSoftChime()

        // 4. Launch floating Live Orb overlay directly over the Home screen (no MainActivity needed)
        val overlayIntent = Intent(this, LyraOverlayService::class.java).apply {
            putExtra(LyraOverlayService.EXTRA_START_LIVE_MODE, true)
        }
        runCatching {
            ContextCompat.startForegroundService(this, overlayIntent)
            Log.d(TAG, "Overlay launched (EXTRA_START_LIVE_MODE=true)")
        }.onFailure {
            Log.e(TAG, "Failed to launch LyraOverlayService from wake word", it)
            resumeListening()
        }
    }

    private fun playSoftChime() {
        runCatching {
            val toneGen = ToneGenerator(AudioManager.STREAM_MUSIC, 65)
            toneGen.startTone(ToneGenerator.TONE_PROP_ACK, 160)
            mainHandler.postDelayed({ runCatching { toneGen.release() } }, 280L)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Background Hey Lyra",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Offline wake-word listener for Hey Lyra"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            201,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            202,
            Intent(this, LyraWakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lyra is listening for 'Hey Lyra'")
            .setContentText("Offline wake word active — tap to open")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setSilent(true)
            .setSound(null)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (isEnabledPref(applicationContext)) {
            Log.d(TAG, "onTaskRemoved — scheduling wake-word restart & arming watchdog")
            WakeWordWatchdogWorker.schedule(applicationContext)
            val restartIntent = Intent(applicationContext, LyraWakeWordService::class.java).apply {
                action = ACTION_RESUME
                putExtra(EXTRA_RESUME_DELAY_MS, POST_OVERLAY_RESUME_DELAY_MS)
            }
            val restartPi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    applicationContext,
                    4103,
                    restartIntent,
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getService(
                    applicationContext,
                    4103,
                    restartIntent,
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            val alarm = getSystemService(ALARM_SERVICE) as? AlarmManager
            val triggerAt = SystemClock.elapsedRealtime() + 1_500L
            runCatching {
                if (alarm != null) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) {
                        alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, restartPi)
                    } else {
                        alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, restartPi)
                    }
                }
            }.onFailure {
                Log.w(TAG, "onTaskRemoved alarm restart failed: ${it.message}")
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        destroyed = true
        isRunning = false
        LyraOverlayBus.wakeWordRunning.value = false
        mainHandler.removeCallbacksAndMessages(null)
        stopVoskAudioOnly()
        runCatching { model?.close() }
        model = null
        Log.d(TAG, "Service destroyed")
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LYRA_WAKE"
        private const val CHANNEL_ID = "lyra_vosk_wake_word"
        private const val NOTIF_ID = 4102
        private const val PREFS_NAME = "lyra_prefs"
        private const val PREF_WAKE_ENABLED = "wake_word_enabled"
        private const val SAMPLE_RATE = 16000.0f
        private const val WAKE_GRAMMAR =
            "[\"hey lyra\", \"hi lyra\", \"hey laira\", \"a lyra\", \"hey lara\", \"lyra\", \"laira\", \"lara\", \"hey lyara\", \"lyara\", \"[unk]\"]"
        private val WAKE_PHRASES = listOf(
            "hey lyra",
            "hi lyra",
            "hey laira",
            "a lyra",
            "hey lara",
            "hey lyara",
            "lyra",
            "laira",
            "lara",
            "lyara"
        )
        private const val TRIGGER_COOLDOWN_MS = 2_500L
        private const val SAFETY_RESUME_DELAY_MS = 12_000L
        private const val SAFETY_POLL_MS = 3_000L

        const val ACTION_STOP = "com.lyra.assistant.wake.STOP"
        const val ACTION_PAUSE = "com.lyra.assistant.wake.PAUSE"
        const val ACTION_RESUME = "com.lyra.assistant.wake.RESUME"
        const val EXTRA_WAKE_TRIGGER = "extra_wake_trigger"
        const val EXTRA_RESUME_DELAY_MS = "extra_resume_delay_ms"
        const val POST_OVERLAY_RESUME_DELAY_MS = 800L

        @Volatile
        var isRunning: Boolean = false
            private set

        fun hasMicPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        fun isEnabledPref(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_WAKE_ENABLED, false)

        fun setEnabledPref(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_WAKE_ENABLED, enabled)
                .apply()
        }

        fun start(context: Context) {
            if (!hasMicPermission(context)) return
            setEnabledPref(context, true)
            WakeWordWatchdogWorker.schedule(context)
            ContextCompat.startForegroundService(
                context,
                Intent(context, LyraWakeWordService::class.java)
            )
        }

        fun stop(context: Context) {
            setEnabledPref(context, false)
            WakeWordWatchdogWorker.cancel(context)
            context.stopService(Intent(context, LyraWakeWordService::class.java))
        }

        fun pause(context: Context) {
            if (!isRunning) return
            runCatching {
                context.startService(
                    Intent(context, LyraWakeWordService::class.java).setAction(ACTION_PAUSE)
                )
            }
        }

        fun resume(context: Context, delayMs: Long = 0L) {
            if (!isEnabledPref(context)) return
            if (!isRunning) {
                if (hasMicPermission(context)) {
                    runCatching {
                        ContextCompat.startForegroundService(
                            context,
                            Intent(context, LyraWakeWordService::class.java)
                        )
                    }
                }
                return
            }
            runCatching {
                val intent = Intent(context, LyraWakeWordService::class.java).apply {
                    action = ACTION_RESUME
                    if (delayMs > 0L) putExtra(EXTRA_RESUME_DELAY_MS, delayMs)
                }
                context.startService(intent)
            }
        }
    }
}
