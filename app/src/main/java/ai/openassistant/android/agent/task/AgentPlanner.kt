package ai.openassistant.android.agent.task

import ai.openassistant.android.agent.action.PlannerDecision
import ai.openassistant.android.agent.screen.ScreenState

data class PlannerRequest(
    val taskId: String,
    val goal: String,
    val screen: ScreenState,
    /** Compact text form of [screen] (see ScreenSerializer). */
    val screenText: String,
    val history: List<StepRecord>,
    /** Feedback for this step: failures, loop warnings, user denials. */
    val hints: List<String>,
    /** User-approved preferences and app knowledge relevant to the goal. */
    val memory: List<String>,
    /** Available skills: "name — description". */
    val skills: List<String>,
    val step: Int,
    val maxSteps: Int,
)

sealed interface PlannerOutcome {
    data class Decided(val decision: PlannerDecision) : PlannerOutcome

    /** The model's output was not a valid action; [reason] is fed back on the next attempt. */
    data class Invalid(val reason: String) : PlannerOutcome
}

/**
 * Chooses the next action. Provider-independent: the ChatGPT-plan planner is one
 * implementation; a local model, a rules engine or a test script are others.
 */
fun interface AgentPlanner {
    suspend fun decide(request: PlannerRequest): PlannerOutcome
}
