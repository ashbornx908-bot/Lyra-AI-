package com.lyra.assistant.ui

import android.animation.ValueAnimator
import android.app.*
import android.content.Context
import android.content.Intent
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
import android.view.animation.LinearInterpolator
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lyra.assistant.MainActivity
import kotlin.math.abs
import kotlin.math.sin

class LyraOverlayService : Service() {
    private var wm: WindowManager? = null
    private var orbView: LiveOrbView? = null
    private var edgeView: EdgeGlowView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        promote()
        if (Settings.canDrawOverlays(this)) attachOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        promote()
        if (orbView == null && Settings.canDrawOverlays(this)) attachOverlay()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val pi = PendingIntent.getService(
            applicationContext, 101,
            Intent(applicationContext, LyraOverlayService::class.java),
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )
        (getSystemService(ALARM_SERVICE) as AlarmManager).setExactAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + 1500L,
            pi
        )
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        edgeView?.stopAnim()
        orbView?.stopAnim()
        edgeView?.let { runCatching { wm?.removeView(it) } }
        orbView?.let { runCatching { wm?.removeView(it) } }
        edgeView = null
        orbView = null
        super.onDestroy()
    }

    private fun promote() {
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
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Lyra Live Orb active")
            .setContentText("Tap orb to speak • Long-press to close")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Hide", stopPi)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Lyra Live Orb", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
            )
        }
    }

    private fun attachOverlay() {
        val manager = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = manager
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        // Non-touchable glowing neon edge border around the screen
        val edge = EdgeGlowView(this)
        val edgeLp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        runCatching { manager.addView(edge, edgeLp); edgeView = edge }

        // Draggable animated glowing Live Orb
        val d = resources.displayMetrics.density
        val size = (86 * d).toInt()
        val lp = WindowManager.LayoutParams(
            size, size, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (resources.displayMetrics.widthPixels - size - (16 * d).toInt())
            y = (resources.displayMetrics.heightPixels / 2 - size / 2)
        }

        val orb = LiveOrbView(this)
        var dx0 = 0f; var dy0 = 0f; var ox = 0; var oy = 0
        var downTime = 0L; var moved = false
        orb.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx0 = ev.rawX; dy0 = ev.rawY; ox = lp.x; oy = lp.y
                    downTime = SystemClock.uptimeMillis(); moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - dx0; val dy = ev.rawY - dy0
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    lp.x = ox + dx.toInt(); lp.y = oy + dy.toInt()
                    runCatching { manager.updateViewLayout(orb, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val held = SystemClock.uptimeMillis() - downTime
                    if (!moved && held > 650L) {
                        Toast.makeText(this, "Lyra Orb closed", Toast.LENGTH_SHORT).show()
                        stopSelf()
                    } else if (!moved) {
                        startActivity(Intent(this, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(EXTRA_START_LISTENING, true)
                        })
                    }
                    true
                }
                else -> false
            }
        }
        runCatching { manager.addView(orb, lp); orbView = orb }
    }

    companion object {
        const val CHANNEL_ID = "lyra_overlay_channel"
        const val NOTIF_ID = 4041
        const val ACTION_STOP = "com.lyra.assistant.STOP_OVERLAY"
        const val EXTRA_START_LISTENING = "start_listening"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, LyraOverlayService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LyraOverlayService::class.java))
        }
    }
}

private class EdgeGlowView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val colors = intArrayOf(
        Color.parseColor("#00E5FF"),
        Color.parseColor("#7C4DFF"),
        Color.parseColor("#FF4081"),
        Color.parseColor("#00E5FF")
    )
    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
        start()
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val stroke = 7f * d
        paint.strokeWidth = stroke
        val shift = phase * width.toFloat()
        paint.shader = LinearGradient(
            -shift, 0f, width - shift, height.toFloat(),
            colors, null, Shader.TileMode.MIRROR
        )
        paint.alpha = (150 + 70 * sin(phase * Math.PI * 2)).toInt().coerceIn(80, 220)
        rect.set(stroke / 2f, stroke / 2f, width - stroke / 2f, height - stroke / 2f)
        canvas.drawRoundRect(rect, 34f * d, 34f * d, paint)
    }

    fun stopAnim() { animator.cancel() }
}

private class LiveOrbView(context: Context) : View(context) {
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
        Color.parseColor("#FF4081"),
        Color.parseColor("#00E5FF")
    )
    private var t = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
        start()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val minR = minOf(cx, cy)
        val pulse = 0.88f + 0.12f * sin(t * Math.PI * 2).toFloat()

        // Outer neon breathing halo
        haloPaint.shader = RadialGradient(
            cx, cy, minR * pulse,
            intArrayOf(Color.argb(190, 0, 229, 255), Color.argb(130, 124, 77, 255), Color.TRANSPARENT),
            floatArrayOf(0.25f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, minR * pulse, haloPaint)

        // Rotating sweep energy ring
        val sweep = SweepGradient(cx, cy, ringColors, null)
        matrix.setRotate(t * 360f, cx, cy)
        sweep.setLocalMatrix(matrix)
        ringPaint.shader = sweep
        ringPaint.strokeWidth = minR * 0.10f
        canvas.drawCircle(cx, cy, minR * 0.64f, ringPaint)

        // Inner glowing orb core
        corePaint.shader = RadialGradient(
            cx, cy, minR * 0.56f,
            intArrayOf(Color.parseColor("#E0F7FA"), Color.parseColor("#00B8D4"), Color.parseColor("#4A148C")),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, minR * 0.54f * (0.94f + 0.06f * pulse), corePaint)

        // Live animated voice equalizer bars
        wavePaint.strokeWidth = minR * 0.07f
        for (i in -2..2) {
            val x = cx + i * minR * 0.13f
            val h = minR * (0.10f + 0.18f * abs(sin(t * Math.PI * 2 + i * 0.85)).toFloat())
            canvas.drawLine(x, cy - h, x, cy + h, wavePaint)
        }
    }

    fun stopAnim() { animator.cancel() }
}
