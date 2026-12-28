package com.lyra.assistant.overlay

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lyra.assistant.MainActivity
import com.lyra.assistant.ui.LyraOverlayBus
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * Dedicated Android 14-compliant MediaProjection capture service (foregroundServiceType="mediaProjection|microphone").
 * Strictly starts foreground with FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION BEFORE calling getMediaProjection(),
 * registers MediaProjection.Callback.onStop(), and streams compressed <= 1 FPS JPEG frames (480px max width)
 * to [frameListener] so Live Orb screen vision works smoothly on 4 GB RAM devices.
 */
class ScreenCaptureService : Service() {

    private var handlerThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val lastFrameMs = AtomicLong(0L)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCaptureAndSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)

        if (resultCode != Activity.RESULT_OK || data == null) {
            Log.w(TAG, "Missing MediaProjection token — stopping ScreenCaptureService")
            stopSelf()
            return START_NOT_STICKY
        }

        // CRITICAL Android 14 rule: startForeground with MEDIA_PROJECTION BEFORE getMediaProjection()
        val fgOk = startForegroundProjection()
        if (!fgOk) {
            Toast.makeText(this, "Screen share start nahi ho paaya (foreground permission)", Toast.LENGTH_SHORT).show()
            stopSelf()
            return START_NOT_STICKY
        }

        val started = startProjection(resultCode, data)
        if (!started) {
            Toast.makeText(this, "Screen share start fail ho gaya", Toast.LENGTH_SHORT).show()
            LyraOverlayBus.visionMode.value = "OFF"
            stopSelf()
            return START_NOT_STICKY
        }

        LyraOverlayBus.visionMode.value = "SCREEN"
        Toast.makeText(this, "Screen share ON (1 FPS)", Toast.LENGTH_SHORT).show()
        return START_NOT_STICKY
    }

    private fun startForegroundProjection(): Boolean {
        val notification = buildNotification()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(NOTIF_ID, notification, types)
            } else {
                startForeground(NOTIF_ID, notification)
            }
            true
        }.onFailure {
            Log.e(TAG, "startForeground(MEDIA_PROJECTION) failed", it)
        }.getOrDefault(false)
    }

    private fun startProjection(resultCode: Int, data: Intent): Boolean {
        releaseProjectionResources()
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return false
        val mp = runCatching { mpm.getMediaProjection(resultCode, data) }
            .onFailure { Log.e(TAG, "getMediaProjection failed", it) }
            .getOrNull() ?: return false
        projection = mp

        val thread = HandlerThread("LyraScreenCapture").apply { start() }
        handlerThread = thread
        val bg = Handler(thread.looper)
        bgHandler = bg

        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.d(TAG, "MediaProjection stopped by system/user")
                stopCaptureAndSelf()
            }
        }, bg)

        val dm = resources.displayMetrics
        val targetW = 480
        val targetH = ((dm.heightPixels.toFloat() / dm.widthPixels.toFloat()) * targetW)
            .toInt()
            .coerceIn(320, 1080)
        val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastFrameMs.get() < 1_000L) return@setOnImageAvailableListener
                lastFrameMs.set(now)
                val plane = img.planes[0]
                val buf = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * img.width
                val bitmap = Bitmap.createBitmap(
                    img.width + rowPadding / pixelStride,
                    img.height,
                    Bitmap.Config.ARGB_8888
                )
                bitmap.copyPixelsFromBuffer(buf)
                val cropped = if (rowPadding > 0) {
                    Bitmap.createBitmap(bitmap, 0, 0, img.width, img.height).also { bitmap.recycle() }
                } else {
                    bitmap
                }
                val out = ByteArrayOutputStream()
                cropped.compress(Bitmap.CompressFormat.JPEG, 60, out)
                cropped.recycle()
                val bytes = out.toByteArray()
                latestFrameJpeg = bytes
                frameListener?.invoke(bytes)
            } catch (e: Exception) {
                Log.w(TAG, "Frame capture error: ${e.message}")
            } finally {
                img.close()
            }
        }, bg)

        return runCatching {
            virtualDisplay = mp.createVirtualDisplay(
                "LyraScreenShare",
                targetW,
                targetH,
                dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                bg
            )
            true
        }.onFailure {
            Log.e(TAG, "createVirtualDisplay failed", it)
            releaseProjectionResources()
        }.getOrDefault(false)
    }

    private fun stopCaptureAndSelf() {
        releaseProjectionResources()
        if (LyraOverlayBus.visionMode.value == "SCREEN") {
            LyraOverlayBus.visionMode.value = "OFF"
        }
        stopSelf()
    }

    private fun releaseProjectionResources() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { projection?.stop() }
        projection = null
        runCatching { handlerThread?.quitSafely() }
        handlerThread = null
        bgHandler = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Lyra Screen Vision",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live screen sharing for Lyra Vision"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            5301,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPi = PendingIntent.getService(
            this,
            5302,
            Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lyra Screen Vision active")
            .setContentText("Sharing screen frames (1 FPS) — tap Stop to end")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPi)
            .addAction(0, "Stop", stopPi)
            .build()
    }

    override fun onDestroy() {
        releaseProjectionResources()
        if (LyraOverlayBus.visionMode.value == "SCREEN") {
            LyraOverlayBus.visionMode.value = "OFF"
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LYRA_CAPTURE"
        private const val CHANNEL_ID = "lyra_screen_capture"
        private const val NOTIF_ID = 4301

        const val ACTION_STOP = "com.lyra.assistant.capture.STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        @Volatile
        var frameListener: ((ByteArray) -> Unit)? = null

        @Volatile
        var latestFrameJpeg: ByteArray? = null
            private set

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenCaptureService::class.java))
        }
    }
}
