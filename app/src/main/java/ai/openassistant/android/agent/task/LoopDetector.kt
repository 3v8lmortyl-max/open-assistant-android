package ai.openassistant.android.agent.task

import ai.openassistant.android.agent.action.AgentAction

/**
 * Deterministic "stuck" detection over the step history, with no model call.
 *
 * Re-implements `TrajectoryReflector.detect` from MadeAgents/mobile-use
 * (`mobile_use/agents/sub_agent.py`, MIT): the same action repeated, short action cycles
 * (A-B-A-B, A-B-C-A-B-C), an unchanged screen across consecutive steps, and consecutive failed
 * steps. Each finding becomes a hint for the planner; repeated findings fail the task.
 */
class LoopDetector(
    private val maxRepeatAction: Int = 3,
    private val maxRepeatScreen: Int = 3,
    private val maxFailures: Int = 3,
) {
    fun detect(steps: List<StepRecord>): List<String> {
        val executed = steps.filter { it.result != null }
        if (executed.isEmpty()) return emptyList()
        val warnings = mutableListOf<String>()
        val current = executed.last()

        if (current.action !is AgentAction.Scroll && current.action !is AgentAction.Swipe && current.action !is AgentAction.Wait) {
            val repeats = executed.asReversed().takeWhile { it.signature == current.signature }.size
            if (repeats >= maxRepeatAction) {
                warnings += "You repeated \"${current.signature}\" $repeats times. Do something different."
            }
        }

        val sig = executed.map { it.signature }
        if (sig.size >= 4) {
            val n = sig.size
            if (sig[n - 1] != sig[n - 2] && sig[n - 1] == sig[n - 3] && sig[n - 2] == sig[n - 4]) {
                warnings += "You are alternating between two actions. Stop repeating them and try another approach."
            }
        }
        if (sig.size >= 6) {
            val n = sig.size
            if (sig[n - 1] != sig[n - 2] && sig[n - 1] == sig[n - 4] && sig[n - 2] == sig[n - 5] && sig[n - 3] == sig[n - 6]) {
                warnings += "You are cycling through the same three actions. Try something else."
            }
        }

        val screens = executed.filter { it.action !is AgentAction.Wait }.mapNotNull { it.screenAfter }
        if (screens.isNotEmpty()) {
            val same = screens.asReversed().takeWhile { it == screens.last() }.size
            if (same >= maxRepeatScreen) {
                warnings += "The screen has not changed for $same steps; you may be stuck."
                if (current.action is AgentAction.Scroll) {
                    warnings += "Scrolling no longer moves the page: you reached the end. Try the opposite direction."
                }
            }
        }

        val failures = executed.asReversed().takeWhile { !it.succeeded }.size
        if (failures >= maxFailures) {
            warnings += "Your last $failures actions failed. Re-read the screen and change approach, or finish as infeasible."
        }
        return warnings
    }
}
