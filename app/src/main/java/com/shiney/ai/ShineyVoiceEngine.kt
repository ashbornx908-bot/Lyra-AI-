package com.shiney.ai

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.shiney.ShineyOverlayBus
import com.shiney.ShineyState
import com.shiney.actions.ScreenAgent
import com.shiney.actions.ShineyPhoneActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

sealed interface VoiceEvent {
    data class UserText(val text: String) : VoiceEvent
    data class Reply(val text: String) : VoiceEvent
    data class Error(val message: String) : VoiceEvent
}

/**
 * Owns the strict continuous voice loop:
 * IDLE -> LISTENING -> THINKING -> SPEAKING -> IDLE -> LISTENING.
 *
 * A single [listeningJob] and [activeListening] guard prevent overlapping recognizers.
 * The recognizer is only created/started/destroyed on the main thread, never while the
 * speaker is active, and transient errors restart it on main with a 350 ms backoff.
 */
class ShineyVoiceEngine private constructor(context: Context) {

    private val appContext: Context = context.applicationContext
    private val apiStore = ShineyApiStore(appContext)
    private val memoryStore = ShineyMemoryStore(appContext)
    private val toolExecutor = ShineyToolExecutor(appContext)
    private val elevenLabs = ElevenLabsSynthesizer(appContext, apiStore)

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val processMutex = Mutex()

    private val _state = MutableStateFlow(ShineyState.IDLE)
    val state: StateFlow<ShineyState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<VoiceEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<VoiceEvent> = _events.asSharedFlow()

    private val _lastTranscript = MutableStateFlow<String?>(null)
    val lastTranscript: StateFlow<String?> = _lastTranscript.asStateFlow()

    private val _lastReply = MutableStateFlow<String?>(null)
    val lastReply: StateFlow<String?> = _lastReply.asStateFlow()

    @Volatile
    private var activeListening = false

    private var listeningJob: Job? = null
    private var sessionChannel: Channel<SessionOutcome> = Channel(Channel.BUFFERED)
    private var awaitingSession = false

    private var brain: ShineyBrain? = null
    private var brainKey: String? = null
    private var brainModel: String? = null

    private var speakGeneration = 0
    private var speechIdle: CompletableDeferred<Unit>? = null

    private val transientErrors = setOf(
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
        SpeechRecognizer.ERROR_CLIENT,
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY
    )

    private fun setState(value: ShineyState) {
        _state.value = value
        ShineyOverlayBus.state.value = value
    }

