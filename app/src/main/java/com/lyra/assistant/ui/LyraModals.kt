package com.lyra.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lyra.assistant.ai.AajTask
import com.lyra.assistant.ai.JournalEntry
import com.lyra.assistant.ai.MemoryItem
import com.lyra.assistant.ai.WeatherInfo
import java.util.Locale

private val ModalBg = Color(0xFF0D111A)

@Composable
fun LiveMausamDialog(
    weather: WeatherInfo?,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onSearchWeather: () -> Unit
) {
    AlertDialog(
        containerColor = ModalBg,
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.WbCloudy, contentDescription = null, tint = LyraCyan)
                Spacer(Modifier.width(8.dp))
                Text("Mausam — Umrangso", style = MaterialTheme.typography.titleMedium, color = LyraText)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (weather == null) {
                    Text("Open-Meteo se live weather load ho raha hai...", style = MaterialTheme.typography.bodyMedium, color = LyraMuted)
                } else {
                    Text(
                        text = "${weather.tempLabel} • ${weather.condition}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = LyraCyan
                    )
                    Text("Humidity: ${weather.humidity}%", style = MaterialTheme.typography.bodySmall, color = LyraMuted)
                    Text(weather.tip, style = MaterialTheme.typography.bodyMedium, color = LyraText)
                }
            }
        },
        confirmButton = {
            Row {
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = LyraCyan)
                }
                TextButton(onClick = onSearchWeather) { Text("Forecast", color = LyraCyan) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close", color = LyraMuted) } }
    )
}

