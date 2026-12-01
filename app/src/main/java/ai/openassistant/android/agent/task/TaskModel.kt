package ai.openassistant.android.agent.task

import ai.openassistant.android.agent.action.ActionResult
import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.PlannerDecision
import ai.openassistant.android.agent.safety.ApprovalRequest
import ai.openassistant.android.agent.safety.ContentSource
import ai.openassistant.android.agent.safety.RiskAssessment

/** Explicit lifecycle of one autonomous task. */
enum class TaskState {
    Created, Planning, Executing, Verifying, Recovering, AwaitingApproval,

    /** Paused: the user has control (takeover, login, captcha) or screen access is missing. */
    Waiting,
    Completed, Failed, Cancelled;

    val isTerminal: Boolean get() = this == Completed || this == Failed || this == Cancelled

    fun canTransitionTo(next: TaskState): Boolean = next == Cancelled && !isTerminal || next in allowed.getValue(this)

    companion object {
        private val allowed: Map<TaskState, Set<TaskState>> = mapOf(
            Created to setOf(Planning, Failed),
            Planning to setOf(Executing, AwaitingApproval, Waiting, Recovering, Completed, Failed, Planning),
            AwaitingApproval to setOf(Executing, Planning, Waiting),
            Executing to setOf(Verifying, Waiting, Failed),
            Verifying to setOf(Planning, Recovering, Completed, Failed),
            Recovering to setOf(Planning, Waiting, Failed),
            Waiting to setOf(Planning, Failed),
            Completed to emptySet(),
            Failed to emptySet(),
            Cancelled to emptySet(),
        )
    }
}

/** One executed (or refused) step, kept for reflection, loop detection and the trace UI. */
data class StepRecord(
    val index: Int,
    val decision: PlannerDecision,
    val risk: RiskAssessment,
    /** Stable description of the action independent of snapshot ids: type + target label/id + text. */
    val signature: String,
    val result: ActionResult?,
    /** Fingerprint of the screen after the step (null if not executed). */
    val screenAfter: Long?,
    val note: String = "",
) {
    val succeeded: Boolean get() = result?.ok == true
    val action: AgentAction get() = decision.action
}

data class TaskSnapshot(
    val taskId: String,
    val goal: String,
    val state: TaskState,
    val steps: List<StepRecord> = emptyList(),
    /** Human-readable status line. */
    val message: String = "",
    /** Final answer for information-retrieval tasks. */
    val answer: String? = null,
    val pendingApproval: ApprovalRequest? = null,
    val startedAtMs: Long = 0,
    val finishedAtMs: Long? = null,
    /**
     * Untrusted sources this task read (E5). Anything learned from a tainted task — memory notes, and
     * skill candidates once skill learning exists — must stay unconfirmed until the user reviews it.
     */
    val taintSources: Set<ContentSource> = emptySet(),
)
