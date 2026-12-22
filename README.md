# Shiney

Shiney is a dark, neon Android voice assistant built with Kotlin and Jetpack Compose. It runs a continuous voice loop (listen -> think -> speak), drives a floating live orb or character avatar with a full-screen neon edge glow, can read and control the screen through the accessibility service, and remembers user facts in Yaadein.

## Features

- **Continuous voice loop** — strict `IDLE -> LISTENING -> THINKING -> SPEAKING` state machine with one recognizer at a time, main-thread restarts, and 350 ms backoff for transient recognition errors.
- **Overlay** — draggable live orb or character avatar that snaps to the nearest screen edge, plus a full-screen non-touchable neon edge glow. Tap toggles listening; long-press closes the overlay.
- **Gemini brain** — `gemini-2.5-flash` with automatic fallback to `gemini-2.0-flash`, tool use for phone actions, and Yaadein memory injected into the system prompt.
- **ElevenLabs voice** — primary text-to-speech with automatic Android TTS fallback for a blank key, HTTP 401/402/429, or network failures. Every non-2xx response is logged with its status and body.
- **Accessibility automation** — read the screen, tap by text/content description, type, scroll, back/home/recents, and take screenshots. Multi-step goals are executed as JSON actions with a maximum step count.
- **Yaadein memory** — persistent user facts in Compose; they are injected into Gemini's system prompt so answers feel personal.
- **Privacy-conscious storage** — API keys live in `EncryptedSharedPreferences` (with a private-prefs fallback), while non-sensitive settings and memories use ordinary private preferences.

## Requirements

- Android 8.0 (API 26) or newer
- JDK 17 and Android SDK Platform 35 (for local builds)
- A Gemini API key from [Google AI Studio](https://aistudio.google.com/apikey)
- An ElevenLabs API key and voice ID (optional; Android TTS is used as the fallback)

## Setup

1. Open the project in Android Studio or build from the command line.
2. Run the app, then open **Setup**.
3. Allow the microphone, display-over-other-apps, notifications, and accessibility permissions.
4. Paste your Gemini API key. Optionally add an ElevenLabs API key, voice ID, and model.
5. Choose the overlay style (Live Orb or Character Avatar) and whether the neon edge glow is enabled.
6. Save, then start the overlay from the dashboard. Enable the **Shiney** accessibility service in system settings for screen control.

In Setup, the Gemini model defaults to `gemini-2.5-flash`; the brain falls back to `gemini-2.0-flash` on 400/404 responses. ElevenLabs defaults to `eleven_multilingual_v2` with the built-in female voice `zSmsjFGHDeq7I5MQEsJs`.

## Voice examples

- "Yaad karo mera naam Rahul hai" — saves a Yaadein memory.
- "Open WhatsApp" / "Scroll down" / "Go home" / "Take screenshot" — direct phone actions.
- "Set an alarm for 7 am and open WhatsApp" — multi-step automation through the accessibility service.
- Any other question — answered by Gemini in Hinglish/Hindi/English.

## Build

```bash
./gradlew :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Local builds need `JAVA_HOME` pointing to JDK 17 and `ANDROID_HOME`/`ANDROID_SDK_ROOT` pointing to the Android SDK. The project uses Gradle 8.9, AGP 8.5.2, Kotlin 2.0.21, and the Compose BOM 2024.09.00.

`settings.gradle.kts` includes Google's Maven Central mirror before Maven Central so builds also work on networks where `repo.maven.apache.org` is throttled or blocked.

## Continuous integration

Pushing to `main` (or running the workflow manually) builds the debug APK on GitHub Actions with JDK 17 and uploads it as the `shiney-debug-apk` artifact.

## Notes

- The overlay and accessibility service must be enabled by the user; Android does not allow these to be turned on programmatically.
- The accessibility service reads the screen only while it is enabled and only performs actions requested by the user or the voice assistant.
- API keys are stored on the device; keep them private and revoke them if they leak.