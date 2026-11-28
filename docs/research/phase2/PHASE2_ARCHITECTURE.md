# Phase 2 — Unified Architecture

Principle: keep every Phase 1 module; add capabilities as extensions of the module that already owns
the responsibility (see CONFLICT_ANALYSIS.md). New boxes below are marked **(new)**.

## 1. Diagram

```
┌──────────────────────────────── 1. Interaction ─────────────────────────────────────────────────┐
│ VoiceAssistantScreen · AgentScreen · AuthPocScreen · AssistSession (new, VoiceInteractionService) │
│ Overlay (Stop / Take over / progress)          Notifications (new: scheduled-task prompts)        │
└───────────────┬───────────────────────────────────────────────────────────┬─────────────────────┘
                │                                                           │
┌───────────────▼──────────── 2. Conversation ─────────────┐   ┌─────────────▼──── 13. Scheduling (new) ──┐
│ ConversationEngine (one command loop, VoicePhase, ids)    │   │ Scheduler: WorkManager/AlarmManager →     │
│  ├ TurnRouter (new): chat turn │ agent task │ voice cmd   │   │ notification → user tap → TaskRunner      │
│  ├ SpeechGate · SentenceChunker                           │   └───────────────────────────────────────────┘
│  └ AudioCoordinator (extracted when needed): ONE AudioRecord, leases:                                │
│       Monitor(barge-in) │ Recognizer(+pre-roll, API33) │ WakeWord(opt-in FGS)                         │
│       stages: AEC/NS effects → SpeechOnsetDetector → [OnsetClassifier: Silero VAD (new, optional)]    │
│  SpeechInput (Android │ alt engines)      SpeechOutput (Android TTS)                                  │
└───────────────┬──────────────────────────────────────────┘
                │ agent task / voice command
┌───────────────▼──────────── 5–6. Planning & task orchestration ─────────────────────────────────────┐
│ TaskRunner (TaskState) — plan → risk → approve → act → verify → reflect                              │
│  ├ TaskPlan checklist (new) · ScreenJournal (new) · checkpoints (new, P2)                            │
│  ├ AgentPlanner ← PromptPlanner (+ function-call adapter, + image input)                             │
│  ├ PerceptionPolicy (new): tree-only │ +screenshot (sparse tree, failed verification, planner request)│
│  ├ LoopDetector · escalation · takeover · cancellation                                               │
│  └ TaskContext.tainted (new): untrusted text seen?                                                    │
└──────┬──────────────┬──────────────────┬──────────────────────┬──────────────────────────────────────┘
       │              │                  │                      │
┌──────▼─────┐ ┌──────▼───────────┐ ┌────▼─────────────────┐ ┌──▼──────────────────────────────────────┐
│12. Safety  │ │ 9. ToolRegistry  │ │10. Skills            │ │11. Memory (MemoryStore)                 │
│RiskClassif.│ │ typed tools      │ │ Skill (precondition, │ │ JSON → SQLite FTS (new impl)            │
│ + declared │ │ ├ device intents │ │  validator, version, │ │ Preference(approved) · AppKnowledge     │
│   raise-only│ │ │ (alarm, dial, │ │  trust state)        │ │ + AppTips (new) · Episode               │
│ + taint    │ │ │  share, panels)│ │ SkillRunner → ActionExecutor              SensitiveDataFilter     │
│ApprovalGate│ │ ├ MCP adapters   │ │ SkillCandidates (new,│ └─────────────────────────────────────────┘
│ + biometric│ │ │ (remote, P2)   │ │  learned, untrusted) │
│AuditLog    │ │ └ skill tools    │ └──────────────────────┘
└──────┬─────┘ └──────┬───────────┘
       └──────────────┴──────────────┐
┌────────────────────────────── 7. Action execution ──────▼────────────────────────────────────────────┐
│ ActionParser (AgentAction, AndroidWorld vocabulary) → ActionExecutor (fresh read → resolve ref →     │
│ occlusion-safe point (new) → dispatch → UiSettler (+animated cap) → read → verify A/B/C (+visual))   │
└───────────────────────────────────────────────┬──────────────────────────────────────────────────────┘
┌──────────────────────── 3–4, 8. Perception & Android adapters ─▼─────────────────────────────────────┐
│ DevicePort ← AccessibilityDevicePort (+ screenshot API30+, edge guard, prefetch API33+)              │
│ OpenAssistantAccessibilityService (one)   ScreenNormalizer → ScreenState → ScreenSerializer          │
└───────────────────────────────────────────────────────────────────────────────────────────────────────┘
┌──────────────── 14. Model / provider ────────────────┐ ┌──────── 15. Observability & evaluation ──────┐
│ ChatGptPlanClient (+ refresh/revoke, + image parts)   │ │ AuditLog · InterruptionMetrics · task traces  │
│ ConversationModel · TextModel · VisionModel           │ │ JVM tests · androidTest (new) · bench (new)   │
└───────────────────────────────────────────────────────┘ └───────────────────────────────────────────────┘
```

