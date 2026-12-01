package ai.openassistant.android.agent.safety

import ai.openassistant.android.agent.action.AgentAction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ApprovalRequest(
    val id: String,
    val taskGoal: String,
    val action: AgentAction,
    val description: String,
    val risk: RiskAssessment,
    /** Untrusted sources the task had read before asking; shown so the user can spot injected requests. */
    val taintSources: Set<ContentSource> = emptySet(),
)

enum class ApprovalDecision { Approved, Denied, TakeOver }

/** Asks the user to confirm a high-risk action. Suspends until they answer. */
fun interface ApprovalGate {
    suspend fun request(request: ApprovalRequest): ApprovalDecision
}

/**
 * [ApprovalGate] backed by UI state: the pending request is published in [pending] for a dialog
 * to show, and [answer] completes it. Only one request can be pending; cancelling the waiting
 * task clears it (a dialog can never approve a task that was already cancelled).
 */
class InteractiveApprovalGate : ApprovalGate {
    private val _pending = MutableStateFlow<ApprovalRequest?>(null)
    val pending: StateFlow<ApprovalRequest?> = _pending.asStateFlow()
    @Volatile private var answer: CompletableDeferred<ApprovalDecision>? = null

    override suspend fun request(request: ApprovalRequest): ApprovalDecision {
        val deferred = CompletableDeferred<ApprovalDecision>()
        answer?.cancel()
        answer = deferred
        _pending.value = request
        try {
            return deferred.await()
        } finally {
            if (_pending.value?.id == request.id) _pending.value = null
            if (answer === deferred) answer = null
        }
    }

    /** Answers the request with [requestId]; ignored if it is no longer the pending one. */
    fun answer(requestId: String, decision: ApprovalDecision) {
        if (_pending.value?.id != requestId) return
        answer?.complete(decision)
    }
}
