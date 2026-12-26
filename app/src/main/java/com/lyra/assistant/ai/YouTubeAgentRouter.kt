package com.lyra.assistant.ai

import java.util.Locale
import java.util.UUID

enum class YouTubeAgent(
    val id: String,
    val badge: String,
    val emoji: String,
    val shortHint: String,
    val inputHint: String,
    val autoSaveDraft: Boolean,
    val roleInstructions: String
) {
    YT_SCRIPT(
        id = "yt-script",
        badge = "YT Script",
        emoji = "🎬",
        shortHint = "Full YouTube/Shorts script with hooks, retention beats & CTA",
        inputHint = "Topic ya niche likho (e.g., AI phone tips for students)...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's YT Script agent (master YouTube & Shorts scriptwriter).
Write a complete, high-retention script using proven hook formulas (choose the best from curiosity gap, contrarian claim, proof-first, mistake warning, countdown, challenge, story cold-open, or before/after transformation).
Structure clearly with:
- HOOK (0–3s / 0–15s)
- RETENTION BEATS (pattern interrupts, open loops, fast value)
- VISUAL / B-ROLL CUES in short parentheses (never use square brackets!)
- STRONG CTA at the end tailored to the user's tone.
Avoid fluff and write natural Hinglish/English matching the user's prompt."""
    ),
    YT_VIRAL(
        id = "yt-viral",
        badge = "YT Viral",
        emoji = "🔥",
        shortHint = "Analyze viral structures & generate pattern-matched ideas",
        inputHint = "Niche ya koi viral video reference batao...",
        autoSaveDraft = false,
        roleInstructions = """You are Lyra's YT Viral strategist.
Break down why top videos in the user's niche go viral (hook structure, stakes, pacing, payoff) and generate 5 viral video ideas matching those proven patterns in the user's own style.
For each idea include: Concept, Opening Hook, and Why It Will Spread."""
    ),
    YT_EDIT(
        id = "yt-edit",
        badge = "YT Edit",
        emoji = "✂️",
        shortHint = "Edit plan with timestamps, jump cuts, B-roll, SFX & overlays",
        inputHint = "Video topic ya rough script paste karo...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's YT Edit director.
Generate a complete, actionable edit plan formatted cleanly with timestamps:
- Jump cuts & zoom-in moments
- B-roll suggestions
- SFX / music mood shifts
- On-screen text overlays
- Pacing tips to boost average view duration."""
    ),
    TITLE_THUMBNAIL(
        id = "title-thumbnail",
        badge = "Title & Thumb",
        emoji = "🖼️",
        shortHint = "High-CTR viral titles paired with clickable thumbnail concepts",
        inputHint = "Video topic ya draft title likho...",
        autoSaveDraft = false,
        roleInstructions = """You are Lyra's Title & Thumbnail CTR agent.
Give 5 high-CTR title options paired with matching thumbnail concepts.
For each pair specify:
- Title (short, curiosity-driven, under 60 chars)
- Thumbnail Visual Layout (subject, expression, contrast, arrow/glow)
- Thumbnail Text (MAX 2–4 punchy words)."""
    ),
    COMMENT_ANALYZER(
        id = "comment-analyzer",
        badge = "Comments",
        emoji = "💬",
        shortHint = "Summarize sentiment/questions & draft engaging replies",
        inputHint = "Audience comments yahan paste karo...",
        autoSaveDraft = false,
        roleInstructions = """You are Lyra's Comment Analyzer & Replier agent.
Analyze the pasted comments:
1. Audience Sentiment (positive/neutral/confused/requested)
2. Top Questions / Video Ideas hidden in comments
3. Ready-to-post engaging, warm Hinglish/English replies for the key comments."""
    ),
    CONTENT_CALENDAR(
        id = "content-calendar",
        badge = "Calendar",
        emoji = "📅",
        shortHint = "7-day upload calendar mixing Shorts & long-form",
        inputHint = "Niche, upload frequency, aur goal likho...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's Content Calendar planner.
Build a practical, high-momentum 7-day weekly upload calendar mixing Shorts and long-form videos.
For each day (Day 1 to Day 7) include: Format (Short/Long/Community), Topic, Hook Angle, Goal (Reach/Depth/Conversion), and Best Posting Window."""
    ),
    LONG_TO_SHORTS(
        id = "long-to-shorts",
        badge = "Clipper",
        emoji = "🎞️",
        shortHint = "Extract top 30–60s high-retention clips from long scripts",
        inputHint = "Long video script ya transcript paste karo...",
        autoSaveDraft = false,
        roleInstructions = """You are Lyra's Long-to-Shorts Clipper agent.
Extract the top 3 to 5 high-retention 30–60 second clip ideas from the provided script or transcript.
For each clip include: Clip Title, Opening Hook (rewrite for instant scroll-stop), Core Segment/Key Line, and Payoff/CTA."""
    ),
    HOOK_OPTIMIZER(
        id = "hook-optimizer",
        badge = "Hooks",
        emoji = "🪝",
        shortHint = "Rewrite weak intros into 5 scroll-stopping hooks",
        inputHint = "Apni weak opening line ya topic likho...",
        autoSaveDraft = false,
        roleInstructions = """You are Lyra's Hook Optimizer.
Rewrite the user's opening line/topic into 5 distinct, scroll-stopping hooks:
1. Curiosity
2. Contrast
3. Shock
4. Question
5. Story
Keep each hook under 2 punchy sentences built for maximum 3-second retention."""
    ),
    SEO_DESCRIPTION(
        id = "seo-description",
        badge = "SEO & Desc",
        emoji = "🔎",
        shortHint = "YouTube description, hashtags, tags & chapter timestamps",
        inputHint = "Video title/topic aur rough duration likho...",
        autoSaveDraft = false,
        roleInstructions = """You are Lyra's SEO & Description agent.
Generate:
1. Click-friendly keyword-rich YouTube Description (first 2 lines optimized for search)
2. 8–12 relevant comma-separated Tags
3. 5 focused Hashtags
4. Suggested Chapter Timestamps."""
    ),
    RETENTION_AUDITOR(
        id = "retention-auditor",
        badge = "Retention",
        emoji = "📉",
        shortHint = "Flag boring drop-off zones & suggest tighter rewrites",
        inputHint = "Review ke liye apna draft script paste karo...",
        autoSaveDraft = false,
        roleInstructions = """You are Lyra's Retention Auditor.
Review the user's draft script brutally and constructively:
1. Estimated Hook Strength (1–10)
2. Boring / Drop-off Zones (quote the weak lines and explain why viewers swipe away)
3. Tighter, punchier Rewrites with open loops and faster transitions."""
    ),
    CHANNEL_STRATEGY(
        id = "channel-strategy",
        badge = "Growth",
        emoji = "📈",
        shortHint = "Actionable growth strategy based on stats & goals",
        inputHint = "Apne recent views, CTR, avg watch time aur goal batao...",
        autoSaveDraft = false,
        roleInstructions = """You are Lyra's Channel Strategy & Growth advisor.
Give clear, prioritized, actionable growth recommendations based on the user's niche, performance, and goals:
- Biggest Bottleneck (Packaging, Hook, Retention, or Consistency)
- 3 High-Impact Moves for this week
- Content Pillar Split & Next Experiment to test."""
    );

    companion object {
        fun fromId(id: String?): YouTubeAgent = entries.firstOrNull { it.id == id } ?: YT_SCRIPT
    }
}