@Composable
fun AajSummaryDialog(
    studyTarget: String,
    reminders: String,
    tasks: List<AajTask>,
    onUpdateTarget: (String) -> Unit,
    onUpdateReminders: (String) -> Unit,
    onToggleTask: (String) -> Unit,
    onAddTask: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var targetDraft by remember(studyTarget) { mutableStateOf(studyTarget) }
    var reminderDraft by remember(reminders) { mutableStateOf(reminders) }
    var newTask by remember { mutableStateOf("") }

    AlertDialog(
        containerColor = ModalBg,
        onDismissRequest = onDismiss,
        title = { Text("Aaj — Daily Summary", style = MaterialTheme.typography.titleMedium, color = LyraText) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = targetDraft,
                    onValueChange = { targetDraft = it; onUpdateTarget(it) },
                    label = { Text("Study target") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = reminderDraft,
                    onValueChange = { reminderDraft = it; onUpdateReminders(it) },
                    label = { Text("Pending reminders") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Checklist", style = MaterialTheme.typography.labelLarge, color = LyraCyan)
                tasks.forEach { task ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = task.done,
                            onCheckedChange = { onToggleTask(task.id) },
                            colors = CheckboxDefaults.colors(checkedColor = LyraCyan, uncheckedColor = LyraMuted)
                        )
                        Text(
                            text = task.text,
                            color = if (task.done) LyraMuted else LyraText,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onDeleteTask(task.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color(0xFFFF5C7A), modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newTask,
                        onValueChange = { newTask = it },
                        label = { Text("Naya task...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        if (newTask.isNotBlank()) {
                            onAddTask(newTask.trim())
                            newTask = ""
                        }
                    }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add", tint = LyraCyan)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = LyraCyan) } }
    )
}

@Composable
fun PadhaiDialog(
    secondsLeft: Int,
    running: Boolean,
    isBreak: Boolean,
    onToggleStart: () -> Unit,
    onReset: () -> Unit,
    onSwitchMode: (Boolean) -> Unit,
    quizQuestions: List<QuizQuestion>,
    quizIndex: Int,
    quizScore: Int,
    quizActive: Boolean,
    quizLoading: Boolean,
    quizFeedback: String?,
    onStartQuiz: (String) -> Unit,
    onAnswerQuiz: (String) -> Unit,
    onCloseQuiz: () -> Unit,
    onDismiss: () -> Unit
) {
    var quizTopic by remember { mutableStateOf("General Science & GK") }
    val mins = secondsLeft / 60
    val secs = secondsLeft % 60
    val timerLabel = String.format(Locale.ENGLISH, "%02d:%02d", mins, secs)

    AlertDialog(
        containerColor = ModalBg,
        onDismissRequest = onDismiss,
        title = { Text("Padhai — Focus & Quiz", style = MaterialTheme.typography.titleMedium, color = LyraText) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onSwitchMode(false) },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (!isBreak) Color(0xFF4ADE80) else LyraSurfaceVariant)
                    ) { Text("25m Study", color = if (!isBreak) Color(0xFF4ADE80) else LyraMuted) }
                    OutlinedButton(
                        onClick = { onSwitchMode(true) },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (isBreak) LyraCyan else LyraSurfaceVariant)
                    ) { Text("5m Break", color = if (isBreak) LyraCyan else LyraMuted) }
                }
                Text(
                    text = timerLabel,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isBreak) LyraCyan else Color(0xFF4ADE80)
                )
                Text(
                    text = if (isBreak) "Break time — thoda stretch karo" else "Focus mode — Lyra shant reh kar wait karegi",
                    style = MaterialTheme.typography.bodySmall,
                    color = LyraMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onToggleStart,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4ADE80), contentColor = Color(0xFF080A12))
                    ) {
                        Icon(if (running) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (running) "Pause" else "Start")
                    }
                    OutlinedButton(onClick = onReset) { Text("Reset", color = LyraText) }
                }

                Spacer(Modifier.height(6.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF141A29),
                    border = BorderStroke(1.dp, LyraPurple.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Quiz, contentDescription = null, tint = LyraPurple, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Quick Revision Quiz (5 Qs)", style = MaterialTheme.typography.labelLarge, color = LyraText)
                        }
                        if (!quizActive) {
                            OutlinedTextField(
                                value = quizTopic,
                                onValueChange = { quizTopic = it },
                                label = { Text("Topic") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onStartQuiz(quizTopic.ifBlank { "General Knowledge" }) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = LyraPurple)
                            ) { Text("Quick Quiz", color = Color.White) }
                        } else if (quizLoading) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = LyraCyan, strokeWidth = 2.dp)
                                Text("5 sawal taiyar ho rahe hain...", color = LyraMuted)
                            }
                        } else if (quizIndex >= quizQuestions.size) {
                            Text(
                                text = "Score: $quizScore / ${quizQuestions.size}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF4ADE80)
                            )
                            if (quizFeedback != null) Text(quizFeedback, style = MaterialTheme.typography.bodySmall, color = LyraCyan)
                            OutlinedButton(onClick = onCloseQuiz, modifier = Modifier.fillMaxWidth()) {
                                Text("Done", color = LyraText)
                            }
                        } else {
                            val current = quizQuestions[quizIndex]
                            Text("Q${quizIndex + 1}/${quizQuestions.size} • Score: $quizScore", style = MaterialTheme.typography.labelSmall, color = LyraCyan)
                            Text(current.question, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = LyraText)
                            if (quizFeedback != null) {
                                Text(quizFeedback, style = MaterialTheme.typography.bodySmall, color = Color(0xFF4ADE80))
                            }
                            current.options.forEach { opt ->
                                OutlinedButton(
                                    onClick = { onAnswerQuiz(opt) },
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) { Text(opt, color = LyraText) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = LyraCyan) } }
    )
}

@Composable
fun ScanNotesDialog(
    loading: Boolean,
    notes: String?,
    onDismiss: () -> Unit
) {
    AlertDialog(
        containerColor = ModalBg,
        onDismissRequest = onDismiss,
        title = { Text("Scan to Bullet Notes", style = MaterialTheme.typography.titleMedium, color = LyraText) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = LyraCyan, strokeWidth = 2.dp)
                        Text("Photo se outline aur mnemonics ban rahe hain...", color = LyraMuted)
                    }
                } else {
                    Text(notes ?: "Koi notes nahi mile.", style = MaterialTheme.typography.bodyMedium, color = LyraText)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = LyraCyan) } }
    )
}

