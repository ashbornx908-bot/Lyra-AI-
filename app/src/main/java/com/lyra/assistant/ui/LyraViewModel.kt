package com.lyra.assistant.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.assistant.ElevenLabsSynthesizer
import com.lyra.assistant.actions.CommandRouter
import com.lyra.assistant.actions.LyraDeviceController
import com.lyra.assistant.actions.LyraUtilityHooks
import com.lyra.assistant.actions.ScreenAgent
import com.lyra.assistant.ai.AajTask
import com.lyra.assistant.ai.ApiKeyStore
import com.lyra.assistant.ai.EmotionParser
import com.lyra.assistant.ai.FocusMode
import com.lyra.assistant.ai.CreatorDraft
import com.lyra.assistant.ai.GeminiClient
import com.lyra.assistant.ai.GeminiReply
import com.lyra.assistant.ai.JournalEntry
import com.lyra.assistant.ai.LyraBrain
import com.lyra.assistant.ai.LyraEmotion
import com.lyra.assistant.ai.LyraLocalStore
import com.lyra.assistant.ai.LyraMemoryStore
import com.lyra.assistant.ai.LyraPersonality
import com.lyra.assistant.ai.LyraVoiceManager
import com.lyra.assistant.ai.LyraWeatherClient
import com.lyra.assistant.ai.MemoryItem
import com.lyra.assistant.ai.MoodState
import com.lyra.assistant.ai.VoiceManager
import com.lyra.assistant.ai.WeatherInfo
import com.lyra.assistant.ai.YouTubeAgent
import com.lyra.assistant.ai.YouTubeAgentRouter
import com.lyra.assistant.automation.LastImageStore
import com.lyra.assistant.automation.LyraToolExecutor
import com.lyra.assistant.automation.ScreenCaptureResult
import com.lyra.assistant.automation.ScreenshotTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

data class QuizQuestion(
    val question: String,
    val answer: String,
    val options: List<String> = emptyList()
)

class LyraViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Application = application
    private val keyStore = ApiKeyStore(application)
    private val localStore = LyraLocalStore(application)
    private val toolExecutor = LyraToolExecutor(application) { keyStore.getKey() }

    private val _state = MutableStateFlow(LyraState.IDLE)
    val state: StateFlow<LyraState> = _state.asStateFlow()

    private val _emotion = MutableStateFlow(LyraEmotion.NEUTRAL)
    val emotion: StateFlow<LyraEmotion> = _emotion.asStateFlow()

    private val _mood = MutableStateFlow(localStore.getMood())
    val mood: StateFlow<MoodState> = _mood.asStateFlow()

    private val _personality = MutableStateFlow(localStore.getPersonality())
    val personality: StateFlow<LyraPersonality> = _personality.asStateFlow()

    private val _focusMode = MutableStateFlow(localStore.getFocusMode())
    val focusMode: StateFlow<FocusMode> = _focusMode.asStateFlow()

    private val _weather = MutableStateFlow<WeatherInfo?>(localStore.getCachedWeather())
    val weather: StateFlow<WeatherInfo?> = _weather.asStateFlow()

    private val _memories = MutableStateFlow(localStore.loadMemories())
    val memories: StateFlow<List<MemoryItem>> = _memories.asStateFlow()

    private val _journalEntries = MutableStateFlow(localStore.loadJournalEntries())
    val journalEntries: StateFlow<List<JournalEntry>> = _journalEntries.asStateFlow()

    private val _aajTasks = MutableStateFlow(localStore.loadAajTasks())
    val aajTasks: StateFlow<List<AajTask>> = _aajTasks.asStateFlow()

    private val _studyTarget = MutableStateFlow(localStore.getStudyTarget())
    val studyTarget: StateFlow<String> = _studyTarget.asStateFlow()

    private val _pendingReminders = MutableStateFlow(localStore.getPendingReminders())
    val pendingReminders: StateFlow<String> = _pendingReminders.asStateFlow()

    private val _scanNotes = MutableStateFlow<String?>(null)
    val scanNotes: StateFlow<String?> = _scanNotes.asStateFlow()

    private val _scanLoading = MutableStateFlow(false)
    val scanLoading: StateFlow<Boolean> = _scanLoading.asStateFlow()

    private val _quizQuestions = MutableStateFlow<List<QuizQuestion>>(emptyList())
    val quizQuestions: StateFlow<List<QuizQuestion>> = _quizQuestions.asStateFlow()

    private val _quizIndex = MutableStateFlow(0)
    val quizIndex: StateFlow<Int> = _quizIndex.asStateFlow()

    private val _quizScore = MutableStateFlow(0)
    val quizScore: StateFlow<Int> = _quizScore.asStateFlow()

    private val _quizActive = MutableStateFlow(false)
    val quizActive: StateFlow<Boolean> = _quizActive.asStateFlow()

    private val _quizLoading = MutableStateFlow(false)
    val quizLoading: StateFlow<Boolean> = _quizLoading.asStateFlow()

    private val _quizFeedback = MutableStateFlow<String?>(null)
    val quizFeedback: StateFlow<String?> = _quizFeedback.asStateFlow()

    private val _journalSummarizing = MutableStateFlow(false)
    val journalSummarizing: StateFlow<Boolean> = _journalSummarizing.asStateFlow()

    // --- YouTube Creator Studio Suite (11 lightweight prompt-switched agents) ---
    private val _activeReplyAgent = MutableStateFlow<YouTubeAgent?>(null)
    val activeReplyAgent: StateFlow<YouTubeAgent?> = _activeReplyAgent.asStateFlow()

    private val _creatorDrafts = MutableStateFlow(localStore.loadCreatorDrafts())
    val creatorDrafts: StateFlow<List<CreatorDraft>> = _creatorDrafts.asStateFlow()

    private val _creatorSelectedAgent = MutableStateFlow(YouTubeAgent.YT_SCRIPT)
    val creatorSelectedAgent: StateFlow<YouTubeAgent> = _creatorSelectedAgent.asStateFlow()

    private val _creatorOutput = MutableStateFlow("")
    val creatorOutput: StateFlow<String> = _creatorOutput.asStateFlow()

    private val _creatorLastSummary = MutableStateFlow("")
    val creatorLastSummary: StateFlow<String> = _creatorLastSummary.asStateFlow()

    private val _creatorLoading = MutableStateFlow(false)
    val creatorLoading: StateFlow<Boolean> = _creatorLoading.asStateFlow()

    private val _lastImage = MutableStateFlow(LastImageStore.get(application))
    val lastImage: StateFlow<String?> = _lastImage.asStateFlow()

    private var brain: LyraBrain? = keyStore.getKey()?.let { makeBrain(it) }

    private val _hasKey = MutableStateFlow(brain != null)
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()

    private val _lastReply = MutableStateFlow("")
    val lastReply: StateFlow<String> = _lastReply.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val voice = VoiceManager(
        context = application,
        externalSynthesizer = com.lyra.assistant.ai.LyraVoiceManager.getSharedSynthesizer(application),
        onSpeechResult = { text ->
            LyraOverlayBus.appMicActive.value = false
            handleUserText(text)
        },
        onFailure = { message ->
            LyraOverlayBus.appMicActive.value = false
            LyraOverlayBus.isAudioPlaying.value = false
            _notice.value = message
            setState(LyraState.IDLE)
            com.lyra.assistant.voice.LyraWakeWordService.resume(appContext)
        },
        onSpeakingStart = {
            com.lyra.assistant.voice.LyraWakeWordService.pause(appContext)
            LyraOverlayBus.isAudioPlaying.value = true
            setState(LyraState.SPEAKING)
        },
        onSpeakingDone = {
            LyraOverlayBus.isAudioPlaying.value = false
            setState(LyraState.IDLE)
            if (!LyraOverlayBus.continuousMode.value) {
                com.lyra.assistant.voice.LyraWakeWordService.resume(appContext)
            }
        },
        moodProvider = { _mood.value }
    )

    init {
        LyraOverlayBus.mood.value = _mood.value
        LyraOverlayBus.personality.value = _personality.value
        LyraOverlayBus.focusMode.value = _focusMode.value
        refreshWeather()
    }

    /** Called when offline Vosk detects "Hey Lyra" / "Lyra" — captures one command and auto-resumes after TTS onDone. */
    fun triggerWakeWordCommand() {
        if (!com.lyra.assistant.voice.LyraWakeWordService.hasMicPermission(appContext)) return
        com.lyra.assistant.voice.LyraWakeWordService.pause(appContext)
        if (_state.value == LyraState.SPEAKING || LyraOverlayBus.isAudioPlaying.value) {
            voice.stopSpeaking()
        }
        voice.isContinuousMode = false
        LyraOverlayBus.continuousMode.value = false
        LyraOverlayBus.appMicActive.value = true
        setState(LyraState.LISTENING)
        // Small delay lets Vosk's AudioRecord release cleanly before SpeechRecognizer opens the mic
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (_state.value == LyraState.LISTENING) {
                voice.startListening()
            }
        }, 220L)
    }

    fun startListening() {
        if (voice.isContinuousMode || _state.value == LyraState.LISTENING) {
            voice.stopContinuousListening()
            LyraOverlayBus.continuousMode.value = false
            LyraOverlayBus.appMicActive.value = false
            setState(LyraState.IDLE)
            com.lyra.assistant.voice.LyraWakeWordService.resume(appContext)
            return
        }
        if (_state.value == LyraState.SPEAKING || LyraOverlayBus.isAudioPlaying.value) {
            interruptSpeaking()
            return
        }
        if (_state.value != LyraState.IDLE) return
        com.lyra.assistant.voice.LyraWakeWordService.pause(appContext)
        voice.isContinuousMode = true
        LyraOverlayBus.continuousMode.value = true
        LyraOverlayBus.appMicActive.value = true
        setState(LyraState.LISTENING)
        voice.startListening()
    }

    /** Tap-to-Interrupt: stops TTS/audio immediately and returns avatar cleanly to idle. */
    fun interruptSpeaking() {
        if (_state.value == LyraState.SPEAKING || LyraOverlayBus.isAudioPlaying.value) {
            LyraOverlayBus.isAudioPlaying.value = false
            voice.stopSpeaking()
            setState(LyraState.IDLE)
        }
    }

    fun speakAlert(text: String, alertEmotion: LyraEmotion = LyraEmotion.HAPPY) {
        val parsed = EmotionParser.parse(text)
        val effEmotion = if (parsed.emotion != LyraEmotion.NEUTRAL) parsed.emotion else alertEmotion
        setEmotion(effEmotion)
        _lastReply.value = parsed.cleanText
        if (LyraOverlayBus.stealthMode.value) {
            LyraOverlayBus.isAudioPlaying.value = false
            setState(LyraState.IDLE)
            return
        }
        // Do NOT switch to SPEAKING / lyra_explaining yet — wait for actual playback start callback!
        voice.speak(parsed.cleanText, effEmotion)
    }

    fun sendText(text: String) {
        handleUserText(text.trim())
    }

    fun saveApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return
        keyStore.saveKey(trimmed)
        brain = makeBrain(trimmed)
        _hasKey.value = true
    }

    fun saveElevenLabsKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return
        keyStore.saveElevenLabsKey(trimmed)
        LyraVoiceManager.getSharedSynthesizer(appContext).clearAuthFailureCache()
    }

    fun getElevenLabsKey(): String = keyStore.getElevenLabsKey() ?: ""

    fun clearNotice() {
        _notice.value = null
    }

    // --- Weather (Open-Meteo Umrangso, Assam) ---
    fun refreshWeather() {
        viewModelScope.launch {
            val info = LyraWeatherClient.fetchUmrangsoWeather()
            if (info != null) {
                localStore.saveCachedWeather(info)
                _weather.value = info
            }
        }
    }

    // --- Mood Tracker ---
    fun cycleMood() {
        val next = _mood.value.next()
        _mood.value = next
        LyraOverlayBus.mood.value = next
        localStore.setMood(next)
        val moodEmotion = when (next) {
            MoodState.BADHIYA -> LyraEmotion.HAPPY
            MoodState.THAKA_HUA -> LyraEmotion.CARING
            MoodState.FOCUSED -> LyraEmotion.SERIOUS
            MoodState.CHILL -> LyraEmotion.PLAYFUL
        }
        setEmotion(moodEmotion)
        _notice.value = "Mood set: ${next.emoji} ${next.label}"
    }

    // --- Personality Switcher ---
    fun setPersonality(p: LyraPersonality) {
        _personality.value = p
        LyraOverlayBus.personality.value = p
        localStore.setPersonality(p)
        _notice.value = "Tone switched: ${p.displayName}"
    }

    // --- Focus Mode (Study vs Creator) ---
    fun setFocusMode(mode: FocusMode) {
        if (_focusMode.value == mode) return
        _focusMode.value = mode
        LyraOverlayBus.focusMode.value = mode
        localStore.setFocusMode(mode)
        _notice.value = "${mode.emoji} ${mode.label} Mode ON"
    }

    // --- Aaj (Daily Summary) ---
    fun updateStudyTarget(target: String) {
        _studyTarget.value = target
        localStore.setStudyTarget(target)
    }

    fun updatePendingReminders(reminders: String) {
        _pendingReminders.value = reminders
        localStore.setPendingReminders(reminders)
    }

    fun toggleAajTask(id: String) {
        val updated = _aajTasks.value.map { if (it.id == id) it.copy(done = !it.done) else it }
        _aajTasks.value = updated
        localStore.saveAajTasks(updated)
    }

    fun addAajTask(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val updated = _aajTasks.value + AajTask(text = clean, done = false)
        _aajTasks.value = updated
        localStore.saveAajTasks(updated)
    }

    fun deleteAajTask(id: String) {
        val updated = _aajTasks.value.filterNot { it.id == id }
        _aajTasks.value = updated
        localStore.saveAajTasks(updated)
    }

    // --- Yaadein (Smart Memory Manager) ---
    fun addMemory(text: String) {
        _memories.value = localStore.addMemory(text)
    }

    fun updateMemory(id: String, newText: String) {
        _memories.value = localStore.updateMemory(id, newText)
    }

    fun deleteMemory(id: String) {
        _memories.value = localStore.deleteMemory(id)
    }

    // --- 1-Minute Voice Journal ---
    fun addJournalEntry(summary: String, rawText: String = "") {
        _journalEntries.value = localStore.addJournalEntry(summary, rawText)
    }

    fun deleteJournalEntry(id: String) {
        _journalEntries.value = localStore.deleteJournalEntry(id)
    }

    fun summarizeAndSaveJournal(rawSpeech: String) {
        val clean = rawSpeech.trim()
        if (clean.isEmpty()) return
        val key = keyStore.getKey()
        if (key == null) {
            addJournalEntry(clean, clean)
            _notice.value = "Offline: Journal direct save ho gaya."
            return
        }
        _journalSummarizing.value = true
        viewModelScope.launch {
            try {
                val prompt = "Summarize this Hinglish voice journal into 2 to 3 crisp bullet points starting with '• ':\n\n$clean"
                val contents = listOf(
                    JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )
                val reply = GeminiClient(key).generate(
                    systemPrompt = "You are a concise Hinglish journal summarizer. Output only 2-3 bullet points.",
                    contents = contents,
                    withTools = false
                )
                val summary = if (reply is GeminiReply.Text) reply.text.trim() else clean
                addJournalEntry(summary, clean)
                speakAlert("Journal save kar diya!", LyraEmotion.CARING)
            } catch (_: Exception) {
                addJournalEntry(clean, clean)
                _notice.value = LyraLocalStore.randomOfflineReply()
            } finally {
                _journalSummarizing.value = false
            }
        }
    }

    // --- Scan to Bullet Notes ---
    fun clearScanNotes() {
        _scanNotes.value = null
    }

    fun scanImageToBulletNotes(uri: Uri) {
        val key = keyStore.getKey()
        if (key == null) {
            _notice.value = "Pehle Gemini API key daalo"
            return
        }
        _scanLoading.value = true
        _scanNotes.value = null
        setState(LyraState.THINKING)
        setEmotion(LyraEmotion.THINKING)
        viewModelScope.launch {
            try {
                val jpegBytes = withContext(Dispatchers.IO) { decodeAndCompressImage(uri) }
                    ?: throw IllegalStateException("Image read nahi ho paayi")
                val notes = GeminiClient(key).generateWithImage(
                    systemPrompt = "You are an expert Indian study tutor. Convert textbook photos into crisp, easy Hinglish/English study notes.",
                    promptText = """Read all text from this textbook/notes photo and format it into:
1. Short Structured Outline (bullet points)
2. Key Dates / Formulas / Terms (if any)
3. 1-2 Simple Mnemonic Tricks to remember easily.
Keep it super clean and easy to revise on mobile.""",
                    jpegBytes = jpegBytes
                )
                _scanNotes.value = notes
                speakAlert("Notes ready hain! Screen par outline aur mnemonic check kar lo.", LyraEmotion.HAPPY)
            } catch (e: Exception) {
                val fallback = LyraLocalStore.randomOfflineReply()
                _notice.value = fallback
                setState(LyraState.IDLE)
            } finally {
                _scanLoading.value = false
            }
        }
    }

    private fun decodeAndCompressImage(uri: Uri): ByteArray? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        val maxDim = 1024
        var sample = 1
        while (boundsOpts.outWidth / sample > maxDim || boundsOpts.outHeight / sample > maxDim) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = appContext.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
        bmp.recycle()
        return out.toByteArray()
    }

    /** Captures the current screen via Accessibility (Android 11+) and explains/solves/fixes it via Gemini Vision. */
    fun scanCurrentScreenAndExplain(onNeedsPermission: (String) -> Unit = {}) {
        val key = keyStore.getKey()
        if (key == null) {
            _notice.value = "Pehle Gemini API key daalo"
            return
        }
        setState(LyraState.THINKING)
        setEmotion(LyraEmotion.THINKING)
        viewModelScope.launch {
            when (val cap = ScreenshotTool.captureCompressedJpeg(appContext, maxDim = 1024, quality = 72)) {
                is ScreenCaptureResult.PermissionMissing -> {
                    _notice.value = cap.message
                    setState(LyraState.IDLE)
                    onNeedsPermission(cap.message)
                }
                is ScreenCaptureResult.Failure -> {
                    _notice.value = cap.message
                    setState(LyraState.IDLE)
                }
                is ScreenCaptureResult.Success -> {
                    try {
                        val sysPrompt = buildVisionSystemPrompt()
                        val prompt = "Is screen par jo dikh raha hai use simple Hinglish mein explain karo—agar Maths question hai toh solve karo, code error hai toh fix batao (code ko Markdown fenced code blocks mein likho)."
                        val raw = GeminiClient(key).generateWithImage(
                            systemPrompt = sysPrompt,
                            promptText = prompt,
                            jpegBytes = cap.jpegBytes
                        )
                        handleVisionResponse(raw)
                    } catch (_: Exception) {
                        val fallback = LyraLocalStore.randomOfflineReply()
                        _notice.value = fallback
                        _lastReply.value = fallback
                        setEmotion(LyraEmotion.CARING)
                        if (LyraOverlayBus.stealthMode.value) setState(LyraState.IDLE)
                        else voice.speak(fallback, LyraEmotion.CARING)
                    }
                }
            }
        }
    }

    /** Sends an attached image or video (small video inline, large video via keyframe) with user text to Gemini Vision. */
    fun sendMessageWithMedia(userText: String, mediaUri: Uri) {
        val key = keyStore.getKey()
        if (key == null) {
            _notice.value = "Pehle Gemini API key daalo"
            return
        }
        setState(LyraState.THINKING)
        setEmotion(LyraEmotion.THINKING)
        viewModelScope.launch {
            try {
                val payload = withContext(Dispatchers.IO) { prepareMediaPayload(mediaUri) }
                    ?: throw IllegalStateException("Media file read nahi ho paayi.")
                val basePrompt = userText.trim().ifEmpty {
                    if (payload.isVideoFrameFallback) {
                        "Is video ke keyframe ko simple Hinglish mein explain karo."
                    } else {
                        "Is attachment ko simple Hinglish mein explain karo—agar Maths question hai toh solve karo, code error hai toh fix batao."
                    }
                }
                val finalPrompt = if (payload.isVideoFrameFallback) {
                    "$basePrompt\n(Note: User ne ek badi video attach ki hai, isliye yeh uska extracted keyframe preview hai.)"
                } else {
                    basePrompt
                }
                val raw = GeminiClient(key).generateWithMedia(
                    systemPrompt = buildVisionSystemPrompt(),
                    promptText = finalPrompt,
                    mimeType = payload.mimeType,
                    mediaBytes = payload.bytes,
                    maxOutputTokens = 1100
                )
                handleVisionResponse(raw)
            } catch (_: Exception) {
                val fallback = LyraLocalStore.randomOfflineReply()
                _notice.value = fallback
                _lastReply.value = fallback
                setEmotion(LyraEmotion.CARING)
                if (LyraOverlayBus.stealthMode.value) setState(LyraState.IDLE)
                else voice.speak(fallback, LyraEmotion.CARING)
            }
        }
    }

    private data class MediaPayload(
        val mimeType: String,
        val bytes: ByteArray,
        val isVideoFrameFallback: Boolean = false
    )

    private fun prepareMediaPayload(uri: Uri): MediaPayload? {
        val mime = appContext.contentResolver.getType(uri).orEmpty().lowercase()
        if (mime.startsWith("video/")) {
            val sizeBytes = runCatching {
                appContext.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
            }.getOrDefault(-1L)
            // Keep inline video uploads <= 4 MB for 4GB RAM safety; otherwise extract a keyframe JPEG.
            if (sizeBytes in 1..(4L * 1024L * 1024L)) {
                val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null && bytes.isNotEmpty()) {
                    return MediaPayload(mimeType = mime, bytes = bytes, isVideoFrameFallback = false)
                }
            }
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(appContext, uri)
                val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
                    ?: return null
                val out = ByteArrayOutputStream()
                val longest = maxOf(frame.width, frame.height)
                val scaled = if (longest > 1024 && longest > 0) {
                    val ratio = 1024f / longest.toFloat()
                    Bitmap.createScaledBitmap(
                        frame,
                        (frame.width * ratio).toInt().coerceAtLeast(1),
                        (frame.height * ratio).toInt().coerceAtLeast(1),
                        true
                    )
                } else {
                    frame
                }
                scaled.compress(Bitmap.CompressFormat.JPEG, 76, out)
                if (scaled !== frame) scaled.recycle()
                frame.recycle()
                MediaPayload(mimeType = "image/jpeg", bytes = out.toByteArray(), isVideoFrameFallback = true)
            } finally {
                runCatching { retriever.release() }
            }
        }
        val jpeg = decodeAndCompressImage(uri) ?: return null
        return MediaPayload(mimeType = "image/jpeg", bytes = jpeg)
    }

    private fun buildVisionSystemPrompt(): String = buildString {
        appendLine("You are Lyra, a sharp, helpful Hinglish AI assistant on Android.")
        appendLine("EMOTION TAG RULE: Start with EXACTLY ONE tag from: [HAPPY], [THINKING], [CARING], [PLAYFUL], [SERIOUS], or [SURPRISED].")
        appendLine("Right after the tag, include one short line starting with 'SUMMARY:' giving a 1-sentence Hinglish summary (no code, no brackets, under 20 words) for TTS voice playback.")
        appendLine("If showing code fixes or snippets, put them inside Markdown fenced code blocks.")
        appendLine(_focusMode.value.promptInstruction)
        appendLine("Active tone: ${_personality.value.displayName}. ${_personality.value.promptInstruction}")
    }

    private fun handleVisionResponse(raw: String) {
        val parsed = EmotionParser.parse(raw)
        val display = YouTubeAgentRouter.formatForDisplay(parsed.cleanText)
        val hasCode = display.contains("```")
        val targetAgent = if (hasCode) YouTubeAgent.LYRA_CODER else null
        val summary = YouTubeAgentRouter.extractSpokenSummary(
            agent = targetAgent ?: YouTubeAgent.YT_SCRIPT,
            cleanText = parsed.cleanText
        )
        setEmotion(parsed.emotion)
        _activeReplyAgent.value = targetAgent
        _lastReply.value = display
        if (LyraOverlayBus.stealthMode.value) {
            setState(LyraState.IDLE)
        } else {
            voice.speak(summary, parsed.emotion)
        }
    }

    // --- Quick Revision Quiz (5 rapid-fire questions) ---
    fun startQuickQuiz(topic: String = "General Science & GK") {
        val key = keyStore.getKey()
        if (key == null) {
            _notice.value = "Pehle Gemini API key daalo"
            return
        }
        _quizLoading.value = true
        _quizFeedback.value = null
        _quizScore.value = 0
        _quizIndex.value = 0
        _quizActive.value = true
        viewModelScope.launch {
            try {
                val prompt = """Generate exactly 5 short rapid-fire quiz questions for revision on "$topic".
Reply ONLY as a JSON array with objects: [{"q":"short question","options":["A","B","C","D"],"a":"correct option text"}]."""
                val contents = listOf(
                    JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )
                val reply = GeminiClient(key).generate(
                    systemPrompt = "Output valid JSON array only. No markdown fences.",
                    contents = contents,
                    withTools = false
                )
                val raw = if (reply is GeminiReply.Text) reply.text else "[]"
                val questions = parseQuizJson(raw)
                if (questions.isEmpty()) throw IllegalStateException("Quiz empty")
                _quizQuestions.value = questions
                speakAlert("Quiz shuru! Pehla sawaal: ${questions.first().question}", LyraEmotion.PLAYFUL)
            } catch (_: Exception) {
                val fallbackQuestions = defaultFallbackQuiz()
                _quizQuestions.value = fallbackQuestions
                speakAlert("Offline quiz ready! Pehla sawaal: ${fallbackQuestions.first().question}", LyraEmotion.PLAYFUL)
            } finally {
                _quizLoading.value = false
            }
        }
    }

    fun answerQuiz(selectedOption: String) {
        val questions = _quizQuestions.value
        val idx = _quizIndex.value
        if (idx >= questions.size) return
        val current = questions[idx]
        val isCorrect = selectedOption.trim().equals(current.answer.trim(), ignoreCase = true)
        if (isCorrect) {
            _quizScore.value += 1
            _quizFeedback.value = "Sahi jawab! (${current.answer})"
        } else {
            _quizFeedback.value = "Oops! Sahi jawab: ${current.answer}"
        }
        val nextIdx = idx + 1
        if (nextIdx >= questions.size) {
            _quizIndex.value = nextIdx
            val score = _quizScore.value
            val msg = "Quiz khatam! Tumhara score $score out of ${questions.size} hai!"
            speakAlert(msg, if (score >= 4) LyraEmotion.HAPPY else LyraEmotion.CARING)
        } else {
            _quizIndex.value = nextIdx
            speakAlert(
                if (isCorrect) "Shabash! Agla sawaal: ${questions[nextIdx].question}"
                else "Koi baat nahi, sahi jawab ${current.answer}. Agla: ${questions[nextIdx].question}",
                if (isCorrect) LyraEmotion.HAPPY else LyraEmotion.THINKING
            )
        }
    }

    fun closeQuiz() {
        _quizActive.value = false
        _quizFeedback.value = null
    }

    private fun parseQuizJson(raw: String): List<QuizQuestion> {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        return runCatching {
            val arr = JSONArray(raw.substring(start, end + 1))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val q = o.optString("q").trim()
                    val a = o.optString("a").trim()
                    val optsArr = o.optJSONArray("options")
                    val opts = buildList {
                        if (optsArr != null) {
                            for (j in 0 until optsArr.length()) {
                                val v = optsArr.optString(j).trim()
                                if (v.isNotEmpty()) add(v)
                            }
                        }
                    }
                    if (q.isNotEmpty() && a.isNotEmpty()) add(QuizQuestion(q, a, opts))
                }
            }.take(5)
        }.getOrDefault(emptyList())
    }

    private fun defaultFallbackQuiz(): List<QuizQuestion> = listOf(
        QuizQuestion("Bharat ki rajdhani kya hai?", "New Delhi", listOf("Mumbai", "New Delhi", "Kolkata", "Chennai")),
        QuizQuestion("Paani ka chemical formula?", "H2O", listOf("CO2", "H2O", "O2", "NaCl")),
        QuizQuestion("Assam ki rajdhani?", "Dispur", listOf("Guwahati", "Dispur", "Shillong", "Silchar")),
        QuizQuestion("Suraj ke sabse kareeb grah?", "Mercury", listOf("Venus", "Earth", "Mercury", "Mars")),
        QuizQuestion("Photosynthesis mein kaunsi gas release hoti hai?", "Oxygen", listOf("Carbon Dioxide", "Oxygen", "Nitrogen", "Hydrogen"))
    )

    private fun setState(newState: LyraState) {
        _state.value = newState
        LyraOverlayBus.state.value = newState
    }

    private fun setEmotion(newEmotion: LyraEmotion) {
        _emotion.value = newEmotion
        LyraOverlayBus.emotion.value = newEmotion
    }

    private fun makeBrain(key: String): LyraBrain =
        LyraBrain(
            client = GeminiClient(key),
            tools = toolExecutor,
            extraContextProvider = {
                val fm = _focusMode.value
                val p = _personality.value
                val m = _mood.value
                val memoryBlock = LyraMemoryStore(appContext).buildPromptBlock(LyraMemoryStore.DEFAULT_PROMPT_LIMIT)
                buildString {
                    appendLine(fm.promptInstruction)
                    appendLine("Active personality: ${p.displayName}. ${p.promptInstruction}")
                    appendLine("User current mood: ${m.label} (${m.subtitle}). ${m.toneHint}")
                    if (memoryBlock.isNotEmpty()) {
                        appendLine(memoryBlock)
                    }
                }
            }
        ) { running ->
            setState(if (running) LyraState.AUTOMATING else LyraState.THINKING)
            if (!running) {
                _lastImage.value = LastImageStore.get(appContext)
            }
        }

    fun checkClipboard() {
        val result = LyraUtilityHooks.readClipboardPreview(appContext)
        _activeReplyAgent.value = null
        _lastReply.value = result
        val spoken = if (result.startsWith("Clipboard preview:")) {
            "Clipboard mein text mil gaya. Isse summarize karoon, code error fix karoon, ya simple Hinglish mein explain karoon?"
        } else {
            result
        }
        setEmotion(LyraEmotion.HAPPY)
        if (LyraOverlayBus.stealthMode.value) {
            setState(LyraState.IDLE)
        } else {
            voice.speak(spoken, LyraEmotion.HAPPY)
        }
    }

    fun checkLatestBuildStatus() {
        _activeReplyAgent.value = null
        setState(LyraState.THINKING)
        setEmotion(LyraEmotion.THINKING)
        viewModelScope.launch {
            val result = LyraUtilityHooks.fetchLatestBuildStatus()
            _lastReply.value = result
            val spoken = EmotionParser.stripForSpeech(result)
            val replyEmotion = if (result.startsWith("✅")) LyraEmotion.HAPPY else LyraEmotion.SERIOUS
            setEmotion(replyEmotion)
            if (LyraOverlayBus.stealthMode.value) {
                setState(LyraState.IDLE)
            } else {
                voice.speak(spoken.ifBlank { "Build status screen par hai." }, replyEmotion)
            }
        }
    }

    fun computeFileSha256(uri: Uri) {
        _activeReplyAgent.value = null
        setState(LyraState.THINKING)
        setEmotion(LyraEmotion.THINKING)
        viewModelScope.launch {
            val result = LyraUtilityHooks.computeSha256(appContext, uri)
            _lastReply.value = result
            setEmotion(LyraEmotion.SERIOUS)
            if (LyraOverlayBus.stealthMode.value) {
                setState(LyraState.IDLE)
            } else {
                voice.speak("SHA-256 checksum ready hai, screen par dekh lo.", LyraEmotion.SERIOUS)
            }
        }
    }

    private fun tryHandleUtilityCommand(text: String): Boolean {
        val lower = text.lowercase()
        val isBuildStatus = lower.contains("build status") || lower.contains("github build") ||
            lower.contains("ci status") || lower.contains("actions status")
        val isConfirmDelete = lower.contains("confirm delete duplicates") ||
            lower.contains("approve cleanup") || lower.contains("delete duplicates confirm")
        val isScanDownloads = lower.contains("scan downloads") || lower.contains("check duplicates") ||
            lower.contains("duplicate files") || lower.contains("temp files")
        val isSortDownloads = lower.contains("sort downloads") || lower.contains("organize downloads")
        val isSha256 = lower.contains("sha256") || lower.contains("sha-256") || lower.contains("checksum")
        if (!isBuildStatus && !isConfirmDelete && !isScanDownloads && !isSortDownloads && !isSha256) {
            return false
        }
        _activeReplyAgent.value = null
        if (isBuildStatus) {
            checkLatestBuildStatus()
            return true
        }
        setState(LyraState.THINKING)
        setEmotion(LyraEmotion.THINKING)
        viewModelScope.launch {
            val (result, spokenSummary) = when {
                isConfirmDelete -> {
                    val msg = LyraUtilityHooks.confirmDeletePendingCleanup()
                    msg to msg
                }
                isScanDownloads -> {
                    val msg = LyraUtilityHooks.scanDownloadsForCleanup()
                    val speech = if (msg.startsWith("[PENDING_APPROVAL]")) {
                        "Downloads scan complete. Duplicate ya temp files mil gayi hain. Delete karne se pehle approve karo aur bolo confirm delete duplicates."
                    } else {
                        msg
                    }
                    msg to speech
                }
                isSortDownloads -> {
                    val msg = LyraUtilityHooks.sortDownloadsFolder()
                    msg to msg
                }
                else -> {
                    val msg = LyraUtilityHooks.computeLatestDownloadApkSha256()
                    val speech = if (msg.contains("SHA-256")) "APK ka SHA-256 checksum screen par aa gaya hai." else msg
                    msg to speech
                }
            }
            // Assign raw result directly so [PENDING_APPROVAL] stays visible in chat
            _lastReply.value = result
            val cleanSpoken = EmotionParser.stripForSpeech(spokenSummary)
            setEmotion(LyraEmotion.SERIOUS)
            if (LyraOverlayBus.stealthMode.value) {
                setState(LyraState.IDLE)
            } else {
                voice.speak(cleanSpoken.ifBlank { "Done, screen par dekh lo." }, LyraEmotion.SERIOUS)
            }
        }
        return true
    }

    private fun handleUserText(text: String) {
        if (text.isBlank()) {
            setState(LyraState.IDLE)
            return
        }

        // Smart Memory shortcut: "yaad rakhna ..." / "remember that ..." / "save this memory ..."
        val memoryFact = LyraMemoryStore.extractMemoryCommand(text)
        if (memoryFact != null) {
            _activeReplyAgent.value = null
            addMemory(memoryFact)
            speakAlert("Theek hai, yaad rakh liya: $memoryFact", LyraEmotion.HAPPY)
            return
        }

        // Lightweight utility hooks (#39, #44, #51, #69)
        if (tryHandleUtilityCommand(text)) {
            return
        }

        val actionReply = CommandRouter.route(appContext, text)
        if (actionReply != null) {
            _activeReplyAgent.value = null
            val parsed = EmotionParser.parse(actionReply)
            _lastReply.value = parsed.cleanText
            if (parsed.cleanText.startsWith("Stopped all") || LyraOverlayBus.stealthMode.value) {
                if (parsed.cleanText.startsWith("Stopped all")) voice.stopAll()
                setState(LyraState.IDLE)
                return
            }
            setEmotion(LyraEmotion.HAPPY)
            val spoken = if (parsed.cleanText.startsWith("Clipboard preview:")) {
                "Clipboard mein text mil gaya. Isse summarize karoon, code error fix karoon, ya simple Hinglish mein explain karoon?"
            } else {
                parsed.cleanText
            }
            // Wait for VoiceManager.onSpeakingStart before entering SPEAKING / lyra_explaining
            voice.speak(spoken, LyraEmotion.HAPPY)
            return
        }

        // Offline fallback before calling Gemini / YouTubeAgentRouter
        if (!LyraDeviceController.isOnline(appContext)) {
            _activeReplyAgent.value = null
            _lastReply.value = LyraDeviceController.OFFLINE_FALLBACK_MESSAGE
            setEmotion(LyraEmotion.CARING)
            if (LyraOverlayBus.stealthMode.value) {
                setState(LyraState.IDLE)
            } else {
                voice.speak(LyraDeviceController.OFFLINE_FALLBACK_MESSAGE, LyraEmotion.CARING)
            }
            return
        }

        // Automatic YouTube Creator Agent intent routing (zero overhead keyword check)
        val matchedAgent = YouTubeAgentRouter.detectIntent(text)
        if (matchedAgent != null) {
            routeToCreatorAgentFromChat(matchedAgent, text)
            return
        }

        _activeReplyAgent.value = null
        val currentBrain = brain
        if (currentBrain == null) {
            _notice.value = "Pehle Gemini API key daalo"
            setState(LyraState.IDLE)
            return
        }
        setState(LyraState.THINKING)
        setEmotion(LyraEmotion.THINKING)
        viewModelScope.launch {
            try {
                val lowerText = text.lowercase()
                val isMultiStepTask = (lowerText.contains(" and ") || lowerText.contains(" aur ") || lowerText.contains(" phir ")) &&
                    (lowerText.contains("open ") || lowerText.contains("play ") || lowerText.contains("send ") || lowerText.contains("search ") || lowerText.contains("tap ") || lowerText.contains("click ") || lowerText.contains("scroll "))
                if (isMultiStepTask) {
                    val rawReply = ScreenAgent.runGoal(appContext, text) { prompt -> currentBrain.reply(prompt) }
                    if (rawReply.isBlank()) {
                        if (!currentBrain.isBusy() && _state.value == LyraState.THINKING) {
                            setState(LyraState.IDLE)
                        }
                        return@launch
                    }
                    val parsed = EmotionParser.parse(rawReply)
                    setEmotion(parsed.emotion)
                    _lastReply.value = parsed.cleanText
                    _lastImage.value = LastImageStore.get(appContext)
                    if (LyraOverlayBus.stealthMode.value) setState(LyraState.IDLE)
                    else voice.speak(parsed.cleanText, parsed.emotion)
                } else {
                    val brainResult = currentBrain.replyWithAction(text)
                    if (brainResult.text.isBlank() && brainResult.resolvedAction == com.lyra.assistant.ai.LyraAction.NONE) {
                        if (!currentBrain.isBusy() && _state.value == LyraState.THINKING) {
                            setState(LyraState.IDLE)
                        }
                        return@launch
                    }
                    val outcome = com.lyra.assistant.actions.LyraActionRouter.execute(
                        context = appContext,
                        result = brainResult,
                        apiKey = keyStore.getKey()
                    )
                    val finalText = outcome.overrideReply ?: brainResult.text
                    val finalEmotion = outcome.overrideEmotion ?: brainResult.emotion
                    setEmotion(finalEmotion)
                    _lastReply.value = finalText
                    _lastImage.value = LastImageStore.get(appContext)
                    if (outcome.closeOrb && com.lyra.assistant.overlay.LyraOverlayService.isServiceRunning) {
                        com.lyra.assistant.overlay.LyraOverlayService.stop(appContext)
                    }
                    if (LyraOverlayBus.stealthMode.value) {
                        setState(LyraState.IDLE)
                    } else {
                        voice.speak(finalText, finalEmotion)
                    }
                }
            } catch (e: Exception) {
                Log.e("LyraViewModel", "Gemini reply failed", e)
                val msg = LyraDeviceController.formatApiError(appContext, e)
                _notice.value = msg
                _lastReply.value = msg
                setEmotion(LyraEmotion.SERIOUS)
                if (LyraOverlayBus.stealthMode.value) {
                    setState(LyraState.IDLE)
                } else {
                    voice.speak(msg, LyraEmotion.SERIOUS)
                }
            }
        }
    }

    // --- YouTube Creator Agent Suite actions ---
    fun selectCreatorAgent(agent: YouTubeAgent) {
        _creatorSelectedAgent.value = agent
    }

    fun saveCreatorDraft(agent: YouTubeAgent, title: String, content: String) {
        val clean = EmotionParser.stripEmotionTagsPreservingCode(content)
        if (clean.isBlank()) return
        _creatorDrafts.value = localStore.addCreatorDraft(agent, title, clean)
        _notice.value = "${agent.badge} draft saved!"
    }

    fun deleteCreatorDraft(id: String) {
        _creatorDrafts.value = localStore.deleteCreatorDraft(id)
    }

    fun speakCreatorSummary(text: String) {
        val clean = EmotionParser.stripForSpeech(text)
        if (clean.isBlank()) return
        val spoken = if (clean.length > 180) {
            clean.lineSequence().firstOrNull { it.trim().length > 10 }?.take(170) ?: clean.take(170)
        } else {
            clean
        }
        if (!LyraOverlayBus.stealthMode.value) {
            voice.speak(spoken, _emotion.value)
        }
    }

    fun runCreatorAgent(agent: YouTubeAgent, userPrompt: String) {
        val cleanPrompt = userPrompt.trim()
        if (cleanPrompt.isEmpty()) {
            _notice.value = agent.inputHint
            return
        }
        val key = keyStore.getKey()
        if (key == null) {
            _notice.value = "Pehle Gemini API key daalo"
            return
        }
        _creatorSelectedAgent.value = agent
        _creatorLoading.value = true
        _creatorOutput.value = ""
        setState(LyraState.THINKING)
        setEmotion(LyraEmotion.THINKING)
        viewModelScope.launch {
            try {
                val sysPrompt = YouTubeAgentRouter.buildSystemPrompt(
                    agent = agent,
                    personality = _personality.value,
                    mood = _mood.value,
                    memories = _memories.value,
                    focusMode = _focusMode.value
                )
                val contents = listOf(
                    JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", cleanPrompt)))
                )
                val reply = GeminiClient(key).generate(
                    systemPrompt = sysPrompt,
                    contents = contents,
                    withTools = false,
                    maxOutputTokens = 1400
                )
                val raw = if (reply is GeminiReply.Text) reply.text else ""
                val parsed = EmotionParser.parse(raw)
                val summary = YouTubeAgentRouter.extractSpokenSummary(agent, parsed.cleanText)
                val display = YouTubeAgentRouter.formatForDisplay(parsed.cleanText)
                setEmotion(parsed.emotion)
                _activeReplyAgent.value = agent
                _lastReply.value = display
                _creatorOutput.value = display
                _creatorLastSummary.value = summary
                if (agent.autoSaveDraft && display.isNotBlank()) {
                    val title = YouTubeAgentRouter.buildDraftTitle(agent, cleanPrompt)
                    _creatorDrafts.value = localStore.addCreatorDraft(agent, title, display)
                }
                if (LyraOverlayBus.stealthMode.value) {
                    setState(LyraState.IDLE)
                } else {
                    voice.speak(summary, parsed.emotion)
                }
            } catch (e: Exception) {
                Log.e("LyraViewModel", "Creator agent failed (${agent.id})", e)
                val msg = LyraDeviceController.formatApiError(appContext, e)
                _notice.value = msg
                _creatorOutput.value = msg
                setEmotion(LyraEmotion.SERIOUS)
                if (LyraOverlayBus.stealthMode.value) setState(LyraState.IDLE)
                else voice.speak(msg, LyraEmotion.SERIOUS)
            } finally {
                _creatorLoading.value = false
            }
        }
    }

    private fun routeToCreatorAgentFromChat(agent: YouTubeAgent, userText: String) {
        val key = keyStore.getKey()
        if (key == null) {
            _notice.value = "Pehle Gemini API key daalo"
            setState(LyraState.IDLE)
            return
        }
        _activeReplyAgent.value = agent
        _creatorSelectedAgent.value = agent
        setState(LyraState.THINKING)
        setEmotion(LyraEmotion.THINKING)
        viewModelScope.launch {
            try {
                val sysPrompt = YouTubeAgentRouter.buildSystemPrompt(
                    agent = agent,
                    personality = _personality.value,
                    mood = _mood.value,
                    memories = _memories.value,
                    focusMode = _focusMode.value
                )
                val contents = listOf(
                    JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", userText)))
                )
                val reply = GeminiClient(key).generate(
                    systemPrompt = sysPrompt,
                    contents = contents,
                    withTools = false,
                    maxOutputTokens = 1400
                )
                val raw = if (reply is GeminiReply.Text) reply.text else ""
                val parsed = EmotionParser.parse(raw)
                val summary = YouTubeAgentRouter.extractSpokenSummary(agent, parsed.cleanText)
                val display = YouTubeAgentRouter.formatForDisplay(parsed.cleanText)
                setEmotion(parsed.emotion)
                _lastReply.value = display
                _creatorOutput.value = display
                _creatorLastSummary.value = summary
                if (agent.autoSaveDraft && display.isNotBlank()) {
                    val title = YouTubeAgentRouter.buildDraftTitle(agent, userText)
                    _creatorDrafts.value = localStore.addCreatorDraft(agent, title, display)
                }
                if (LyraOverlayBus.stealthMode.value) {
                    setState(LyraState.IDLE)
                } else {
                    voice.speak(summary, parsed.emotion)
                }
            } catch (e: Exception) {
                Log.e("LyraViewModel", "Creator chat route failed (${agent.id})", e)
                val msg = LyraDeviceController.formatApiError(appContext, e)
                _notice.value = msg
                _lastReply.value = msg
                setEmotion(LyraEmotion.SERIOUS)
                if (LyraOverlayBus.stealthMode.value) setState(LyraState.IDLE)
                else voice.speak(msg, LyraEmotion.SERIOUS)
            }
        }
    }

    override fun onCleared() {
        LyraOverlayBus.appMicActive.value = false
        voice.release()
        super.onCleared()
    }
}
