# Open Assistant — Phase 1: Open-Source Research, Competitive Analysis and Architecture

Date of inspection: 2026-11-28. Every repository below was shallow-cloned (`git clone --depth 1`)
and its source read directly. Commit hashes are the HEAD that was inspected. Nothing in this
report is based on README text alone unless explicitly stated. No repository was inaccessible.

## 1. Repositories inspected

| Project | HEAD (date) | Languages (file count) | License (root file) | Runs on phone without a computer? |
|---|---|---|---|---|
| zai-org/Open-AutoGLM | `86f5538` (2026-03-06) | Python 37 | Apache-2.0 | No — host Python drives ADB/HDC/XCTest |
| X-PLUG/MobileAgent (v1–v3.5, -E) | `c4cd0a8` (2026-11-03) | Python | MIT (root); `android_world_v3*` subtrees Apache-2.0 | No — host Python + ADB |
| MadeAgents/mobile-use | `babec07` (2026-07-10) | Python | MIT | No — host Python + ADB |
| wangzan101/Mika | `4815c99` (2026-11-27) | Kotlin ~2,735 files | Apache-2.0 + NOTICE; bundles GPL-2.0 PRoot, LGPL-3.0 talloc, Alpine rootfs (mixed) | **Yes — native Kotlin app** |
| ghost-in-the-droid/android-agent | `8974838` (2026-11-14) | Python 536, TS 43, Kotlin 12 | MIT | No — Python server; Kotlin "portal" app is a helper |
| TencentQQGYLab/AppAgent | `2c19004` (2025-03-19) | Python 12 | MIT | No — host Python + ADB |
| google-research/android_world | `55ddaf5` (2026-10-23) | Python 162 | Apache-2.0 | No — benchmark harness over emulator + ADB |
| mobile-next/mobile-mcp | `6747dff` (2026-11-24) | TypeScript 47 | Apache-2.0 | No — Node MCP server + ADB |
| callstack/agent-device | `f0b3cb6` (2026-11-27) | TypeScript ~5.3k, Java 41 | MIT | No — host CLI; Java instrumentation helper on device |
| openclaw/openclaw | `9a63b7f1c` (2026-11-28) | TS ~53k, Kotlin 680 | MIT | Android app is a "node" of a remote gateway |
| droidrun/droidrun (now `mobilerun` package) | `e340042` (2026-11-04) | Python 208 | MIT | No — host Python + Portal APK |
| gkonovalov/android-vad (additional) | `1b006d0` (2025-07-15) | Kotlin 32, C 42 | MIT; bundled WebRTC VAD C code BSD-3 (`webrtc/src/main/jni/webrtc_vad/LICENSE`) | Yes (library) |
| snakers4/silero-vad (additional) | `446da2a` (2026-11-26) | Python 21, Java 7 | MIT (code and model) | Yes, via ONNX Runtime |

**Key structural finding:** of everything inspected, only Mika is a self-contained native Android
agent. Every other agent (AutoGLM, Mobile-Agent, mobile-use, AppAgent, DroidRun, Ghost, mobile-mcp,
agent-device) is a host-side program that drives the phone through ADB (or a helper APK reached over
ADB/TCP). Their code cannot be embedded in a normal Android app: `adb shell input`, `uiautomator
dump`, `am broadcast` to an ADB keyboard and `screencap` need the shell UID. Their *algorithms*
(planning loops, reflection, loop detection, verification, skill schemas) are what transfers.

## 2. Source-code findings per project

### A. Open-AutoGLM (Apache-2.0)
- Agent loop: `phone_agent/agent.py` `PhoneAgent._execute_step` — screenshot + current app → one
  VLM call → `parse_action` → `ActionHandler.execute`; repeats to `max_steps=100`.
- Perception: screenshot only (`phone_agent/adb/screenshot.py`). Coordinates are relative 0–1000
  (`handler.py` `_convert_relative_to_absolute`).
- Action grammar: `do(action="Tap", element=[x,y])`, parsed with `ast.parse` + `literal_eval`
  (`handler.py:332 parse_action`) — safe-ish, but free-form text.
- Safety: a `message` field on a Tap triggers `confirmation_callback`; `Take_over` action hands
  control to the user for login/captcha.
- Token hygiene: `MessageBuilder.remove_images_from_message` strips the image from every past turn
  (only the latest screenshot is sent) — **adopted**.
- Typing: ADB Keyboard broadcast (`adb/input.py`) — not available to an app.
- Tests: none. Model: AutoGLM-Phone-9B (separate weights; not used).

