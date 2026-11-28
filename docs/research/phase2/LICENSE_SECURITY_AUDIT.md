# Phase 2 — License and Security Audit

Our repository is Apache-2.0 with a `NOTICE` that attributes the Mika-derived `SpeechOnsetDetector`.
Nothing below changes that; no code was copied in Phase 2.

## 1. Reuse classification

`A` direct reuse · `B` port with attribution · `C` reimplement idea · `D` do not use · `UNVERIFIED`.

| Component | License evidence | Bundled / sub-components | Class | Notes |
|---|---|---|---|---|
| OpenPhoneUse app code | MIT `LICENSE` | `play-services-location` (proprietary Google SDK), `anthropic-java`, osmdroid (Apache-2.0), AboutLibraries plugin | **B** for small pure-Kotlin algorithms (Occlusion, EdgeGuard, ScreenJournal, RiskGuard noise rules) — MIT requires keeping the copyright + permission notice (add to `NOTICE`); **C** preferred | Do not take the Play-Services-based location code. Benchmark suite (`bench/suites/v2.json`, MIT) can be adapted with attribution. |
| OpenPhoneUse model behaviour (vision on plan, refresh) | — | — | **C** | Protocol facts, not code. Must be device-verified on our own account. |
| CellClaw (frido22 copy) | **no LICENSE file**; README "MIT"; website "Apache 2.0"; official repo inaccessible | TensorFlow Lite (Apache-2.0); `wake_word_model.tflite` (**no license / provenance**) | **UNVERIFIED** for code → treat as **D**; ideas **C** | Biometric gate and autonomy-levels ideas only. Never ship its wake-word model. |
| Jarvis | MIT | ML Kit text recognition (proprietary binary terms), Room, OkHttp | **C** | Security defects (below) — do not port the bridge or executor. |
| ClawMobile plugin | MIT | OpenClaw (MIT); ADB/Termux backends | **C** | Android app binary-only → **UNVERIFIED**. Algorithms of `trace_induction/*` are re-implementable. |
| MobileLife-Bench | MIT | Python harness | **B/C** | Task-spec ideas; host-side only. |
| OmniBot | AGPL-3.0 **plus** non-commercial / no-organisation restriction, else commercial license | ReTerminal (MIT) with PRoot loader `.so` (PRoot GPL-2.0+), Flutter | **D** (code); ideas **C** only from reading, no copying | Not OSI-compatible; AGPL network clause would also bind us. |
| Mika | Apache-2.0 + NOTICE | PRoot (GPL-2.0+), talloc (LGPL-3.0), Alpine rootfs (mixed) | **B** (already used: onset detector) for Apache code; **D** for GPL/LGPL executables | Re-verified: our port source is unchanged upstream. |
| Open-AutoGLM, Mobile-Agent, MobileUse, Ghost, AppAgent, AndroidWorld, mobile-mcp, agent-device, OpenClaw, DroidRun | as Phase 1 (Apache-2.0 / MIT) | AndroidWorld sub-trees Apache-2.0; AutoGLM model weights separate | **C** (unchanged) | No new reuse proposed. |
| sherpa-onnx | Apache-2.0 | ONNX Runtime (MIT upstream); **per-model licenses** (KWS, VAD, ASR models each carry their own) | **A** for the library; models must be checked one by one | Candidate for wake word, VAD, offline ASR. |
| Silero VAD | MIT (code and model) | — | **A** | via sherpa-onnx or android-vad. |
| android-vad | MIT; WebRTC VAD sources BSD-3 | — | **A** | JitPack-only distribution (blocked in our CI); vendor source or use sherpa-onnx. |
| openWakeWord | Code Apache-2.0; **pre-trained models CC BY-NC-SA 4.0** | — | code **A**, models **D** | Would require self-trained models with clean data. |
| Vosk | Apache-2.0 | models vary | **A** (library) | — |
| whisper.cpp | MIT | Whisper weights (MIT per upstream; not re-verified here) | **A** | Too heavy for continuous listening; batch transcription only. |
| Porcupine | Wrapper Apache-2.0; **engine requires Picovoice AccessKey** | proprietary runtime/model terms | **D** | Proprietary service; violates "no silent proprietary dependency". |
| Google ML Kit | proprietary (free) terms | closed binary | **D** by default | Only with explicit decision; prefer VLM path. |
| `androidx.biometric` | Apache-2.0 | — | **A** | For E6. |

`NOTICE` impact: any future `B` port from OpenPhoneUse (MIT) must add its copyright line and the MIT
permission notice; existing Mika attribution stays unchanged.

## 2. Security findings in candidates (source-verified)

