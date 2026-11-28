# Phase 2 — Conflict Analysis

Goal: every responsibility has exactly **one canonical owner** in Open Assistant. New capabilities
plug into that owner; nothing is added beside it.

## 1. Canonical owners

| Responsibility | Canonical owner (existing) | Status | Candidate implementations that would conflict | Decision |
|---|---|---|---|---|
| Microphone / audio capture | `voice.engine.ConversationEngine` (mic hand-off: listen job ⟂ monitor job, cancel-and-join) with `voice.bargein.AudioRecordBargeInMonitor` as the only `AudioRecord` user | in place, JVM-tested (mic ledger) | CellClaw `WakeWordService` (own AudioRecord in an FGS), Jarvis `AndroidSTTEngine` AudioRecord, OmniBot `ChatSpeechRecorder`, OPU `VoiceRecognizer` | Extract an `AudioCoordinator` **out of** `ConversationEngine` only when a third consumer (wake word, pre-roll, alternative STT) is added. It owns the single `AudioRecord`, hands out leases (`Monitor`, `Recognizer`, `WakeWord`) and keeps the existing invariant (≤ 1 active lease, joined before switch). Wake word, VAD and pre-roll become **modes/stages** of this coordinator, never their own capture. |
| Conversation management | `ConversationEngine` (one command loop, `VoicePhase`) | in place | OPU chat loop, OmniBot conversation runtime, Jarvis `VoiceManager` | Keep one engine. Voice-to-agent routing (B4) and the assistant session (B3) **call into** the engine. |
| Speech recognition | `voice.stt.SpeechInput` (Android impl) | in place | OPU `VoiceRecognizer`, alternative engines | Additional engines are `SpeechInput` implementations selected by settings. |
| Text-to-speech | `voice.tts.SpeechOutput` + `SpeechGate` | in place | OPU `ReadAloud`, OmniBot voice | Keep; any agent progress speech goes through the engine's speech path. |
| Planning / reasoning | `agent.task.AgentPlanner` (`PromptPlanner`) | in place | OPU function-calling loop, MAE Manager/Operator/Reflector, Jarvis multi-phase prompt engine, OmniBot runtime | One planner interface. Function calling (A4), plan checklist (E2), vision input (C3), delegation (E18) are **planner features or bounded sub-runs**, not new planners. |
| Task state machine | `agent.task.TaskState` / `TaskRunner` | in place | Jarvis `AgentState`, CellClaw `TaskQueue`, OmniBot agent runtime, ClawMobile runs | One state machine. Persistence (E3), scheduling (E16) and skills create/resume `TaskRunner` tasks. |
| Action schema | `agent.action.AgentAction` + `ActionParser` (AndroidWorld vocabulary) | in place | OPU tool specs (`tap`, `type_text`, `batch`), AutoGLM `do(...)`, CellClaw tool names, MCP tool schemas | Device actions stay `AgentAction`; non-UI capabilities are `ToolRegistry` tools invoked through `AgentAction.UseTool`. Function-calling names map 1:1 onto `AgentAction` and are validated by the same parser rules. |
| Device action execution | `agent.action.ActionExecutor` → `DevicePort` | in place | CellClaw `AppControlTool`, Jarvis executor, ClawMobile fast path, skills' own replays | All device effects (including skill replays and batch steps) go through `ActionExecutor`. A skill "fast path" is just a sequence of executor calls with verification; fallback is the planner. |
| Android device adapter | `agent.android.AccessibilityDevicePort` | in place | — | Screenshot (C2), occlusion (C5), edge guard (C6), prefetch (C8) extend this class. |
| Accessibility service | `OpenAssistantAccessibilityService` (one, with overlay) | in place | none to add | Never add a second accessibility service. `VoiceInteractionService` (B3) and `NotificationListenerService` (D3) are different Android roles, not duplicates; they must not act on the screen themselves. |
| Screen representation | `agent.screen.ScreenState` | in place | OPU `CompressedScreen`, Mika `UiTree`, AutoGLM screenshot-only | One representation; screenshots are an optional attachment referenced by `screenshotReference`, set-of-marks use `ScreenState` refs. |
| Verification / recovery | `ActionExecutor` (A/B/C), `UiSettler`, `LoopDetector`, `TaskRunner` escalation | in place | ClawMobile `repair.ts`, Jarvis "self-healing executor", OPU `ModelRetry` | Extend these (visual verification C12, animated settle C8). No independent retry loops inside tools or skills; tools report failure, `TaskRunner` decides. |
| Risk / permissions | `agent.safety.RiskClassifier` + `ApprovalGate` + `ToolRegistry` `Permission` | in place | OPU `RiskGuard` + `RiskJudge` + `ConfirmPolicyGate`, CellClaw `AutonomyPolicy`, Jarvis `RiskyActionConfirmation` | One policy. Taint (E5), model-declared raise-only risk (E4) and biometric confirmation (E6) are inputs/extensions of this policy. No autonomy "levels" that disable HIGH-risk approval. |
| Tool registry | `agent.tools.ToolRegistry` | in place | OPU `ToolRegistry` + `McpRegistry`, CellClaw `ToolRegistry`, OmniBot plugin host | One registry. MCP tools become `Tool` adapters (E14); plugins/skills register into it. |
| Memory | `agent.memory.MemoryStore` (+ `SensitiveDataFilter`) | in place (JSON file) | OPU SQLite FTS, CellClaw Room `MemoryDb`, Jarvis Graphify, OmniBot embedding store | One `MemoryStore` interface and one database. SQLite (E9) **replaces the storage behind the interface** with a migration; it is not a second store. |
| Skills | `agent.skills.Skill` / `SkillRunner` / `SkillTool` | in place | ClawMobile generated skills, GD skillhub, CellClaw markdown skills, OPU app tips | Learned skills (E12) are `Skill` objects with provenance and trust state, run by `SkillRunner`. App tips (E10) are memory hints, not skills. |
| Audit | `agent.safety.AuditLog` (`FileAuditLog`) | in place | OPU step timings, CellClaw logs | One audit log; metrics (F4) are separate counters that never contain screen text. |
| Background execution | none (by design) | — | CellClaw FGS + heartbeat, OPU routines/nudges, OmniBot scheduler | One `Scheduler` (E16) that only posts notifications; the user's tap starts a `TaskRunner` task. A microphone FGS exists only for an opted-in wake word (B8) and is owned by the audio coordinator. |
| Model access | `ChatGptPlanClient` (+ `ConversationModel`, `TextModel`) | in place | provider clients with API keys | Keep plan-only default. Vision (A3) and refresh (A2) extend the same client. |