### B. Mobile-Agent (MIT)
- Mobile-Agent-E `MobileAgentE/agents.py`: `Manager` (plan/subgoal), `Operator` (atomic action),
  `ActionReflector` (verifies the last action from before/after screens and returns outcome **A**
  success / **B** wrong page / **C** no change), `Notetaker`, and experience reflectors producing
  **Shortcuts** (reusable action sequences with preconditions) and **Tips**.
- `Mobile-Agent-v3/mobile_v3/run_mobileagentv3.py`: escalates to re-planning when the last
  `err_to_manager_thresh=2` outcomes were B/C; retries the operator without re-planning after an
  invalid action — **adopted (A/B/C outcomes, 2-failure escalation)**.
- Perception for E: OCR + icon detection models (`text_localization.py`, `icon_localization.py`) —
  replaced by the accessibility tree on-device.
- Tests: `Mobile-Agent-E/tests` (JSON/API parsing only).

### C. MobileUse (MIT)
- `mobile_use/agents/hierarchical_agent.py` (Planner → Operator → Reflector → Progressor →
  NoteTaker, plus `TaskClassifier`/`TaskOrchestrator` for multi-app tasks).
- **`mobile_use/agents/sub_agent.py:1085 TrajectoryReflector.detect`** — deterministic stuck
  detection: same action repeated N times (except swipe/wait), A-B-A-B and A-B-C-A-B-C cycles,
  unchanged screen N times (status bar cropped), N consecutive failed reflections. Cheap, no model
  call — **algorithm reproduced** in `agent/task/LoopDetector.kt`.
- `agents/color_mobile/memory.py`: bounded step history with periodic model-compressed long-term
  summary — informs the episodic-memory design.
- Tests: 9 pytest files (`tests/`), mostly config/schema.

### D. Mika (Apache-2.0, native Kotlin) — most reusable
- Accessibility read: `app/.../cap/phone/a11y/ScreenReader.kt` — skips IME/overlay windows, depth
  cap 80, min element size 5 px, de-duplicates `role|label|bounds`, refs `@eN`, FNV hash over
  visible text/class/bounds/state to detect *any* UI change, password fields never exposed.
- Model view of the screen: `core/.../screen/uistate/UiTree.kt` (`UiWindowTree`/`UiTreeNode`),
  `RefStabilizer.kt` (element refs stable across reads; stale causes `snapshot_unknown`,
  `ref_retired`, `element_moved`).
- Post-action wait: **`app/.../a11y/ChangeWait.kt`** — "changed" = events quiet 400 ms *and* tree
  differs; cap 2.5 s; poll 150 ms — **algorithm reproduced** in `agent/action/UiSettler.kt`.
- Safety: `core/.../safety/gate/IrreversibleDetector.kt` (lexicon over button names / resource IDs
  for pay/delete/send/order/submit; status-word exclusions such as "已付款"), `ClickFallback.kt`
  (never auto-retry a second click channel on outward/toggle buttons) — **algorithm reproduced**
  with an English+Chinese lexicon in `agent/safety/RiskClassifier.kt`.
- Voice: **`app/.../voice/cascade/UtteranceDetector.kt`** — energy VAD with adaptive noise floor,
  "strict" mode while the assistant is audible (2× threshold, 360 ms sustained speech), pre-roll.
  `voicecall/VoiceCallSession.kt` / `VoiceCallAudio.kt`: `VOICE_COMMUNICATION` capture to enable
  platform AEC/NS with fallback to `MIC`, generation counters so stale audio never plays —
  **onset detector ported with attribution** (`voice/bargein/SpeechOnsetDetector.kt`).
- License caveat: the app also ships GPL-2.0 PRoot and LGPL talloc as separate executables
  (`licenses/THIRD_PARTY_NOTICES.md`). We take nothing from those parts.
- Tests: extensive JVM tests (`core/src/test`, `app/src/test`) and androidTest.

### E. Ghost in the Droid (MIT)
- Python server (`gitd/`), MCP server `gitd/mcp_server.py`, Kotlin portal
  (`portal/.../GhostAccessibilityService.kt` exposes tree/elements over local HTTP).
- **Skill schema** `gitd/skills/engine/loader.py`: `side_effects ∈ {sends_message, posts_content,
  makes_payment, modifies_account, deletes_data, none}`, `data_access`, `checkpoint` reasons
  (`captcha, sms, email, login, llm_decision`) for human takeover, `end_state_validator`, popup
  detectors — **adopted as the skill metadata model**.
