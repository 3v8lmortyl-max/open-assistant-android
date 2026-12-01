# open-assistant-android
Open-source Android AI assistant with ChatGPT subscription integration, voice interaction, visual understanding, and autonomous device automation.

## Authentication proof of concept

The `m1-auth-poc` branch contains the first native Android implementation of OpenAI Sign in with ChatGPT plan usage.

- Native Kotlin + Jetpack Compose
- OAuth Authorization Code + PKCE (S256)
- OpenAI OIDC discovery and ID-token verification
- Loopback callback bound to `127.0.0.1:1455`
- Local credential encryption using Android Keystore (AES-GCM)
- Account-specific model discovery and one streamed Responses API test
- No API key, password, cookie, or remote token server

### Build

Open this repository in Android Studio with JDK 17 and Android SDK 36, then sync Gradle and run the `app` configuration on an Android 8.0+ device.

The GitHub Actions workflow also assembles a debug APK on pushes to `m1-auth-poc`.

### Test

1. Install and launch the app.
2. Tap **Continue with ChatGPT**.
3. Sign in to the ChatGPT Go account in the system browser.
4. Explicitly allow **Use your ChatGPT plan**.
5. Return to the app and tap **Discover available models**.
6. Tap **Run inference verification**.
7. Expected response: `Token sharing works.`

A successful identity login alone is not sufficient: the app enables inference only when OpenAI grants `chatgpt.tokens.use.direct` and `resource.invoke`.

See [docs/AUTH_POC.md](docs/AUTH_POC.md) for the eligibility basis, security constraints, and acceptance criteria.

## Voice conversation engine

The `feature/voice-engine` branch adds a voice-first assistant on top of the authenticated client:

- Android `SpeechRecognizer` with live partial transcripts and hands-free listening sessions
- Streamed Responses API replies through the existing `ChatGptPlanClient` (no API key)
- Sentence-by-sentence Android `TextToSpeech` with immediate interruption
- **Voice barge-in**: speak over the assistant ("Stop. What is 5 plus 5?") without touching the
  screen — echo-aware detection, soft interrupt with resume on false triggers
- An explicit state machine (Idle, Listening, Processing, Speaking, Interrupted, Error)

## Phone agent (experimental)

Started from the **Agent** screen after enabling the Open Assistant accessibility service:

- Accessibility-tree screen understanding (`ScreenState`), compact text for the model
- Typed, validated actions (AndroidWorld vocabulary) with post-action verification
- Task state machine with bounded retries, loop detection, re-planning and user takeover
- Risk classification; sending, paying, posting, deleting and security changes need your OK;
  passwords are never typed by the agent; visible Stop banner; local audit log
- Local memory (approved preferences, app knowledge, episodes), skills (`check_wifi`) and a tool
  registry

M2.0 hardening (P0): token refresh with rotation and revocation on **Sign out**; prompt-injection
taint tracking (text from other apps can never approve anything or become confirmed memory);
taps only on the uncovered part of a control; swipes kept out of the system gesture strips.

Run the unit tests with `gradle :app:testDebugUnitTest` (189 tests). Instrumentation tests and the
state-verified benchmark need an emulator or device: `gradle :app:connectedDebugAndroidTest` and
`python3 bench/run_bench.py` (see [TESTING.md](docs/TESTING.md), [BENCHMARK.md](docs/BENCHMARK.md)).

Docs: [ARCHITECTURE.md](docs/ARCHITECTURE.md), [VOICE_ENGINE.md](docs/VOICE_ENGINE.md),
[research report](docs/research/PHASE1_RESEARCH.md), [NOTICE](NOTICE).
