package com.lyra.assistant.actions

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * Lightweight on-demand utility hooks (no heavy deps, no background services, 4GB RAM safe):
 * - #37 Clipboard plain-text reader
 * - #44 Latest GitHub Actions build status for ashbornx908-bot/Lyra-AI-
 * - #69 Streaming SHA-256 checksum for a local APK/file
 * - #39 Downloads duplicate/temp scan with [PENDING_APPROVAL] before deletion
 * - #51 Downloads organizer into Images / Audio / Docs / APKs
 */
object LyraUtilityHooks {

    private const val GITHUB_REPO = "ashbornx908-bot/Lyra-AI-"
    private val TEMP_EXTENSIONS = setOf("tmp", "part", "bak", "crdownload", "download")
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    private val AUDIO_EXT = setOf("mp3", "wav", "m4a", "aac", "ogg", "flac")
    private val DOC_EXT = setOf("pdf", "doc", "docx", "txt", "md", "ppt", "pptx", "xls", "xlsx", "csv")
    private val APK_EXT = setOf("apk", "xapk", "apks")

    @Volatile
    private var pendingCleanupPaths: List<String> = emptyList()

    /** #37 Reads plain text currently on the clipboard (invoked only on explicit user action). */
    fun readClipboardPreview(context: Context): String {
        val cm = context.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return "Clipboard access available nahi hai."
        val clip = runCatching { cm.primaryClip }.getOrNull()
        val raw = if (clip != null && clip.itemCount > 0) {
            runCatching { clip.getItemAt(0).coerceToText(context)?.toString()?.trim() }.getOrNull().orEmpty()
        } else {
            ""
        }
        if (raw.isEmpty()) {
            return "Abhi clipboard khaali hai. Pehle koi text copy karo!"
        }
        val preview = if (raw.length > 260) "${raw.take(260)}..." else raw
        return "Clipboard preview:\n\"$preview\"\n\nIsse summarize karoon, code error fix karoon, ya simple Hinglish mein explain karoon?"
    }

