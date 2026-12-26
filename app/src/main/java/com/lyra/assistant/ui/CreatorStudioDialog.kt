package com.lyra.assistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lyra.assistant.ai.CreatorDraft
import com.lyra.assistant.ai.EmotionParser
import com.lyra.assistant.ai.YouTubeAgent
import com.lyra.assistant.ai.YouTubeAgentRouter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CreatorModalBg = Color(0xFF0D111A)
private val CreatorCardBg = Color(0xFF141A29)
private val CreatorAccent = Color(0xFFFF4F6D)

@Composable
fun CreatorStudioDialog(
    selectedAgent: YouTubeAgent,
    output: String,
    lastSummary: String,
    loading: Boolean,
    drafts: List<CreatorDraft>,
    onSelectAgent: (YouTubeAgent) -> Unit,
    onGenerate: (YouTubeAgent, String) -> Unit,
    onSaveDraft: (YouTubeAgent, String, String) -> Unit,
    onDeleteDraft: (String) -> Unit,
    onSpeakSummary: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Agents, 1 = Saved Drafts
    var promptDraft by remember { mutableStateOf("") }
    var expandedDraftId by remember { mutableStateOf<String?>(null) }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, EmotionParser.stripEmotionTagsPreservingCode(text)))
        Toast.makeText(context, "Copied!", Toast.LENGTH_SHORT).show()
    }

    AlertDialog(
        containerColor = CreatorModalBg,
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = CreatorAccent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Creator & Coder Suite",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = LyraText
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Lightweight tab toggle: Agents vs Saved Drafts
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CreatorTabPill(
                        label = "${YouTubeAgent.entries.size} Agents",
                        selected = activeTab == 0,
                        modifier = Modifier.weight(1f),
                        onClick = { activeTab = 0 }
                    )
                    CreatorTabPill(
                        label = "Saved Drafts (${drafts.size})",
                        selected = activeTab == 1,
                        modifier = Modifier.weight(1f),
                        onClick = { activeTab = 1 }
                    )
                }

                if (activeTab == 0) {
                    // Clean horizontal scrollable pill bar of all creator & coding agents
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        YouTubeAgent.entries.forEach { agent ->
                            val isSelected = agent == selectedAgent
                            val accent = if (agent == YouTubeAgent.LYRA_CODER) LyraCyan else CreatorAccent
                            Surface(
                                onClick = { onSelectAgent(agent) },
                                shape = RoundedCornerShape(50),
                                color = if (isSelected) accent.copy(alpha = 0.22f) else CreatorCardBg,
                                border = BorderStroke(1.dp, if (isSelected) accent else LyraSurfaceVariant)
                            ) {
                                Text(
                                    text = "${agent.emoji} ${agent.badge}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else LyraMuted,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = "${selectedAgent.emoji} ${selectedAgent.badge}: ${selectedAgent.shortHint}",
                        style = MaterialTheme.typography.bodySmall,
                        color = LyraCyan
                    )

                    OutlinedTextField(
                        value = promptDraft,
                        onValueChange = { promptDraft = it },
                        label = { Text(selectedAgent.inputHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4
                    )

                    val runBtnColor = if (selectedAgent == YouTubeAgent.LYRA_CODER) Color(0xFF0EA5E9) else CreatorAccent
                    Button(
                        onClick = { onGenerate(selectedAgent, promptDraft) },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = runBtnColor, contentColor = Color.White)
                    ) {
                        if (loading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text("Generating...")
                        } else {
                            Text("Run ${selectedAgent.badge}", fontWeight = FontWeight.Bold)
                        }
                    }

                    val cleanOutput = remember(output) { EmotionParser.stripEmotionTagsPreservingCode(output) }
                    if (cleanOutput.isNotBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = CreatorCardBg,
                            border = BorderStroke(1.dp, runBtnColor.copy(alpha = 0.45f))
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FormattedMessageContent(
                                    text = cleanOutput,
                                    proseStyle = MaterialTheme.typography.bodySmall,
                                    proseColor = LyraText
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = { onSpeakSummary(lastSummary.ifBlank { EmotionParser.stripForSpeech(cleanOutput) }) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(Icons.Filled.VolumeUp, contentDescription = null, tint = LyraCyan, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Speak", style = MaterialTheme.typography.labelSmall, color = LyraCyan)
                                    }
                                    OutlinedButton(
                                        onClick = { copyToClipboard(selectedAgent.badge, cleanOutput) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = LyraText, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Copy", style = MaterialTheme.typography.labelSmall, color = LyraText)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val title = YouTubeAgentRouter.buildDraftTitle(selectedAgent, promptDraft)
                                            onSaveDraft(selectedAgent, title, cleanOutput)
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(Icons.Filled.BookmarkAdd, contentDescription = null, tint = Color(0xFF4ADE80), modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Save", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4ADE80))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (drafts.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = CreatorCardBg
                        ) {
                            Text(
                                text = "Abhi koi draft saved nahi hai. Scripts, code snippets, calendars aur edit plans generate karke yahan offline save rakho!",
                                style = MaterialTheme.typography.bodySmall,
                                color = LyraMuted,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    } else {
                        val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.ENGLISH) }
                        drafts.forEach { draft ->
                            val isExpanded = expandedDraftId == draft.id
                            val agent = YouTubeAgent.fromId(draft.agentId)
                            val badgeAccent = if (agent == YouTubeAgent.LYRA_CODER) LyraCyan else CreatorAccent
                            val preservedContent = remember(draft.content) { EmotionParser.stripEmotionTagsPreservingCode(draft.content) }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedDraftId = if (isExpanded) null else draft.id },
                                shape = RoundedCornerShape(12.dp),
                                color = CreatorCardBg,
                                border = BorderStroke(1.dp, if (isExpanded) badgeAccent.copy(alpha = 0.6f) else LyraSurfaceVariant)
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = badgeAccent.copy(alpha = 0.2f)
                                        ) {
                                            Text(
                                                text = "${agent.emoji} ${draft.agentBadge}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = badgeAccent,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = dateFmt.format(Date(draft.createdAt)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = LyraMuted,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { onDeleteDraft(draft.id) },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Delete draft", tint = Color(0xFFFF5C7A), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    Text(
                                        text = draft.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = LyraText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isExpanded) {
                                        FormattedMessageContent(
                                            text = preservedContent,
                                            proseStyle = MaterialTheme.typography.bodySmall,
                                            proseColor = LyraMuted
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                                        ) {
                                            TextButton(onClick = { onSpeakSummary(EmotionParser.stripForSpeech(preservedContent)) }) {
                                                Text("Speak", color = LyraCyan, style = MaterialTheme.typography.labelSmall)
                                            }
                                            TextButton(onClick = { copyToClipboard(draft.title, preservedContent) }) {
                                                Text("Copy", color = LyraText, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    } else {
                                        Text(
                                            text = EmotionParser.stripAllTags(draft.content),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = LyraMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = LyraCyan) }
        }
    )
}

@Composable
private fun CreatorTabPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier,
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) CreatorAccent.copy(alpha = 0.25f) else CreatorCardBg,
        border = BorderStroke(1.dp, if (selected) CreatorAccent else LyraSurfaceVariant)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else LyraMuted,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
