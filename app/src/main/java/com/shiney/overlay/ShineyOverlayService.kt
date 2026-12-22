package com.shiney.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.shiney.MainActivity
import com.shiney.ai.R
import com.shiney.ShineyOverlayBus
import com.shiney.ShineyState
import com.shiney.ai.ShineySettings
import com.shiney.ai.ShineyVoiceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Foreground overlay service. Shows one of two compact modes (draggable live orb or
 * animated character avatar) plus the full-screen neon edge glow, and drives the
 * continuous voice loop. Tap the overlay to pause/resume listening; long-press to close.
 */
class ShineyOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var engine: ShineyVoiceEngine? = null
    private var glowView: NeonEdgeGlowView? = null
    private var orbView: FloatingLiveOrbView? = null
    private var avatarView: CharacterAvatarView? = null
    private var currentParams: WindowManager.LayoutParams? = null
    private var characterMode = false

    override fun onCreate() {
        super.onCreate()
        if (!startForegroundCompat()) {
            stopSelf()
            return
        }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        engine = ShineyVoiceEngine.getInstance(this)
        addViews()
        ShineyOverlayBus.running.value = true

        scope.launch {
            ShineyOverlayBus.state.collect { state ->
                glowView?.setState(state)
                orbView?.setState(state)
                avatarView?.setState(state)
            }
        }
        engine?.startListening()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                if (!startForegroundCompat()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (orbView == null && avatarView == null) addViews()
                engine?.startListening()
                return START_NOT_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun addViews() {
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        this.windowManager = windowManager
        val overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val settings = ShineySettings(this)
        characterMode = !settings.isOrbStyle()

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
            windowManager.addView(glow, glowParams)
        }.onFailure {
            glowView = null
        }
        glowView = glow
        glow.visibility = if (settings.neonGlowEnabled) View.VISIBLE else View.INVISIBLE

        val size = dp(if (characterMode) 150 else 92)
        val view = if (characterMode) CharacterAvatarView(this) else FloatingLiveOrbView(this)
        val params = WindowManager.LayoutParams(
            size,
            size,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = resources.displayMetrics.widthPixels - size - dp(16)
            y = dp(108)
        }
        view.setOnTouchListener(overlayTouchListener(params))
        runCatching {
            windowManager.addView(view, params)
        }.onFailure {
            removeViewSafely(glow)
            glowView = null
            return
        }
        if (characterMode) avatarView = view as CharacterAvatarView else orbView = view as FloatingLiveOrbView
        currentParams = params
    }

    private fun overlayTouchListener(params: WindowManager.LayoutParams): View.OnTouchListener {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var downTime = 0L
        var moved = false

        return View.OnTouchListener { view, event ->
            when (event.actionMasked) {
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
                    if (abs(dx) > 8f || abs(dy) > 8f) moved = true
                    params.x = startX + dx.toInt()
                    params.y = startY + dy.toInt()
                    runCatching { windowManager?.updateViewLayout(view, params) }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val held = SystemClock.uptimeMillis() - downTime
                    when {
                        !moved && held >= 550L -> {
                            Toast.makeText(this, "Overlay band gaya", Toast.LENGTH_SHORT).show()
                            stopSelf()
                        }

                        !moved -> {
                            engine?.toggleListening()
                            Toast.makeText(
                                this,
                                if (engine?.state?.value == ShineyState.LISTENING) "Pause" else "Listen",
                                Toast.LENGTH_SHORT
                            ).show()
                        }

                        else -> snapToNearestEdge(view, params)
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun snapToNearestEdge(view: View, params: WindowManager.LayoutParams) {
        val display = resources.displayMetrics
        val width = if (view.width > 0) view.width else params.width
        val height = if (view.height > 0) view.height else params.height
        val margin = dp(16)
        val left = params.x
        val right = display.widthPixels - (params.x + width)
        val top = params.y
        val bottom = display.heightPixels - (params.y + height)

        val edge = when {
            left <= right && left <= top && left <= bottom -> 0
            right <= top && right <= bottom -> 1
            top <= bottom -> 2
            else -> 3
        }

        params.x = when (edge) {
            0 -> margin
            1 -> display.widthPixels - width - margin
            else -> params.x.coerceIn(margin, maxOf(margin, display.widthPixels - width - margin))
        }
        params.y = when (edge) {
            2 -> margin
            3 -> display.heightPixels - height - margin
            else -> params.y.coerceIn(margin, maxOf(margin, display.heightPixels - height - margin))
        }
        runCatching { windowManager?.updateViewLayout(view, params) }
    }

    private fun removeViewSafely(view: View?) {
        if (view != null) runCatching { windowManager?.removeView(view) }
    }

    private fun removeViews() {
        listOfNotNull(glowView, orbView, avatarView).forEach { removeViewSafely(it) }
        glowView = null
        orbView = null
        avatarView = null
        currentParams = null
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun startForegroundCompat(): Boolean {
        return try {
            val manager = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                manager.getNotificationChannel(CHANNEL_ID) == null
            ) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.overlay_channel_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        setDescription(getString(R.string.overlay_channel_description))
                        setShowBadge(false)
                    }
                )
            }

            val openIntent = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val stopIntent = PendingIntent.getService(
                this,
                1,
                Intent(this, ShineyOverlayService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notification_active_title))
                .setContentText(getString(R.string.notification_active_text))
                .setSmallIcon(R.drawable.ic_shiney_notification)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setContentIntent(openIntent)
                .addAction(0, getString(R.string.action_stop), stopIntent)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Could not start foreground service", e)
            false
        }
    }

    override fun onDestroy() {
        engine?.stopListening()
        engine?.stopSpeaking()
        glowView?.stopAnim()
        orbView?.stopAnim()
        avatarView?.stopAnim()
        removeViews()
        ShineyOverlayBus.running.value = false
        ShineyOverlayBus.state.value = ShineyState.IDLE
        ShineyOverlayBus.rms.value = 0f
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ShineyOverlayService"
        private const val CHANNEL_ID = "shiney_overlay"
        private const val NOTIFICATION_ID = 4101
        const val ACTION_STOP = "com.shiney.ai.overlay.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ShineyOverlayService::class.java)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ShineyOverlayService::class.java))
        }
    }
}