    /** #44 Fetches the latest GitHub Actions workflow run for ashbornx908-bot/Lyra-AI-. */
    suspend fun fetchLatestBuildStatus(repo: String = GITHUB_REPO): String = withContext(Dispatchers.IO) {
        val url = URL("https://api.github.com/repos/$repo/actions/runs?per_page=1")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Lyra-Android")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                return@withContext "GitHub Actions check fail hua (HTTP $code)."
            }
            val runs = JSONObject(raw).optJSONArray("workflow_runs")
            if (runs == null || runs.length() == 0) {
                return@withContext "Koi GitHub Actions build run nahi mila."
            }
            val r = runs.getJSONObject(0)
            val name = r.optString("name", "Build")
            val branch = r.optString("head_branch", "main")
            val status = r.optString("status", "unknown")
            val conclusion = r.optString("conclusion", "").ifBlank { status }
            val runNum = r.optInt("run_number", 0)
            val sha = r.optString("head_sha", "").take(7)
            val icon = when (conclusion.lowercase(Locale.ROOT)) {
                "success" -> "✅"
                "failure" -> "❌"
                "in_progress", "queued" -> "⏳"
                else -> "ℹ️"
            }
            "$icon $name #$runNum ($branch @ $sha): $conclusion ($status)."
        } catch (e: Exception) {
            "GitHub build status nahi mil paaya: ${e.message ?: "network error"}"
        } finally {
            conn.disconnect()
        }
    }

    /** #69 Computes SHA-256 checksum of a local file using an 8KB streaming buffer (low RAM). */
    fun computeSha256(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(8192)
                var read = input.read(buf)
                while (read > 0) {
                    digest.update(buf, 0, read)
                    read = input.read(buf)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    /** #69 Computes SHA-256 checksum of a content URI picked by the user. */
    suspend fun computeSha256(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(8192)
                var read = input.read(buf)
                while (read > 0) {
                    digest.update(buf, 0, read)
                    read = input.read(buf)
                }
            } ?: return@withContext "File read nahi ho paayi."
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            "SHA-256 checksum:\n`$hex`"
        }.getOrElse { "Checksum calculate nahi ho paaya: ${it.message}" }
    }

    /** #39 Scans Downloads for temp & exact duplicate files and returns [PENDING_APPROVAL] without deleting. */
    suspend fun scanDownloadsForCleanup(): String = withContext(Dispatchers.IO) {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (dir == null || !dir.exists() || !dir.canRead()) {
            return@withContext "Downloads folder access nahi mila. Storage permission check karo."
        }
        val files = dir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }.orEmpty()
        if (files.isEmpty()) {
            pendingCleanupPaths = emptyList()
            return@withContext "Downloads folder bilkul clean hai!"
        }

        val candidates = mutableListOf<File>()
        val bySize = mutableMapOf<Long, MutableList<File>>()

        for (f in files) {
            val ext = f.extension.lowercase(Locale.ROOT)
            if (ext in TEMP_EXTENSIONS) {
                candidates.add(f)
            } else if (f.length() > 0L) {
                bySize.getOrPut(f.length()) { mutableListOf() }.add(f)
            }
        }
        for ((_, group) in bySize) {
            if (group.size < 2) continue
            val seenHashes = mutableMapOf<String, File>()
            for (f in group.sortedBy { it.lastModified() }) {
                val hash = computeSha256(f) ?: continue
                if (seenHashes.containsKey(hash)) {
                    candidates.add(f)
                } else {
                    seenHashes[hash] = f
                }
            }
        }

        if (candidates.isEmpty()) {
            pendingCleanupPaths = emptyList()
            return@withContext "Downloads mein koi duplicate ya temp file nahi mili!"
        }

        pendingCleanupPaths = candidates.map { it.absolutePath }
        val totalKb = candidates.sumOf { it.length() } / 1024L
        val names = candidates.take(6).joinToString(", ") { it.name }
        val extra = if (candidates.size > 6) " +${candidates.size - 6} more" else ""
        "[PENDING_APPROVAL] ${candidates.size} duplicate/temp files mili (~${totalKb} KB): $names$extra.\nDelete karne ke liye bolo: \"confirm delete duplicates\"."
    }

    /** #39 Deletes ONLY the files previously scanned and approved by the user. */
    suspend fun confirmDeletePendingCleanup(): String = withContext(Dispatchers.IO) {
        val paths = pendingCleanupPaths
        if (paths.isEmpty()) {
            return@withContext "Pehle 'scan downloads' bolkar duplicate files check karo."
        }
        var deleted = 0
        for (p in paths) {
            val f = File(p)
            if (f.exists() && f.isFile && runCatching { f.delete() }.getOrDefault(false)) {
                deleted += 1
            }
        }
        pendingCleanupPaths = emptyList()
        "$deleted duplicate/temp files delete kar di gayi!"
    }

    /** #51 Sorts top-level Downloads files into Images, Audio, Docs, and APKs folders safely (no overwrite). */
    suspend fun sortDownloadsFolder(): String = withContext(Dispatchers.IO) {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (dir == null || !dir.exists() || !dir.canRead()) {
            return@withContext "Downloads folder access nahi mila. Storage permission check karo."
        }
        val files = dir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }.orEmpty()
        var moved = 0
        var skipped = 0
        for (f in files) {
            val ext = f.extension.lowercase(Locale.ROOT)
            val folderName = when (ext) {
                in IMAGE_EXT -> "Images"
                in AUDIO_EXT -> "Audio"
                in DOC_EXT -> "Docs"
                in APK_EXT -> "APKs"
                else -> continue
            }
            val targetDir = File(dir, folderName).apply { if (!exists()) mkdirs() }
            val dest = File(targetDir, f.name)
            if (dest.exists()) {
                skipped += 1
                continue
            }
            if (runCatching { f.renameTo(dest) }.getOrDefault(false)) {
                moved += 1
            } else {
                skipped += 1
            }
        }
        if (moved == 0 && skipped == 0) {
            "Downloads mein sort karne layak koi Images/Audio/Docs/APKs file nahi mili."
        } else {
            "Downloads sort ho gaya: $moved files move hui" + (if (skipped > 0) ", $skipped skip hui." else ".")
        }
    }

    /** Computes SHA-256 of the newest APK in Downloads (quick zero-picker fallback for #69). */
    suspend fun computeLatestDownloadApkSha256(): String = withContext(Dispatchers.IO) {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            ?: return@withContext "Downloads folder nahi mila."
        val apk = dir.listFiles()
            ?.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
            ?.maxByOrNull { it.lastModified() }
            ?: return@withContext "Downloads mein koi APK file nahi mili."
        val hash = computeSha256(apk) ?: return@withContext "Checksum read nahi ho paaya."
        "APK `${apk.name}` SHA-256:\n`$hash`"
    }
}