- Tests: >100 pytest files.

### F. AppAgent (MIT)
- `scripts/self_explorer.py`: exploration writes per-element docs keyed by resource-id to
  `auto_docs/<resource_id>.txt`; reused at task time (`task_executor.py`). Idea adopted as
  *application knowledge* memory (keyed by package + resource-id). Low maintenance (2025-03).

### G. AndroidWorld (Apache-2.0)
- Action space `android_world/env/json_action.py`: `click, double_tap, input_text, keyboard_enter,
  long_press, navigate_back, navigate_home, open_app, scroll, swipe, wait, answer, status` — **our
  typed action schema is aligned with it** so AndroidWorld agents/tasks map 1:1.
- Success is checked from device state, never from the model's claim
  (`task_evals/single/system.py` `_SystemWifiToggle.is_successful` reads `settings get global
  wifi_on`).
- Requires an emulator + ADB host; cannot run inside the app or in this CI container (no KVM).

### H. Mobile MCP (Apache-2.0)
- `src/server.ts`: tool surface (`mobile_list_elements_on_screen`, `mobile_click_on_screen_at_
  coordinates`, `mobile_type_keys`, `mobile_swipe_on_screen`, `mobile_press_button`, …).
- `src/format-elements.ts`: compact one-line-per-element text (`ref Type text="…" at=x,y
  size=WxH`, non-default states only) — **format adopted** for `ScreenSerializer`.

### I. Agent Device (MIT)
- Java instrumentation helper `android/snapshot-helper/...`: `AccessibilityNodeReads.java` uses
  `FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST | FLAG_PREFETCH_UNINTERRUPTIBLE` (API 33+) to cut
  round-trips on animating apps; `AccessibilityCaptureStabilizer.java` retries incomplete captures.
  Runs under UiAutomation (instrumentation), not inside a normal app — prefetch idea noted.

### J. OpenClaw (MIT)
- Android app `apps/android/.../voice/TalkModeManager.kt` (~3k lines): *interrupt-on-speech is
  disabled by default* because "starting a SpeechRecognizer during TTS creates an audio session
  conflict on some OEMs" (line ~312). Echo filter `shouldInterrupt()` rejects transcripts contained
  in the text being spoken — **adopted as a second echo-rejection layer**.

### K. Additional: android-vad (MIT; WebRTC VAD BSD-3) and Silero VAD (MIT)
- android-vad ships WebRTC GMM VAD (JNI), Silero (ONNX) and YAMNet (TFLite). Distributed via
  JitPack (unreachable from this build environment) and needs the NDK for WebRTC.
- Silero model is 2.2 MB ONNX but needs ONNX Runtime Android (multi-MB per ABI).
- Neither distinguishes *the assistant's* speech from *the user's* speech — both are speech. Echo
  rejection is the hard part of barge-in, not speech/non-speech classification.

## 3. Capability comparison matrix

| Capability | Best implementation | Source | License | Reuse strategy | Difficulty | Benefit / limits |
|---|---|---|---|---|---|---|
| Screen perception | Mika ScreenReader + UiTree | `cap/phone/a11y/ScreenReader.kt`, `uistate/UiTree.kt` | Apache-2.0 | C: reimplement compact normalizer | Medium | Text-first, cheap tokens; fails on canvas/game UIs |
| Accessibility extraction | Mika (windows, skip IME, password redaction) | same | Apache-2.0 | C | Medium | Native, no ADB |
| Visual grounding | Open-AutoGLM / GUI-Owl (screenshot VLM, 0–1000 coords) | `phone_agent/actions/handler.py` | Apache-2.0 / MIT | C: provider interface, coords normalized 0–1000 | High | Needed only when tree is poor |
| Action execution | Mika ScreenActions/InjectedGestures (node action → gesture fallback) | `a11y/ScreenActions.kt`, `InjectedGestures.kt` | Apache-2.0 | C: `AccessibilityActionPerformer` | Medium | No root/ADB |
| Planning | Mobile-Agent-E Manager/Operator | `MobileAgentE/agents.py` | MIT | C: planner prompt + typed JSON | Medium | Model-dependent |
| Reflection | Mobile-Agent-E ActionReflector (A/B/C) | `agents.py:580` | MIT | C: deterministic verifier first, model second | Low | Cheap |
| Recovery | mobile-use TrajectoryReflector + MA-v3 escalation | `sub_agent.py:1085`, `run_mobileagentv3.py` | MIT | C | Low | Prevents infinite loops |
| Memory | mobile-use compressed history; AppAgent docs | `color_mobile/memory.py`, `self_explorer.py` | MIT | C | Medium | Local JSON store |
| Skills | Ghost skill schema; MA-E Shortcuts | `skills/engine/loader.py`, `agents.py:747` | MIT | C | Medium | Typed, testable workflows |
| Voice | Mika cascade (VAD + strict mode) | `voice/cascade/UtteranceDetector.kt` | Apache-2.0 | **B: port with attribution** | Low | Small, no native code |
| Barge-in | Mika strict VAD + OpenClaw echo text filter | above + `TalkModeManager.kt:2963` | Apache-2.0 / MIT | B + C | Medium | Device-dependent AEC |
| Tool execution | mobile-mcp tool set; Ghost MCP | `server.ts`, `gitd/mcp_server.py` | Apache-2.0 / MIT | C: in-app typed `ToolRegistry` | Low | No external server needed |
| Verification | AndroidWorld state checks; Mika ChangeWait | `task_evals/*`, `a11y/ChangeWait.kt` | Apache-2.0 | C | Low | Reliability |
| Security | Mika IrreversibleDetector + Ghost side_effects + AutoGLM takeover | as above | Apache-2.0 / MIT | C | Medium | Lexicons are heuristic |
| Android compatibility | Mika | — | — | Reference architecture | — | Only native peer |