@Composable
fun YaadeinManagerDialog(
    memories: List<MemoryItem>,
    onAdd: (String) -> Unit,
    onUpdate: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var editDraft by remember { mutableStateOf("") }

    AlertDialog(
        containerColor = ModalBg,
        onDismissRequest = onDismiss,
        title = { Text("Yaadein — Smart Memory", style = MaterialTheme.typography.titleMedium, color = LyraText) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Voice se \"yaad rakhna ...\" ya \"remember ...\" bolo, ya yahan add/edit karo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LyraMuted
                )
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Nayi yaad...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        if (draft.isNotBlank()) {
                            onAdd(draft.trim())
                            draft = ""
                        }
                    }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add", tint = LyraCyan)
                    }
                }
                if (memories.isEmpty()) {
                    Text("Abhi koi memory saved nahi hai.", style = MaterialTheme.typography.bodyMedium, color = LyraMuted)
                } else {
                    memories.forEach { item ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF141A29),
                            border = BorderStroke(1.dp, LyraSurfaceVariant)
                        ) {
                            if (editingId == item.id) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = editDraft,
                                        onValueChange = { editDraft = it },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = {
                                        if (editDraft.isNotBlank()) onUpdate(item.id, editDraft.trim())
                                        editingId = null
                                    }) {
                                        Icon(Icons.Filled.Check, contentDescription = "Save", tint = Color(0xFF4ADE80))
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(item.text, color = LyraText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { editingId = item.id; editDraft = item.text }) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Edit", tint = LyraCyan, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onDelete(item.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color(0xFFFF5C7A), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = LyraCyan) } }
    )
}

@Composable
fun VoiceJournalDialog(
    entries: List<JournalEntry>,
    summarizing: Boolean,
    onSummarizeAndSave: (String) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var transcript by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }

    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else null
    }

    DisposableEffect(Unit) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { recording = false }
            override fun onError(error: Int) { recording = false }
            override fun onResults(results: Bundle?) {
                recording = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                if (!text.isNullOrBlank()) {
                    transcript = if (transcript.isBlank()) text else "$transcript $text"
                    onSummarizeAndSave(transcript)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        onDispose {
            runCatching { recognizer?.destroy() }
        }
    }

    fun beginHoldRecord() {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            Toast.makeText(context, "Mic permission allow karo", Toast.LENGTH_SHORT).show()
            return
        }
        val speech = recognizer ?: run {
            Toast.makeText(context, "Speech recognition unavailable", Toast.LENGTH_SHORT).show()
            return
        }
        recording = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
        }
        runCatching { speech.startListening(intent) }.onFailure { recording = false }
    }

    fun endHoldRecord() {
        if (recording) {
            runCatching { recognizer?.stopListening() }
        }
    }

    AlertDialog(
        containerColor = ModalBg,
        onDismissRequest = onDismiss,
        title = { Text("1-Minute Voice Journal", style = MaterialTheme.typography.titleMedium, color = LyraText) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (recording) Color(0xFFFF4FD8) else LyraCyan,
                    modifier = Modifier
                        .size(64.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    beginHoldRecord()
                                    tryAwaitRelease()
                                    endHoldRecord()
                                }
                            )
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Mic, contentDescription = "Hold to speak", tint = Color(0xFF080A12), modifier = Modifier.size(30.dp))
                    }
                }
                Text(
                    text = when {
                        recording -> "Sun rahi hoon... chhodo jab bolna khatam ho"
                        summarizing -> "2-3 bullets mein summarize ho raha hai..."
                        else -> "Mic dabakar rakho (Hold to speak)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (recording) Color(0xFFFF4FD8) else LyraMuted
                )
                OutlinedTextField(
                    value = transcript,
                    onValueChange = { transcript = it },
                    label = { Text("Ya type karo...") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )
                Button(
                    onClick = {
                        if (transcript.isNotBlank()) {
                            onSummarizeAndSave(transcript)
                            transcript = ""
                        }
                    },
                    enabled = !summarizing,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF5A623), contentColor = Color(0xFF080A12))
                ) {
                    if (summarizing) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF080A12))
                    else Text("Summarize & Save", fontWeight = FontWeight.Bold)
                }

                if (entries.isNotEmpty()) {
                    Text("Saved entries", style = MaterialTheme.typography.labelLarge, color = LyraCyan, modifier = Modifier.align(Alignment.Start))
                    entries.forEach { entry ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF141A29),
                            border = BorderStroke(1.dp, LyraSurfaceVariant)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(entry.date, style = MaterialTheme.typography.labelSmall, color = Color(0xFFF5A623), modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onDeleteEntry(entry.id) }, modifier = Modifier.size(24.dp)) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color(0xFFFF5C7A), modifier = Modifier.size(16.dp))
                                    }
                                }
                                Text(entry.summary, style = MaterialTheme.typography.bodySmall, color = LyraText)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = LyraCyan) } }
    )
}
