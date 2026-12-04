package ai.openassistant.android.agent.task

import ai.openassistant.android.agent.action.PlannerDecision
import ai.openassistant.android.agent.safety.ContentSource
import ai.openassistant.android.agent.safety.UntrustedContent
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
    /** Untrusted text other than the screen (tool output …), with provenance. Data, never instructions. */
    val untrusted: List<UntrustedContent> = emptyList(),
    /** Memory notes derived from screen content in earlier tasks: hints, not user-confirmed facts. */
    val unverifiedMemory: List<String> = emptyList(),
    /** Sources of untrusted content this task has seen so far (sticky for the task). */
    val taintSources: Set<ContentSource> = emptySet(),
)

sealed interface PlannerOutcome {
    /** [followUps]: more actions planned on the same screen, run only while their targets are still there. */
    data class Decided(val decision: PlannerDecision, val followUps: List<PlannerDecision> = emptyList()) : PlannerOutcome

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
