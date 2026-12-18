package com.lyra.assistant.overlay

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.SweepGradient
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lyra.assistant.ui.LyraOverlayBus
import com.lyra.assistant.ui.LyraState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class LyraOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var windowManager: WindowManager? = null
    private var avatarView: TextView? = null
    private var avatarBackground: GradientDrawable? = null
    private var glowView: EdgeGlowView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        addViews()
        LyraOverlayBus.running.value = true
        scope.launch {
            LyraOverlayBus.state.collect { render(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        glowView?.stop()
        removeView(glowView)
        removeView(avatarView)
        glowView = null
        avatarView = null
        LyraOverlayBus.running.value = false
        super.onDestroy()
    }

    private fun addViews() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val glow = EdgeGlowView(this)
        glow.visibility = View.GONE
        val glowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        wm.addView(glow, glowParams)
        glowView = glow

        val background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(stateColor(LyraState.IDLE))
            setStroke(dp(2), Color.CYAN)
        }
        avatarBackground = background

        val avatar = TextView(this).apply {
            text = "LYRA"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            this.background = background
        }

        val size = dp(96)
        val avatarParams = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(240)
        }
        avatar.setOnTouchListener(dragListener(avatarParams))
        wm.addView(avatar, avatarParams)
        avatarView = avatar
    }

    private fun dragListener(params: WindowManager.LayoutParams): View.OnTouchListener {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        return View.OnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - touchX).toInt()
                    params.y = startY + (event.rawY - touchY).toInt()
                    windowManager?.updateViewLayout(view, params)
                    true
                }
                else -> false
            }
        }
    }

    private fun render(state: LyraState) {
        avatarBackground?.setColor(stateColor(state))
        val glow = glowView ?: return
        if (state == LyraState.IDLE) {
            glow.stop()
            glow.visibility = View.GONE
        } else {
            glow.visibility = View.VISIBLE
            glow.start()
        }
    }

    private fun stateColor(state: LyraState): Int = when (state) {
        LyraState.IDLE -> Color.parseColor("#9B5CFF")
        LyraState.THINKING -> Color.parseColor("#F5A623")
        LyraState.AUTOMATING -> Color.parseColor("#FF7A59")
        LyraState.LISTENING -> Color.parseColor("#38E1F5")
        LyraState.SPEAKING -> Color.parseColor("#FF4FD8")
    }

    private fun removeView(view: View?) {
        if (view != null) {
            runCatching { windowManager?.removeView(view) }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun startForegroundCompat() {
        val channelId = "lyra_overlay"
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(channelId) == null) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Lyra floating avatar", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Lyra active hai")
            .setContentText("Floating avatar chal raha hai")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 4001
        const val ACTION_STOP = "com.lyra.assistant.overlay.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, LyraOverlayService::class.java)
            )
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, LyraOverlayService::class.java).setAction(ACTION_STOP)
            )
        }
    }
}

private class EdgeGlowView(context: Context) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 14f
    }
    private val sweepMatrix = Matrix()
    private val colors = intArrayOf(
        Color.CYAN, Color.MAGENTA, Color.BLUE, Color.GREEN,
        Color.YELLOW, Color.RED, Color.CYAN
    )
    private var shader: SweepGradient? = null
    private var sweepAngle = 0f

    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            sweepAngle = anim.animatedValue as Float
            invalidate()
        }
    }

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shader = SweepGradient(w / 2f, h / 2f, colors, null)
    }

    override fun onDraw(canvas: Canvas) {
        val current = shader ?: return
        sweepMatrix.reset()
        sweepMatrix.postRotate(sweepAngle, width / 2f, height / 2f)
        current.setLocalMatrix(sweepMatrix)
        paint.shader = current
        val inset = paint.strokeWidth / 2f
        canvas.drawRect(inset, inset, width - inset, height - inset, paint)
    }

    fun start() {
        if (!animator.isRunning) animator.start()
    }

    fun stop() {
        animator.cancel()
    }
}