## 4. License compatibility report

Our repository is open source; the only constraints are attribution and avoiding copyleft code.

| Component | Class | Notes |
|---|---|---|
| Mika `UtteranceDetector` onset logic | **B** (Apache-2.0, attribution) | Ported and modified; header credit + `NOTICE` entry added. |
| Mika ChangeWait, RefStabilizer, IrreversibleDetector, ScreenReader | **C** | Algorithms re-implemented in our own code; no source copied. |
| Mika PRoot / talloc / Alpine rootfs | **D** | GPL/LGPL executables; not used. |
| Mobile-Agent-E reflector/shortcuts, mobile-use loop detection | **C** (MIT) | Re-implemented in Kotlin. |
| Ghost skill schema fields | **C** (MIT) | Field vocabulary reused; no code copied. |
| AndroidWorld action vocabulary | **C** (Apache-2.0) | Names aligned for interoperability. |
| mobile-mcp element text format | **C** (Apache-2.0) | Format idea only. |
| OpenClaw echo-transcript filter | **C** (MIT) | Re-implemented. |
| android-vad WebRTC/Silero, Silero VAD | **A** (MIT / BSD-3) but **deferred** | Needs JitPack or NDK + ONNX Runtime; interface left open. |
| Open-AutoGLM / AutoGLM-Phone-9B weights | **D for weights** in-app | Weights are separate; any vision provider is optional and remote. |
| ADB-based components of all host agents | **D** (technically unsuitable) | Need shell UID. |

No source was copied from any project except the Mika onset detector, which is Apache-2.0 and
attributed.

## 5. Native Android feasibility

| API | Status | Use |
|---|---|---|
| `AccessibilityService` + `AccessibilityNodeInfo` | Direct | Screen tree, node actions, `dispatchGesture`, global Back/Home/Recents. Requires explicit user enablement in Settings; Play policy requires a prominent disclosure. |
| `AccessibilityService.takeScreenshot` (API 30+) | Direct | Screenshot fallback without MediaProjection. |
| `MediaProjection` | Possible, not needed | Requires a foreground service + per-session consent; avoided. |
| `SpeechRecognizer` | Direct (already used) | Cannot run reliably while TTS plays (OpenClaw finding) — used only after barge-in detection. |
| `AudioRecord` (`VOICE_COMMUNICATION`) + `AcousticEchoCanceler` + `NoiseSuppressor` | Direct | Barge-in monitor. AEC quality is device-dependent; effects are attached only when `isAvailable()`. |
| `TextToSpeech` | Direct | Unfinished-utterance tracking enables resume after a false barge-in. |
| `AudioManager` | Direct | Focus (ducking), headset detection (relaxed thresholds when output is not the speaker). |
| Foreground service | Not required for M1 | Agent runs only while the app is visible or the accessibility overlay is shown. |
| Background autonomous execution | **Not implemented** | Out of scope and policy-sensitive; tasks require the user to start them. |
| `adb shell input`, `uiautomator`, `screencap`, ADB keyboard | **Unsuitable** | Shell UID only. |
| Root / hidden APIs | **Rejected** | Security and Play policy. |

