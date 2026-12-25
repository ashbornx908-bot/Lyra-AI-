package com.lyra.assistant.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight multimodal frame capture helper (no CameraX dependency bloat):
 * - Captures Camera2 JPEG frames or MediaProjection screen frames
 * - Compresses to max 480 px width, JPEG quality 60%, throttled to <= 1 FPS
 * - Releases hardware cleanly on stop() for 4 GB RAM Android 14 devices.
 */
class LiveVisionHelper(
    private val context: Context,
    private val onJpegFrame: (ByteArray) -> Unit
) {
    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    private val lastFrameMs = AtomicLong(0L)

    // Camera2
    private var cameraDevice: CameraDevice? = null
    private var cameraSession: CameraCaptureSession? = null
    private var cameraReader: ImageReader? = null

    // MediaProjection
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var screenReader: ImageReader? = null

    private fun ensureHandler(): Handler {
        handler?.let { return it }
        val thread = HandlerThread("LyraLiveVision").apply { start() }
        handlerThread = thread
        return Handler(thread.looper).also { handler = it }
    }

    @SuppressLint("MissingPermission")
    fun startCamera(): Boolean {
        stopAll()
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val camId = runCatching {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull()
        }.getOrNull() ?: return false

        val bg = ensureHandler()
        val reader = ImageReader.newInstance(480, 360, ImageFormat.JPEG, 2)
        cameraReader = reader
        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastFrameMs.get() >= 1_000L) {
                    lastFrameMs.set(now)
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    onJpegFrame(bytes)
                }
            } finally {
                img.close()
            }
        }, bg)

        return runCatching {
            cm.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    runCatching {
                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(
                            listOf(reader.surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    cameraSession = session
                                    runCatching {
                                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                            addTarget(reader.surface)
                                        }.build()
                                        session.setRepeatingRequest(req, null, bg)
                                    }
                                }

                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                    stopCamera()
                                }
                            },
                            bg
                        )
                    }.onFailure { stopCamera() }
                }

                override fun onDisconnected(camera: CameraDevice) = stopCamera()
                override fun onError(camera: CameraDevice, error: Int) = stopCamera()
            }, bg)
            true
        }.getOrElse {
            Log.w(TAG, "Camera start failed: ${it.javaClass.simpleName}")
            stopCamera()
            false
        }
    }

    fun startScreenShare(resultCode: Int, data: Intent): Boolean {
        stopAll()
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = runCatching { mpm.getMediaProjection(resultCode, data) }.getOrNull() ?: return false
        projection = mp
        val bg = ensureHandler()
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopScreenShare()
            }
        }, bg)

        val dm = context.resources.displayMetrics
        val targetW = 480
        val targetH = ((dm.heightPixels.toFloat() / dm.widthPixels.toFloat()) * targetW).toInt().coerceIn(320, 1080)
        val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, 2)
        screenReader = reader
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
                onJpegFrame(out.toByteArray())
            } finally {
                img.close()
            }
        }, bg)

        return runCatching {
            virtualDisplay = mp.createVirtualDisplay(
                "LyraLiveScreen",
                targetW,
                targetH,
                dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                bg
            )
            true
        }.getOrElse {
            Log.w(TAG, "ScreenShare start failed: ${it.javaClass.simpleName}")
            stopScreenShare()
            false
        }
    }

    fun stopCamera() {
        runCatching { cameraSession?.close() }
        cameraSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { cameraReader?.close() }
        cameraReader = null
    }

    fun stopScreenShare() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { screenReader?.close() }
        screenReader = null
        runCatching { projection?.stop() }
        projection = null
    }

    fun stopAll() {
        stopCamera()
        stopScreenShare()
    }

    fun release() {
        stopAll()
        runCatching { handlerThread?.quitSafely() }
        handlerThread = null
        handler = null
    }

    companion object {
        private const val TAG = "LiveVisionHelper"
    }
}
