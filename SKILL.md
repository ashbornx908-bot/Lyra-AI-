# Lyra AI — Repository Engineering & Agent Skill (`SKILL.md`)

Guide for AI coding agents and contributors modifying **Lyra AI** (`com.lyra.assistant`).

**Target Device:** Poco C75 5G · Android 14 (HyperOS) · 4 GB RAM  
**Primary Branch:** `fix/debug-30` · **CI Workflow:** `Shiney Debug Build` (GitHub Actions)

---

## 1. Runtime Persona & Prompt Architecture

- **Runtime text/action prompt:** `app/src/main/assets/lyra_skill.md`
  - Loaded **once** (cached `@Volatile`) inside `LyraBrain.kt` via `context.applicationContext.assets` — never retain an `Activity` reference inside `LyraBrain`.
  - Falls back safely to `FALLBACK_SKILL_PROMPT` if the asset is missing or blank.
  - Defines persona, emotion tags (`happy`, `caring`, `playful`, `blush`, `sleepy`, `thinking`, `serious`, `surprised`), privacy rules (never expose passwords/PINs/OTPs), and the JSON action-routing schema:
    - `NONE`, `PLAY_MUSIC`, `PLAY_YOUTUBE`, `OPEN_APP`, `SCREEN_VISION`, `CLOSE_ORB`, `TERMUX_CMD`
- **CRITICAL — Live Audio separation:**
  - `GeminiLiveClient.kt` reads `LYRA_SYSTEM_PROMPT` directly over the Gemini Live Audio WebSocket.
  - **NEVER** put the JSON schema instructions inside `LYRA_SYSTEM_PROMPT`, or Live Audio mode will speak raw JSON braces aloud.
- **Dynamic context:** `LyraBrain.buildSystemPrompt()` appends `focusMode`, `personality`, `mood`, and `LyraMemoryStore` entries after the loaded skill text.

---

## 2. Android 14 Always-On Wake-Word Invariants (`LyraWakeWordService.kt`)

Do **not** break any of these rules when editing voice, overlay, or lifecycle code:

1. **Permanent `START_STICKY` Foreground Service:**
   - Must declare `android:foregroundServiceType="microphone"` in `AndroidManifest.xml` and pass `ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE` on Android 11+.
   - Notification channel (`lyra_vosk_wake_word`) must stay silent (`IMPORTANCE_LOW`, `setSound(null, null)`, `setSilent(true)`, `enableVibration(false)`).
2. **Persistent User Toggle:**
   - **NEVER** set `wake_word_enabled` (`PREF_WAKE_ENABLED`) to `false` on errors, missing mic permission, or Live Orb launch.
   - Only turn it `false` on an explicit user stop (`ACTION_STOP` / `LyraWakeWordService.stop()`).
3. **Strict Vosk Grammar & False-Trigger Protection:**
   - Keep grammar strictly constrained to:
     ```kotlin
     private const val WAKE_GRAMMAR = "[\"hey lyra\", \"lyra\", \"[unk]\"]"
     ```
   - Match only exact word boundaries (`\bhey\s+lyra\b` and `\blyra\b`). Always include `"[unk]"` so unrelated speech (`"hello"`, `"hlo"`, `"hey"`, `"hi"`) maps to `[unk]`.
   - Maintain `TRIGGER_COOLDOWN_MS = 1_500L` to avoid double-firing.
4. **800ms Mic-Handoff:**
   - Pause Vosk immediately when launching `LyraOverlayService` so `AudioRecord` is released cleanly.
   - Resume/recreate Vosk only after **`POST_OVERLAY_RESUME_DELAY_MS = 800L`** once the Live Orb closes.
   - Keep `safetyResumeRunnable` polling (`SAFETY_POLL_MS = 3_000L`) and calling `clearStaleOverlayFlagsIfDead()` so Vosk can never stay permanently paused.