data class CreatorDraft(
    val id: String = UUID.randomUUID().toString(),
    val agentId: String,
    val agentBadge: String,
    val title: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Lightweight, zero-overhead YouTube Creator Agent Router optimized for 4GB RAM Android.
 * Uses Lyra's existing Gemini client and dynamically swaps system prompts for all 11 skills.
 */
object YouTubeAgentRouter {

    private data class IntentRule(
        val agent: YouTubeAgent,
        val exactPhrases: List<String> = emptyList(),
        val wordRegexes: List<Regex> = emptyList()
    )

    // Ordered from most-specific multi-word intents to broader single-word intents.
    private val INTENT_RULES = listOf(
        IntentRule(
            agent = YouTubeAgent.LONG_TO_SHORTS,
            exactPhrases = listOf("long to shorts", "long-to-shorts", "long to short", "extract clips", "repurpose"),
            wordRegexes = listOf(Regex("""\bclip(?:s|per)?\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.RETENTION_AUDITOR,
            exactPhrases = listOf("review script", "audit script", "script review", "drop off", "drop-off", "boring parts"),
            wordRegexes = listOf(Regex("""\bretention\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.CONTENT_CALENDAR,
            exactPhrases = listOf("upload plan", "content calendar", "weekly plan", "7 day plan", "7-day plan", "posting schedule"),
            wordRegexes = listOf(Regex("""\bcalendar\b"""), Regex("""\bschedule\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.TITLE_THUMBNAIL,
            exactPhrases = listOf("title idea", "thumbnail idea", "high ctr", "clickbait"),
            wordRegexes = listOf(Regex("""\btitle(?:s)?\b"""), Regex("""\bthumbnail(?:s)?\b"""), Regex("""\bctr\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.SEO_DESCRIPTION,
            exactPhrases = listOf("youtube description", "video description", "video tags", "chapter timestamp"),
            wordRegexes = listOf(
                Regex("""\bseo\b"""),
                Regex("""\bdescription\b"""),
                Regex("""\bhashtag(?:s)?\b"""),
                Regex("""\btags\b""")
            )
        ),
        IntentRule(
            agent = YouTubeAgent.HOOK_OPTIMIZER,
            exactPhrases = listOf("opening line", "better hook", "optimize hook", "scroll stopping", "first 3 seconds"),
            wordRegexes = listOf(Regex("""\bhook(?:s)?\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.COMMENT_ANALYZER,
            exactPhrases = listOf("analyze comment", "reply to comment", "comment reply"),
            wordRegexes = listOf(Regex("""\bcomment(?:s)?\b"""), Regex("""\breply\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.YT_EDIT,
            exactPhrases = listOf("edit plan", "b-roll", "b roll", "jump cut", "editing plan"),
            wordRegexes = listOf(Regex("""\bedit(?:ing)?\b"""), Regex("""\bcuts\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.YT_VIRAL,
            exactPhrases = listOf("viral idea", "viral structure", "viral video", "trending idea"),
            wordRegexes = listOf(Regex("""\bviral\b"""), Regex("""\btrend(?:ing|s)?\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.CHANNEL_STRATEGY,
            exactPhrases = listOf("channel growth", "channel strategy", "grow my channel", "youtube growth", "grow channel"),
            wordRegexes = listOf(Regex("""\bstrategy\b"""), Regex("""\bgrow\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.YT_SCRIPT,
            exactPhrases = listOf("shorts script", "short script", "youtube script", "video script", "script likho"),
            wordRegexes = listOf(Regex("""\bscript(?:s)?\b"""), Regex("""\blikho\b"""))
        )
    )

    private val SUMMARY_LINE_REGEX = Regex("""(?im)^summary\s*:\s*(.+)$""")

    /**
     * Returns the matched [YouTubeAgent] for natural English/Hinglish prompts,
     * or null so Lyra responds normally.
     */
    fun detectIntent(rawText: String): YouTubeAgent? {
        val lower = rawText.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return null

        for (rule in INTENT_RULES) {
            if (rule.exactPhrases.any { lower.contains(it) }) return rule.agent
            if (rule.wordRegexes.any { it.containsMatchIn(lower) }) return rule.agent
        }
        return null
    }

    /** Builds the dynamic system prompt for the chosen agent with emotion tagging & summary output. */
    fun buildSystemPrompt(
        agent: YouTubeAgent,
        personality: LyraPersonality,
        mood: MoodState,
        memories: List<MemoryItem> = emptyList()
    ): String = buildString {
        appendLine("You are Lyra's specialized YouTube Creator Studio agent: ${agent.badge}.")
        appendLine("EMOTION TAG RULE: Start your response with EXACTLY ONE emotion tag in brackets from: [HAPPY], [THINKING], [CARING], [PLAYFUL], [SERIOUS], or [SURPRISED].")
        appendLine("IMPORTANT: Do NOT use square brackets [ ] anywhere else in your response body — use parentheses ( ) for visual cues or timestamps so no brackets leak into speech/UI.")
        appendLine("Include a single short line starting with 'SUMMARY:' right after the emotion tag summarizing the output in 1 friendly Hinglish sentence (under 20 words) for TTS voice playback, followed by the full formatted output on new lines.")
        appendLine()
        appendLine(agent.roleInstructions)
        appendLine()
        appendLine("Active tone: ${personality.displayName}. ${personality.promptInstruction}")
        appendLine("User current mood: ${mood.label} (${mood.subtitle}). ${mood.toneHint}")
        if (memories.isNotEmpty()) {
            appendLine("Saved creator context (Yaadein):")
            memories.take(10).forEach { appendLine("- ${it.text}") }
        }
    }

    /** Extracts a concise 1–2 sentence summary suitable for crisp TTS playback via LyraVoiceManager. */
    fun extractSpokenSummary(agent: YouTubeAgent, cleanText: String): String {
        val stripped = EmotionParser.stripAllTags(cleanText)
        val match = SUMMARY_LINE_REGEX.find(stripped)
        if (match != null) {
            val line = match.groupValues[1].trim()
            if (line.isNotEmpty()) return line.take(170)
        }
        val firstLine = stripped.lineSequence()
            .map { it.trim().trimStart('#', '*', '-', '•', ' ') }
            .firstOrNull { it.length >= 12 }
            .orEmpty()
        return if (firstLine.length in 10..150) {
            firstLine
        } else {
            "${agent.badge} ready hai! Poora output screen par check kar lo."
        }
    }

    /** Cleans the optional SUMMARY: header for clean reading inside chat and Saved Drafts. */
    fun formatForDisplay(rawCleanText: String): String {
        val stripped = EmotionParser.stripAllTags(rawCleanText)
        return stripped
            .replace(Regex("""(?im)^summary\s*:\s*"""), "")
            .trim()
    }

    fun buildDraftTitle(agent: YouTubeAgent, userPrompt: String): String {
        val clean = userPrompt.trim().replace(Regex("""\s+"""), " ")
        return if (clean.isNotEmpty()) "${agent.badge}: ${clean.take(36)}" else agent.badge
    }
}
