package com.pocketjarvis.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketjarvis.app.ElevenLabsSynthesizer
import com.pocketjarvis.app.actions.PhoneActions
import com.pocketjarvis.app.actions.ScreenAgent
import com.pocketjarvis.app.agent.ApprovalManager
import com.pocketjarvis.app.ai.ApiKeyStore
import com.pocketjarvis.app.ai.GeminiClient
import com.pocketjarvis.app.ai.JarvisToolExecutor
import com.pocketjarvis.app.ai.LyraBrain
import com.pocketjarvis.app.ai.VoiceManager
import com.pocketjarvis.app.automation.LastImageStore
import com.pocketjarvis.app.automation.ReminderManager
import com.pocketjarvis.app.coding.CodeWorkspace
import com.pocketjarvis.app.core.AgentTask
import com.pocketjarvis.app.core.TaskStatus
import com.pocketjarvis.app.memory.MemoryStore
import com.pocketjarvis.app.offline.NetworkStatus
import com.pocketjarvis.app.offline.OfflineModelManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

class LyraViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Application = application
    private val keyStore = ApiKeyStore(application)
    private val memory = MemoryStore(application)
    private val approvals = ApprovalManager()
    private val workspace = CodeWorkspace(application)
    private val reminders = ReminderManager(application)
    private val models = OfflineModelManager(application)
    private val network = NetworkStatus(application)

    private val toolExecutor = JarvisToolExecutor(
        context = application,
        memory = memory,
        approvals = approvals,
        workspace = workspace,
        reminders = reminders,
        models = models
    )

    private val _state = MutableStateFlow(LyraState.IDLE)
    val state: StateFlow<LyraState> = _state.asStateFlow()

    private val _lastImage = MutableStateFlow(LastImageStore.get(application))
    val lastImage: StateFlow<String?> = _lastImage.asStateFlow()

    private var brain: LyraBrain? = keyStore.getKey()?.let { makeBrain(it) }

    private val _hasKey = MutableStateFlow(brain != null)
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()

    private val _lastReply = MutableStateFlow("")
    val lastReply: StateFlow<String> = _lastReply.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _tasks = MutableStateFlow<List<AgentTask>>(emptyList())
    val tasks: StateFlow<List<AgentTask>> = _tasks.asStateFlow()

    private val _facts = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val facts: StateFlow<List<Pair<String, String>>> = _facts.asStateFlow()

    private val _events = MutableStateFlow<List<Triple<Long, String, String>>>(emptyList())
    val recentEvents: StateFlow<List<Triple<Long, String, String>>> = _events.asStateFlow()

    /** UI approval gate. Non-null while a sensitive tool is waiting. */
    val pendingApproval = approvals.pendingApproval

    val online: StateFlow<Boolean> = network.online

    private val voice = VoiceManager(
        context = application,
        externalSynthesizer = ElevenLabsSynthesizer(application),
        onSpeechResult = { text -> handleUserText(text) },
        onFailure = { message ->
            _notice.value = message
            setState(LyraState.IDLE)
        },
        onSpeakingDone = { setState(LyraState.IDLE) }
    )

    init {
        network.start()
        refreshMemory()
    }

    fun startListening() {
        if (_state.value != LyraState.IDLE) return
        setState(LyraState.LISTENING)
        voice.startListening()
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
        refreshMemory()
    }

    fun saveElevenLabsKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return
        keyStore.saveElevenLabsKey(trimmed)
    }

    fun getElevenLabsKey(): String = keyStore.getElevenLabsKey() ?: ""

    fun clearNotice() {
        _notice.value = null
    }

    private fun setState(newState: LyraState) {
        _state.value = newState
        LyraOverlayBus.state.value = newState
    }

    fun approvePending(approved: Boolean) {
        val request = approvals.pendingApproval.value ?: return
        approvals.decide(request.id, approved)
    }

    fun refreshMemory() {
        _tasks.value = memory.allTasks()
        _facts.value = memory.facts()
        _events.value = memory.recentEvents(40)
    }

    fun clearMemory(keepTasks: Boolean) {
        memory.clearMemory(keepTasks = keepTasks)
        refreshMemory()
    }

    fun resumeTask(taskId: String) {
        viewModelScope.launch {
            val current = memory.task(taskId) ?: return@launch launchNotice("Task not found.")
            if (current.status == TaskStatus.DONE) {
                _lastReply.value = current.result ?: "Task already done."
                return@launch
            }
            memory.markResumable(taskId)
            refreshMemory()
            val reply = runTool("run_task", mapOf("task_id" to taskId))
            _lastReply.value = reply
            refreshMemory()
        }
    }

    private fun handleUserText(text: String) {
        if (text.isBlank()) {
            setState(LyraState.IDLE)
            return
        }
        val actionReply = PhoneActions.tryExecute(appContext, text)
        if (actionReply != null) {
            _lastReply.value = actionReply
            setState(LyraState.SPEAKING)
            voice.speak(actionReply)
            return
        }
        val currentBrain = brain
        if (currentBrain == null) {
            _notice.value = "Pehle Gemini API key daalo"
            setState(LyraState.IDLE)
            return
        }
        setState(LyraState.THINKING)
        viewModelScope.launch {
            try {
                val created = toolExecutor.execute(
                    "create_task",
                    JSONObject().put("goal", text)
                )
                val reply = if (created.startsWith("ok: task saved")) {
                    val taskId = created.substringAfter("(", "").substringBefore(")", "")
                    if (taskId.isBlank()) {
                        currentBrain.reply(text)
                    } else {
                        runTool("run_task", mapOf("task_id" to taskId))
                    }
                } else {
                    currentBrain.reply(text)
                }
                _lastReply.value = reply
                _lastImage.value = LastImageStore.get(appContext)
                refreshMemory()
                setState(LyraState.SPEAKING)
                voice.speak(reply)
            } catch (e: Exception) {
                _notice.value = "Kuch gadbad ho gayi: ${e.message ?: "unknown error"}"
                setState(LyraState.IDLE)
            }
        }
    }

    private suspend fun runTool(name: String, args: Map<String, String>): String =
        toolExecutor.execute(name, JSONObject(args))

    private fun launchNotice(message: String) {
        _notice.value = message
        setState(LyraState.IDLE)
    }

    private fun makeBrain(key: String): LyraBrain =
        LyraBrain(
            client = GeminiClient(key),
            tools = toolExecutor,
            onToolRunning = { running ->
                setState(if (running) LyraState.AUTOMATING else LyraState.THINKING)
                if (!running) {
                    _lastImage.value = LastImageStore.get(appContext)
                }
            },
            memory = memory,
            onTool = { _, _ -> refreshMemory() }
        ).also {
            it.restore(memory.recentMessages(40))
        }

    override fun onCleared() {
        network.stop()
        voice.release()
        super.onCleared()
    }
}