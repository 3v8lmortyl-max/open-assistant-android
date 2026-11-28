# Open Assistant — Architecture (voice + phone agent)

Research basis and license audit: [research/PHASE1_RESEARCH.md](research/PHASE1_RESEARCH.md).
Voice details: [VOICE_ENGINE.md](VOICE_ENGINE.md). Auth: [AUTH_POC.md](AUTH_POC.md) (unchanged).

## 1. Diagram

```
                ┌─────────────────────────── UI (Compose) ───────────────────────────┐
                │ AuthPocScreen        VoiceAssistantScreen            AgentScreen    │
                │  (unchanged)          VoiceViewModel                  AgentViewModel │
                └───────┬──────────────────────┬──────────────────────────────┬──────┘
                        │                      │                              │
           ┌────────────▼───────────┐ ┌────────▼──────────────────┐ ┌─────────▼───────────────────────┐
           │ ChatGptPlanClient       │ │ ConversationEngine         │ │ TaskRunner (TaskState machine)   │
           │  OAuth+PKCE, TokenVault │ │  one command loop, ids     │ │  plan → risk → approve → act →   │
           │  listModels, responses  │◄┤  VoicePhase state machine  │ │  verify → reflect (bounded)      │
           │  streamResponse (new)   │ │  SpeechGate hold/resume    │ │                                  │
           └────────────▲───────────┘ └──┬──────┬──────┬─────────┘ │  AgentPlanner ◄─ PromptPlanner     │
                        │                │      │      │           │      └─ TextModel ─ ChatGPT plan ─┼─►
                        │      SpeechInput  SpeechOutput  BargeInMonitor                                 │
                        │      (Recognizer) (TTS)   (AudioRecord+AEC/NS+onset)                           │
                        │                                          │  RiskClassifier · ApprovalGate     │
                        │                                          │  AuditLog · MemoryStore · Skills   │
                        │                                          │  ToolRegistry · LoopDetector       │
                        │                                          │  ActionExecutor ─ UiSettler        │
                        │                                          └──────────┬─────────────────────────┘
                        │                                                     │ DevicePort
                        │                                          ┌──────────▼─────────────────────────┐
                        └──────────── ChatGptConversationModel ◄───┤ AccessibilityDevicePort              │
                                                                   │  OpenAssistantAccessibilityService   │
                                                                   │  (overlay: Stop / Take over)         │
                                                                   └──────────────────────────────────────┘
```

## 2. Module responsibilities

| Package | Responsibility | Android-free? |
|---|---|---|
| `ai.openassistant.android` | Auth, token vault, Responses API client (unchanged; `streamResponse` additive) | no |
| `voice.engine` | Conversation state machine, turn/session ids, barge-in orchestration, `SpeechGate` | **yes** |
| `voice.bargein` | `BargeInMonitor` interface, `SpeechOnsetDetector` (ported from Mika), transcript rules; `AudioRecordBargeInMonitor` | detector yes / monitor no |
| `voice.stt`, `voice.tts` | `SpeechInput`/`SpeechOutput` interfaces + Android implementations, `SentenceChunker` | interfaces yes |
| `voice.model` | `ConversationModel` + ChatGPT plan adapter (served-model metadata) | interface yes |
| `agent.screen` | `RawNode`→`ScreenState` normaliser, serializer, element resolver | **yes** |
| `agent.action` | Typed `AgentAction`, `ActionParser`, `DevicePort`, `UiSettler`, `ActionExecutor` | **yes** |
| `agent.safety` | `RiskClassifier`, approvals, audit log | **yes** |
| `agent.task` | `TaskState`, `TaskRunner`, `LoopDetector`, `AgentPlanner` | **yes** |
| `agent.llm` | `TextModel`, `VisionModel` (interface only), `PromptPlanner` | **yes** |
| `agent.memory` | Preferences / app knowledge / episodes, sensitive-data filter, JSON store | **yes** |
| `agent.skills`, `agent.tools` | Deterministic skills (`check_wifi`), typed tool registry, JSON-schema export | **yes** |
| `agent.android` | Accessibility service, overlay, device port | no |
| `ui.*` | Compose screens and ViewModels | no |

## 3. Data flow

**Voice turn:** mic → `SpeechRecognizer` (partials) → final transcript → `ConversationEngine`
→ context window → `ChatGptPlanClient.streamResponse` (SSE) → `SentenceChunker` → `SpeechGate`
→ `TextToSpeech`. While Processing/Speaking the `BargeInMonitor` owns the mic.

**Voice barge-in:** monitor onset → `SpeechGate.hold()` (TTS silent, same handler) → monitor job
cancelled *and joined* → recognizer starts → genuine partial ⇒ request cancelled (turn id
invalidated) → final ⇒ new turn; no speech / echo / timeout ⇒ resume unfinished sentences.

**Agent step:** `DevicePort.readScreen()` → `ScreenState` → compact text (no screenshot) →
`AgentPlanner` → JSON → `ActionParser` (typed, range-checked) → `RiskClassifier` →
(`ApprovalGate`) → `ActionExecutor` (fresh read → resolve ref → dispatch → settle → read →
verify) → `StepRecord` → `LoopDetector` / escalation → next step. Every step is audited.

