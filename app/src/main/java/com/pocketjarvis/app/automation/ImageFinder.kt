package com.pocketjarvis.app.automation

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException

object ImageFinder {

    private const val TIMEOUT_MS = 25_000L

    suspend fun saveLatestDownload(context: Context, sinceMs: Long): String =
        withContext(Dispatchers.IO) {
            val since = sinceMs / 1000 - 5
            val source = waitForNewImage(context, since)
                ?: return@withContext "image file not found, photo access may be missing or the download did not finish"
            val copy = copyToLyra(context, source)
            LastImageStore.set(context, copy.toString())
            "image saved to Pictures/Lyra and shown on the dashboard"
        }

    private suspend fun waitForNewImage(context: Context, since: Long): Uri? {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            findNewest(context, since)?.let { return it }
            delay(2_000)
        }
        return null
    }

    private fun findNewest(context: Context, since: Long): Uri? {
        val collections = mutableListOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            collections.add(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
        }

        var best: Uri? = null
        var bestDate = 0L
        for (collection in collections) {
            try {
                context.contentResolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED),
                    "${MediaStore.MediaColumns.MIME_TYPE} LIKE ? AND ${MediaStore.MediaColumns.DATE_ADDED} >= ?",
                    arrayOf("image/%", since.toString()),
                    "${MediaStore.MediaColumns.DATE_ADDED} DESC"
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val date = cursor.getLong(1)
                        if (date >= bestDate) {
                            bestDate = date
                            best = ContentUris.withAppendedId(collection, cursor.getLong(0))
                        }
                    }
                }
            } catch (e: SecurityException) {
                return null
            }
        }
        return best
    }

    private fun copyToLyra(context: Context, source: Uri): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "lyra_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Lyra")
        }
        val dest = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("could not create image file")
        val input = resolver.openInputStream(source) ?: throw IOException("could not read downloaded image")
        val output = resolver.openOutputStream(dest) ?: throw IOException("could not write image")
        input.use { i -> output.use { o -> i.copyTo(o) } }
        return dest
    }
}
