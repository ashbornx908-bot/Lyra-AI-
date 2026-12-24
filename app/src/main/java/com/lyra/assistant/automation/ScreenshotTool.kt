package com.lyra.assistant.automation

import android.accessibilityservice.AccessibilityService
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.view.Display
import androidx.annotation.RequiresApi
import com.lyra.assistant.actions.LyraAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object ScreenshotTool {

    suspend fun capture(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return "error: screenshots need Android 11 or newer"
        }
        val service = LyraAccessibilityService.instance
            ?: return "error: Lyra accessibility service is off"

        val bitmap = takeBitmap(context, service)
        withContext(Dispatchers.IO) { saveToGallery(context, bitmap) }
        bitmap.recycle()
        return "ok: screenshot saved to Pictures/Lyra"
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun takeBitmap(
        context: Context,
        service: LyraAccessibilityService
    ): Bitmap = suspendCancellableCoroutine { cont ->
        service.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            context.mainExecutor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                    val copy = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                    hardware?.recycle()
                    buffer.close()
                    if (copy != null) {
                        cont.resume(copy)
                    } else {
                        cont.resumeWithException(IOException("could not read screenshot"))
                    }
                }

                override fun onFailure(errorCode: Int) {
                    cont.resumeWithException(IOException("screenshot failed (code $errorCode)"))
                }
            }
        )
    }

    private fun saveToGallery(context: Context, bitmap: Bitmap) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "lyra_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Lyra")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("could not create image file")
        val out = context.contentResolver.openOutputStream(uri)
            ?: throw IOException("could not open image file")
        out.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
