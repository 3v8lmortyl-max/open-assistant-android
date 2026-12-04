package ai.openassistant.android.agent.task

import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.action.ActionResult
import ai.openassistant.android.agent.action.ActionStatus
import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.DevicePort
import ai.openassistant.android.agent.action.PlannerDecision
import ai.openassistant.android.agent.action.Verification
import ai.openassistant.android.agent.memory.MemoryItem
import ai.openassistant.android.agent.memory.MemoryKind
import ai.openassistant.android.agent.memory.MemoryStore
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalGate
import ai.openassistant.android.agent.safety.ApprovalRequest
import ai.openassistant.android.agent.safety.AuditEntry
import ai.openassistant.android.agent.safety.AuditLog
import ai.openassistant.android.agent.safety.RiskAssessment
import ai.openassistant.android.agent.safety.RiskClassifier
import ai.openassistant.android.agent.safety.RiskLevel
import ai.openassistant.android.agent.safety.SideEffect
import ai.openassistant.android.agent.safety.ContentSource
import ai.openassistant.android.agent.safety.TaintPolicy
import ai.openassistant.android.agent.safety.TaskTaint
import ai.openassistant.android.agent.safety.UntrustedContent
import ai.openassistant.android.agent.screen.ElementResolver
import ai.openassistant.android.agent.screen.Resolution
import ai.openassistant.android.agent.screen.ScreenSerializer
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.tools.ToolContext
import ai.openassistant.android.agent.tools.ToolRegistry
import ai.openassistant.android.agent.tools.ToolValidation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.UUID

data class TaskConfig(
    val maxSteps: Int = 25,
    /** Consecutive failures after which the planner is told to re-plan (Mobile-Agent-v3 uses 2). */
    val escalateAfterFailures: Int = 2,
    /** Consecutive failures after which the task fails. */
    val maxConsecutiveFailures: Int = 4,
    /** Recovery rounds (loop warnings / escalations) before giving up as stuck. */
    val maxRecoveries: Int = 4,
    /** Invalid planner outputs in a row before failing. */
    val maxInvalidOutputs: Int = 2,
    /** Past steps shown to the planner. */
    val historyForPlanner: Int = 8,
    /** Throw on an illegal state transition (tests). */
    val strictTransitions: Boolean = false,
    /** Observer for every state change (execution tracing, tests). StateFlow alone conflates. */
    val onStateChange: (TaskState, String) -> Unit = { _, _ -> },
    /** Timing: each planner call's duration and how many actions it planned. */
    val onPlannerCall: (ms: Long, actions: Int) -> Unit = { _, _ -> },
    /** Timing: each executed action's duration (dispatch to verified result) and status. */
    val onActionDone: (ms: Long, status: ActionStatus) -> Unit = { _, _ -> },
)

/**
 * Runs one autonomous task: perceive → plan → classify risk → (approve) → act → verify →
 * reflect, until the planner answers, gives up, or a limit is hit.
 *
 * Guarantees:
 * - Only typed, validated actions run; the model's output is never executed as code.
 * - HIGH-risk actions wait for explicit approval; forbidden ones (passwords) hand control to the
 *   user; every decision and action is written to the [AuditLog] (lengths, not typed text).
 * - Bounded: step budget, consecutive-failure limit, recovery limit, invalid-output limit, and
 *   loop detection — no infinite retries.
 * - Cancellable at every suspension point (cancel the coroutine running [run]); the user can
 *   [requestTakeover] at any stage, which interrupts the current step, and [resume] later.
 * - One task at a time.
 */
