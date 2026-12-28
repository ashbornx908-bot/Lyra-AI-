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
    ),
    BLUSH(
        tag = "BLUSH",
        emoji = "😳",
        label = "Blush",
        pitch = 1.06f,
        speechRate = 0.94f,
        primaryColor = Color(0xFFFF80AB),
        secondaryColor = Color(0xFFFFAB91),
        accentColor = Color(0xFFF8BBD0),
        speedMultiplier = 0.85f,
        glowAlpha = 0.56f
    ),
    SLEEPY(
        tag = "SLEEPY",
        emoji = "🥱",
        label = "Sleepy",
        pitch = 0.93f,
        speechRate = 0.86f,
        primaryColor = Color(0xFF818CF8),
        secondaryColor = Color(0xFFC4B5FD),
        accentColor = Color(0xFFA5B4FC),
        speedMultiplier = 0.50f,
        glowAlpha = 0.36f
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
            "PLAYFUL", "FUNNY", "CHEEKY", "LIGHTHEARTED", "TEASING" -> PLAYFUL
            "SERIOUS", "CALM", "FOCUSED", "DIRECT" -> SERIOUS
            "SURPRISED", "AMAZED", "WHOA" -> SURPRISED
            "BLUSH", "SHY", "AFFECTIONATE", "LOVE", "SWEET" -> BLUSH
            "SLEEPY", "TIRED", "SOFT", "COZY" -> SLEEPY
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
    private val STRICT_BRACKET_REGEX = Regex("""\[.*?\]\s*""")
    private val CODE_BLOCK_REGEX = Regex("""```[\s\S]*?```""")
    private val EMOTION_TAG_ONLY_REGEX = Regex("""\[(?:HAPPY|THINKING|CARING|PLAYFUL|SERIOUS|SURPRISED|BLUSH|SLEEPY|NEUTRAL|EXCITED|CALM|WARM|CURIOUS|SAD|ANGRY|PROUD|SHY|TIRED|COZY)\]""", RegexOption.IGNORE_CASE)

    /** Strictly removes ALL bracketed tags like [PLAYFUL], [HAPPY], etc. (for single-line labels/captions). */
    fun stripAllTags(raw: String): String =
        raw.replace(STRICT_BRACKET_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    /**
     * Strips emotion/bracketed tags from prose while preserving fenced Markdown code blocks
     * (exact newlines, indentation, array indexing `[0]`, lists `[1, 2]`).
     */
    fun stripEmotionTagsPreservingCode(raw: String): String {
        val withoutLeading = raw.replaceFirst(LEADING_TAG_REGEX, "")
        if (!withoutLeading.contains("```")) {
            return withoutLeading
                .replace(STRICT_BRACKET_REGEX, "")
                .replace(Regex("""[ \t]+"""), " ")
                .replace(Regex("""\n{3,}"""), "\n\n")
                .trim()
        }
        val result = StringBuilder()
        var cursor = 0
        for (match in CODE_BLOCK_REGEX.findAll(withoutLeading)) {
            val prose = withoutLeading.substring(cursor, match.range.first)
                .replace(EMOTION_TAG_ONLY_REGEX, "")
                .replace(Regex("""[ \t]+"""), " ")
            result.append(prose)
            result.append(match.value)
            cursor = match.range.last + 1
        }
        val tail = withoutLeading.substring(cursor)
            .replace(EMOTION_TAG_ONLY_REGEX, "")
            .replace(Regex("""[ \t]+"""), " ")
        result.append(tail)
        return result.toString().replace(Regex("""\n{3,}"""), "\n\n").trim()
    }

    /** Strips fenced code blocks, bracketed emotion tags, markdown, and syntax symbols before TTS. */
    fun stripForSpeech(raw: String): String =
        raw.replace(CODE_BLOCK_REGEX, " ")
            .replace(Regex("""`[^`]*`"""), " ")
            .replace(STRICT_BRACKET_REGEX, " ")
            .replace(Regex("""[*#`_~<>{}|\\]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    fun parse(raw: String): ParsedEmotionReply {
        val trimmed = raw.trim()
        val match = LEADING_TAG_REGEX.find(trimmed)
        val emotion = if (match != null) {
            LyraEmotion.fromTag(match.groupValues[1])
        } else {
            LyraEmotion.NEUTRAL
        }
        val clean = if (trimmed.contains("```")) {
            stripEmotionTagsPreservingCode(trimmed)
        } else {
            stripAllTags(trimmed)
        }
        return ParsedEmotionReply(emotion = emotion, cleanText = clean)
    }
}
