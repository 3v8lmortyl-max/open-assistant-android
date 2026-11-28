# Voice Conversation Engine (Milestone 1)

Voice-first conversation: speech input → transcription → ChatGPT plan inference (streamed) →
sentence-level text-to-speech. Built on the existing `ChatGptPlanClient`; no new auth, no API
key and no paid-API fallback.

## Layout

```
app/src/main/java/ai/openassistant/android/
├── ChatGptPlanClient.kt          + streamResponse(): cancellable multi-turn SSE stream (additive)
├── ResponsesStream.kt            payload builder + SSE line parser (pure, unit-tested)
├── voice/
│   ├── engine/
│   │   ├── VoicePhase.kt         explicit state machine + legal transition table
│   │   ├── ConversationEngine.kt orchestrator (single command loop)
│   │   ├── ConversationState.kt  UI snapshot, ChatTurn, VoiceError
│   │   └── ConversationHistory.kt context window (turn + char budget)
│   ├── stt/  SpeechInput.kt (interface) · AndroidSpeechInput.kt (SpeechRecognizer)
│   ├── tts/  SpeechOutput.kt (interface) · AndroidSpeechOutput.kt (TextToSpeech) · SentenceChunker.kt
│   └── model/ ConversationModel.kt (interface) · ChatGptConversationModel.kt (adapter)
└── ui/
    ├── voice/ VoiceViewModel.kt · VoiceAssistantScreen.kt
    └── auth/  AuthPocScreen.kt (the POC screen, moved out of MainActivity unchanged)
```

The engine depends only on the three interfaces (`SpeechInput`, `SpeechOutput`,
`ConversationModel`), so it has no Android imports and is tested on the JVM with fakes. Swapping
in another STT/TTS engine or model client means implementing one interface.

## State machine

| From \ To   | Idle | Listening | Processing | Speaking | Interrupted | Error |
|-------------|:----:|:---------:|:----------:|:--------:|:-----------:|:-----:|
| Idle        |      | ✓         |            |          |             | ✓     |
| Listening   | ✓    | ✓ (retry) | ✓          |          |             | ✓     |
| Processing  | ✓    | ✓         |            | ✓        | ✓           | ✓     |
| Speaking    | ✓    | ✓ (hands-free) |       |          | ✓           | ✓     |
| Interrupted | ✓    | ✓         |            |          |             | ✓     |
| Error       | ✓    | ✓         |            |          |             |       |

* **Processing** → **Speaking** happens when the first complete sentence is handed to TTS.
* **Interrupted** and **Error** are resting states; the mic button leaves them.
* Illegal transitions throw in tests (`strictTransitions = true`) and are ignored in production.

## Concurrency and race prevention

* Every input (user commands, recognizer events, model deltas, turn results) is posted to one
  unlimited channel and handled sequentially by one coroutine. Handlers never interleave.
* A listening session and a model turn each run in a child job and tag everything they report
  with a session/turn id. When a session or turn is replaced or cancelled its id stops being
  current, so late events (a second `onResults`, a delta after Stop, `ERROR_CLIENT` after
  cancel) are dropped.
* A final transcript clears the active session id *before* the turn starts, so a duplicate
  final cannot start a second request; a turn only starts when none is active.
* Interrupt = `turnJob.cancelAndJoin()` → `tts.stop()`. Cancelling the job cancels the flow
  collection, which closes the `callbackFlow` and calls OkHttp `Call.cancel()`, unblocking the
  SSE reader at once.
* `SpeechRecognizer` is created per session and destroyed when its flow is cancelled, so
  callbacks from an abandoned session cannot reach a new one.

## Speech input

* Partial results update the live transcript; the final result (or the last partial, if the
  final is empty) is submitted.
* Errors: `NO_MATCH`/`SPEECH_TIMEOUT` after the mic opened end the session quietly (→ Idle).
  The same errors *before* `onReadyForSpeech` are a known recognizer glitch and are retried.
  Busy/network/server/client errors retry with linear back-off (default 3 attempts) and then
  surface an error. Permission and availability errors are not retried.
* Hands-free (default on): after a reply finishes, listening restarts automatically; silence
  ends the session. Hands-free off: one turn per tap.
* The mic is closed and speech stopped on `ON_STOP` (app backgrounded).

## Model communication

* Each request sends the context window (last 12 turns / 12k chars) as `input` messages with
  `store:false`, `stream:true` — the same shape as the verified POC request — plus short voice
  `instructions`. If the server rejects `instructions` with HTTP 400 the adapter retries once
  without them and stops sending them.
* The model slug is the first list-visible model (same rule as the POC), discovered once and
  pre-fetched when the voice screen opens.
* 401/403 → "Reconnect" error; 429 → usage-limit message; IO errors → network error.
* An interrupted reply keeps the text already shown and is sent as context in the next turn.

## Text-to-speech

* `SentenceChunker` releases text only at real boundaries (`.?!…` followed by whitespace,
  line breaks; clause boundaries for run-on text over 200 chars). Decimals, abbreviations,
  initials and list numbers do not split. Fenced code is not read aloud. Markdown is stripped.
* Sentences are queued (`QUEUE_ADD`) as they complete, so speech starts after the first
  sentence instead of after the whole reply.
* TTS initialises when the screen opens. It holds transient, ducking audio focus only while
  speaking. `stop()` silences immediately; pending utterances are tracked by id, so late
  callbacks from stopped utterances are ignored.

## Tests

`gradle :app:testDebugUnitTest` (Gradle 8.13+, JDK 17+, Android SDK 36):

* `ConversationEngineTest` (27): state transitions, cancellation, duplicate-input prevention,
  speech interruption and barge-in, context preservation, error recovery and retry, TTS failure.
* `SentenceChunkerTest` (12): boundaries, abbreviations, decimals, code blocks, markdown.
* `ResponsesStreamTest` (5): request payload shape and SSE parsing.

## Known limitations

* Not yet exercised on a physical device with a real ChatGPT account in this milestone (the
  build environment has no device/emulator). Real-device checks are listed below.
* `instructions` and multi-turn `assistant` input messages follow the public Responses API but
  have not been confirmed against the plan-usage endpoint.
* No access-token refresh: the stored `refresh_token` is not used yet, so after the access
  token expires the voice screen shows "Reconnect" and the user signs in again.
* No voice barge-in while the assistant is speaking (the user interrupts by tapping); this
  avoids the recognizer hearing the TTS output without echo cancellation.
* `SpeechRecognizer` quality, offline support and silence timeouts depend on the device's
  recognition service. Some devices play a start beep on every session.

## Manual verification checklist (device)

1. Sign in → "Open voice assistant". Tap mic, grant microphone permission.
2. Speak; the transcript appears live. The reply streams and speech starts after the first sentence.
3. Tap **Stop** while it is speaking: silence within a moment, reply marked "Interrupted".
4. Tap the mic while it is speaking: it stops and listens again.
5. Ask a follow-up that depends on the previous answer: context is kept.
6. Airplane mode mid-request: network error, then recovery after reconnecting.
7. Deny microphone permission twice: "Open settings" is offered.
8. Background the app while listening or speaking: mic closes, speech stops.
9. **Account → Run inference verification** still returns `Token sharing works.`
