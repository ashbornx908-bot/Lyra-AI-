package com.lyra.assistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private sealed interface MessageSegment {
    data class Prose(val text: String) : MessageSegment
    data class Code(val language: String, val content: String) : MessageSegment
}

private val FENCED_CODE_REGEX = Regex("""```([a-zA-Z0-9_+#.-]*)[ \t]*\r?\n?([\s\S]*?)```""")
private val CodeCardBg = Color(0xFF080A12)
private val CodeHeaderBg = Color(0xFF101726)
private val CodeBorder = Color(0x5538E1F5)
private val CodeTextColor = Color(0xFFE6F1FF)
private val CopiedGreen = Color(0xFF4ADE80)

private fun parseMessageSegments(input: String): List<MessageSegment> {
    if (!input.contains("```")) {
        return listOf(MessageSegment.Prose(input))
    }
    val segments = mutableListOf<MessageSegment>()
    var cursor = 0
    for (match in FENCED_CODE_REGEX.findAll(input)) {
        if (match.range.first > cursor) {
            val prose = input.substring(cursor, match.range.first).trim('\n')
            if (prose.isNotBlank()) segments.add(MessageSegment.Prose(prose))
        }
        val lang = match.groupValues[1].trim().ifEmpty { "code" }
        val code = match.groupValues[2].trim('\r', '\n')
        if (code.isNotEmpty()) {
            segments.add(MessageSegment.Code(lang, code))
        }
        cursor = match.range.last + 1
    }
    if (cursor < input.length) {
        val tail = input.substring(cursor)
        val openIdx = tail.indexOf("```")
        if (openIdx >= 0) {
            val prose = tail.substring(0, openIdx).trim('\n')
            if (prose.isNotBlank()) segments.add(MessageSegment.Prose(prose))
            val unclosed = tail.substring(openIdx + 3)
            val nl = unclosed.indexOf('\n')
            val lang = if (nl >= 0) unclosed.substring(0, nl).trim().ifEmpty { "code" } else "code"
            val code = if (nl >= 0) unclosed.substring(nl + 1).trim('\r', '\n') else unclosed.trim()
            if (code.isNotEmpty()) segments.add(MessageSegment.Code(lang, code))
        } else {
            val prose = tail.trim('\n')
            if (prose.isNotBlank()) segments.add(MessageSegment.Prose(prose))
        }
    }
    return if (segments.isEmpty()) listOf(MessageSegment.Prose(input)) else segments
}

private fun formatInlineProse(text: String): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    while (cursor < text.length) {
        val boldStart = text.indexOf("**", cursor)
        val tickStart = text.indexOf('`', cursor)
        val next = when {
            boldStart < 0 && tickStart < 0 -> -1
            boldStart < 0 -> tickStart
            tickStart < 0 -> boldStart
            else -> minOf(boldStart, tickStart)
        }
        if (next < 0) {
            append(text.substring(cursor))
            break
        }
        append(text.substring(cursor, next))
        if (next == boldStart) {
            val end = text.indexOf("**", next + 2)
            if (end < 0) {
                append(text.substring(next))
                break
            }
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append(text.substring(next + 2, end))
            }
            cursor = end + 2
        } else {
            val end = text.indexOf('`', next + 1)
            if (end < 0) {
                append(text.substring(next))
                break
            }
            withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    color = LyraCyan,
                    background = Color(0xFF131B2B)
                )
            ) {
                append(text.substring(next + 1, end))
            }
            cursor = end + 1
        }
    }
}

/**
 * Lightweight Markdown renderer optimized for low-RAM Android devices:
 * supports **bold**, inline `code`, and fenced code blocks with a one-click Copy button.
 */
@Composable
fun FormattedMessageContent(
    text: String,
    modifier: Modifier = Modifier,
    proseStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    proseColor: Color = LyraText
) {
    val segments = remember(text) { parseMessageSegments(text) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        segments.forEach { segment ->
            when (segment) {
                is MessageSegment.Prose -> {
                    val annotated = remember(segment.text) { formatInlineProse(segment.text) }
                    Text(text = annotated, style = proseStyle, color = proseColor)
                }
                is MessageSegment.Code -> {
                    CodeBlockCard(language = segment.language, code = segment.content)
                }
            }
        }
    }
}

@Composable
private fun CodeBlockCard(language: String, code: String) {
    val context = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = CodeCardBg,
        border = BorderStroke(1.dp, CodeBorder)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CodeHeaderBg)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = language.lowercase(),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = LyraCyan
                )
                Row(
                    modifier = Modifier
                        .clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Lyra Code", code))
                            copied = true
                            Toast.makeText(context, "Code copied!", Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        contentDescription = "Copy code",
                        tint = if (copied) CopiedGreen else LyraText,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (copied) "Copied" else "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (copied) CopiedGreen else LyraText
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = code,
                    color = CodeTextColor,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}