## 2. Layers

| # | Layer | Canonical responsibility | Existing implementation | Proposed additions | Inspirations | Interfaces / deps | Data flow | Failure behaviour | Security boundary | Testing |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | Voice & interaction | user entry points | Compose screens, overlay | Assist session (B3), notification prompts (E16) | OPU assist | calls engine / runner only | UI → engine/runner | errors shown as cards | no device action from UI directly | instrumentation |
| 2 | Conversation management | turns, phases, speech | `ConversationEngine`, `SpeechGate` | `TurnRouter` (B4), voice commands (B5), `AudioCoordinator` extraction (B6–B8) | MK, OC, SO | `SpeechInput`, `SpeechOutput`, `BargeInMonitor`, `ConversationModel` | mic → coordinator → recognizer/monitor → engine → model → TTS | existing retry/resume; coordinator failure ⇒ tap-only | one mic owner; audio never stored | extend `BargeInTest`/`MicLedger`; device latency/false triggers |
| 3 | Perception | raw device state | `AccessibilityDevicePort.readScreen` | screenshot capture (C2), prefetch (C8) | OPU, AD | `DevicePort.captureScreenshot()` | service → raw windows / bitmap | secure window ⇒ null; interval error ⇒ one retry | images in memory only | androidTest on API 30/34/36 |
| 4 | Screen understanding | normalised state | `ScreenNormalizer`, `ScreenState`, `ScreenSerializer`, `ElementResolver` | occlusion regions (C5), digit-insensitive fingerprint (C7), set-of-marks rendering (C3) | OPU | pure Kotlin | raw → `ScreenState` (+ optional image) | Sparse/Empty quality drives policy | password redaction kept | JVM fixtures |
| 5 | Planning & reasoning | next action | `AgentPlanner`, `PromptPlanner` | image input (A3), function-call adapter (A4), plan checklist (E2), declared risk (E4) | OPU, MAE | `TextModel`/`VisionModel` | request (goal, compact screen, journal, hints, memory, tools) → decision | invalid ⇒ feedback, bounded | model output untrusted → parser | JVM prompt/parse tests |
| 6 | Task orchestration | lifecycle | `TaskRunner`, `TaskState`, `LoopDetector` | `PerceptionPolicy` (C3), journal (C7), taint (E5), checkpoints (E3), batch (E20), speculative planning (E19) | OPU, MU, MAE | planner, executor, safety, tools, memory | loop as today | bounded budgets; resume ⇒ `Waiting` | approval + taint checks before acting | JVM; device benchmark |
| 7 | Action execution | effect + verification | `ActionParser`, `ActionExecutor`, `UiSettler` | occlusion-safe points, edge guard (C5/C6), animated settle (C8), visual verification (C12), new actions (pinch) | OPU, MK | `DevicePort` | resolve → dispatch → settle → verify | Blocked / NoEffect / TimedOut results | refuses passwords, stale refs | JVM + androidTest |
| 8 | Android device adapters | Android APIs | `AccessibilityDevicePort`, service | intent tools' Android side (D2/D4/D8), screenshot | OPU | Android SDK | — | Rejected results with reasons | allowlisted intents only | androidTest |
| 9 | Tool & MCP ecosystem | non-UI capabilities | `ToolRegistry` | device-intent tools, MCP adapters (E14), JSON-schema export (exists) | OPU, OB, mobile-mcp | `Tool` | `UseTool` → validate → risk → approve → execute | timeouts; failure → hint | permissions ⊆ granted; MCP output taints | JVM with fake servers |
| 10 | Skills & workflow learning | reusable procedures | `Skill`, `SkillRunner`, `SkillTool`, `check_wifi` | preconditions/validators/versioning (E13), candidates from approved runs (E12) | CM, GD, MAE | `ActionExecutor` | trace → candidate → (≥2 traces + user approval) → trusted skill | fallback to planner on any unverified step | never auto-trusted; no permission growth | JVM promotion tests; device replay |
| 11 | Memory | long-term knowledge | `MemoryStore`, `JsonFileMemoryStore`, `SensitiveDataFilter` | SQLite FTS impl (E9), app tips (E10), expiry, user deletion UI | OPU, AA | `MemoryStore` | relevant(goal, package) → planner | store rejects secrets | approved preferences only; taint ⇒ unconfirmed | JVM (sqlite-jdbc) |
| 12 | Safety & permissions | risk, consent, audit | `RiskClassifier`, `ApprovalGate`, `AuditLog`, overlay | taint (E5), raise-only declared risk (E4), biometric (E6), permission broker for runtime permissions | OPU, CC | — | every action passes here | deny by default when unsure | central | JVM adversarial suites |
| 13 | Scheduling & persistent tasks | deferred work | none | `Scheduler` (E16), checkpoints (E3) | OPU, CC | WorkManager | schedule → notification → tap → task | missed alarms ⇒ notify | no unattended control | instrumentation, device Doze |
| 14 | Model / provider | inference | `ChatGptPlanClient`, `ChatGptConversationModel`, `TextModel`, `VisionModel` | refresh/revoke (A2), image parts (A3) | OPU | OkHttp | streaming SSE | 401 ⇒ refresh once ⇒ AuthRequired | tokens in Keystore vault | JVM + device |
| 15 | Observability & evaluation | evidence | audit, metrics, 130 JVM tests | androidTest (F3), bench harness (F2), metrics (F4) | AW, OPU bench, MLB | debug-only hooks | traces → local export | — | no screen text in metrics | CI + device protocol |

