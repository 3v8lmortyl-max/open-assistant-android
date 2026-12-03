package ai.openassistant.android.agent.routines

import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.ElementRef
import ai.openassistant.android.agent.action.ScrollDirection
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.screen.UiElement
import ai.openassistant.android.agent.task.ScriptMove
import ai.openassistant.android.agent.task.ScriptedPlan
import ai.openassistant.android.agent.task.StepOutcome

/**
 * Replays a [Routine] with no model call. Each step's target is looked up on the live screen by
 * label, resource id and role (never by a stored ref). When it is not there the script recovers
 * in bounded ways, in this order:
 * 1. waits for a slow screen (an app still opening);
 * 2. reopens the step's app when a different app is in front;
 * 3. scrolls down, since scrolls were not recorded;
 * 4. goes back, for an app that reopened on an inner screen.
 * Then it reports [ScriptMove.Lost], and the runner hands over to the planner (or fails, in a
 * test run).
 */
class RoutineScript(
    val routine: Routine,
    private val values: Map<String, String> = routine.examples,
    private val patienceMs: Long = 8_000,
    private val maxScrolls: Int = 3,
    private val maxBacks: Int = 2,
) : ScriptedPlan {
    override val title: String = "Learned task \"${routine.displayName(values)}\""
    override val maxActions: Int = routine.steps.size * 2 + maxScrolls + maxBacks + 4

    private var index = 0
    private var missSince: Long? = null
    private var scrolls = 0
    private var backs = 0
    private var reopened = false
    private var failures = 0
    private var lastWasRecovery = false

    /** True when the routine reached its end without help. */
    var finishedAlone: Boolean = false
        private set

    /** Step (1-based) where the routine lost its way, if it did. */
    var lostAtStep: Int? = null
        private set

    override fun next(screen: ScreenState, nowMs: Long): ScriptMove {
        if (index >= routine.steps.size) {
            val end = routine.endPackage
            if (end == null || screen.packageName == end) {
                finishedAlone = true
                return ScriptMove.Done("Done: ${routine.displayName(values)}.")
            }
            return waitOrLost(nowMs, "It ended in ${screen.packageName ?: "another screen"} instead of the app it should end in.")
        }
        if (failures >= MAX_FAILURES) return lost("\"${routine.steps[index].describe(values)}\" did not work")
        val step = routine.steps[index]
        val note = "$title, step ${index + 1} of ${routine.steps.size}"
        return when (step) {
            RoutineStep.Home -> ScriptMove.Act(AgentAction.NavigateHome, note)
            is RoutineStep.OpenApp -> ScriptMove.Act(AgentAction.OpenApp(step.appPackage), note)
            is RoutineStep.UserStep -> ScriptMove.Act(AgentAction.RequestTakeover(step.reason.replaceFirstChar { it.uppercase() }), note)
            is RoutineStep.Tap -> findTap(step, screen)?.let { e ->
                missSince = null
                val ref = ElementRef(e.ref, screen.snapshotId)
                ScriptMove.Act(if (step.long) AgentAction.LongPress(ref) else AgentAction.Click(ref), note)
            } ?: recover(step, screen, nowMs)
            is RoutineStep.Type -> findField(step, screen)?.let { e ->
                missSince = null
                ScriptMove.Act(AgentAction.InputText(Routine.fill(step.text, values), ElementRef(e.ref, screen.snapshotId)), note)
            } ?: recover(step, screen, nowMs)
        }
    }

    override fun completed(outcome: StepOutcome) {
        if (lastWasRecovery) {
            lastWasRecovery = false
            return
        }
        val step = routine.steps.getOrNull(index)
        val advanced = when (outcome) {
            StepOutcome.Succeeded, StepOutcome.UserDidIt -> true
            // A tap on a tab that is already selected changes nothing; the next lookup verifies.
            StepOutcome.NoEffect -> step is RoutineStep.Tap || step is RoutineStep.OpenApp || step == RoutineStep.Home
            StepOutcome.Failed -> false
        }
        if (advanced) {
            index++
            missSince = null
            scrolls = 0
            backs = 0
            reopened = false
            failures = 0
        } else {
            failures++
        }
    }

    override fun remaining(): List<String> = routine.steps.drop(index).map { it.describe(values) }

    private fun recover(step: RoutineStep, screen: ScreenState, now: Long): ScriptMove {
        val since = missSince ?: now.also { missSince = it }
        // Opening an app (the step before, or a reopen) can take seconds on a busy phone; after a
        // scroll or back the screen is already there.
        val patience = if (scrolls == 0 && backs == 0) patienceMs else SHORT_PATIENCE_MS
        if (now - since < patience) return ScriptMove.Wait(POLL_MS)
        missSince = null
        val app = step.packageName
        val inApp = app == null || screen.packageName == app
        val why = "Looking for ${step.describe(values).replaceFirstChar { it.lowercase() }}"
        if (!inApp && !reopened) {
            reopened = true
            return recovery(AgentAction.OpenApp(app!!), "$why: reopening the app")
        }
        if (inApp && scrolls < maxScrolls && screen.elements.any { it.scrollable && !it.covered }) {
            scrolls++
            return recovery(AgentAction.Scroll(ScrollDirection.Down), "$why: scrolling")
        }
        if (inApp && backs < maxBacks) {
            backs++
            scrolls = 0
            return recovery(AgentAction.NavigateBack, "$why: going back")
        }
        return lost("could not find the target of \"${step.describe(values)}\"")
    }

    private fun recovery(action: AgentAction, note: String): ScriptMove {
        lastWasRecovery = true
        return ScriptMove.Act(action, note)
    }

    private fun waitOrLost(now: Long, reason: String): ScriptMove {
        val since = missSince ?: now.also { missSince = it }
        return if (now - since < patienceMs) ScriptMove.Wait(POLL_MS) else lost(reason)
    }

    private fun lost(reason: String): ScriptMove {
        lostAtStep = index + 1
        return ScriptMove.Lost("Step ${index + 1}: $reason")
    }

    private fun usable(e: UiElement) = e.enabled && !e.covered

    private fun findTap(step: RoutineStep.Tap, screen: ScreenState): UiElement? {
        if (step.packageName != null && screen.packageName != step.packageName) return null
        val t = step.target
        val title = Routine.fill(t.title, values).trim()
        // What a user taps is a clickable control: a page title with the same text is not the target.
        val pool = screen.elements.filter { usable(it) && (if (step.long) it.longClickable || it.clickable else it.clickable) }
        val matches = if (title.isNotEmpty()) {
            val wanted = same(title)
            val full = same(Routine.fill(t.label, values))
            pool.filter { same(it.label.substringBefore(", ")) == wanted }
                .ifEmpty { pool.filter { same(it.label) == full } }
        } else {
            // Unlabelled icon: only the same resource id, or (without one) the same role at the same place.
            if (t.resourceId != null) pool.filter { it.resourceId == t.resourceId }
            else pool.filter { it.role == t.role && it.bounds.contains(px(t.x, screen.width), px(t.y, screen.height)) }
        }
        if (matches.isEmpty()) return null
        return matches.sortedWith(
            compareByDescending<UiElement> { t.resourceId != null && it.resourceId == t.resourceId }
                .thenBy { distance(it, t, screen) },
        ).first()
    }

    private fun findField(step: RoutineStep.Type, screen: ScreenState): UiElement? {
        if (step.packageName != null && screen.packageName != step.packageName) return null
        val t = step.target
        val fields = screen.elements.filter { it.editable && !it.secret && usable(it) }
        fields.firstOrNull { t.resourceId != null && it.resourceId == t.resourceId }?.let { return it }
        fields.firstOrNull { t.label.isNotBlank() && it.placeholder.equals(t.label, ignoreCase = true) }?.let { return it }
        // A field that had an id or a placeholder must be found by it: typing a name into the wrong
        // box (a message field instead of search) is worse than not typing.
        if (t.resourceId != null || t.label.isNotBlank()) return null
        return fields.firstOrNull { it.focused } ?: fields.singleOrNull()
    }

    /** Case, Unicode dash ("Wi‑Fi" with U+2011) and spacing variants compare equal. */
    private fun same(label: String): String =
        java.text.Normalizer.normalize(label, java.text.Normalizer.Form.NFKC)
            .replace(Regex("[\\u2010-\\u2015\\u2212]"), "-")
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase()

    private fun distance(e: UiElement, t: Target, s: ScreenState): Long {
        val dx = (e.bounds.centerX - px(t.x, s.width)).toLong()
        val dy = (e.bounds.centerY - px(t.y, s.height)).toLong()
        return dx * dx + dy * dy
    }

    private fun px(normalised: Int, size: Int) = (normalised.toLong() * size / 1000).toInt()

    private companion object {
        const val POLL_MS = 300L
        const val SHORT_PATIENCE_MS = 1_200L
        const val MAX_FAILURES = 2
    }
}
