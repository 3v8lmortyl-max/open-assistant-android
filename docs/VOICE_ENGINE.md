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

## Voice barge-in (interrupting by speaking)

Pipeline: `AudioRecord` (`VOICE_COMMUNICATION` → platform AEC/NS; fallbacks `VOICE_RECOGNITION`,
`MIC`) → `AcousticEchoCanceler` + `NoiseSuppressor` when available → `SpeechOnsetDetector`
(energy onset with separate quiet/echo floors, 400 ms echo calibration at every speaking start,
2× threshold and 360 ms sustained speech while TTS is audible; relaxed when output is a headset;
adapted from Mika, Apache-2.0) → interruption handling inside `ConversationEngine` →
`SpeechRecognizer`.

1. The monitor runs only during Processing/Speaking (one capture session, no recording kept).
2. On onset: `SpeechGate.hold()` silences TTS in the same handler (measured stop latency 0 ms in
   engine time; device audio flush time is platform-dependent), the monitor is cancelled **and
   joined**, then the recognizer starts — the two never hold the mic together.
3. The model request keeps streaming until a partial transcript is real user speech (≥ 3 letters,
   or a stop word) and not contained in the reply text (echo check from OpenClaw). Then the
   request is cancelled, the shown part of the reply is kept as an interrupted turn, and the
   utterance becomes the next turn ("Stop. What is 5 plus 5?" is sent as-is; "Stop" alone
   cancels without a new request).
4. No speech, an echo, or no confirmation within 2.5 s ⇒ false trigger: the unfinished sentences
   are replayed, text that arrived meanwhile follows, and the monitor restarts 1.5× stricter.
   After two false triggers voice interrupt pauses for that reply (tap still works).
5. Stale streaming events are dropped by turn id; a turn cannot complete while held.
6. Metrics: `ConversationState.lastInterruption` (detected, speech stopped, request cancelled,
   new turn started), shown on the voice screen.
7. Fallbacks: monitor unavailable (permission, busy mic, init failure) ⇒ tap-to-interrupt only;
   the **Voice interrupt** switch turns the feature off.

## Tests

`gradle :app:testDebugUnitTest` (Gradle 8.13+, JDK 17+, Android SDK 36):

* `ConversationEngineTest` (27): state transitions, cancellation, duplicate-input prevention,
  speech interruption, context preservation, error recovery and retry, TTS failure.
* `BargeInTest` (16), `SpeechOnsetDetectorTest` (9), `SpeechGateTest` (3): voice barge-in,
  echo rejection, false triggers, timeouts, mic exclusivity, stale events, hands-free.
* `SentenceChunkerTest` (12): boundaries, abbreviations, decimals, code blocks, markdown.
* `ResponsesStreamTest` (5): request payload shape and SSE parsing.

## Known limitations

* Not yet exercised on a physical device with a real ChatGPT account in this milestone (the
  build environment has no device/emulator). Real-device checks are listed below.
* `instructions` and multi-turn `assistant` input messages follow the public Responses API but
  have not been confirmed against the plan-usage endpoint.
* Access-token refresh (M2.0, `auth/TokenRefresher.kt`): requests refresh the token when it has
  ≤ 5 min left and once after a 401, so a voice session should outlive the ~1 h access token.
  Verified only against a scripted HTTP layer; a >1 h session on a device with the real plan
  endpoint has **not** been run. If refresh is impossible the screen shows "Reconnect" as before.
* Barge-in: speech during detection and recognizer start-up (~0.5–0.8 s) is not transcribed, so
  a question spoken without a pause may lose its first word; "Stop, …" patterns are unaffected.
  Feeding the captured pre-roll to the recognizer (`EXTRA_AUDIO_SOURCE`, API 33+) is future work.
* Echo cancellation quality depends on the device; on loud speakers without effective AEC, false
  triggers are absorbed by the resume path but cost a short pause.
* The audio mode is not switched to `MODE_IN_COMMUNICATION` (it changes routing on many phones),
  which on some devices weakens AEC.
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
10. Ask "Explain neural networks", then while it speaks say "Stop. What is 5 plus 5?" without
    touching the screen: speech stops, the reply is marked Interrupted, "Ten" follows.
11. While it speaks, stay silent near the speaker at normal volume for a full reply: no
    interruption (or at most a brief pause and resume).
12. With Bluetooth headphones: barge-in still works and is more sensitive.
