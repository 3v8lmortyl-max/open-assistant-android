package ai.openassistant.android.agent.task

import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.screen.ScreenState

/**
 * Decisions that come from a script (a learned routine) instead of the model. The runner treats
 * a scripted action exactly like a planned one — same risk classification, approval, execution
 * and verification — it only skips the model call.
 */
interface ScriptedPlan {
    /** Shown in the trace, e.g. "Learned task: open my whatsapp". */
    val title: String

    /** Upper bound on the actions the script may take, recoveries included. */
    val maxActions: Int

    /** The next move for [screen]; [nowMs] lets the script wait for slow screens. */
    fun next(screen: ScreenState, nowMs: Long): ScriptMove

    /** Outcome of the action [next] returned last. */
    fun completed(outcome: StepOutcome)

    /** What is left to do, for the planner when the script hands over. */
    fun remaining(): List<String>
}

sealed interface ScriptMove {
    data class Act(val action: AgentAction, val note: String) : ScriptMove

    /** The screen is not ready yet (an app is still opening): read it again after [millis]. */
    data class Wait(val millis: Long) : ScriptMove

    data class Done(val message: String) : ScriptMove

    /** The script cannot continue from this screen. */
    data class Lost(val reason: String) : ScriptMove
}

enum class StepOutcome {
    Succeeded,

    /** Dispatched, but the screen did not change. */
    NoEffect,
    Failed,

    /** The user did the step themselves (takeover, "I'll do it", a password). */
    UserDidIt,
}