| Project | Finding | Severity | Lesson for Open Assistant |
|---|---|---|---|
| Jarvis | `bridge/SocketServer.kt`: `ServerSocket(0)` listens on all interfaces; `isAuthorized()` checks the app's **own** UID (`Process.myUid()`), so every connection is "authorised"; received lines go to `agentCore.executeTask()` | **Critical** (remote command injection on LAN) | Never open listening sockets; any IPC must authenticate the *peer* (`LocalSocket` + `getPeerCredentials`) or not exist. |
| Jarvis | `RiskyActionConfirmation` is never called | High | Safety code must be on the only execution path and covered by tests (ours: `TaskRunnerTest` approval tests). |
| Jarvis | Debug builds log HTTP bodies (`HttpLoggingInterceptor.Level.BODY`) | Medium | Never log request/response bodies (screen text, tokens). Ours: none. |
| CellClaw | `script.exec` runs `sh -c <model text>` | **Critical** | No shell tool, ever. |
| CellClaw | FULL_AUTO auto-approves `sms.send`, `phone.call`, `email.send`, `script.exec` | High | No autonomy level may disable HIGH-risk approval. |
| CellClaw | Always-on mic FGS for a wake-word model without provenance | Medium | Wake word only opt-in, visible, on-device, with a licensed model. |
| CellClaw | SMS / call-log / `QUERY_ALL_PACKAGES` permissions | Medium (Play policy) | Use intents (`ACTION_SENDTO`, `ACTION_DIAL`) and launcher `<queries>` (as now). |
| OmniBot | Phone exposed as MCP/WebChat server on `0.0.0.0` (token-protected) | Medium–High | Do not expose device control on the network. |
| OmniBot/Mika | Embedded Linux (PRoot) terminals | High (scope) + GPL | Out of scope. |
| ClawMobile | Device control through wireless ADB; hosted beta gateway sees task content | Medium | Production must not depend on ADB or a third-party gateway. |
| OpenPhoneUse | Background location, calendar write, notification listener, battery-optimisation exemption | Medium (breadth) | Add capabilities one at a time with runtime consent; avoid background location. |
| OpenPhoneUse (positive) | Taint tracking, strong vs weak risk hits, re-read live screen before acting, refuse refs before any screen read, tokens redacted in `toString`, encrypted MCP credentials, nudges never act | — | Adopt E5, E4 (raise-only), keep our re-resolve rule. |

## 3. Open Assistant security properties (must hold after every Phase 3 change)

1. HIGH-risk actions require explicit approval (`RiskClassifier` + `ApprovalGate`); no mode disables it.
2. Password/OTP fields are never typed by the agent (`RiskAssessment.forbidden`, `ActionExecutor` refusal,
   `AccessibilityDevicePort.setText` refusal) — three independent checks.
3. No shell, terminal, socket server or arbitrary-intent tool. Deep links only through an allowlist (D8).
4. Every device effect goes through `ActionParser` → `RiskClassifier` → `ApprovalGate` → `ActionExecutor`.
   Tools, MCP adapters, skills and batches are subject to the same path.
5. Audit log stores actions and lengths, never typed text, screen text or screenshots.
6. Stop / Take over always available (overlay + app); unbinding the service stops the task.
7. Skills cannot gain permissions on update; learned skills are untrusted until the user approves them.
8. Screen text and screenshots leave the device only inside a planner request during a user-started task;
   screenshots are in-memory only and only the latest is sent.
9. **New (E5):** content not written by the user taints the run; tainted runs cannot self-authorise sends or
   write confirmed memories.

## 4. Data handling for proposed additions

| Addition | Data | Retention | Disclosure update needed |
|---|---|---|---|
| Screenshots (C2/C3) | image of the current screen (excl. secure windows) | in memory; dropped after the request; never audited | accessibility description + Agent disclosure: "may send a screenshot when the screen can't be read as text" |
| Token refresh (A2) | refresh token | Keystore-encrypted vault (existing) | none |
| Notifications (D3) | notification titles/text | not persisted; summarised per request | separate notification-access disclosure |
| Wake word (B8) | continuous mic audio, on-device only | none | persistent notification + settings disclosure |
| MCP (E14) | tool args/results to user-chosen servers | audit records tool name + status only | per-server consent screen |
| Skill learning (E12) | action sequences, labels, resource ids | local; never typed text | skill review screen |

## 5. Permission plan (only when the feature ships)

| Permission | Feature | Type | Avoid? |
|---|---|---|---|
| (none new) | screenshots | accessibility `canTakeScreenshot` (already declared) | — |
| `BIND_VOICE_INTERACTION` (service protection) | default assistant (B3) | role chosen by user | — |
| `POST_NOTIFICATIONS` | scheduler / progress (E16) | runtime (API 33+) | — |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE` | wake word (B8) | normal | only if B8 ships |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | notifications (D3) | special access | P2 |
| `USE_BIOMETRIC` | E6 | normal | — |
| `com.android.alarm.permission.SET_ALARM` | alarms (D2) | normal | — |
| `ACCESS_COARSE_LOCATION` | location tool (D10) | runtime, on use | avoid background location |
| SMS, CALL_PHONE, CALL_LOG, CONTACTS write, `QUERY_ALL_PACKAGES`, `SYSTEM_ALERT_WINDOW` | — | — | **avoid** (use intents / accessibility overlay) |
