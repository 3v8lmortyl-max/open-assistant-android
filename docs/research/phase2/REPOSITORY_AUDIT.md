# Phase 2 — Repository Audit

Audit date: 2026-11-28. Every repository was shallow-cloned and its source read; commit SHAs are
the HEAD inspected. "Verified" means seen in source code, not in a README. Nothing was built or run
on a device; no APK from any candidate was installed.

## 0. Open Assistant baseline (verified first)

| Item | Result |
|---|---|
| Branch | `feature/voice-engine`, local = remote = `23fb520c95cfe88dcaffcbd73bf52216003954f6` |
| `main` | `2a2a340a8407e6d114e23cee7d2f559709ebecd5` (untouched) |
| Working tree | clean (no uncommitted changes, no stashes) before this audit |
| CI | Run #12 (`46113699685`) is the latest run; conclusion **success** |
| JVM unit tests | `gradle clean :app:testDebugUnitTest` → **130 tests, 0 failed, 0 skipped**; 130 `@Test` annotations in `app/src/test` — matches the documented count |
| Instrumentation / emulator / device tests | none exist |

Per-suite: ConversationEngineTest 27, BargeInTest 16, ActionTest 16, TaskRunnerTest 15,
SentenceChunkerTest 12, AgentSupportTest 10, ScreenModelTest 9, SpeechOnsetDetectorTest 9,
SafetyTest 8, ResponsesStreamTest 5, SpeechGateTest 3.

## 1. Group A — newly identified candidates

### 1.1 OpenPhoneUse — **verified, highest value**

| | |
|---|---|
| Repository | https://github.com/joungminsung/openphoneuse (URL in brief correct; GitHub name case-insensitive) |
| Commit | `54a3ef025dabc8524028506b2cf7204096a8de24` (2026-11-23), branch `main` |
| License | MIT (root `LICENSE`, © 2026 joungminsung) |
| Languages | Kotlin 464 files, Python 4 (benchmark runner) |
| Runtime | **Fully on the device**: one AccessibilityService, no PC/ADB/root/Shizuku. The benchmark harness (`bench/run.py`) uses ADB from a host; the app does not. |
| Min SDK | Android 11 (README badge; screenshot via `AccessibilityService.takeScreenshot`) |
| Tests | 178 test files; **1,576 `@Test`** in `app/src/test` (README badge says 1,351 — stale). Instrumentation tests present. |

Architecture (source paths under `app/src/main/java/com/phoneuse/`):
- **Auth** `auth/PlanAuth.kt` — same Sign in with ChatGPT open-source flow as ours: `dynamic_agent_client`,
  scope `openid profile email offline_access resource.invoke chatgpt.tokens.use.direct`, resource
  `https://api.openai.com/v1`, loopback + PKCE (`Pkce.kt`, `LoopbackServer.kt`). **Implements token refresh**
  (`refresh()`, lines ~224–237: `grant_type=refresh_token`, `client_id`, `refresh_token`, `resource`; refresh
  token rotates) and **revocation** at the discovery `revocation_endpoint`. Tokens redacted in `toString`.
- **Model** `model/OpenAiResponsesClient.kt` — Responses API with function calling and **`input_image`
  data-URL images** (lines ~379, ~397–410). `ClaudeClient.kt`, `ChatCompletionsClient.kt` for API-key providers.
- **Screen** `service/AccessibilityTreeReader.kt`, `screen/TreeCompressor.kt` (≤300 elements, numbered lines),
  `screen/Occlusion.kt` (tap only the part of an element not covered by a higher window), `service/EdgeGuard.kt`
  (keep injected touches out of system gesture strips), `service/IdleWaiter.kt` (settle policy incl. "animated"
  cap), `agent/ScreenJournal.kt` (older screens → one-line digests; revisit detection ignoring digits).
- **Screenshot** `service/AccessibilityDeviceController.kt` `markedScreenshot()`: hides own overlay during capture,
  retries once on `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT` after 350 ms, long edge ≤ **1280 px**, JPEG **q70**,
  optional set-of-marks painting (`MarkPainter`); `null` on secure (FLAG_SECURE) screens. `AgentLoop.addImage()`
  replaces every earlier screenshot in the context with `[earlier screenshot omitted]`.
