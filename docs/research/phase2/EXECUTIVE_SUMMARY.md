# Phase 2 — Executive Summary

Audit of 5 new candidates and 13 Phase 1 projects at their current HEADs (2026-11-28), plus 7 audio
components and 1 new benchmark. Source code read for every accessible repository. Baseline verified:
`feature/voice-engine` = remote = `23fb520`, clean tree, CI run #12 green, **130/130 JVM tests pass**.

## What Open Assistant already has (keep unchanged)
- ChatGPT-plan sign-in (OAuth + PKCE, ID-token checks, Keystore vault), Responses streaming, served-model id.
- One voice engine with an explicit state machine, sentence-level TTS, and **echo-aware voice barge-in** with
  soft interrupt and resume — none of the five new candidates has an equivalent (OpenPhoneUse and Jarvis have no
  AEC/barge-in; CellClaw has a wake word but no interruption; OpenClaw still ships interrupt-on-speech off).
- A native accessibility agent: normalised screen model, typed AndroidWorld-style actions, verified execution,
  explicit task state machine, loop detection, approvals, audit, memory, skills, typed tool registry, overlay.

## What the best new agents contribute

| Project | Verdict | Best contributions |
|---|---|---|
| **OpenPhoneUse** (MIT, native, 1,576 tests) | strongest reference | token refresh/revoke on the same SIWC flow; screenshots sent as `input_image` on the plan token; occlusion-safe taps; gesture edge guard; screen journal; prompt-injection **taint tracking**; strong-vs-weak risk hits; default-assistant session (`VoiceInteractionService`); app tips; MCP client with encrypted OAuth; notify-only proactive design; a 31-task state-graded benchmark |
| **ClawMobile** (MIT plugin; app closed) | ideas | demonstration → skill pipeline with multi-trace stability, merge validation and planner fallback; MobileLife-Bench (real-device, state-verified) |
| **CellClaw** (official repo inaccessible; public copy audited; license unverified) | ideas + warnings | biometric approval; on-device wake word pattern — but ships `sh -c` tool, full-auto approval, Play-restricted permissions, unlicensed wake model |
| **Jarvis** (MIT) | mostly warnings | README claims exceed code (no local inference, unused risk confirmation); LAN-reachable command socket with a broken auth check |
| **OmniBot** (AGPL + non-commercial/no-organisation restriction) | do not reuse code | device-as-MCP-server and embedding memory ideas; LAN exposure |
| sherpa-onnx (Apache-2.0) | best audio toolkit | open-vocabulary keyword spotting, Silero VAD, streaming ASR, denoise in one Android library (per-model licenses) |

## Preserve / extend / add / avoid

- **Preserve:** every Phase 1 module listed above; one owner per responsibility (CONFLICT_ANALYSIS.md).
- **Extend:** `ChatGptPlanClient` (refresh, image parts), `AccessibilityDevicePort` (screenshot, edge guard),
  `ActionExecutor` (occlusion), `TaskRunner` (taint, plan, journal, checkpoints), `RiskClassifier` (raise-only
  declared risk, biometric), `MemoryStore` (SQLite, app tips), `Skill` (preconditions, versions, learned
  candidates), `ToolRegistry` (device intents, MCP adapters), `ConversationEngine` (voice→agent, voice commands,
  audio coordinator when a third mic consumer appears).
- **Add:** default-assistant session, hybrid perception policy, device-intent tools, scheduler that only
  notifies, instrumentation tests, a state-verified device benchmark.
- **Avoid:** shell/terminal tools, LAN servers, autonomy modes that skip approval, SMS/call-log permissions,
  Porcupine (proprietary key), openWakeWord stock models (non-commercial), AGPL code, screenshot-only control,
  ADB in production.

## Final architecture
Fifteen layers with single owners (PHASE2_ARCHITECTURE.md): one `ConversationEngine` (+ an extracted
`AudioCoordinator` with exclusive leases), one `TaskRunner`/`TaskState`, one `AgentPlanner`, one
`ActionExecutor` → `DevicePort`, one accessibility service, one `ScreenState` (screenshots as optional
attachments), one `RiskClassifier`/`ApprovalGate`, one `ToolRegistry` (MCP and skills register into it), one
`MemoryStore`, one audit log, and a notification-only scheduler.

## Next milestone — M2.0 "prove and harden" (P0)
1. Run the existing device checklists on the iQOO Z7 Pro 5G and an emulator; record real results.
2. Token refresh + revoke (additive to the auth client).
3. Prompt-injection taint tracking.
4. Occlusion-safe taps and gesture edge guard.
5. Instrumentation tests for the accessibility adapter in CI.
6. A state-verified device benchmark harness (≥20 tasks incl. a safety suite).

Then M2.1 (P1): hybrid screenshot perception (after device-confirming image input on the plan), default
assistant + voice-to-agent + voice commands, device-intent tools, screen journal and plan checklist.

## Honest limits of this audit
No candidate was built or run; nothing was tested on a device; benchmark numbers quoted from candidates are
their own claims. CellClaw's official source and ClawMobile's Android app are not publicly available. Protocol
facts learned from OpenPhoneUse (refresh grant, image input on the plan token) must be verified on our account
before we rely on them.
