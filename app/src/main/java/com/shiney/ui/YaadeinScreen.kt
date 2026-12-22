package com.shiney.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun YaadeinScreen(
    refreshKey: Int,
    vm: ShineyViewModel,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val memories by vm.memories.collectAsState()
    var draft by rememberSaveable { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(refreshKey) {
        vm.refreshMemories()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF070B18), Color(0xFF0C1222))))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Yaadein",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = ShineyText
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${memories.size} saved",
                color = ShineyMuted,
                style = MaterialTheme.typography.labelSmall
            )
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onDone) { Text("Done", color = ShineyCyan) }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Yaadein AI brain ke system prompt mein inject hoti hain. Naya fact daalo ya purana edit karo.",
            color = ShineyMuted,
            style = MaterialTheme.typography.bodyMedium
        )

        Spacer(Modifier.height(16.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = ShineySurface.copy(alpha = 0.86f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
        ) {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Naya yaad — jaise: Mera naam Rahul hai") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        scope.launch {
                            if (draft.isNotBlank()) {
                                vm.addMemory(draft)
                                draft = ""
                                Toast.makeText(context, "Yaad save ho gayi", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ShineyPurple)
                ) {
                    Text("Add yaad", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Text("Saved facts", color = ShineyText, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))

        if (memories.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = ShineySurface.copy(alpha = 0.72f)
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("Abhi koi yaad nahi hai", color = ShineyText, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Voice se \"yaad karo ...\" bolo ya upar daalo. Yaadein personalization ke liye use hoti hain.",
                        color = ShineyMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            memories.forEach { memory ->
                val isEditing = editingId == memory.id
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = ShineySurface.copy(alpha = 0.82f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                ) {
                    if (isEditing) {
                        Column(Modifier.padding(12.dp)) {
                            OutlinedTextField(
                                value = editText,
                                onValueChange = { editText = it },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { editingId = null }) {
                                    Text("Cancel", color = ShineyMuted)
                                }
                                Spacer(Modifier.width(8.dp))
                                Button(
                                    onClick = {
                                        scope.launch {
                                            vm.updateMemory(memory.id, editText)
                                            editingId = null
                                            Toast.makeText(context, "Yaad update ho gayi", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                ) {
                                    Text("Save", color = Color.White)
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(memory.text, color = ShineyText)
                                Text(
                                    text = "Saved",
                                    color = ShineyMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            IconButton(
                                onClick = {
                                    editingId = memory.id
                                    editText = memory.text
                                }
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit", tint = ShineyCyan)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    vm.deleteMemory(memory.id)
                                    Toast.makeText(context, "Yaad hata di gai", Toast.LENGTH_SHORT).show()
                                }
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = ShineyRed)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}