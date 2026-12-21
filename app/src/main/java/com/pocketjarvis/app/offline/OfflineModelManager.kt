package com.pocketjarvis.app.offline

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.RandomAccessFile

data class ModelFile(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val appExternal: Boolean,
    val gguf: Boolean,
    val benchmarkMs: Long?,
    val note: String
)

/**
 * Discovers GGUF files in app-private and app-specific external storage,
 * validates the GGUF magic, and optionally benchmarks read speed so model
 * placement (internal vs SD) can be chosen with data instead of guesses.
 *
 * This class does NOT run inference. llama.cpp/JNI is not bundled in the MVP.
 */
class OfflineModelManager(context: Context) {
    private val appContext = context.applicationContext

    fun candidateDirs(): List<File> {
        val dirs = mutableListOf(File(appContext.filesDir, "models"))
        appContext.getExternalFilesDirs(null)?.forEach { dirs.add(File(it, "models")) }
        return dirs.filter { it.isDirectory || it.canWrite() }.distinct()
    }

    fun scan(): List<ModelFile> {
        val found = mutableListOf<ModelFile>()
        candidateDirs().forEach { dir ->
            val children = runCatching { dir.listFiles() }.getOrNull().orEmpty()
            children.filter { it.isFile && it.extension.equals("gguf", true) }
                .sortedByDescending { it.length() }
                .forEach { file -> found.add(inspect(file, dir.absolutePath.startsWith(appContext.filesDir.absolutePath))) }
        }
        return found.sortedByDescending { it.sizeBytes }
    }

    fun inspect(file: File, appExternal: Boolean = false): ModelFile {
        val header = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val buf = ByteArray(4)
                val read = raf.read(buf)
                if (read == 4) String(buf, Charsets.US_ASCII) else ""
            }
        }.getOrElse { "" }
        val gguf = header.startsWith("GGUF")
        val size = file.length()
        val benchmark = if (size > 0) benchmarkRead(file) else null
        val note = when {
            !gguf -> "Not a GGUF file (bad/missing header)."
            size < 16L * 1024 * 1024 -> "Very small for a useful LLM; may be a tokenizer/test file."
            appExternal -> "On app-specific external/SD storage."
            else -> "On internal app storage."
        }
        return ModelFile(
            name = file.name,
            path = file.absolutePath,
            sizeBytes = size,
            appExternal = appExternal,
            gguf = gguf,
            benchmarkMs = benchmark,
            note = note
        )
    }

    fun benchmarkRead(file: File, maxBytes: Int = 2 * 1024 * 1024): Long {
        if (!file.canRead() || file.length() == 0L) return -1L
        val start = System.currentTimeMillis()
        return try {
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                var remaining = maxBytes.toLong()
                while (remaining > 0) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, toRead)
                    if (read < 0) break
                    remaining -= read
                }
            }
            System.currentTimeMillis() - start
        } catch (_: Exception) {
            -1L
        }
    }

    fun describeRuntime(): String =
        "llama.cpp inference runtime is not bundled with this build. " +
            "GGUF detection, SD placement and read-speed benchmarking are available; " +
            "inference requires a llama.cpp Android JNI build or a Termux runtime. " +
            "Offline mode therefore uses memory, workspace, reminders and code scaffolding now."

    fun storageNote(): String {
        val sd = Environment.getExternalStorageState()
        return if (sd == Environment.MEDIA_MOUNTED) {
            "External storage is mounted. App-specific SD models are stored under getExternalFilesDir()/models."
        } else {
            "External storage is not available ($sd); models stay in internal app storage."
        }
    }
}