- **Agent** `agent/AgentLoop.kt` (tool-calling loop), `ToolExecutor.kt` (re-reads the live screen before each
  screen tool; refuses element numbers chosen before any screen was seen), `ScreenWatch.kt` (start the model
  call on a quick settle, restart if the screen changes), `PlanModule.kt` (`update_plan` checklist),
  `delegate` tool to a helper model with the same safety checks.
- **Safety** `risk/RiskGuard.kt` (MONEY/SECURITY/DELETE/SEND/CHANGE keyword classes, CJK + English with word-boundary
  rules and noise exclusions such as "Your orders"), `agent/RiskJudge.kt` (the acting model declares risk inline; it
  can *add* risk and clear *weak* keyword hits, never strong ones), `agent/ConfirmPolicyGate.kt` (MONEY/SECURITY/DELETE
  always confirm; SEND/CHANGE switchable only if `user_authorized`), `agent/FixedSend.kt` (a saved routine message may
  skip confirmation only if the live screen shows exactly that recipient and body), **taint tracking**
  `ToolExecutor.markThirdParty()` — once any text the user did not write enters the run, `user_authorized` stops
  counting and memory writes downgrade to "guess".
- **Memory** `memory/SqliteMemoryStore.kt` (SQLite FTS), `MemoryRanker.kt`, `MemorySecrets.kt` (refuses secrets),
  `AppTips.kt` (per-app successful step lists, never typed text).
- **MCP** `mcp/McpClient.kt`, `McpOAuth.kt`, `McpRegistry.kt` — remote MCP client; tools exposed as
  `mcp__<server>__<tool>`; honours `readOnlyHint`/`destructiveHint`; tokens stored encrypted.
- **Voice/assist** `assist/PhoneUseVoiceService.kt` (**`VoiceInteractionService`** — can be the default assistant,
  invoked by long-press Home/Power), `voice/VoiceRecognizer.kt` (SpeechRecognizer with session counter),
  `app/ReadAloud.kt` (TTS). **No AudioRecord, AEC, VAD, wake word or barge-in.**
- **Proactive** `proactive/ProactiveEngine.kt` / `ProactiveSystem.kt` (nudges: quiet hours, daily cap, back-off; a
  nudge **never runs the agent** — the user taps it), `routine/*` (alarms, geofences, boot), widgets (Glance).

