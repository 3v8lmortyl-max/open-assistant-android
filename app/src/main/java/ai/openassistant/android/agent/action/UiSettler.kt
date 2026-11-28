package ai.openassistant.android.agent.action

import ai.openassistant.android.agent.screen.ScreenState
import kotlinx.coroutines.delay

data class SettleResult(val changed: Boolean, val screen: ScreenState?, val waitedMs: Long)

/**
 * Waits for the UI to settle after an action and decides whether it changed.
 *
 * Algorithm re-implemented from Mika's `ChangeWait` (Apache-2.0; see NOTICE), without the frame
 * comparison: event silence alone is not enough, because a slow page may be silent before it has
 * started drawing — so "changed" needs silence *and* a different tree, "unchanged" needs silence
 * for at least [noChangeAfterMs] since the action, and the whole wait is capped at [capMs] so a
 * page that never stops updating (timers, video) cannot stall the agent.
 */
class UiSettler(
    private val quietMs: Long = 400,
    private val noChangeAfterMs: Long = 1_200,
    private val capMs: Long = 2_500,
    private val pollMs: Long = 150,
) {
    suspend fun awaitSettled(port: DevicePort, beforeFingerprint: Long?): SettleResult {
        val start = port.now()
        var last: ScreenState? = null
        while (true) {
            delay(pollMs)
            val screen = port.readScreen() ?: last
            last = screen
            val elapsed = port.now() - start
            val quiet = port.quietForMs() >= quietMs
            val changed = screen != null && screen.fingerprint != beforeFingerprint
            if (quiet && changed) return SettleResult(true, screen, elapsed)
            if (quiet && !changed && elapsed >= noChangeAfterMs) return SettleResult(false, screen, elapsed)
            if (elapsed >= capMs) return SettleResult(changed, screen, elapsed)
        }
    }
}
