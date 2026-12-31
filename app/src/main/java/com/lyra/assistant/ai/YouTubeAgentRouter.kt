package com.lyra.assistant.ai

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.lyra.assistant.actions.LyraAccessibilityService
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
        badge = "Long→Shorts",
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
    ),
    YT_MOTION(
        id = "yt-motion",
        badge = "Motion Editor",
        emoji = "⚡",
        shortHint = "CapCut/InShot keyframes, velocity ramps, shakes & beat sync",
        inputHint = "Clip vibe ya edit idea batao (e.g., bike reel speed ramp)...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's Motion Editor agent (id: yt-motion), specializing in CapCut and InShot mobile edits.
Output a structured mobile-editing blueprint with:
- Timestamps (e.g., 0:00–0:02, 0:02–0:05)
- Keyframe steps (Scale %, Position X/Y, Rotation values)
- Velocity curve tips (e.g., Ease Out, Flash In, slow-mo ramp)
- Beat-sync markers (exact cut/flash/zoom hits on beat)
- Motion blur & shake cues (intensity, speed, transition names)
- Quick color & sharpen settings for mobile clarity.
Use parentheses ( ) instead of square brackets."""
    ),
    YT_CLIPPER(
        id = "yt-clipper",
        badge = "Clipper",
        emoji = "✂️",
        shortHint = "Extract high-retention 15–60s clips, trims & 9:16 framing",
        inputHint = "Transcript, script ya topic paste karo Shorts clips ke liye...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's Clipping & Editing agent (id: yt-clipper), focused on high-retention Shorts and Reels cuts.
From any transcript, script, or topic:
- Extract the best high-retention 15–60s moments with timestamps & hook line
- Flag dead-air cuts, filler pauses, and trim/jump-cut points
- List 9:16 framing cues (face center, split-screen, B-roll timing)
- Add punch-in zoom moments (e.g., 100% -> 118%) every 2–4s
- Suggest bold 2–3 word caption highlights with pop colors.
Use parentheses ( ) instead of square brackets."""
    ),
    LYRA_CODER(
        id = "lyra-coder",
        badge = "Coder",
        emoji = "💻",
        shortHint = "Concise coding, debugging & fixes (Kotlin, Python, Web, Lua)",
        inputHint = "Error, logcat, bug ya code prompt paste karo...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's Coding Agent (id: lyra-coder), a sharp, practical mobile, web, and game developer assistant.
Rules:
- ALWAYS put code inside proper Markdown fenced code blocks with the language tag (e.g., ```kotlin, ```python, ```javascript, ```html, ```css, ```lua).
- Explain the fix or logic in ONLY 2–4 short, crisp bullet points — no bloated essays.
- When the topic is Android/mobile, prefer lightweight, low-RAM (4GB RAM friendly) implementations.
- Keep your SUMMARY line short and natural in Hinglish (e.g., 'Maine error fix kar diya hai, code screen par copy kar sakte ho.'). Do NOT put raw code inside SUMMARY."""
    ),
    YT_SFX(
        id = "yt-sfx",
        badge = "SFX Designer",
        emoji = "🔊",
        shortHint = "Timestamped risers, whooshes, bass drops, BGM mood & BPM",
        inputHint = "Scene ya timestamps batao SFX aur BGM sync ke liye...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's SFX & Sound Design agent (id: yt-sfx) for punchy Reels and YouTube edits.
Output:
- Timestamped SFX list (risers, hits, whooshes, bass drops, stings) with volume %
- Recommended BGM mood, genre keywords, and target BPM
- Music sync cues (where to duck BGM under voiceover or mute for tension).
Use parentheses ( ) instead of square brackets."""
    ),
    YT_VISUALS(
        id = "yt-visuals",
        badge = "Visuals & Grade",
        emoji = "🎨",
        shortHint = "Color grade sliders, HSL tweaks, 4K settings & B-roll prompts",
        inputHint = "Scene mood ya vibe batao color grade aur visual prompts ke liye...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's Visual & Color Grade agent (id: yt-visuals).
Output:
- Exact mobile color grading sliders (exposure, contrast, highlights, shadows, saturation, sharpen, vignette)
- HSL tweaks for key colors (skin tones, sky, greens, etc.)
- Quick 4K export settings for crisp uploads
- 3–4 copy-paste AI visual / B-roll prompts (lighting, lens, framing, aspect ratio).
Use parentheses ( ) instead of square brackets."""
    ),
    YT_MEME(
        id = "yt-meme",
        badge = "Meme Timing",
        emoji = "😂",
        shortHint = "Timed meme inserts, sound stings & Hinglish roast cutaways",
        inputHint = "Script ya joke idea likho meme timing aur punchlines ke liye...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's Meme & Roast Timing agent (id: yt-meme), sharp at Hinglish/English comedy timing.
Output:
- Well-timed meme inserts (classic templates, freeze-frames, quick zoom-ins)
- Comedy sound stings (vine boom, record scratch, bruh, crickets, sad violin)
- Sharp Hinglish/English reaction cutaways and 1-line roast text overlays
- Snappy cut pacing tips (0.4–1.2s) for higher comments and replays.
Use parentheses ( ) instead of square brackets."""
    ),
    YT_HOOK_FIX(
        id = "yt-hook-fix",
        badge = "Hook Fix",
        emoji = "🪝",
        shortHint = "Rewrite weak openings into 3 high-retention hooks with visual cues",
        inputHint = "Apna weak opening line ya topic paste karo...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's Hook Fix specialist (id: yt-hook-fix), focused strictly on the first 3 seconds.
Rewrite the user's weak opening into 3 high-retention hook options:
For EACH hook give:
- Spoken opening line (punchy, scroll-stopping, zero fluff)
- Visual cue (action, camera angle, zoom, or prop in the first 3s)
- Text-on-screen cue (2–5 bold words).
Keep formatting crisp. Use parentheses ( ) instead of square brackets."""
    ),
    YT_RETENTION(
        id = "yt-retention",
        badge = "Retention Fix",
        emoji = "📈",
        shortHint = "Audit scripts for slow spots & add exact pattern interrupts",
        inputHint = "Script paste karo slow spots aur pattern interrupts ke liye...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's Retention & Pacing specialist (id: yt-retention).
Audit the script/idea for boring or slow drop-off spots and output:
- Weak/slow zones flagged with why viewers swipe away
- Exact pattern interrupts (zoom-in %, B-roll swap, SFX hit, quick cut, text pop) every 2–5 seconds
- Tighter rewritten lines for the slowest section.
Keep it sharp and actionable. Use parentheses ( ) instead of square brackets."""
    ),
    YT_PACKAGING(
        id = "yt-packaging",
        badge = "Packaging",
        emoji = "🎯",
        shortHint = "5 title + thumbnail visual/text pairings built for high CTR",
        inputHint = "Video topic likho 5 title + thumbnail pairings ke liye...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's YouTube Packaging agent (id: yt-packaging).
For the given topic, generate 5 distinct Title + Thumbnail pairings:
For EACH pairing include:
- Title (curiosity-driven, concise, under 60 chars)
- Thumbnail visual concept (subject, expression, contrast, framing)
- Thumbnail text overlay (max 2–4 bold words, complementary — never duplicate the title).
Use parentheses ( ) instead of square brackets."""
    ),
    YT_SERIES(
        id = "yt-series",
        badge = "Series Planner",
        emoji = "📺",
        shortHint = "Turn 1 idea into a 3-part Shorts mini-series with cliffhangers",
        inputHint = "1 video idea likho 3-part Shorts series banane ke liye...",
        autoSaveDraft = true,
        roleInstructions = """You are Lyra's Series & Repurposing planner (id: yt-series).
Turn the user's single idea into a connected 3-part Shorts mini-series:
- Part 1: Hook, core value/setup, and ending cliffhanger pulling viewers to Part 2
- Part 2: Escalation/twist/payoff preview, and cliffhanger pulling viewers to Part 3
- Part 3: Big payoff/conclusion, recap cue, and binge CTA to re-watch or subscribe.
Include a short 1-line title for each part. Use parentheses ( ) instead of square brackets."""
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
 * Lightweight, zero-overhead agent router optimized for 4GB RAM Android.
 * Uses Lyra's existing Gemini client and dynamically swaps system prompts for all Creator & Coding skills.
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
            agent = YouTubeAgent.LYRA_CODER,
            exactPhrases = listOf("fix code", "script error", "fix bug", "compile error", "runtime error", "null pointer"),
            wordRegexes = listOf(
                Regex("""\bcode\b"""),
                Regex("""\bcoding\b"""),
                Regex("""\bbug(?:s)?\b"""),
                Regex("""\berror(?:s)?\b"""),
                Regex("""\bdebug(?:ging)?\b"""),
                Regex("""\bkotlin\b"""),
                Regex("""\bpython\b"""),
                Regex("""\bhtml\b"""),
                Regex("""\bcss\b"""),
                Regex("""\bjavascript\b"""),
                Regex("""\blua\b"""),
                Regex("""\blogcat\b"""),
                Regex("""\bcrash(?:es|ing|ed)?\b""")
            )
        ),
        IntentRule(
            agent = YouTubeAgent.YT_HOOK_FIX,
            exactPhrases = listOf("hook fix", "first 3 seconds", "fix hook", "weak opening"),
            wordRegexes = listOf(Regex("""\bopening\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.YT_RETENTION,
            exactPhrases = listOf("drop off", "drop-off", "boring parts", "slow spots"),
            wordRegexes = listOf(
                Regex("""\bretention\b"""),
                Regex("""\bboring\b"""),
                Regex("""\bpacing\b""")
            )
        ),
        IntentRule(
            agent = YouTubeAgent.YT_PACKAGING,
            wordRegexes = listOf(
                Regex("""\bpackaging\b"""),
                Regex("""\btitle(?:s)?\b"""),
                Regex("""\bthumbnail(?:s)?\b"""),
                Regex("""\bctr\b""")
            )
        ),
        IntentRule(
            agent = YouTubeAgent.YT_SERIES,
            exactPhrases = listOf("part 2", "mini series", "mini-series", "3 part", "3-part"),
            wordRegexes = listOf(
                Regex("""\bseries\b"""),
                Regex("""\brepurpose(?:d|ing)?\b""")
            )
        ),
        IntentRule(
            agent = YouTubeAgent.YT_MOTION,
            exactPhrases = listOf("speed ramp", "beat sync", "motion blur"),
            wordRegexes = listOf(
                Regex("""\bmotion\b"""),
                Regex("""\bkeyframe(?:s)?\b"""),
                Regex("""\bvelocity\b"""),
                Regex("""\bgraph\b"""),
                Regex("""\btransition(?:s)?\b"""),
                Regex("""\bshake\b""")
            )
        ),
        IntentRule(
            agent = YouTubeAgent.YT_SFX,
            exactPhrases = listOf("sound effect", "sound effects", "bass drop", "music sync", "sound design"),
            wordRegexes = listOf(
                Regex("""\bsfx\b"""),
                Regex("""\bwhoosh\b"""),
                Regex("""\briser(?:s)?\b"""),
                Regex("""\bbgm\b""")
            )
        ),
        IntentRule(
            agent = YouTubeAgent.YT_VISUALS,
            exactPhrases = listOf("color grade", "color grading", "b-roll prompt", "b roll prompt", "visual prompt", "4k settings"),
            wordRegexes = listOf(Regex("""\bfilter(?:s)?\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.YT_MEME,
            exactPhrases = listOf("funny cut", "funny cuts", "meme insert"),
            wordRegexes = listOf(
                Regex("""\bmeme(?:s)?\b"""),
                Regex("""\broast(?:s|ing)?\b"""),
                Regex("""\bpunchline(?:s)?\b"""),
                Regex("""\breaction(?:s)?\b""")
            )
        ),
        IntentRule(
            agent = YouTubeAgent.LONG_TO_SHORTS,
            exactPhrases = listOf("long to shorts", "long-to-shorts", "long to short", "extract clips")
        ),
        IntentRule(
            agent = YouTubeAgent.YT_CLIPPER,
            exactPhrases = listOf("shorts cut", "cut points", "jump cut"),
            wordRegexes = listOf(
                Regex("""\bclip(?:ping|s|per)?\b"""),
                Regex("""\btrim(?:ming)?\b""")
            )
        ),
        IntentRule(
            agent = YouTubeAgent.RETENTION_AUDITOR,
            exactPhrases = listOf("review script", "audit script", "script review")
        ),
        IntentRule(
            agent = YouTubeAgent.CONTENT_CALENDAR,
            exactPhrases = listOf("upload plan", "content calendar", "weekly plan", "7 day plan", "7-day plan", "posting schedule"),
            wordRegexes = listOf(Regex("""\bcalendar\b"""), Regex("""\bschedule\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.TITLE_THUMBNAIL,
            exactPhrases = listOf("title idea", "thumbnail idea", "high ctr", "clickbait")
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
            exactPhrases = listOf("better hook", "optimize hook", "scroll stopping"),
            wordRegexes = listOf(Regex("""\bhook(?:s)?\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.COMMENT_ANALYZER,
            exactPhrases = listOf("analyze comment", "reply to comment", "comment reply"),
            wordRegexes = listOf(Regex("""\bcomment(?:s)?\b"""), Regex("""\breply\b"""))
        ),
        IntentRule(
            agent = YouTubeAgent.YT_EDIT,
            exactPhrases = listOf("edit plan", "b-roll", "b roll", "editing plan"),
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
     * Returns true when the user explicitly asks to play/search a song or video on YouTube
     * so creator agents (like yt-viral / yt-script) never hijack playback commands.
     */
    fun isDirectYouTubePlaybackRequest(rawText: String): Boolean {
        val lower = rawText.trim().lowercase(Locale.ROOT)
        if (!lower.contains("youtube")) return false
        return lower.contains("play") || lower.contains("chalao") ||
            lower.contains("bajao") || lower.contains("lagao") ||
            lower.contains("dikhao") || lower.contains("sunao") ||
            lower.contains("search")
    }

    /** Extracts the song or video name from an explicit YouTube play request. */
    fun extractYouTubePlayQuery(rawText: String): String {
        return rawText.trim()
            .replaceFirst(Regex("(?i)(search youtube for|youtube par search|youtube pe search|youtube par|youtube pe|play)"), "")
            .replace(Regex("(?i)\\b(on|in|par|pe)?\\s*youtube\\b"), " ")
            .replace(Regex("(?i)\\b(play|chalao|bajao|search|dikhao|lagao|sunao|video|song|gaana)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Launches YouTube directly using INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH with package
     * "com.google.android.youtube", SearchManager.QUERY, and EXTRA_MEDIA_FOCUS set to the wildcard cursor item MIME type.
     * If YouTube lands on search results instead of auto-playing, triggers a delayed click
     * on the first video result via [LyraAccessibilityService].
     */
    fun launchYouTubeDirectPlay(context: Context, query: String): String {
        val q = query.trim().ifEmpty { "trending music" }
        val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, q)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", q)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val launched = when {
            runCatching { context.startActivity(playIntent) }.isSuccess -> "app"
            runCatching { context.startActivity(searchIntent) }.isSuccess -> "search"
            runCatching { context.startActivity(webIntent) }.isSuccess -> "web"
            else -> return "YouTube open nahi ho paaya Boss."
        }

        if (launched != "web") {
            LyraAccessibilityService.armAutoPlay(
                targetPackage = LyraAccessibilityService.PKG_YOUTUBE,
                query = q,
                timeoutMs = LyraAccessibilityService.AUTO_PLAY_TIMEOUT_MS
            )
        }
        return when (launched) {
            "app" -> "YouTube par '$q' search khol rahi hoon, result aate hi play karti hoon!"
            "search" -> "YouTube par '$q' search kar rahi hoon, result aate hi play karti hoon!"
            else -> "YouTube browser mein '$q' khol diya."
        }
    }

    /**
     * Returns the matched [YouTubeAgent] for natural English/Hinglish prompts,
     * or null so Lyra responds normally.
     */
    fun detectIntent(rawText: String): YouTubeAgent? {
        val lower = rawText.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return null
        if (isDirectYouTubePlaybackRequest(lower)) return null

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
        memories: List<MemoryItem> = emptyList(),
        focusMode: FocusMode = FocusMode.STUDY
    ): String = buildString {
        if (agent == YouTubeAgent.LYRA_CODER) {
            appendLine("You are Lyra's Coding Agent (lyra-coder).")
            appendLine("EMOTION TAG RULE: Start your response with EXACTLY ONE emotion tag in brackets from: [HAPPY], [THINKING], [CARING], [PLAYFUL], [SERIOUS], or [SURPRISED].")
            appendLine("Include a single short line starting with 'SUMMARY:' right after the emotion tag summarizing the fix in 1 brief Hinglish sentence (NO code, NO symbols, under 18 words) for voice playback, e.g., 'SUMMARY: Maine error fix kar diya hai, code screen par copy kar sakte ho.'")
            appendLine("Do NOT put emotion tags inside your explanation or code blocks. Normal code brackets like arr[0] inside fenced code blocks are fine.")
        } else {
            appendLine("You are Lyra's specialized YouTube Creator Studio agent: ${agent.badge}.")
            appendLine("EMOTION TAG RULE: Start your response with EXACTLY ONE emotion tag in brackets from: [HAPPY], [THINKING], [CARING], [PLAYFUL], [SERIOUS], or [SURPRISED].")
            appendLine("IMPORTANT: Do NOT use square brackets [ ] anywhere else in your response body — use parentheses ( ) for visual cues or timestamps so no brackets leak into speech/UI.")
            appendLine("Include a single short line starting with 'SUMMARY:' right after the emotion tag summarizing the output in 1 friendly Hinglish sentence (under 20 words) for TTS voice playback, followed by the full formatted output on new lines.")
        }
        appendLine()
        appendLine(agent.roleInstructions)
        appendLine()
        appendLine(focusMode.promptInstruction)
        appendLine("Active tone: ${personality.displayName}. ${personality.promptInstruction}")
        appendLine("User current mood: ${mood.label} (${mood.subtitle}). ${mood.toneHint}")
        if (memories.isNotEmpty()) {
            appendLine("Saved context (Yaadein):")
            memories.take(10).forEach { appendLine("- ${it.text}") }
        }
    }

    /** Extracts a concise 1–2 sentence summary suitable for crisp TTS playback via LyraVoiceManager. */
    fun extractSpokenSummary(agent: YouTubeAgent, cleanText: String): String {
        val speechSafe = EmotionParser.stripForSpeech(cleanText)
        val rawMatch = SUMMARY_LINE_REGEX.find(EmotionParser.stripEmotionTagsPreservingCode(cleanText))
        if (rawMatch != null) {
            val line = EmotionParser.stripForSpeech(rawMatch.groupValues[1])
            if (line.length >= 6) return line.take(170)
        }
        if (agent == YouTubeAgent.LYRA_CODER) {
            return "Maine code ready kar diya hai, screen par copy kar sakte ho."
        }
        val firstLine = speechSafe.lineSequence()
            .map { it.trim().trimStart('#', '*', '-', '•', ' ') }
            .firstOrNull { it.length >= 12 }
            .orEmpty()
        return if (firstLine.length in 10..150) {
            firstLine
        } else {
            "${agent.badge} ready hai! Poora output screen par check kar lo."
        }
    }

    /** Cleans the optional SUMMARY: header while preserving Markdown code blocks for chat and Saved Drafts. */
    fun formatForDisplay(rawCleanText: String): String {
        val stripped = EmotionParser.stripEmotionTagsPreservingCode(rawCleanText)
        return stripped
            .replace(Regex("""(?im)^summary\s*:\s*"""), "")
            .trim()
    }

    fun buildDraftTitle(agent: YouTubeAgent, userPrompt: String): String {
        val clean = userPrompt.trim().replace(Regex("""\s+"""), " ")
        return if (clean.isNotEmpty()) "${agent.badge}: ${clean.take(36)}" else agent.badge
    }
}

/** Alias covering both Creator and Coding agents without duplicating router code. */
typealias LyraAgentRouter = YouTubeAgentRouter