## 4. Security boundaries and permission model

| Boundary | Rule |
|---|---|
| Model output → device | Only `AgentAction` values produced by `ActionParser`; unknown types, bad refs, out-of-range values and control characters are rejected. No code, shell, file or arbitrary-intent action exists. Tools are a closed registry with validated arguments. |
| Risk | LOW (read, navigate, open apps/settings, scroll, wait) runs; MEDIUM (toggles, typing, payment-app taps) runs and is audited; HIGH (send, post, pay, buy, delete, account/security changes, submit in messaging/payment apps) requires explicit approval; password fields are **forbidden** — control is handed to the user. |
| Stale UI | An element ref from an old snapshot is used only if the same element is unambiguously still there; otherwise the action is refused. |
| Retries | No second click channel on outward or toggle buttons; consecutive-failure, recovery, invalid-output and step budgets. |
| Visibility | Accessibility overlay "Open Assistant is controlling your phone · Take over · Stop" while any task runs; unbinding the service stops the task. |
| Data | Screen text leaves the device only inside planner requests to the user's own ChatGPT plan, only during a user-started task. Screenshots are never sent (vision provider not shipped). Memory and audit are app-private files; the audit log stores actions and lengths, never typed text; memory refuses secrets (passwords, OTPs, Luhn-valid card numbers, tokens). |
| Permissions | `INTERNET`, `RECORD_AUDIO` (runtime, voice), `BIND_ACCESSIBILITY_SERVICE` (service protection; the user enables it in Settings). No `SYSTEM_ALERT_WINDOW`, `QUERY_ALL_PACKAGES`, location, contacts, SMS or foreground-service permissions. |
| Auth | Unchanged OAuth/PKCE/token vault; no API key; no paid-API fallback. |

## 5. Testing

`gradle :app:testDebugUnitTest` — 130 JVM tests, all passing in this environment:

| Suite | Tests | Covers |
|---|---|---|
| ConversationEngineTest | 27 | state transitions, cancellation, duplicate input, interruption, context, error recovery |
| BargeInTest | 16 | voice barge-in end-to-end, echo rejection, false triggers + resume, timeout, escalation, hands-free, tap fallback, mic exclusivity across turns, stale events, model failure races |
| SpeechOnsetDetectorTest | 9 | onset timing, clicks, echo calibration, strictness, transcript rules |
| SpeechGateTest | 3 | hold/resume ordering, no completion while held |
| SentenceChunkerTest | 12 | speakable boundaries |
| ResponsesStreamTest | 5 | request shape, SSE parsing, served-model metadata |
| ScreenModelTest | 9 | extraction, IME/overlay, passwords, clipping, fingerprint, quality, serializer, ref resolution |
| ActionTest | 16 | parser (all types, unsafe output), tap/second channel, outward no-retry, stale/disabled refusal, typing verification, password refusal, scroll end, open settings, timeout, cancellation, missing service, settler |
| SafetyTest | 8 | risk levels and side effects, status-word exclusions, security settings, forbidden passwords, approval gate staleness/cancellation, audit persistence |
| TaskRunnerTest | 15 | multi-step Wi-Fi task, skill tool, approval approve/deny/pending, password takeover, user takeover, cancellation, failure and loop bounds, invalid output, unknown tool, missing service, single task, state table |
| AgentSupportTest | 10 | loop detector, Wi-Fi skill (connected/off/none/failure), memory policy/ranking/persistence, tool validation/schema, prompt planner |

### Benchmarks

No benchmark numbers are reported. AndroidWorld needs an Android emulator driven over ADB from
a host; this build environment has no KVM/emulator and no device, so no AndroidWorld run (and no
comparison with baseline agents) was performed. The action vocabulary is aligned with AndroidWorld
so its tasks can be mapped when an emulator host is available.

### Device testing

Not performed in this milestone by the implementer (no device available). Real-device checks are
listed in VOICE_ENGINE.md (barge-in) and below (agent).

Agent checklist:
1. Agent → Open accessibility settings → enable "Open Assistant agent" (read the disclosure).
2. Task: "Open settings, find Wi-Fi, and tell me which network is connected." Expect the overlay,
   2–4 verified steps or the `check_wifi` tool, and the network name.
3. Task in a messaging app that ends in Send: expect the approval dialog; Don't ⇒ nothing sent.
4. A login screen: expect "This step needs you" and Resume.
5. Tap Stop on the overlay mid-task: the task stops at once.
6. Disable the service mid-task: the task stops.
7. Activity log shows actions without typed text.

## 6. Known limitations

- Planner is text-only (accessibility tree). Canvas/game UIs with sparse trees need a vision
  provider; the interface exists, no implementation ships.
- Risk lexicon is English + Chinese and heuristic; unusual wording can be missed (MEDIUM-level
  actions are still audited).
- No voice-to-agent routing yet: agent tasks are started from the Agent screen.
- Token refresh is still not implemented (see VOICE_ENGINE.md).
- Barge-in loses the first ~0.5–0.8 s of speech during detection and recognizer start; AEC
  quality is device-dependent.
