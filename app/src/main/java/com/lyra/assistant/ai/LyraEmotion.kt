package com.lyra.assistant.ai

import androidx.compose.ui.graphics.Color

enum class LyraEmotion(
    val tag: String,
    val emoji: String,
    val label: String,
    val pitch: Float,
    val speechRate: Float,
    val primaryColor: Color,
    val secondaryColor: Color,
    val accentColor: Color,
    val speedMultiplier: Float,
    val glowAlpha: Float
) {
    NEUTRAL(
        tag = "NEUTRAL",
        emoji = "✨",
        label = "Calm",
        pitch = 1.0f,
        speechRate = 1.0f,
        primaryColor = Color(0xFF38E1F5),
        secondaryColor = Color(0xFF9B5CFF),
        accentColor = Color(0xFFFF4FD8),
        speedMultiplier = 1.0f,
        glowAlpha = 0.50f
    ),
    HAPPY(
        tag = "HAPPY",
        emoji = "😊",
        label = "Happy",
        pitch = 1.08f,
        speechRate = 1.05f,
        primaryColor = Color(0xFF00E5FF),
        secondaryColor = Color(0xFFFFD54F),
        accentColor = Color(0xFFFFE082),
        speedMultiplier = 1.25f,
        glowAlpha = 0.65f
    ),
    THINKING(
        tag = "THINKING",
        emoji = "🤔",
        label = "Thinking",
        pitch = 0.95f,
        speechRate = 0.96f,
        primaryColor = Color(0xFF3B82F6),
        secondaryColor = Color(0xFF7C4DFF),
        accentColor = Color(0xFF6366F1),
        speedMultiplier = 0.72f,
        glowAlpha = 0.52f
    ),
    CARING(
        tag = "CARING",
        emoji = "💛",
        label = "Caring",
        pitch = 0.98f,
        speechRate = 0.92f,
        primaryColor = Color(0xFFF48FB1),
        secondaryColor = Color(0xFFCE93D8),
        accentColor = Color(0xFFFFC1E3),
        speedMultiplier = 0.68f,
        glowAlpha = 0.48f
    ),
    PLAYFUL(
        tag = "PLAYFUL",
        emoji = "😄",
        label = "Playful",
        pitch = 1.08f,
        speechRate = 1.05f,
        primaryColor = Color(0xFF00E5FF),
        secondaryColor = Color(0xFFFF4FD8),
        accentColor = Color(0xFF9B5CFF),
        speedMultiplier = 1.6f,
        glowAlpha = 0.68f
    ),
    SERIOUS(
        tag = "SERIOUS",
        emoji = "🎯",
        label = "Focused",
        pitch = 0.95f,
        speechRate = 0.96f,
        primaryColor = Color(0xFF93C5FD),
        secondaryColor = Color(0xFFE2E8F0),
        accentColor = Color(0xFF60A5FA),
        speedMultiplier = 0.8f,
        glowAlpha = 0.40f
    ),
    SURPRISED(
        tag = "SURPRISED",
        emoji = "😮",
        label = "Surprised",
        pitch = 1.0f,
        speechRate = 1.0f,
        primaryColor = Color(0xFF00E5FF),
        secondaryColor = Color(0xFFFF4FD8),
        accentColor = Color(0xFFFF80AB),
        speedMultiplier = 1.75f,
        glowAlpha = 0.72f
    );

    fun hexColors(): IntArray = intArrayOf(
        primaryColor.toArgbInt(),
        secondaryColor.toArgbInt(),
        accentColor.toArgbInt(),
        primaryColor.toArgbInt()
    )

    private fun Color.toArgbInt(): Int {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val r = (red * 255f).toInt().coerceIn(0, 255)
        val g = (green * 255f).toInt().coerceIn(0, 255)
        val b = (blue * 255f).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    companion object {
        fun fromTag(rawTag: String): LyraEmotion = when (rawTag.trim().uppercase()) {
            "HAPPY", "EXCITED", "JOY", "CHEERFUL" -> HAPPY
            "THINKING", "CURIOUS", "ANALYTICAL" -> THINKING
            "CARING", "WARM", "SUPPORTIVE", "EMPATHETIC" -> CARING
            "PLAYFUL", "FUNNY", "CHEEKY", "LIGHTHEARTED" -> PLAYFUL
            "SERIOUS", "CALM", "FOCUSED", "DIRECT" -> SERIOUS
            "SURPRISED", "AMAZED", "WHOA" -> SURPRISED
            else -> NEUTRAL
        }
    }
}

data class ParsedEmotionReply(
    val emotion: LyraEmotion,
    val cleanText: String
)

object EmotionParser {
    private val LEADING_TAG_REGEX = Regex("""^\s*\*{0,2}\[([A-Za-z_]+)\]\*{0,2}\s*""")
    private val ANY_TAG_REGEX = Regex("""\[(?:HAPPY|THINKING|CARING|PLAYFUL|SERIOUS|SURPRISED|NEUTRAL|EXCITED|CALM|WARM|CURIOUS)\]""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): ParsedEmotionReply {
        val trimmed = raw.trim()
        val match = LEADING_TAG_REGEX.find(trimmed)
        val emotion = if (match != null) {
            LyraEmotion.fromTag(match.groupValues[1])
        } else {
            LyraEmotion.NEUTRAL
        }
        val withoutLeading = if (match != null) trimmed.substring(match.range.last + 1) else trimmed
        val clean = withoutLeading
            .replace(ANY_TAG_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return ParsedEmotionReply(emotion = emotion, cleanText = clean.ifBlank { withoutLeading.trim() })
    }
}