Permissions (manifest): INTERNET, RECORD_AUDIO, WAKE_LOCK, POST_NOTIFICATIONS, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
FINE/COARSE/**BACKGROUND** location, USE_EXACT_ALARM, READ/WRITE_CALENDAR, ACCESS_NOTIFICATION_POLICY, SET_ALARM,
READ_MEDIA_IMAGES, SET_WALLPAPER, RECEIVE_BOOT_COMPLETED, BLUETOOTH_CONNECT, network/Wi-Fi state; a
NotificationListenerService. A manifest comment says SMS/call/contacts permissions are deliberately omitted because,
next to accessibility, they make Samsung phones block the app.

Dependencies: Compose, OkHttp 5, DataStore, WorkManager, Glance, osmdroid, **`play-services-location`
(proprietary Google)**, `anthropic-java`, kotlinx-serialization.

Benchmark: `bench/suites/v2.json` 31 graded tasks (setup shell commands + rubric), `bench/run.py` drives an
emulator over ADB, `bench/reports/2026-11-03-v2-final.md`. The README's **94.5/100** is self-reported from one run on
an emulator; not reproduced here.

Limitations / observations: large permission surface; proprietary Play Services dependency; Korean-first strings;
the benchmark depends on ADB and a debug broadcast.

### 1.2 CellClaw — **official source not accessible; public copy audited**

| | |
|---|---|
| Website | https://cellclaw.com (source: `JordanTheJet/cellclaw-website` @ `4be67069`, homepage field = cellclaw.com) |
| Official source (from website links) | `github.com/jordanthejet/cellclaw` — **not found / not accessible** (add_repo: no access; `git ls-remote` requires credentials ⇒ private or deleted). The skills registry README links `github.com/cellclaw/cellclaw` — also **not accessible**. |
| Public copy audited | https://github.com/frido22/cellclaw @ `40e019eff3cb54f45fbbdb2bd0ed612ae3ea9eca` (2026-02-25). Not a GitHub fork; **last commit authored by JordanTheJet**; README text matches the website (33 tools, autonomy levels). Treated as a snapshot of CellClaw, not the maintained official repo. |
| Name ambiguity | `wangz1lu/CellClaw` (MIT) is an **unrelated** bioinformatics assistant built on OpenClaw; `danielmourexxx-ux/Cellclaw-android` is empty (208 KB, no source); `chuenfaiy/cellclaw` unrelated. |
| License | **Conflicting and unverifiable**: the copy has **no LICENSE file**; its README says "MIT" under `## License`; the website says "open source under Apache 2.0" and links a LICENSE in the inaccessible official repo. ⇒ **UNVERIFIED** |
| Languages | Kotlin 108 files (Hilt, Room, TensorFlow Lite) |
| Runtime | Fully on device: foreground service + AccessibilityService + NotificationListener + overlay; **API keys** (Anthropic, OpenAI, Gemini, OpenRouter) stored with Android Keystore (`config/SecureKeyStore`). |
| Tests | 27 test files, 146 `@Test` (unit + androidTest) |

Verified source (`app/src/main/kotlin/com/cellclaw/`):
- **Wake word** `wakeword/WakeWordDetector.kt`, `MfccExtractor.kt`, `WakeWordService.kt`: TFLite CNN on 13×150 MFCC
  windows (1.5 s @16 kHz), threshold 0.85, NNAPI; runs in an **always-on microphone foreground service**. Model
  `assets/wake_word_model.tflite` trained for "CellClaw" only; **no training data, model card or license** in repo.
- **Tools** `tools/*` — 23 tool classes (messaging, SMS, phone, contacts, calendar, camera, files, location, browser,
  email, sensors, notifications, scheduler, screen capture, vision) including **`ScriptExecTool` (`script.exec`):
  `ProcessBuilder("sh","-c", command)`** — arbitrary model-chosen shell commands.
- **Autonomy** `agent/AutonomyPolicy.kt`: FULL_AUTO ("All actions auto-approved"), BALANCED, CAUTIOUS. In FULL_AUTO
  `sms.send`, `phone.call`, `email.send`, `script.exec` run without asking.
- **Approval** `approval/BiometricGate.kt` (BiometricPrompt BIOMETRIC_STRONG) — good idea.
- **Memory** `memory/SemanticMemory.kt` — despite the name, key/value facts with text search; **no embeddings**.
- **Scheduler** Room + WorkManager (`scheduler/*`); "heartbeat" proactive checks (`agent/Heartbeat*`).

Permissions: SMS read/send/receive, CALL_PHONE, READ_CALL_LOG, contacts read/write, calendar, fine location,
camera, storage, SYSTEM_ALERT_WINDOW, FGS special-use + microphone, BODY_SENSORS, RECORD_AUDIO,
**QUERY_ALL_PACKAGES**, biometric. Several are Play-restricted (SMS/Call Log, QUERY_ALL_PACKAGES).

### 1.3 Jarvis — `tokenarc/open-jarvis` — **verified; claims exceed implementation**

| | |
|---|---|
| Repository | https://github.com/tokenarc/open-jarvis @ `04873998933830ce582018fe4664ebce5ec64d2f` (2026-04-25) |
| Identity | README title "OPEN JARVIS", package `com.openjarvis`; matches the brief. Many unrelated "Jarvis" projects exist; only this one was audited. |
| License | MIT (© 2024 TokenArc) |
| Languages | Kotlin 73 files, ~10.2k lines; **12 `@Test`** |
| Runtime | On device (AccessibilityService, overlay, foreground service), API-key providers (Groq, Gemini, Anthropic, OpenRouter, custom). Optional Termux bridge. |

README marks 25 features "✅ Live". Source check:
- **Local model (offline)** — `local/ModelManager.kt` downloads GGUF files (Gemma 2 2B, Phi-3 mini, Llama 3 8B) but
  `loadModel()` only changes a state flag; there is **no inference engine, JNI or native library** in the repo. Claim
  not implemented.
- **Risky Action Confirmation** — `agent/RiskyActionConfirmation.kt` exists but is **never referenced** from the agent.
- **Termux bridge** `bridge/SocketServer.kt`: `ServerSocket(0)` (binds all interfaces) and `isAuthorized()` checks
  `Process.myUid()` — the app's **own** UID, always true — then passes any received line to `agentCore.executeTask()`.
  ⇒ any peer that can reach the port can command the agent. **Security defect.**
- **OCR** — Google ML Kit `text-recognition` (proprietary binary, free).
- **VAD** — `voice/AndroidSTTEngine.kt` silence threshold on RMS (`SILENCE_THRESHOLD = 500`), not a VAD model.
- **Memory "Graphify"** — Room-backed graph of nodes; pattern counting.
- API keys are stored with `EncryptedSharedPreferences` (AES-256-GCM). Debug builds log full HTTP bodies
  (`HttpLoggingInterceptor.Level.BODY`), which would include prompts with screen text.

### 1.4 ClawMobile — **verified plugin; Android app is closed source**

| | |
|---|---|
| Repository | https://github.com/ClawMobile/ClawMobile @ `e15557122d95afbe3f91e2cd3300068760826f95` (2026-09-15); org also has `MobileLife-Bench` and a website repo. Paper: ACM DL 10.1145/3805621.3807655 (not read). |
| License | MIT (plugin, installer, docs) |
| Languages | TypeScript 38 files (~20k lines), 0 Kotlin/Java |
| Android app | Distributed **only as release APKs** (invitation beta); **no Android source in any public ClawMobile repo** ⇒ UNVERIFIED |
| Runtime | OpenClaw plugin running in Termux on the phone, controlling the device through **ADB** (`backends/adb.ts`, wireless ADB) plus image/OCR backends; hosted "ClawMobile Beta" gateway processes task content for invited testers. |
| Tests | 0 `*.test.ts` in the plugin |

Verified source (`openclaw-plugin-mobile-ui/src/`):
- **Demonstration → skill** pipeline `recording/recorder.ts`, `recording/parser.ts`, `trace_induction/generalize.ts`,
  `promote.ts`, `evolve.ts`, `fastpath.ts`, `repair.ts`, `feedback.ts`:
  - `evolve.ts validateMerge` rejects merging traces with a different intent or app package; warns on parameter and
    procedure-shape differences.
  - `mergedStability()` classifies each anchor by observation count and normalised position variance
    (`stable_multi_trace` ≤ 0.035–0.04, `semi_static`, `contextual`, `observed_once`).
  - `validateEvolvedSkill` requires coordinates in [0,1] and warns with < 2 source traces; backups and evidence kept.
  - `fastpath.ts runSkillFastPath` returns `fallback_required` when a step does not verify.
- Own docs (`docs/status-and-limitations.md`): generated skills are preview, work best on the same device/app
  version/start state; dynamic lists fall back to model-guided execution; ADB control needs developer options.

### 1.5 OmniBot — `omnimind-ai/OmniBot` — **verified; license blocks reuse**

| | |
|---|---|
| Repository | https://github.com/omnimind-ai/OmniBot @ `6dcb15ee19e1465d8fa10a9a6f6db449259115c7` (2026-11-28); README links also use the name "OpenOmniBot" |
| License | **"Segmented dual licensing"**: AGPL-3.0 only for non-commercial personal/education/research use, "禁止用于任何组织" (no use by any organisation); otherwise a commercial license. AGPL plus extra restrictions ⇒ **not OSI open source**; incompatible with our Apache-2.0 repo. `ReTerminal/` is MIT (© Rohit Kushvaha) and ships PRoot loader `.so` files (PRoot is GPL). |
| Languages | Kotlin 940, Dart 655 (Flutter UI), Java 51, Python 56, TS 33 |
| Runtime | On device; Kotlin modules `accessibility`, `assists`, `androidgui`, `omniflow-android`, `baselib`, Flutter `ui`, embedded Alpine/PRoot terminal. |
| Tests | Extensive (`app/src/test/.../agent/runtime` 67 files, MCP, memory, voice, omniflow tests) |

Verified source: `app/.../mcp/AndroidDeviceMcpServer.kt`, `McpServerManager.kt` — exposes the **phone as an MCP
server** with Ktor CIO bound to **`0.0.0.0`** (LAN) and a bearer token (encrypted at rest, timing-safe compare);
`RemoteMcpClient.kt` (SSE, cancellation tests); `agent/workspace/memory/*` (short/long-term memory with an embedding
index); `omniflow-android` (function replay, VLM plugin with step caps); scheduled tasks; personal-context tools
(calendar, contacts, notifications, SMS, call history).

## 2. Group B — previously researched (re-verified at current HEAD)

| Project | Phase 1 HEAD | Current HEAD (2026-11-28) | Status | Re-check |
|---|---|---|---|---|
| Open-AutoGLM | `86f5538` | `86f55382982f` | unchanged | Phase 1 findings stand |
| Mobile-Agent | `c4cd0a8` | `c4cd0a8f9dde` | unchanged | stand |
| MobileUse | `babec07` | `babec07fd0e5` | unchanged | stand |
| **Mika** | `4815c99` | **`82e2bc59d823`** | changed | `UtteranceDetector.kt` (our port source), `ChangeWait.kt`, `IrreversibleDetector.kt` **byte-identical**; `ScreenReader.kt` changed (hash helper refactor, list detection). New commits add Groq-Whisper/OpenAI transcription and self-hosted ASR options. License still Apache-2.0. |
| Ghost in the Droid | `8974838` | `8974838fd74c` | unchanged | stand |
| AppAgent | `2c19004` | `2c1900422caf` | unchanged (last commit 2025-03) | stand; low maintenance |
| AndroidWorld | `55ddaf5` | `55ddaf5edc6f` | unchanged | stand |
| Mobile MCP | `6747dff` | `6747dff92f61` | unchanged | stand |
| **Agent Device** | `f0b3cb6` | **`fc50f31d3870`** | changed | prefetch flags in `AccessibilityNodeReads.java` still present; MIT |
| **OpenClaw** | `9a63b7f1c` | **`afec087e00b6`** | changed | `TalkModeManager.kt` still ships interrupt-on-speech **off by default** (OEM audio conflicts) and the same echo-containment check; MIT |
| DroidRun | `e340042` | `e34004270a9d` | unchanged | Python host + Portal APK (package `mobilerun`) |
| Android VAD | `1b006d0` | `1b006d0aaf8f` | unchanged | MIT; WebRTC VAD BSD-3; JitPack distribution |
| Silero VAD | `446da2a` | `446da2ad95fc` | unchanged | MIT (code and model) |

## 3. Additional components and benchmarks examined

| Project | Commit | License (verified file) | Relevance |
|---|---|---|---|
| k2-fsa/sherpa-onnx | `4ef1e51d7f17` (2026-11-28) | Apache-2.0 | Kotlin API: `KeywordSpotter` (open-vocabulary wake phrases, no training), `Vad` (Silero), `OnlineRecognizer` (streaming ASR), `OnlineSpeechDenoiser`, `Tts`; Android demos `SherpaOnnxKws`, `SherpaOnnxVad`, `SherpaOnnxVadAsr`; F-Droid reproducible-build notes. **Each model has its own license.** |
| dscripka/openWakeWord | `368c03716d1e` (2025-12-30) | Code Apache-2.0; **all pre-trained models CC BY-NC-SA 4.0** (README §License) | Would require training our own models. |
| alphacep/vosk-api | `4ab9821510b4` (2026-10-15) | Apache-2.0 (`COPYING`) | Offline ASR with grammar/keyword mode; Android libs. Models licensed individually. |
| Picovoice/porcupine | `4890e6f3ec6f` (2026-11-12) | SDK wrapper Apache-2.0, but **requires a Picovoice AccessKey** (account; vendor terms) | Proprietary runtime dependency. |
| ggml-org/whisper.cpp | `79b11911d9d3` (2026-11-26) | MIT | On-device Whisper; heavy for continuous use. |
| ClawMobile/MobileLife-Bench | `5e7e061eb375` (2026-11-14) | MIT | Real-device benchmark: G1 phone state/data, G2 app workflows, G4 memory; verifies observable state; host-side harness. |
| JordanTheJet/cellclaw-skills | `4eb0f79f145f` | none | Community markdown skills for CellClaw (instructions, not code). |

Not cloned (stated from public knowledge, **not re-verified here**): Google ML Kit (proprietary binary SDK), WebRTC
Audio Processing Module (BSD-3 in Chromium/WebRTC sources), OpenAI Whisper weights (MIT per upstream).

## 4. Summary of runtime classes

| Runs fully on device | With companion / host | Via ADB | Root |
|---|---|---|---|
| Open Assistant, OpenPhoneUse, CellClaw, Jarvis, OmniBot, Mika | ClawMobile (Termux + OpenClaw plugin), Ghost (Python server + portal), DroidRun (host + portal) | Open-AutoGLM, Mobile-Agent, MobileUse, AppAgent, AndroidWorld, mobile-mcp, agent-device, ClawMobile backend, OpenPhoneUse bench harness | none required by any audited project |
