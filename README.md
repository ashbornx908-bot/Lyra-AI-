# Pocket Jarvis

Pocket Jarvis is a practical, secure, working MVP personal hybrid AI assistant for Android
(target: POCO C75 5G, Android 14, 4 GB RAM). It combines an online reasoning loop (Gemini)
with local-only offline capabilities, on-device memory, a deterministic task planner,
approval-gated tool execution, a coding workspace, reminders, and Android automation via
Termux:API / Android intents / accessibility services.

Package: `com.pocketjarvis.app`  |  Min SDK 26 / Target SDK 35  |  Build: AGP 8.6.1, Kotlin 2.0.21, Compose.

## Status

Working MVP. Pure-JVM build and unit tests pass in this environment. **No physical Android
device or emulator was available in the build sandbox**, so on-device behavior (camera, mic,
calls, SMS, accessibility, overlay, Termux, GGUF/llama.cpp inference, SD-card performance)
has NOT been tested. Treat the app as "builds and unit-tests clean; verify on device before
daily use." See UNTESTED ON DEVICE below.

## Repository layout

```
app/src/main/java/com/pocketjarvis/app/
  ai/            Gemini client, voice, API key store, JarvisToolExecutor, LyraBrain, LyraTools
  agent/         TaskPlanner (deterministic templates), ApprovalManager + ApprovalPolicy
  automation/    ReminderManager + ReminderReceiver
  coding/        CodeWorkspace, CodeValidator (static checks only)
  core/          Models (TaskStatus, StepStatus, Risk, AgentTask, ApprovalRequest, …)
  memory/        MemoryDatabase, MemoryStore, MemorySearch (local SQLite memory)
  offline/       OfflineEngine, OfflineModelManager, NetworkStatus
  ui/            LyraViewModel, LyraDashboardScreen, MainActivity, SetupScreen, …
  actions/       PhoneActions, ScreenAgent, LyraAccessibilityService
  overlay/       LyraOverlayService (live orb + voice)
  calls/         CallManager
```

## Security model

- API keys (Gemini, ElevenLabs) are stored in **EncryptedSharedPreferences** backed by the
  Android Keystore (`AES256_GCM` master key). The old plaintext `lyra_prefs` file is not used
  anymore (`lyra_secure_prefs`).
- `android:allowBackup="false"` in the manifest.
- Sensitive tools (calls, SMS, WhatsApp, email drafts, reminders, screen taps/types,
  back/home, workspace deletion, memory clear) run through an explicit **approval gate**.
  The UI shows an approval dialog; the suspended tool execution waits for Allow/Deny.
- No unrestricted shell access. Commands run only inside the app's coding workspace project
  folder with path-traversal guards and a 512 KB write cap. Destructive actions require
  confirmation.
- All tool calls and approvals are logged to SQLite (`events` table) for audit/recovery.

## Build requirements

- JDK 21, Gradle 8.9 (`/opt/gradle/gradle-8.9` in this sandbox), Android SDK with
  `platforms/android-35`, `build-tools/35.0.0`, emulator/system images as needed.
- `local.properties` must contain `sdk.dir=<path-to-android-sdk>`.
- Network access to Google/Maven mirrors (Gradle resolves AGP and Compose artifacts).

## Install / build commands

```sh
# From the repository root
cd /workspace/app

# Accept SDK licenses once
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses

# Debug build (Kotlin compile + resources + manifest validation)
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 \
  /opt/gradle/gradle-8.9/bin/gradle :app:assembleDebug --no-daemon \
  -Dorg.gradle.jvmargs=-Xmx2g

# APK output: app/build/outputs/apk/debug/app-debug.apk

# Install on a connected device
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Run JVM unit tests
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 \
  /opt/gradle/gradle-8.9/bin/gradle :app:testDebugUnitTest --no-daemon \
  -Dorg.gradle.jvmargs=-Xmx2g

# Pre-install device check (RAM, storage, permissions, accessibility)
./scripts/device-check.sh
```

Runtime permissions the app requests at setup: `RECORD_AUDIO`, `POST_NOTIFICATIONS`,
`SYSTEM_ALERT_WINDOW` (overlay), accessibility (via Settings), `SEND_SMS`/`READ_SMS`,
`CALL_PHONE`, `READ_CONTACTS`. Tools return clear guidance ("grant X in Settings") when a
permission is missing instead of failing silently.

## First run on device

