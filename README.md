# SLORA — premium Android AI voice assistant powered by Gemini

SLORA is an Android app (Kotlin + Jetpack Compose) that wraps Google Gemini.
It is a voice-first assistant with chat/memory, live voice conversation,
an in-app "Hey SLORA" wake word, avatar/voice customization, phone control
with a strict human-approval model, and an emergency stop.

This repository builds an APK through GitHub Actions and publishes it as a
GitHub Release asset named `Slowra.apk`.

## Features

1. **Gemini API key settings** — add / change / delete the key. The key is
   stored encrypted in the Android Keystore (AES-GCM); it is never stored in
   plaintext. The key is validated against the Gemini API on setup.
2. **Chat & memory** — multi-turn conversation history, per-chat summaries,
   image / PDF / text attachments (≤ 6 MB), live analysis of attached
   content, Bangla / Hindi / English support.
3. **Live voice conversation** — microphone in, AI replies out. Uses the
   Gemini Live pipeline when available, otherwise falls back to
   SpeechRecognizer + TextToSpeech.
4. **"Hey SLORA" wake word** — optional wake-word listener; toggle in
   Settings.
5. **Avatar & voice customization** — 10 selectable avatars (5 male, 5
   female), 10 real Android TTS voice presets (5 male, 5 female), assistant
   name, personality, response style, theme and language.
6. **Phone Control & Permissions** — master switch, permission status,
   required-permission confirmation, banking/payment/auth/password
   protection, accessibility only during an approved task.
7. **Design** — dark/light/system themes, Compose Material 3.
8. **Performance** — lightweight SQLite storage, bounded history,
   dependency-light (OkHttp + coroutines only).
9. **Repo** — Gradle + GitHub Actions; APK artifact published on every push
   to `main`.

## Safety rules

- Phone-control tools are only offered to Gemini when the user's own direct
  message looks like a device command (`PhoneCommandGate`).
- A tool call is only a **proposal**; the user must tap **Approve** before
  anything runs (`ActionPlanner` validates, `AutomationEngine` executes).
- Banking, payment, authentication, password, OTP and similar screens are
  never opened or automated (`SensitiveGuard`).
- The accessibility service is inert unless an approved task opens it.
- Any running task can be stopped with the STOP action or the emergency
  stop; automation sessions are in-memory only (crash → closed).

## Build locally

Requirements: JDK 17, Android SDK (platform 35, build-tools).

```bash
./gradlew assembleRelease
```

The release APK is produced at `app/build/outputs/apk/release/`.

## GitHub Actions

The workflow in `.github/workflows/build.yml` runs on pushes to `main` and
on demand. It builds the release APK and uploads it as a workflow artifact,
and on `main` creates a GitHub Release with the asset `Slowra.apk`.

## Project layout

- `app/src/main/java/com/slora/assistant/` — `SloraApp`, `MainActivity`,
  UI screens (Compose).
- `.../core/` — models, settings, secure key store, database, Gemini
  client, prompt builder, catalogs, greeting engine.
- `.../automation/` — phone command gate, sensitive guard, action planner,
  automation service, accessibility service, sessions, reminders.
- `.../voice/` — wake word service and live voice manager.