## 3. Key interfaces to add (signatures, for Phase 3)

```kotlin
// 2. one audio owner (extracted from ConversationEngine when a 3rd consumer appears)
interface AudioCoordinator {
    suspend fun <T> withLease(kind: LeaseKind, block: suspend (PcmSource) -> T): T   // exclusive, joined on switch
}
enum class LeaseKind { BargeInMonitor, Recognizer, WakeWord }

// 3. perception
interface DevicePort { /* existing */ suspend fun captureScreenshot(): ScreenImage? = null }
data class ScreenImage(val jpeg: ByteArray, val width: Int, val height: Int, val forSnapshot: String)

// 6. orchestration
interface PerceptionPolicy { fun wantsImage(screen: ScreenState, last: StepRecord?, plannerAsked: Boolean): Boolean }
data class TaskContext(val tainted: Boolean, val plan: TaskPlan?)

// 14. model
interface TokenRefresher { suspend fun refreshIfNeeded(force: Boolean = false): Boolean } // single-flight

// 9. MCP
class McpToolAdapter(server: McpServer, spec: McpToolSpec) : Tool   // risk = max(HIGH if destructive/unknown, declared)
```

## 4. End-to-end flows

**Voice task:** "Hey — on my phone, turn on Do Not Disturb" (invoked by long-press assistant) →
`AssistSession` → `ConversationEngine.startListening` → final transcript → `TurnRouter` = agent task →
`TaskRunner.run` (engine speaks short progress through `SpeechGate`) → `RiskClassifier` (toggle = MEDIUM) →
`ActionExecutor` (settings panel or accessibility) → verification → engine speaks the result. Saying "stop"
during the task → `InterruptionText` → `TaskRunner` cancel.

**Sparse screen:** `ScreenState.quality = Sparse` → `PerceptionPolicy` → `captureScreenshot()` (overlay hidden)
→ planner request with image + set-of-marks refs → action referencing `eN` or normalised coordinates →
executor (edge-guarded) → visual verification.

**Learned skill:** task completes with all steps verified and no HIGH risk → `SkillCandidate` saved (labels,
ids, no text) → second matching run raises confidence → user reviews and approves → `Skill(trust=Trusted,
version=1)` → next time the planner can call `skill.<name>`; any unverified step falls back to planning.