1. Install the debug APK.
2. Open the app → Setup screen → paste a Gemini API key (from Google AI Studio). It is saved
   encrypted in Keystore-backed shared prefs.
3. Optional: ElevenLabs API key for the "Anika" voice (app works without it using the
   platform TTS).
4. Grant microphone and notification permissions when prompted.
5. For the Live Orb overlay: enable "Display over other apps" for Pocket Jarvis.
6. For screen taps/types/screenshot: enable Lyra in Settings → Accessibility.
7. Speak or type: "remind me in 10 minutes to drink water", "search the web for …",
   "create a python script to add two numbers", "send sms to … saying …".

## How it works

- **Voice/chat modes**: hold the mic (Live Orb or in-app) or type in the chat bar. STT uses
  `en-IN` recognition; TTS prefers `hi-IN` with English fallback. Animated audio viz shows
  RMS while listening/speaking.
- **Online reasoning**: Gemini client with a 6-step tool loop. Results, tool calls, and
  approvals are persisted to SQLite memory so history survives process death.
- **Offline engine**: local-only responses for notes, reminders, status, device info, and
  code scaffolding. Works with no network. It does **not** run a language model.
- **Offline GGUF / llama.cpp**: `OfflineModelManager` scans app-specific internal and
  external (SD) `models/` directories for `.gguf` files, runs a 2 MB read benchmark, and
  reports them. **llama.cpp inference is NOT bundled** — selecting a model is documented as
  not implemented. Place GGUF files in `Android/data/com.pocketjarvis.app/files/models/` or
  on SD under `Android/data/com.pocketjarvis.app/files/models/` if you wire inference later.
- **Task planner**: deterministic templates for reminders, memory, WhatsApp/SMS/email,
  calls, click/type/scroll/back/home, YouTube/Google search, app/web launch, code creation.
  Anything unrecognized falls back to the online loop instead of guessing.
- **Coding workspace**: app-specific project folders, static validation (HTML tag nesting,
  delimiter balance, Python indentation, JSON), ZIP export, guarded delete. Not a compiler —
  code is not executed on device.
- **Reminders**: inexact alarms via `setAndAllowWhileIdle` (Doze-friendly); no
  `SCHEDULE_EXACT_ALARM` permission requested. Notification channel "Reminders".
- **Memory**: messages, facts (upsert by key), tasks/steps, events, summaries; clear/recovery
  APIs ("resume task" re-marks in-progress steps as pending).

## UNTESTED ON DEVICE (read before relying on this)

The build sandbox has no Android device or emulator. The following were NOT executed on a
real device:

- `gradle :app:assembleDebug` APK was not installed or launched.
- Voice: mic access, STT (`en-IN`), TTS (`hi-IN`), ElevenLabs, wake word.
- Overlay: `SYSTEM_ALERT_WINDOW`, floating orb, live listening loop.
- Accessibility: service binding, screen dump, tap/type/screenshot global actions.
- Calls/SMS/contacts: `CALL_PHONE`, `SEND_SMS`, `READ_SMS`, `READ_CONTACTS`, telephony.
- Termux:API and Android intents for automation.
- GGUF/llama.cpp: model loading, inference speed, SD-card read performance, 4 GB RAM
  behavior (one local model at a time recommendation stands).
- Camera, media projection, biometric prompt.

Verification available offline: `:app:compileDebugKotlin`, `:app:processDebugResources`,
`:app:testDebugUnitTest` (TaskPlanner, ApprovalPolicy, CodeValidator, MemorySearch, Models).
On-device verification must be repeated before release.

## Recovery procedures

- Clear memory: Settings → "Clear memory" (requires approval; deletes messages, facts,
  events and optionally tasks — cannot be undone).
- Resume a failed task: say "resume task <id>"; completed steps are skipped and execution
  continues from the first pending step.
- Revoke an approval: tap Deny in the approval dialog; the tool returns
  "action cancelled by user" and the loop continues with the next step.
- Lost API key: re-enter it in Setup → it is re-encrypted in Keystore-backed prefs.
- App misbehaves: force-stop, clear app data in Settings (removes encrypted prefs and SQLite
  memory), then re-run setup.

## Limitations

- Single online model at a time; no model switching UI yet.
- Offline mode has no LLM inference — it is a rule-based local assistant, not a replacement
  for the online loop.
- Code is statically validated, not executed or compiled on device.
- Reminders are inexact alarms; exact alarms require `SCHEDULE_EXACT_ALARM` (not requested).
- Screen automation depends on the accessibility service being enabled by the user.