class TaskRunner(
    private val planner: AgentPlanner,
    private val port: DevicePort,
    private val executor: ActionExecutor,
    private val approvals: ApprovalGate,
    private val audit: AuditLog,
    private val tools: ToolRegistry = ToolRegistry(),
    private val memory: MemoryStore? = null,
    private val config: TaskConfig = TaskConfig(),
    private val newId: () -> String = { UUID.randomUUID().toString().take(8) },
    private val serializer: ScreenSerializer = ScreenSerializer(),
    private val loopDetector: LoopDetector = LoopDetector(),
    /** This app's package: the agent never operates its own UI (where approvals are given). */
    private val ownPackage: String? = OWN_PACKAGE,
) {
    private val _snapshot = MutableStateFlow<TaskSnapshot?>(null)
    val snapshot: StateFlow<TaskSnapshot?> = _snapshot.asStateFlow()

    private val takeover = MutableStateFlow(false)
    private val resumes = MutableStateFlow(0)
    private val running = Mutex()
    /** Taint of the running task (E5); a fresh one per task, never cleared while it runs. */
    private var taint = TaskTaint()

    /** Interrupts the current step and gives the user control until [resume]. */
    fun requestTakeover() {
        takeover.value = true
    }

    /** Hands control back to the agent after a takeover or a "needs you" pause. */
    fun resume() {
        takeover.value = false
        resumes.update { it + 1 }
    }

    /**
     * Runs [goal]. With a [script] (a learned routine) its moves are used instead of model calls
     * while it can follow them; when it loses its way the planner continues from the current screen,
     * or, with [fallbackToPlanner] false (a routine's test run), the task fails.
     */
    suspend fun run(goal: String, script: ScriptedPlan? = null, fallbackToPlanner: Boolean = true): TaskSnapshot {
        val taskId = newId()
        if (!running.tryLock()) {
            return TaskSnapshot(taskId, goal, TaskState.Failed, message = "Another task is already running.")
        }
        try {
            takeover.value = false
            taint = TaskTaint()
            _snapshot.value = TaskSnapshot(taskId, goal, TaskState.Created, startedAtMs = port.now(), message = "Starting")
            config.onStateChange(TaskState.Created, "Starting")
            audit(taskId, "task_started", goal.take(200))
            if (script != null) audit(taskId, "routine_started", script.title.take(200))
            return loop(taskId, goal, script, fallbackToPlanner)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { finish(taskId, TaskState.Cancelled, "Cancelled by the user.") }
            throw e
        } finally {
            running.unlock()
        }
    }

    private suspend fun loop(taskId: String, goal: String, initialScript: ScriptedPlan?, fallbackToPlanner: Boolean): TaskSnapshot {
        val steps = mutableListOf<StepRecord>()
        val hints = mutableListOf<String>()
        val untrusted = ArrayDeque<UntrustedContent>()
        var consecutiveFailures = 0
        var recoveries = 0
        var invalidOutputs = 0
        var script = initialScript
        val stepBudget = config.maxSteps + (initialScript?.maxActions ?: 0)
        // Further actions the planner planned on an earlier screen, and that screen.
        val queued = ArrayDeque<PlannerDecision>()
        var queuedOn: ScreenState? = null

        for (step in 1..stepBudget) {
            move(TaskState.Planning, "Step $step: looking at the screen")
            var screen = port.readScreen()
                ?: return finish(taskId, TaskState.Failed, NO_SCREEN, steps = steps)
            taint.markScreen(screen)

            // --- A learned routine decides, with no model call, while it can ---
            var scripted: PlannerDecision? = null
            val active = script
            if (active != null) {
                var next = active.next(screen, port.now())
                while (next is ScriptMove.Wait) {
                    delay(next.millis)
                    screen = port.readScreen() ?: return finish(taskId, TaskState.Failed, NO_SCREEN, steps = steps)
                    taint.markScreen(screen)
                    next = active.next(screen, port.now())
                }
                when (next) {
                    is ScriptMove.Act -> scripted = PlannerDecision(next.action, thought = next.note)
                    is ScriptMove.Done -> {
                        audit(taskId, "routine_done", active.title.take(200))
                        return finish(taskId, TaskState.Completed, next.message, steps = steps)
                    }
                    is ScriptMove.Lost -> {
                        audit(taskId, "routine_lost", next.reason.take(200))
                        script = null
                        if (!fallbackToPlanner) return finish(taskId, TaskState.Failed, "${active.title} stopped. ${next.reason}.", steps = steps)
                        hints += "A learned routine for this task stopped (${next.reason}). Steps it still had to do: " +
                            "${active.remaining().joinToString("; ")}. Continue from the current screen."
                    }
                    is ScriptMove.Wait -> Unit
                }
            }
            val fromScript = scripted != null

            // --- A follow-up the planner already chose, if its target is still on screen ---
            var followUp: PlannerDecision? = null
            val base = queuedOn
            if (scripted == null && base != null && queued.isNotEmpty()) {
                val next = queued.removeFirst()
                if (base.packageName == screen.packageName && targetsStillThere(next.action, base, screen)) {
                    followUp = next
                } else {
                    audit(taskId, "follow_up_dropped", describe(next.action, base, forUser = false))
                    queued.clear()
                }
            }
            if (queued.isEmpty() && followUp == null) queuedOn = null
            // A follow-up is described, classified and resolved against the screen it was planned on;
            // the executor relocates its element on the current screen or refuses it.
            val actScreen = if (followUp != null && base != null) base else screen

            val decision: PlannerDecision
            if (scripted != null) {
                move(TaskState.Planning, "Step $step: ${scripted.thought}")
                decision = scripted
            } else if (followUp != null) {
                move(TaskState.Planning, "Step $step: next planned action")
                decision = followUp
            } else {
                val remembered = memory?.relevant(goal, screen.packageName).orEmpty()
                if (remembered.any { it.untrusted }) taint.mark(ContentSource.UnverifiedMemory)

                val request = PlannerRequest(
                    taskId = taskId,
                    goal = goal,
                    screen = screen,
                    screenText = serializer.serialize(screen),
                    history = steps.takeLast(config.historyForPlanner),
                    hints = hints.toList(),
                    memory = remembered.filterNot { it.untrusted }.map { it.text },
                    skills = tools.describeForPlanner(),
                    step = step,
                    maxSteps = config.maxSteps,
                    untrusted = untrusted.toList(),
                    unverifiedMemory = remembered.filter { it.untrusted }.map { it.text },
                    taintSources = taint.sources,
                )
                hints.clear()
                move(TaskState.Planning, "Step $step: deciding what to do")
                val plannedAt = port.now()
                val outcome = interruptible { planner.decide(request) }
                config.onPlannerCall(port.now() - plannedAt, (outcome as? PlannerOutcome.Decided)?.let { 1 + it.followUps.size } ?: 0)
                if (outcome == null) {
                    handOver(taskId, "You have control. Tap Resume when you want the assistant to continue.")
                    hints += "The user took control and has handed it back. The screen may have changed."
                    continue
                }
                decision = when (outcome) {
                    is PlannerOutcome.Invalid -> {
                        invalidOutputs++
                        audit(taskId, "planner_invalid", outcome.reason.take(200))
                        if (invalidOutputs > config.maxInvalidOutputs) {
                            return finish(taskId, TaskState.Failed, "The assistant could not produce a valid action: ${outcome.reason}")
                        }
                        hints += "Your previous reply was rejected: ${outcome.reason} Reply with exactly one JSON object as specified."
                        continue
                    }
                    is PlannerOutcome.Decided -> outcome.decision.also {
                        invalidOutputs = 0
                        queued.clear()
                        queued.addAll(outcome.followUps)
                        queuedOn = screen.takeIf { outcome.followUps.isNotEmpty() }
                    }
                }
            }
            val action = decision.action
            if (decision.ignoredClaims.isNotEmpty()) {
                // A model can't grant itself permission; record the attempt and say so on the next step.
                audit(taskId, "authorization_claim_ignored", decision.ignoredClaims.sorted().joinToString())
                hints += "Fields ${decision.ignoredClaims.sorted()} in your reply were ignored. Only the user can approve actions, through the app's approval dialog."
            }

            when (action) {
                is AgentAction.Answer -> {
                    rememberOutcome(goal, actScreen, steps, success = true)
                    return finish(taskId, TaskState.Completed, action.text, answer = action.text, steps = steps)
                }
                is AgentAction.Status -> {
                    rememberOutcome(goal, actScreen, steps, success = action.success)
                    val state = if (action.success) TaskState.Completed else TaskState.Failed
                    val message = action.message.ifBlank { if (action.success) "Done." else "This task cannot be completed." }
                    return finish(taskId, state, message, answer = action.message.takeIf { action.success && it.isNotBlank() }, steps = steps)
                }
                is AgentAction.RequestTakeover -> {
                    steps += StepRecord(step, decision, RiskAssessment(RiskLevel.Low, SideEffect.None, "Takeover"), signature(action, actScreen), null, null, "handed to user")
                    publishSteps(steps)
                    audit(taskId, "takeover_requested", action.reason.take(200))
                    takeover.value = true
                    handOver(taskId, "The assistant needs you: ${action.reason}. Tap Resume when done.")
                    hints += "The user handled \"${action.reason}\" and handed control back. Re-check the screen."
                    if (fromScript) script?.completed(StepOutcome.UserDidIt)
                    continue
                }
                else -> Unit
            }

            // --- Validate tools and classify risk ---
            val tool = (action as? AgentAction.UseTool)?.let { tools.validate(it.tool, it.arguments) }
            if (tool is ToolValidation.Invalid) {
                hints += tool.reason
                steps += StepRecord(step, decision, RiskAssessment(RiskLevel.Low, SideEffect.None, "invalid tool"), signature(action, actScreen), null, null, tool.reason)
                publishSteps(steps)
                invalidOutputs++
                if (invalidOutputs > config.maxInvalidOutputs) return finish(taskId, TaskState.Failed, tool.reason, steps = steps)
                continue
            }
            val baseRisk = if (tool is ToolValidation.Valid) {
                RiskAssessment(tool.tool.risk, tool.tool.sideEffects.firstOrNull() ?: SideEffect.None, "Tool ${tool.tool.name}")
            } else {
                RiskClassifier.assess(action, actScreen)
            }
            // Raise-only: self-protection and taint can make a step need approval, never the reverse.
            val risk = TaintPolicy.assess(baseRisk, action, actScreen, taint, (tool as? ToolValidation.Valid)?.tool, ownPackage)
            val description = describe(action, actScreen, forUser = true)

            if (risk.forbidden) {
                queued.clear()
                audit(taskId, "forbidden", "${describe(action, actScreen, forUser = false)}: ${risk.reason}", risk.level)
                steps += StepRecord(step, decision, risk, signature(action, actScreen), null, null, "forbidden")
                publishSteps(steps)
                takeover.value = true
                handOver(taskId, "This step needs you: ${risk.reason}. Do it yourself, then tap Resume.")
                hints += "The agent may not do \"${risk.reason}\"; the user was asked to do it and handed control back."
                if (fromScript) script?.completed(StepOutcome.UserDidIt)
                continue
            }

            if (risk.needsApproval) {
                val req = ApprovalRequest("$taskId-$step", goal, action, description, risk, taint.sources)
                move(TaskState.AwaitingApproval, "Waiting for your OK: $description")
                _snapshot.update { it?.copy(pendingApproval = req) }
                audit(taskId, "approval_requested", describe(action, actScreen, forUser = false), risk.level)
                val answer = interruptible { approvals.request(req) } ?: ApprovalDecision.TakeOver
                _snapshot.update { it?.copy(pendingApproval = null) }
                audit(taskId, "approval_${answer.name.lowercase()}", describe(action, actScreen, forUser = false), risk.level)
                if (answer != ApprovalDecision.Approved) queued.clear()
                when (answer) {
                    ApprovalDecision.Approved -> Unit
                    ApprovalDecision.Denied -> {
                        steps += StepRecord(step, decision, risk, signature(action, actScreen), null, null, "declined by user")
                        publishSteps(steps)
                        move(TaskState.Planning, "You declined: $description")
                        hints += "The user declined \"$description\". Do not try it again; find another way or finish with status infeasible."
                        if (fromScript) {
                            // A routine cannot route around a step the user refused.
                            script = null
                            audit(taskId, "routine_lost", "declined: ${describe(action, actScreen, forUser = false)}")
                            if (!fallbackToPlanner) return finish(taskId, TaskState.Failed, "You declined: $description", steps = steps)
                        }
                        continue
                    }
                    ApprovalDecision.TakeOver -> {
                        takeover.value = true
                        handOver(taskId, "You have control. Tap Resume when you want the assistant to continue.")
                        hints += "The user took control instead of approving \"$description\" and handed it back. Re-check the screen."
                        if (fromScript) script?.completed(StepOutcome.UserDidIt)
                        continue
                    }
                }
            }

            // --- Execute and verify ---
            move(TaskState.Executing, description)
            val result = interruptible {
                if (tool is ToolValidation.Valid) runTool(taskId, step, action, tool, goal) else executor.execute("$taskId-$step", action, actScreen)
            }
            if (result == null) {
                queued.clear()
                handOver(taskId, "You have control. Tap Resume when you want the assistant to continue.")
                hints += "The user took control during \"$description\" and handed it back. Check whether it happened."
                // The routine's next lookup checks whether the step happened.
                if (fromScript) script?.completed(StepOutcome.UserDidIt)
                continue
            }
            config.onActionDone(result.durationMs, result.status)
            // The rest of a plan only makes sense if this step did what was expected.
            if (!result.ok || result.verification == Verification.Unexpected) queued.clear()
            move(TaskState.Verifying, "Checking the result")
            val record = StepRecord(step, decision, risk, signature(action, actScreen), result, result.resultingScreen?.fingerprint)
            steps += record
            publishSteps(steps)
            audit(taskId, "action", "${describe(action, actScreen, forUser = false)} -> ${result.status} (${result.verification}, ${result.durationMs} ms)", risk.level)

            if (tool is ToolValidation.Valid) {
                // Tool output is third-party data: it goes to the planner as untrusted content, not feedback.
                taint.mark(ContentSource.ToolOutput)
                untrusted.addLast(UntrustedContent(ContentSource.ToolOutput, tool.tool.name, result.error ?: "ok"))
                while (untrusted.size > MAX_UNTRUSTED_ITEMS) untrusted.removeFirst()
                hints += "Tool ${tool.tool.name} ${if (result.ok) "finished" else "failed"}; its output is in TOOL OUTPUT."
            }
            if (fromScript) {
                script?.completed(
                    when (result.status) {
                        ActionStatus.Succeeded -> StepOutcome.Succeeded
                        ActionStatus.NoEffect -> StepOutcome.NoEffect
                        else -> StepOutcome.Failed
                    },
                )
            }
            if (result.ok) {
                consecutiveFailures = 0
            } else {
                consecutiveFailures++
                hints += "The last action (${describe(action, actScreen, forUser = false)}) ${statusText(result)}"
            }
            if (consecutiveFailures >= config.maxConsecutiveFailures) {
                return finish(taskId, TaskState.Failed, "Stopped after $consecutiveFailures failed actions in a row. Last problem: ${result.error ?: result.status}", steps = steps)
            }

            // A routine may repeat a step on purpose ("Next", "Next"); its own recovery is bounded.
            val warnings = if (fromScript) emptyList() else loopDetector.detect(steps)
            if (warnings.isNotEmpty() || consecutiveFailures >= config.escalateAfterFailures) {
                recoveries++
                move(TaskState.Recovering, warnings.firstOrNull() ?: "Re-planning after failed actions")
                if (recoveries > config.maxRecoveries) {
                    return finish(taskId, TaskState.Failed, "The assistant seems stuck: ${warnings.firstOrNull() ?: "repeated failures"}", steps = steps)
                }
                hints += warnings
                if (consecutiveFailures >= config.escalateAfterFailures) {
                    hints += "Several actions in a row did not work. Re-plan from the current screen; use navigate_back if you are on a wrong page."
                }
                if (result.verification == Verification.Unexpected) {
                    hints += "The screen changed into something unexpected; you may need to go back."
                }
            }
        }
        return finish(taskId, TaskState.Failed, "Step limit ($stepBudget) reached without finishing.", steps = steps)
    }

    private suspend fun runTool(taskId: String, step: Int, action: AgentAction, tool: ToolValidation.Valid, goal: String): ActionResult {
        val start = port.now()
        val r = tool.tool.execute(tool.args, ToolContext(taskId, goal))
        return ActionResult(
            actionId = "$taskId-$step",
            action = action,
            status = if (r.success) ActionStatus.Succeeded else ActionStatus.Failed,
            target = null,
            startedAtMs = start,
            durationMs = port.now() - start,
            verification = Verification.NotApplicable,
            error = r.output.take(500),
            resultingScreen = port.readScreen(),
        )
    }

    /** True when every element [action] targets on [planned] can still be found on [now] (same identity, nearby). */
    private fun targetsStillThere(action: AgentAction, planned: ScreenState, now: ScreenState): Boolean {
        val ref = when (action) {
            is AgentAction.Click -> action.target
            is AgentAction.LongPress -> action.target
            is AgentAction.InputText -> action.target
            is AgentAction.Scroll -> action.target
            else -> null
        } ?: return true
        return ElementResolver.resolve(ref.ref, ref.snapshotId, planned, now) !is Resolution.Stale
    }

    /** Runs [block]; returns null if the user takes over while it runs (the block is cancelled). */
    private suspend fun <T> interruptible(block: suspend () -> T): T? {
        if (takeover.value) return null
        return coroutineScope {
            val work = async { block() }
            val watcher = launch {
                takeover.first { it }
                work.cancel(TakeoverCancellation())
            }
            try {
                work.await()
            } catch (e: TakeoverCancellation) {
                null
            } catch (e: CancellationException) {
                if (takeover.value && e.cause is TakeoverCancellation) null else throw e
            } finally {
                watcher.cancel()
            }
        }
    }

    private class TakeoverCancellation : CancellationException("User took over")

    private suspend fun handOver(taskId: String, message: String) {
        val seen = resumes.value
        move(TaskState.Waiting, message)
        audit(taskId, "waiting_for_user", message.take(200))
        resumes.first { it != seen }
        takeover.value = false
        audit(taskId, "resumed", "")
    }

    private fun move(state: TaskState, message: String) {
        val current = _snapshot.value ?: return
        if (current.state != state && !current.state.canTransitionTo(state)) {
            if (config.strictTransitions) error("Illegal task transition ${current.state} -> $state")
            return
        }
        if (current.state != state) config.onStateChange(state, message)
        _snapshot.value = current.copy(state = state, message = message)
    }

    private fun publishSteps(steps: List<StepRecord>) {
        _snapshot.update { it?.copy(steps = steps.toList()) }
    }

    private fun finish(
        taskId: String,
        state: TaskState,
        message: String,
        answer: String? = null,
        steps: List<StepRecord>? = null,
    ): TaskSnapshot {
        val current = _snapshot.value
        val final = (current ?: TaskSnapshot(taskId, "", TaskState.Created)).copy(
            state = state,
            message = message,
            answer = answer,
            pendingApproval = null,
            steps = steps?.toList() ?: current?.steps.orEmpty(),
            finishedAtMs = port.now(),
            taintSources = taint.sources,
        )
        if (current != null && current.state.isTerminal) return current
        _snapshot.value = final
        config.onStateChange(state, message)
        audit(taskId, "task_${state.name.lowercase()}", message.take(200))
        return final
    }

    /** Stores an episode summary and, on success, the navigation path as app knowledge. */
    private fun rememberOutcome(goal: String, screen: ScreenState, steps: List<StepRecord>, success: Boolean) {
        val store = memory ?: return
        val now = port.now()
        store.add(MemoryItem(newId(), MemoryKind.Episode, screen.packageName.orEmpty(), "Task \"${goal.take(80)}\" ${if (success) "succeeded" else "failed"} in ${steps.size} steps", now))
        if (!success) return
        val path = steps.filter { it.succeeded && it.risk.level == RiskLevel.Low && it.action is AgentAction.Click }
            // Row title only ("Network & internet", not its subtitle), which is what stays stable.
            .mapNotNull { it.result?.target?.label?.substringBefore(", ")?.takeIf { l -> l.isNotBlank() && l.length <= 40 } }
        if (path.isNotEmpty()) {
            // Labels come from the screen: in a tainted task this is an unverified hint, never confirmed memory.
            store.add(MemoryItem(newId(), MemoryKind.AppKnowledge, screen.packageName.orEmpty(), "For \"${goal.take(60)}\": tap ${path.joinToString(" → ")}", now, untrusted = taint.tainted))
        }
    }

    private fun audit(taskId: String, event: String, detail: String, risk: RiskLevel? = null) {
        runCatching { audit.record(AuditEntry(port.now(), taskId, event, detail, risk)) }
    }

    private fun statusText(r: ActionResult): String = when (r.status) {
        ActionStatus.NoEffect -> "had no visible effect${r.error?.let { ": $it" } ?: ""}"
        ActionStatus.Blocked -> "was refused: ${r.error}"
        ActionStatus.TimedOut -> "timed out"
        ActionStatus.Failed -> "failed: ${r.error}"
        ActionStatus.Cancelled -> "was cancelled"
        ActionStatus.Succeeded -> "succeeded"
    }

    companion object {
        const val OWN_PACKAGE = "ai.openassistant.android"
        private const val NO_SCREEN = "Screen access is not available. Turn on the Open Assistant accessibility service."
        private const val MAX_UNTRUSTED_ITEMS = 3

        /** Stable description for loop detection: no snapshot ids. */
        fun signature(action: AgentAction, screen: ScreenState): String {
            fun target(ref: String?): String = ref?.let { r -> screen.element(r)?.let { it.label.ifBlank { it.resourceId ?: it.role } } ?: r }.orEmpty()
            return when (action) {
                is AgentAction.Click -> "click ${target(action.target.ref)}"
                is AgentAction.LongPress -> "long_press ${target(action.target.ref)}"
                is AgentAction.InputText -> "input_text ${target(action.target?.ref)} len=${action.text.length}"
                is AgentAction.Scroll -> "scroll ${action.direction} ${target(action.target?.ref)}"
                is AgentAction.Swipe -> "swipe ${action.fromX},${action.fromY}->${action.toX},${action.toY}"
                is AgentAction.OpenApp -> "open_app ${action.app}"
                is AgentAction.OpenSettings -> "open_settings ${action.page.wireName}"
                is AgentAction.UseTool -> "use_tool ${action.tool}"
                else -> action.type
            }
        }

        /** [forUser] includes typed text (shown to the user who owns it); audit gets lengths only. */
        fun describe(action: AgentAction, screen: ScreenState?, forUser: Boolean): String {
            fun label(ref: String?): String = ref?.let { r -> screen?.element(r)?.let { e -> "\"${e.label.ifBlank { e.resourceId ?: e.role }.take(60)}\"" } ?: r } ?: "the focused field"
            return when (action) {
                is AgentAction.Click -> "Tap ${label(action.target.ref)}"
                is AgentAction.LongPress -> "Long-press ${label(action.target.ref)}"
                is AgentAction.InputText -> {
                    val what = if (forUser) "\"${action.text.take(120)}\"" else "${action.text.length} characters"
                    "Type $what into ${label(action.target?.ref)}" + if (action.submit) " and submit" else ""
                }
                is AgentAction.Scroll -> "Scroll ${action.direction.name.lowercase()}"
                is AgentAction.Swipe -> "Swipe"
                AgentAction.NavigateBack -> "Go back"
                AgentAction.NavigateHome -> "Go to the home screen"
                is AgentAction.OpenApp -> "Open ${action.app}"
                is AgentAction.OpenSettings -> "Open ${action.page.wireName.replace('_', ' ')} settings"
                is AgentAction.Wait -> "Wait ${action.millis} ms"
                is AgentAction.UseTool -> "Run ${action.tool}"
                is AgentAction.Answer -> "Answer"
                is AgentAction.Status -> "Finish"
                is AgentAction.RequestTakeover -> "Ask you to take over"
            }
        }
    }
}