5. **Survival & Digital Assistant Role:**
   - Keep `BootReceiver` (`RECEIVE_BOOT_COMPLETED`), 15-minute `WakeWordWatchdogWorker` (`WorkManager`), and `onTaskRemoved()` `AlarmManager` restart intact.
   - Preserve `LyraVoiceInteractionService` / `ACTION_ASSIST` role metadata.
6. **Direct Overlay Launch:**
   - On wake match, launch `LyraOverlayService` directly with `EXTRA_START_LIVE_MODE = true` — do **not** require bringing `MainActivity` to the foreground (Android 14 BAL restrictions).

---

## 3. Live Orb, Audio & Action Router Invariants

- **Action Routing (`LyraActionRouter.kt`):**
  - Routes `PLAY_MUSIC` → `BackgroundMusicService.play` (no Spotify/YouTube UI), `PLAY_YOUTUBE` → `YouTubeAgentRouter.launchYouTubeDirectPlay`, `OPEN_APP` → `PhoneActions.launchAppByName`, `SCREEN_VISION` → `ScreenshotTool.captureCompressedJpeg` + `GeminiClient.generateWithImage`, `CLOSE_ORB` → graceful goodbye TTS then dismiss Orb, `TERMUX_CMD` → `TermuxBridge.runCommand`.
  - Every action must fail gracefully with a short Hinglish message — never crash or stop `LyraWakeWordService`.
- **Voice Dismiss (`CLOSE_ORB`):**
  - Wait for goodbye TTS completion (`UtteranceProgressListener` / fallback timer) before stopping `LyraOverlayService`, then resume Vosk after `800ms`.
- **Duplicate & Echo Protection:**
  - Keep `AtomicBoolean` `isRequestInFlight` and `3_000L` normalized dedup in `LyraBrain.kt`.
  - Always `cancel()` `SpeechRecognizer` before TTS starts; keep `600ms` post-playback cooldown and `25s` TTS watchdog in `LyraOverlayService.kt`.
  - Keep Tap-to-Interrupt (`250ms` resume) intact.
- **Permissions & MediaProjection:**
  - Keep `ACCESS_NETWORK_STATE` in `AndroidManifest.xml` (prevent false offline fallback).
  - Never call `createScreenCaptureIntent()` directly from a service — always go through `ScreenCapturePermissionActivity` and start `ScreenCaptureService` with `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` **before** calling `getMediaProjection()`.

---

## 4. Kotlin & UI/UX Best Practices (4 GB RAM)

Inspired by `kotlin-agent-skills` and `ui-ux-pro-max-skill`:

- **Memory & Lifecycle Safety:**
  - Never retain `Activity` or `View` references inside `LyraBrain`, singletons, or background workers; use `applicationContext` only for transient system/asset lookups.
  - Close streams/readers with `.use { ... }`, prefer immutable `val` / `data class` / `enum class`, and guard side effects with structured error logging rather than silent swallows.
  - Explicit `: Runnable` type annotations are required on self-referencing `Runnable` properties in Kotlin.
  - Avoid nested `/*` sequences inside KDoc `/** ... */` comments (Kotlin treats them as unclosed block comments).
- **UI & Visual Consistency:**
  - Keep the dark `#080A12` background and `#CC0D111A` overlays — avoid heavy real-time blurs or extra large video/model assets on 4 GB RAM.
  - Maintain clear visual hierarchy, accessible touch targets (`>= 48dp`), non-overlapping Live Orb controls/captions, and smooth lightweight state transitions.
  - Route all TTS/voice output through `LyraVoiceManager` (`STREAM_MUSIC`, `USAGE_MEDIA`, volume `1.0f`, female voice fallback, emotion tags & code blocks stripped).
- **Build Hygiene:**
  - Do **not** modify ABI filters, splits, or `app/build.gradle.kts` size settings unless explicitly requested.
  - Verify compilation via GitHub Actions CI (`Shiney Debug Build`) on `origin/fix/debug-30`.