    private fun recognitionListenerFor(channel: Channel<SessionOutcome>) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (activeListening) setState(ShineyState.LISTENING)
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            ShineyOverlayBus.rms.value = ((rmsdB + 45f) / 45f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            if (!activeListening) return
            handler.post {
                if (!activeListening) return@post
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        setState(ShineyState.IDLE)
                        if (awaitingSession) {
                            // The 350 ms backoff and the actual restart happen on main.
                            handler.postDelayed({
                                if (activeListening && _state.value == ShineyState.IDLE) {
                                    channel.trySend(SessionOutcome.Restart(error))
                                }
                            }, 350L)
                        } else {
                            channel.trySend(SessionOutcome.Error(error))
                        }
                    }
                    else -> {
                        setState(ShineyState.ERROR)
                        channel.trySend(SessionOutcome.Error(error))
                    }
                }
            }
        }

        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isEmpty()) {
                handler.post { channel.trySend(SessionOutcome.Error(SpeechRecognizer.ERROR_NO_MATCH)) }
                return
            }
            handler.post { channel.trySend(SessionOutcome.Transcript(text)) }
        }

        override fun onPartialResults(partialResults: Bundle?) = Unit

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private suspend fun listeningLoop() {
        val channel = sessionChannel
        while (activeListening) {
            // Never start a recognizer while the assistant is thinking or speaking.
            while (activeListening && _state.value != ShineyState.IDLE && _state.value != ShineyState.LISTENING) {
                delay(150L)
            }
            if (!activeListening) break

            setState(ShineyState.LISTENING)
            if (!startRecognizer(channel)) {
                channel.trySend(SessionOutcome.Error(SpeechRecognizer.ERROR_CLIENT))
                delay(350L)
                continue
            }

            awaitingSession = true
            val outcome = channel.receive()
            awaitingSession = false
            if (!activeListening) break

            when (outcome) {
                is SessionOutcome.Transcript -> processMutex.withLock { handleUserText(outcome.text) }
                is SessionOutcome.Restart -> delay(350L)
                is SessionOutcome.Error -> {
                    if (outcome.code in transientErrors) {
                        delay(350L)
                    } else {
                        setState(ShineyState.ERROR)
                        delay(1200L)
                        setState(ShineyState.IDLE)
                    }
                }
            }
        }
        ShineyOverlayBus.rms.value = 0f
        setState(ShineyState.IDLE)
    }

    private suspend fun handleUserText(text: String) {
        if (_state.value == ShineyState.LISTENING) stopRecognizerOnMain()
        _events.emit(VoiceEvent.UserText(text))
        _lastTranscript.value = text
        setState(ShineyState.THINKING)

        val memoryRequest = extractMemoryRequest(text)
        if (memoryRequest != null) {
            memoryStore.add(memoryRequest)
            deliverReply("Yaad kar liya: $memoryRequest")
            return
        }

        val directReply = ShineyPhoneActions.tryExecute(appContext, text)
        if (directReply != null) {
            deliverReply(directReply)
            return
        }

        if (isMultiStepGoal(text)) {
            if (apiStore.getGeminiKey().isNullOrBlank()) {
                _events.emit(VoiceEvent.Error("Gemini API key missing — Setup mein daalo."))
                setState(ShineyState.IDLE)
                return
            }
            val automationResult = ScreenAgent.runGoal(appContext, text, 8) { prompt ->
                askForJson(prompt)
            }
            deliverReply(automationResult)
            return
        }

        val currentBrain = ensureBrain()
        if (currentBrain == null) {
            _events.emit(VoiceEvent.Error("Gemini API key missing — Setup mein daalo."))
            setState(ShineyState.IDLE)
            return
        }

        val reply = try {
            currentBrain.reply(text)
        } catch (e: Exception) {
            Log.e(TAG, "Brain failed for: $text", e)
            _events.emit(VoiceEvent.Error("Kuch gadbad ho gayi: ${e.message ?: "unknown error"}"))
            setState(ShineyState.IDLE)
            return
        }

        deliverReply(reply)
    }

    private suspend fun deliverReply(reply: String) {
        _lastReply.value = reply
        _events.emit(VoiceEvent.Reply(reply))
        speak(reply)
        speechIdle?.await()
    }

    private fun isMultiStepGoal(text: String): Boolean {
        val lower = text.lowercase()
        val connectors = listOf(" and ", " aur ", " phir ", " then ")
        val actions = listOf("open ", "scroll ", "tap ", "click ", "type ", "back", "home", "go back", "go home")
        return connectors.any { lower.contains(it) } && actions.any { lower.contains(it) }
    }

    /** Detects explicit "yaad karo ..." / "yaadein mein ..." requests and saves the fact. */
    private fun extractMemoryRequest(text: String): String? {
        val patterns = listOf(
            Regex("""(?i)(?:yaad\s+(?:karo|rakho|save)|yaadein\s+mein|yaad\s+mein)\s+(.*)"""),
            Regex("""(?i)(?:mera|mujhe)\s+(?:naam|city|country|job|company)\s+(?:hai|ho)\s+(.*)""")
        )
        for (pattern in patterns) {
            val match = pattern.find(text) ?: continue
            val value = match.groupValues[1].trim().trimEnd('.', '!', '?')
            if (value.length >= 3) return value
        }
        return null
    }

    private suspend fun askForJson(prompt: String): String {
        val key = apiStore.getGeminiKey() ?: return "Gemini API key missing"
        val model = apiStore.getGeminiModel()
        val contents = listOf(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        )
        return when (val reply = GeminiClient(key).generate(prompt, contents, withTools = false, model)) {
            is GeminiReply.Text -> reply.text
            is GeminiReply.Call -> "{\"action\":\"done\",\"say\":\"Done\"}"
        }
    }

    private fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            setState(ShineyState.IDLE)
            speechIdle?.complete(Unit)
            return
        }
        val generation = ++speakGeneration
        val idle = CompletableDeferred<Unit>()
        speechIdle = idle
        setState(ShineyState.SPEAKING)
        elevenLabs.speak(clean) {
            handler.post {
                if (generation == speakGeneration) {
                    setState(ShineyState.IDLE)
                    idle.complete(Unit)
                }
            }
        }
    }

    private fun ensureBrain(): ShineyBrain? {
        val key = apiStore.getGeminiKey() ?: return null
        val model = apiStore.getGeminiModel()
        if (brain != null && brainKey == key && brainModel == model) return brain
        val newBrain = ShineyBrain(
            client = GeminiClient(key),
            tools = toolExecutor,
            memoryStore = memoryStore,
            model = model
        ) { running ->
            if (running) setState(ShineyState.THINKING)
        }
        brain = newBrain
        brainKey = key
        brainModel = model
        return newBrain
    }

    private fun startRecognizer(channel: Channel<SessionOutcome>): Boolean {
        if (_state.value == ShineyState.SPEAKING || _state.value == ShineyState.THINKING) return false
        stopRecognizerOnMain()
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) return false
        return try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
                setRecognitionListener(recognitionListenerFor(channel))
            }
            this.recognizer = recognizer
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer.startListening(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "startListening failed", e)
            stopRecognizerOnMain()
            false
        }
    }

    private fun stopRecognizerOnMain() {
        recognizer?.let { current ->
            runCatching { current.stopListening() }
            runCatching { current.cancel() }
            runCatching { current.destroy() }
        }
        recognizer = null
        ShineyOverlayBus.rms.value = 0f
    }

    private var recognizer: SpeechRecognizer? = null

    fun startListening() {
        handler.post { startListeningOnMain() }
    }

    fun stopListening() {
        handler.post { stopListeningOnMain() }
    }

    fun toggleListening() {
        handler.post {
            if (activeListening) stopListeningOnMain() else startListeningOnMain()
        }
    }

    private fun startListeningOnMain() {
        if (activeListening) return
        activeListening = true
        sessionChannel = Channel(Channel.BUFFERED)
        listeningJob = scope.launch { listeningLoop() }
    }

    private fun stopListeningOnMain() {
        activeListening = false
        listeningJob?.cancel()
        listeningJob = null
        stopRecognizerOnMain()
        setState(ShineyState.IDLE)
    }

    /** Stops speech immediately and returns the engine to IDLE without closing the service. */
    fun stopSpeaking() {
        speakGeneration++
        speechIdle?.complete(Unit)
        speechIdle = null
        elevenLabs.stop()
        setState(ShineyState.IDLE)
    }

    fun sendText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        scope.launch {
            processMutex.withLock { handleUserText(clean) }
        }
    }

    /** Stops the voice loop and releases TTS resources. */
    fun release() {
        activeListening = false
        listeningJob?.cancel()
        listeningJob = null
        stopRecognizerOnMain()
        elevenLabs.release()
        scope.cancel()
    }

    companion object {
        private const val TAG = "ShineyVoiceEngine"

        @Volatile
        private var instance: ShineyVoiceEngine? = null

        fun getInstance(context: Context): ShineyVoiceEngine {
            return instance ?: synchronized(this) {
                instance ?: ShineyVoiceEngine(context.applicationContext).also { instance = it }
            }
        }
    }
}

private sealed class SessionOutcome {
    data class Transcript(val text: String) : SessionOutcome()
    data class Error(val code: Int) : SessionOutcome()
    data class Restart(val code: Int) : SessionOutcome()
}