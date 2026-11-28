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
- An explicit state machine (Idle, Listening, Processing, Speaking, Interrupted, Error)

After signing in, the app opens the voice screen; **Account** returns to the POC screen.
Run the unit tests with `gradle :app:testDebugUnitTest`.

See [docs/VOICE_ENGINE.md](docs/VOICE_ENGINE.md) for the architecture, concurrency model, and limitations.