## 6. Proposed architecture

```
                       ┌──────────────────────── Voice (existing, extended) ───────────────────────┐
 Mic ─ AudioRecord(VOICE_COMMUNICATION) ─ AEC/NS ─ SpeechOnsetDetector ─┐                          │
                                                                        ▼                          │
 SpeechRecognizer ◄── (only after release) ─── ConversationEngine (single command loop, ids) ──── TTS (SpeechGate)
                                                    │  barge-in: hold → confirm/reject → cancel/resume
                                                    ▼
                                     ChatGptConversationModel ── ChatGptPlanClient (unchanged auth)
 ┌──────────────────────────────── Agent ───────────────────────────────────────────────────────────┐
 │ TaskRunner (TaskState machine) ── Planner (provider-independent: ChatGPT text planner)           │
 │      │            ▲                                                                              │
 │      ▼            │ ScreenState (compact)                                                        │
 │ ToolRegistry ─ ActionValidator ─ RiskClassifier ─ ApprovalGate ─ ActionExecutor ─ UiSettler      │
 │      │                                                      │           │                         │
 │   Skills          AuditLog / ExecutionTrace                  │     AccessibilityActionPerformer    │
 │   Memory (prefs, app knowledge, episodes)                    └── ScreenReader (AccessibilityNodeInfo│
 │                                                                   → RawNode → ScreenState)        │
 │ VisionProvider (optional; used only when TreeQuality is poor)                                    │
 └───────────────────────────────────────────────────────────────────────────────────────────────────┘
```

Design rules: everything except thin Android adapters is pure Kotlin and JVM-tested; the model only
ever produces typed, validated `AgentAction` JSON (no code); every action passes risk
classification; HIGH risk requires explicit approval; every step is traced and audited; tasks are
cancellable at every suspension point; the accessibility overlay shows "Agent active — Stop".

## 7. Existing-code audit

| File | Verdict |
|---|---|
| `ChatGptPlanClient.kt`, `TokenVault.kt` | **Retain unchanged** (auth). Additive only: response-model metadata. |
| `ResponsesStream.kt` | Retain; additive `response.model` parsing. |
| `voice/engine/*` | Retain; extend engine with barge-in (no second state machine). |
| `voice/stt/*`, `voice/tts/*` | Retain; `SpeechOutput` gains `interrupt()` and `isSpeaking`. |
| `voice/model/*` | Retain; expose served model from metadata. |
| `ui/auth/AuthPocScreen.kt` | Retain unchanged. |
| `ui/voice/*`, `MainActivity.kt` | Modify: barge-in toggle/metrics, agent entry point. |
| `AndroidManifest.xml` | Modify: accessibility service declaration. No new dangerous permissions. |

## 8. Roadmap (this delivery)

1. Barge-in: `BargeInMonitor` (AudioRecord + AEC/NS + ported onset detector), `SpeechGate`
   hold/resume, engine confirm/reject with session/turn ids, stop-phrase stripping, metrics, tests.
2. Perception: `RawNode` → `ScreenState`, compact serializer, fingerprint, tree quality.
3. Actions: typed `AgentAction` (AndroidWorld-aligned), validator, executor with settle/verify,
   bounded retries, timeouts, cancellation.
4. Agent: `TaskState` machine, planner provider interface + ChatGPT planner, loop detection,
   approval gate, audit trail, human takeover.
5. Memory, skills (built-in "check connected Wi-Fi"), tool registry.
6. UI: accessibility disclosure/consent, task screen, overlay stop control, approval dialog.

## 9. Risks

| Risk | Mitigation |
|---|---|
| Platform AEC weak on some devices → false barge-ins | Strict thresholds while audible, echo-floor calibration, soft interrupt with resume, escalating strictness, auto-disable after repeated false positives, tap fallback. |
| Speech said during detection + recognizer start (~0.5–0.8 s) is lost | "Stop, …" pattern unaffected; documented. Future: feed pre-roll via `EXTRA_AUDIO_SOURCE` (API 33+). |
| Plan-usage endpoint may reject images | Vision provider optional and off by default. |
| Lexicon risk classifier misses an outward action | HIGH-risk defaults for unknown outward verbs in messaging/payment apps; approvals; audit. |
| Play policy for AccessibilityService | Prominent disclosure, user-initiated tasks only, no background automation. |
| No device or emulator in CI | JVM tests for all logic; device checklist; no device results claimed. |
