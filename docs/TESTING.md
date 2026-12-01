# Testing

Evidence tiers are reported separately (IMPLEMENTATION_ROADMAP.md §3.1): T1 JVM unit, T2
instrumentation, T3 emulator benchmark, T4 real device. A JVM fake never counts as proof that an
Android API behaves a certain way.

## T1 — JVM unit tests

```bash
gradle --no-daemon :app:testDebugUnitTest
```

Pure Kotlin with fakes (no emulator). Suites added in M2.0:

| Suite | Tests | Covers |
|---|---|---|
| `auth.TokenRefresherTest` | 27 | sign-in vs refresh race (stale in-flight refresh vs newer sign-in with the same refresh-token value, terminal error after a newer sign-in, sign-out during revocation, 50 interleaved rounds), store and network calls never on the caller's thread, refresh form fields, pre-expiry refresh, rotation, kept refresh token, single-flight under 20 concurrent 401s, `execute` retry once, invalid/reused refresh token → `AuthRequired` + cleared, network/5xx → transient + kept, no refresh token, lost plan scopes, sign-out during refresh, cancelled caller still persists rotation, revocation success/refused/offline/no endpoint, no token leakage |
| `agent.safety.TaintTest` | 15 | adversarial screens, notification, web install, tool output, memory writes, `user_authorized` claims, own-UI self-approval, sticky taint, raise-only policy, 8-button security suite (0 unapproved HIGH), prompt fencing |
| `agent.screen.OcclusionTest` | 17 | largest-uncovered-rectangle geometry, keyboard/dialog/overlay covers, partial cover tap point, tiny sliver and density, nested controls, modal dialog, split screen, stale/moved refs, typing under the keyboard; edge guard strips, density, side/top/bottom moves, rejections, landscape, changed insets |

## T2 — Instrumentation tests (`app/src/androidTest`)

```bash
gradle --no-daemon :app:connectedDebugAndroidTest
```

Runs on a connected emulator or device against the real Android framework. The tests enable the
accessibility service through the instrumentation's `UiAutomation` shell (test tooling only) and
drive the debug-only `FixtureActivity`.

| Test | Verifies on the real framework |
|---|---|
| `serviceConnects` | the service binds and reaches `AccessibilityBridge` |
| `readsVisibleNodesOfTheFixture` | windows → `ScreenState`: labels, editable, disabled, scrollable |
| `passwordValueIsNeverRead` | the password's value never appears in the screen model or serializer |
| `clickRunsThroughTheExecutorAndIsVerified` | node click, settle, re-read, verification; app counter = 1 |
| `typesIntoAnOrdinaryField` | `ACTION_SET_TEXT` and read-back |
| `scrollsTheList` | directional scroll action changes the screen |
| `backNavigationReachesTheApp` | global Back reaches the app's back dispatcher |
| `disabledTargetIsRejected`, `staleTargetIsRejected` | refusals before dispatch |
| `dialogOcclusionBlocksTheButtonBelow` | the button below a real modal dialog is unreachable (absent or `covered`); old-ref click refused |
| `keyboardCoversTheBottomField` | a field under the real soft keyboard is unreachable and an old-ref click is refused (skipped with a reason if the image shows no IME) |
| `tapIsDispatchedAtTheRequestedPixel` | dispatched gesture coordinates arrive at the app's view |
| `edgeSwipeStartIsMovedOutOfTheSystemGestureStrip` | real gesture insets; the swipe's down event lands outside the strip |
| `cancellingATaskStopsIt` | a running `TaskRunner` on the real port ends `Cancelled` |
| `serviceDisconnectionStopsTheAgentAndRefusesActions` | disabling the service stops the task; reads return null; actions are refused |
| `TokenVaultInstrumentedTest` (6) | Keystore AES-GCM at rest (no plaintext in the prefs file), compare-and-set rotation on generation and refresh token, a new sign-in starts a new generation that a stale refresh cannot overwrite, end-to-end stale in-flight refresh vs a concurrent sign-in through `TokenRefresher`, 60 concurrent sign-ins/refreshes never leave a stale refresh, sign-out keeps the host id |

**Deferred:** secure-window (`FLAG_SECURE`) screenshot refusal. P0 has no screenshot capture
path — that is the P1 perception feature C2 — so there is nothing to refuse yet. The test is
added together with C2.

Timing: instrumentation tests and the benchmark use a 60 s executor budget and a 10 s settle cap
(production: 10 s and 2.5 s) so that slow CI or software-emulated devices do not turn a working
action into a timeout. Real-device latency is measured in T4, not here.

Caution: `TokenVaultInstrumentedTest` restores the vault afterwards, but run instrumentation on an
emulator or a test phone, not on a phone signed in to an account you rely on.

### CI

`.github/workflows/android-ci.yml` job `instrumentation` runs `connectedDebugAndroidTest` (adapter
tests, vault tests and the benchmark self-test) on emulators for **API 30 and API 34**
(`system-images;android-<N>;default;x86_64`, `pixel_6` profile, KVM, animations off) and uploads
the reports and benchmark JSON. The JVM job is unchanged and additionally runs Android lint and a
release-build check that no fixture or benchmark class ships.

## T3 — Benchmark

See [BENCHMARK.md](BENCHMARK.md).

## T4 — Real device

Manual checklists: VOICE_ENGINE.md (voice) and ARCHITECTURE.md (agent). Results are recorded in
`docs/research/phase2/DEVICE_VALIDATION.md`; nothing is marked as run without evidence.