## 2. Conflict matrix (explicit checks requested)

| Potential conflict | Where it would come from | Risk if done naively | Resolution |
|---|---|---|---|
| Multiple microphone coordinators | wake word FGS (CC), alternative STT, pre-roll | two `AudioRecord`s → silence/ERROR_AUDIO on many OEMs, privacy indicator stuck, battery | single `AudioCoordinator` with leases; tests extend `MicLedger` invariant (max concurrent = 1) |
| Multiple conversation engines | assistant session (B3), agent voice progress | divergent state, double TTS | session and agent call `ConversationEngine`; agent speech queued through `SpeechGate` |
| Multiple task planners | function calling, manager/operator, delegation | inconsistent validation | one `AgentPlanner`; adapters only |
| Multiple task state machines | scheduler, skills, MCP long tasks | resume/cancel races | only `TaskState`; others create tasks |
| Multiple device action executors | skills fast path, batch, MCP device tools | bypassed verification/approval | everything through `ActionExecutor`; registry refuses device-effect tools that do not delegate to it |
| Multiple memory databases | SQLite FTS beside JSON | split brain | migrate JSON → SQLite behind `MemoryStore` |
| Multiple permission systems | autonomy levels, MCP annotations, skill permissions | silent escalation | `RiskClassifier`+`ApprovalGate` final; MCP hints only raise risk; skill permissions ⊆ granted, cannot grow on update |
| Duplicate tool registries | `McpRegistry`, plugin hosts | bypass of `ToolRegistry.validate` | adapters register into `ToolRegistry` |
| Multiple accessibility services | none planned | Android shows two services; user confusion; Play review | forbidden |
| Conflicting screen representations | OPU numbered lines vs our refs; set-of-marks | ref mismatch → wrong taps | marks are drawn from `ScreenState` refs |
| Different action schemas | tool names vs `AgentAction` | two validators | one mapping table, one parser |
| Duplicate background services | wake-word FGS, scheduler, notification listener | battery, OEM kills | one FGS (audio, opt-in), WorkManager for schedules, listener is passive |
| Independent retry/recovery | skills repair, MCP retries, model retries | retry storms, double sends | `TaskRunner` owns retries; transport retries (HTTP) limited to idempotent reads |
| Approval bypass via "user_authorized" | OPU switchable SEND | model self-authorises after reading injected text | not adopted in P0/P1; any future switch requires E5 taint = false and E7 exact match |
| Auth duplication | OPU `PlanAuth` | second token store | refresh added to existing `TokenVault`/`ChatGptPlanClient` |

## 3. Existing features that must remain unchanged

OAuth/PKCE sign-in, ID-token validation, TokenVault encryption, `verifyInference`, Responses streaming,
`ConversationEngine` state machine and ids, `SpeechGate`, barge-in monitor and detector, `ScreenState`,
`AgentAction` vocabulary, `ActionExecutor` protocol, `TaskState` table, `RiskClassifier` HIGH/forbidden
rules, audit redaction, `SensitiveDataFilter`, overlay Stop / Take over, 130 JVM tests (must keep passing).

## 4. `REPLACE_WITH_EVIDENCE` review

No existing component meets the bar. Closest candidates and why they are `EXTEND`, not replace:
- `JsonFileMemoryStore` — fine at ≤200 items; SQLite is needed for scale and search, but the interface stays.
- `PromptPlanner` JSON output — function calling may reduce invalid outputs, but there is no measured failure
  rate yet; replace only after device data shows JSON parse failures materially worse.
- Energy onset detector — a neural VAD may reduce false triggers, but no device measurement exists yet.
