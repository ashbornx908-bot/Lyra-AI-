package com.lyra.assistant.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lyra.assistant.MainActivity
import com.lyra.assistant.ai.LyraVoiceManager
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Lightweight background music Foreground Service (foregroundServiceType="mediaPlayback").
 * Plays songs strictly in the background from the Home screen without opening Spotify or YouTube:
 * 1. Searches local Music/ & Download/ folders (plus MediaStore Audio) for matching .mp3/.m4a files.
 * 2. Falls back to resolving an audio-only stream URL via Termux:
 *    `yt-dlp -f bestaudio -g "ytsearch1:<song name>"`
 *    and streams that URL straight into MediaPlayer.
 */
class BackgroundMusicService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var mediaPlayer: MediaPlayer? = null
    private var pendingResolveTimeout: Runnable? = null
    private var resolveRequestSeq = 0
    private var termuxResultReceiver: BroadcastReceiver? = null
    private var lastQuery: String = ""
    private var currentSourceLabel: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerTermuxReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                val query = intent.getStringExtra(EXTRA_QUERY)?.trim().orEmpty()
                if (query.isEmpty()) {
                    showToast("Gaane ka naam batao Boss!")
                    return START_NOT_STICKY
                }
                lastQuery = query
                startForegroundCompat("Dhund rahi hoon: $query", paused = false)
                resolveAndPlay(query)
            }
            ACTION_PAUSE -> pausePlayback()
            ACTION_RESUME -> resumePlayback()
            ACTION_STOP -> {
                stopPlayback()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TERMUX_RESULT -> {
                handleTermuxResult(intent)
            }
            else -> {
                startForegroundCompat(
                    currentTitle.ifBlank { "Lyra Music Ready" },
                    paused = !isPlaying
                )
            }
        }
        return START_NOT_STICKY
    }

    private fun resolveAndPlay(query: String) {
        cancelResolveTimeout()
        ioExecutor.execute {
            // 1. Check local Music/ and Download/ folders first (.mp3 / .m4a)
            val localFile = findLocalAudioFile(query)
            if (localFile != null) {
                Log.d(TAG, "Playing local audio file: ${localFile.absolutePath}")
                val displayName = localFile.nameWithoutExtension
                mainHandler.post {
                    startMediaPlayer(
                        uri = null,
                        pathOrUrl = localFile.absolutePath,
                        title = displayName,
                        sourceLabel = "Local"
                    )
                }
                return@execute
            }

            // 1b. Check MediaStore Audio (covers scoped storage on Android 13/14)
            val mediaUri = findLocalMediaStoreAudio(query)
            if (mediaUri != null) {
                Log.d(TAG, "Playing MediaStore audio: ${mediaUri.first}")
                mainHandler.post {
                    startMediaPlayer(
                        uri = mediaUri.second,
                        pathOrUrl = null,
                        title = mediaUri.first,
                        sourceLabel = "Local"
                    )
                }
                return@execute
            }

            // 2. Fallback: resolve audio-only stream URL via Termux yt-dlp (never opens YT/Spotify UI)
            mainHandler.post {
                resolveViaTermux(query)
            }
        }
    }

    private fun findLocalAudioFile(query: String): File? {
        val tokens = tokenizeQuery(query)
        if (tokens.isEmpty()) return null
        val dirs = listOfNotNull(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        )
        var bestMatch: File? = null
        var bestScore = 0
        for (dir in dirs) {
            if (!dir.exists() || !dir.canRead()) continue
            val files = dir.walkTopDown()
                .maxDepth(2)
                .filter { f ->
                    f.isFile && (f.extension.equals("mp3", ignoreCase = true) ||
                        f.extension.equals("m4a", ignoreCase = true))
                }
            for (file in files) {
                val hay = file.nameWithoutExtension.lowercase(Locale.ROOT)
                val score = tokens.count { hay.contains(it) }
                if (score > bestScore) {
                    bestScore = score
                    bestMatch = file
                }
                if (score == tokens.size && tokens.isNotEmpty()) {
                    return file
                }
            }
        }
        return if (bestScore > 0) bestMatch else null
    }

    private fun findLocalMediaStoreAudio(query: String): Pair<String, Uri>? {
        val tokens = tokenizeQuery(query)
        if (tokens.isEmpty()) return null
        return runCatching {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.TITLE
            )
            contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                var best: Pair<String, Uri>? = null
                var bestScore = 0
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol).orEmpty()
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (ext != "mp3" && ext != "m4a") continue
                    val title = cursor.getString(titleCol).orEmpty().ifBlank {
                        name.substringBeforeLast('.')
                    }
                    val hay = "$name $title".lowercase(Locale.ROOT)
                    val score = tokens.count { hay.contains(it) }
                    if (score > bestScore) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        bestScore = score
                        best = title to uri
                    }
                    if (score == tokens.size) return@use best
                }
                best
            }
        }.getOrNull()
    }

    private fun tokenizeQuery(query: String): List<String> =
        query.lowercase(Locale.ROOT)
            .split(Regex("""\s+"""))
            .map { it.replace(Regex("""[^\p{L}\p{N}]"""), "") }
            .filter { it.length >= 2 }

    private fun resolveViaTermux(query: String) {
        if (!isPackageInstalled(TERMUX_PACKAGE)) {
            val msg = "Local .mp3/.m4a nahi mila aur Termux installed nahi hai. Stream ke liye Termux + yt-dlp install karo."
            Log.w(TAG, msg)
            showToast(msg)
            stopSelf()
            return
        }

        val reqSeq = ++resolveRequestSeq
        updateNotification("Resolving audio: $query", paused = false)
        val resultIntent = Intent(this, BackgroundMusicService::class.java).apply {
            action = ACTION_TERMUX_RESULT
            putExtra(EXTRA_QUERY, query)
            putExtra(EXTRA_REQUEST_SEQ, reqSeq)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getService(this, 5201, resultIntent, flags)

        val runIntent = Intent(TERMUX_ACTION_RUN_COMMAND).apply {
            setClassName(TERMUX_PACKAGE, TERMUX_RUN_COMMAND_SERVICE)
            putExtra(TERMUX_EXTRA_COMMAND_PATH, TERMUX_YTDLP_PATH)
            putExtra(
                TERMUX_EXTRA_ARGUMENTS,
                arrayOf(
                    "--no-warnings",
                    "--no-playlist",
                    "-f",
                    "bestaudio[ext=m4a]/bestaudio",
                    "-g",
                    "ytsearch1:$query"
                )
            )
            putExtra(TERMUX_EXTRA_WORKDIR, "/data/data/com.termux/files/home")
            putExtra(TERMUX_EXTRA_BACKGROUND, true)
            putExtra(TERMUX_EXTRA_PENDING_INTENT, pendingIntent)
        }

        val launched = runCatching {
            ContextCompat.startForegroundService(this, runIntent)
            true
        }.getOrElse { e ->
            Log.w(TAG, "Termux RUN_COMMAND failed: ${e.message}")
            runCatching { startService(runIntent); true }.getOrDefault(false)
        }

        if (!launched) {
            showToast("Termux se audio link nahi mil paaya — Termux 'allow-external-apps=true' check karo.")
            stopSelf()
            return
        }

        val timeout = Runnable {
            pendingResolveTimeout = null
            if (reqSeq == resolveRequestSeq) {
                Log.w(TAG, "Termux yt-dlp resolution timed out for '$query' (req=$reqSeq)")
                showToast("Stream link timeout ho gaya. Termux mein yt-dlp aur internet check karo.")
                if (!isPlaying && currentTitle.isBlank()) stopSelf()
            }
        }
        pendingResolveTimeout = timeout
        mainHandler.postDelayed(timeout, TERMUX_TIMEOUT_MS)
    }

    private fun handleTermuxResult(intent: Intent) {
        val reqSeq = intent.getIntExtra(EXTRA_REQUEST_SEQ, resolveRequestSeq)
        if (reqSeq != resolveRequestSeq) {
            Log.d(TAG, "Ignoring stale Termux result req=$reqSeq (latest=$resolveRequestSeq)")
            return
        }
        cancelResolveTimeout()
        val query = intent.getStringExtra(EXTRA_QUERY).orEmpty().ifBlank { lastQuery }
        val resultBundle = intent.getBundleExtra("result")
        val stdout = resultBundle?.getString("stdout")?.trim().orEmpty()
        val stderr = resultBundle?.getString("stderr")?.trim().orEmpty()
        val exitCode = resultBundle?.getInt("exitCode", -1) ?: -1

        val streamUrl = stdout.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("http://") || it.startsWith("https://") }

        if (streamUrl.isNullOrBlank()) {
            Log.w(TAG, "Termux yt-dlp returned no URL (exit=$exitCode, stderr=${stderr.take(180)})")
            showToast("Audio stream nahi mila ($query). Termux mein yt-dlp update karke try karo.")
            if (!isPlaying && currentTitle.isBlank()) stopSelf()
            return
        }

        Log.d(TAG, "Resolved audio-only stream URL for '$query' (req=$reqSeq)")
        startMediaPlayer(uri = null, pathOrUrl = streamUrl, title = query, sourceLabel = "Stream")
    }

    private fun registerTermuxReceiver() {
        // Optional broadcast fallback if user triggers a custom Termux callback
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == ACTION_TERMUX_RESULT) {
                    handleTermuxResult(intent)
                }
            }
        }
        termuxResultReceiver = receiver
        val filter = IntentFilter(ACTION_TERMUX_RESULT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
    }

    private fun startMediaPlayer(
        uri: Uri?,
        pathOrUrl: String?,
        title: String,
        sourceLabel: String
    ) {
        releasePlayerOnly()
        currentTitle = title
        currentSourceLabel = sourceLabel
        try {
            val player = MediaPlayer().apply {
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                LyraVoiceManager.configureMediaPlayer(this)
                setOnPreparedListener { mp ->
                    mp.start()
                    Companion.isPlaying = true
                    hasTrack = true
                    updateNotification("Playing ($sourceLabel): $title", paused = false)
                    Log.d(TAG, "Background playback started: $title ($sourceLabel)")
                }
                setOnCompletionListener {
                    Companion.isPlaying = false
                    updateNotification("Finished: $title", paused = true)
                    stopSelf()
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer error what=$what extra=$extra")
                    Companion.isPlaying = false
                    hasTrack = false
                    showToast("Gaana play nahi ho paaya (error $what)")
                    releasePlayerOnly()
                    stopSelf()
                    true
                }
                if (uri != null) {
                    setDataSource(applicationContext, uri)
                } else if (!pathOrUrl.isNullOrBlank()) {
                    setDataSource(pathOrUrl)
                } else {
                    throw IllegalArgumentException("Empty audio source")
                }
                prepareAsync()
            }
            mediaPlayer = player
            updateNotification("Loading ($sourceLabel): $title", paused = false)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize MediaPlayer", e)
            isPlaying = false
            hasTrack = false
            showToast("Audio load nahi ho paaya: ${e.message ?: "error"}")
            releasePlayerOnly()
            stopSelf()
        }
    }

    private fun pausePlayback() {
        val player = mediaPlayer ?: return
        runCatching {
            if (player.isPlaying) {
                player.pause()
            }
            isPlaying = false
            updateNotification("Paused: ${currentTitle.ifBlank { "Music" }}", paused = true)
        }
    }

    private fun resumePlayback() {
        val player = mediaPlayer ?: return
        runCatching {
            player.start()
            isPlaying = true
            updateNotification("Playing ($currentSourceLabel): ${currentTitle.ifBlank { "Music" }}", paused = false)
        }
    }

    private fun stopPlayback() {
        cancelResolveTimeout()
        releasePlayerOnly()
        isPlaying = false
        hasTrack = false
        currentTitle = ""
        currentSourceLabel = ""
    }

    private fun releasePlayerOnly() {
        val p = mediaPlayer
        mediaPlayer = null
        if (p != null) {
            runCatching { if (p.isPlaying) p.stop() }
            runCatching { p.reset() }
            runCatching { p.release() }
        }
    }

    private fun cancelResolveTimeout() {
        pendingResolveTimeout?.let { mainHandler.removeCallbacks(it) }
        pendingResolveTimeout = null
    }

    private fun isPackageInstalled(pkg: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(pkg, 0)
        }
        true
    }.getOrDefault(false)

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Lyra Background Music",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Plays local or streamed audio in the background"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String, paused: Boolean): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            5202,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggleAction = if (paused) ACTION_RESUME else ACTION_PAUSE
        val toggleLabel = if (paused) "Resume" else "Pause"
        val togglePi = PendingIntent.getService(
            this,
            5203,
            Intent(this, BackgroundMusicService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPi = PendingIntent.getService(
            this,
            5204,
            Intent(this, BackgroundMusicService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lyra Music")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(!paused)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setContentIntent(openPi)
            .addAction(0, toggleLabel, togglePi)
            .addAction(0, "Stop", stopPi)
            .build()
    }

    private fun startForegroundCompat(text: String, paused: Boolean) {
        val notification = buildNotification(text, paused)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification(text: String, paused: Boolean) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(text, paused))
    }

    private fun showToast(msg: String) {
        mainHandler.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show() }
    }

    override fun onDestroy() {
        stopPlayback()
        termuxResultReceiver?.let { runCatching { unregisterReceiver(it) } }
        termuxResultReceiver = null
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LYRA_MUSIC"
        private const val CHANNEL_ID = "lyra_background_music"
        private const val NOTIF_ID = 4201
        private const val TERMUX_TIMEOUT_MS = 18_000L

        const val ACTION_PLAY = "com.lyra.assistant.music.PLAY"
        const val ACTION_PAUSE = "com.lyra.assistant.music.PAUSE"
        const val ACTION_RESUME = "com.lyra.assistant.music.RESUME"
        const val ACTION_STOP = "com.lyra.assistant.music.STOP"
        const val ACTION_TERMUX_RESULT = "com.lyra.assistant.music.TERMUX_RESULT"
        const val EXTRA_QUERY = "extra_music_query"
        const val EXTRA_REQUEST_SEQ = "extra_music_request_seq"

        // Termux RUN_COMMAND contract
        private const val TERMUX_PACKAGE = "com.termux"
        private const val TERMUX_ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        private const val TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        private const val TERMUX_EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        private const val TERMUX_EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        private const val TERMUX_EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        private const val TERMUX_EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        private const val TERMUX_EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"
        private const val TERMUX_YTDLP_PATH = "/data/data/com.termux/files/usr/bin/yt-dlp"

        @Volatile
        var isPlaying: Boolean = false
            private set

        @Volatile
        var hasTrack: Boolean = false
            private set

        @Volatile
        var currentTitle: String = ""
            private set

        fun play(context: Context, query: String): String {
            val clean = query.trim()
            if (clean.isEmpty()) return "error: song name missing"
            val intent = Intent(context, BackgroundMusicService::class.java).apply {
                action = ACTION_PLAY
                putExtra(EXTRA_QUERY, clean)
            }
            ContextCompat.startForegroundService(context, intent)
            return "ok: playing '$clean' in background"
        }

        fun pause(context: Context): String {
            if (!hasTrack && !isPlaying) return "error: no background song is playing"
            context.startService(Intent(context, BackgroundMusicService::class.java).setAction(ACTION_PAUSE))
            return "ok: background music paused"
        }

        fun resume(context: Context): String {
            if (!hasTrack) return "error: no paused background song found"
            context.startService(Intent(context, BackgroundMusicService::class.java).setAction(ACTION_RESUME))
            return "ok: background music resumed"
        }

        fun stop(context: Context): String {
            context.stopService(Intent(context, BackgroundMusicService::class.java))
            isPlaying = false
            hasTrack = false
            currentTitle = ""
            return "ok: background music stopped"
        }
    }
}
