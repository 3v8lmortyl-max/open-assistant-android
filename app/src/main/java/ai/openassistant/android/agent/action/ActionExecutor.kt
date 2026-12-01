package ai.openassistant.android.agent.action

import ai.openassistant.android.agent.screen.ElementResolver
import ai.openassistant.android.agent.screen.Resolution
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.screen.UiElement
import ai.openassistant.android.agent.screen.WindowKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

enum class ActionStatus {
    /** Dispatched and the expected effect was observed. */
    Succeeded,

    /** Dispatched but nothing changed (or the typed text is not in the field). */
    NoEffect,
    Failed,

    /** Refused before dispatch (stale target, password field, disabled element…). */
    Blocked,
    TimedOut,
    Cancelled,
}

/** Outcome of comparing the screen before and after (Mobile-Agent-E's A / B / C). */
enum class Verification {
    /** A: the action had the expected effect. */
    Verified,

    /** B: the screen changed, but not into what was expected (e.g. a different app). */
    Unexpected,

    /** C: nothing changed. */
    NoChange,

    /** The action has no observable effect to check (wait, answer). */
    NotApplicable,
}

data class ActionResult(
    val actionId: String,
    val action: AgentAction,
    val status: ActionStatus,
    val target: UiElement?,
    val startedAtMs: Long,
    val durationMs: Long,
    val verification: Verification,
    val error: String? = null,
    val resultingScreen: ScreenState? = null,
    val attempts: Int = 1,
) {
    val ok: Boolean get() = status == ActionStatus.Succeeded
}

/**
 * Executes one validated [AgentAction] and reports what actually happened.
 *
 * Every action follows the same protocol: read the screen fresh → resolve the target against it
 * (refusing stale references) → dispatch → wait for the UI to settle → read again → verify. An
 * action is only reported [ActionStatus.Succeeded] when its effect was observed. A click that
 * had no effect is retried once through the second channel (a gesture at the element's centre)
 * only when [allowSecondChannel] says it is safe — never for outward or toggle buttons, where a
 * second attempt could send twice or switch something back (rule from Mika's `ClickFallback`).
 *
 * Risk classification and user approval happen *before* this class is called (see TaskRunner).
 */
class ActionExecutor(
    private val port: DevicePort,
    private val settler: UiSettler = UiSettler(),
    private val timeoutMs: Long = 10_000,
    private val allowSecondChannel: (UiElement) -> Boolean = { true },
) {
    suspend fun execute(actionId: String, action: AgentAction, seen: ScreenState): ActionResult {
        val start = port.now()
        return try {
            withTimeoutOrNull(timeoutMs) { run(actionId, action, seen, start) }
                ?: result(actionId, action, ActionStatus.TimedOut, null, start, Verification.NoChange, "Timed out after $timeoutMs ms")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result(actionId, action, ActionStatus.Failed, null, start, Verification.NoChange, e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun run(actionId: String, action: AgentAction, seen: ScreenState, start: Long): ActionResult {
        if (action.isTerminal || action is AgentAction.RequestTakeover) {
            return result(actionId, action, ActionStatus.Succeeded, null, start, Verification.NotApplicable, screen = seen)
        }
        if (action is AgentAction.Wait) {
            delay(action.millis)
            return result(actionId, action, ActionStatus.Succeeded, null, start, Verification.NotApplicable, screen = port.readScreen())
        }
        val fresh = port.readScreen()
            ?: return result(actionId, action, ActionStatus.Failed, null, start, Verification.NoChange, "Screen access is not available. Enable the Open Assistant accessibility service.")

        fun resolve(ref: ElementRef): UiElement? = when (val r = ElementResolver.resolve(ref.ref, ref.snapshotId, seen, fresh)) {
            is Resolution.Current -> r.element
            is Resolution.Relocated -> r.element
            is Resolution.Stale -> null
        }

        return when (action) {
            is AgentAction.Click, is AgentAction.LongPress -> {
                val ref = if (action is AgentAction.Click) action.target else (action as AgentAction.LongPress).target
                val element = resolve(ref) ?: return blocked(actionId, action, start, "Element ${ref.ref} is no longer on screen; read the screen again.")
                if (!element.enabled) return blocked(actionId, action, start, "Element ${element.ref} is disabled.", element)
                // C5: never act on a control the user cannot see, even though its node is still reachable.
                if (element.covered) return blocked(actionId, action, start, coveredMessage(element), element)
                val command = if (action is AgentAction.Click) DeviceCommand.ClickElement(element) else DeviceCommand.LongPressElement(element)
                val secondChannel = action is AgentAction.Click && allowSecondChannel(element)
                // Freshly resolved element, so this is the uncovered part of the current screen.
                val tap = DeviceCommand.TapPoint(element.tapX, element.tapY)
                var attempts = 1
                var settle = dispatchAndSettle(command, fresh)
                if (settle == null && secondChannel) {
                    // The node refused ACTION_CLICK (common for custom views): tap its centre instead.
                    attempts++
                    settle = dispatchAndSettle(tap, fresh)
                }
                if (settle == null) {
                    return result(actionId, action, ActionStatus.Failed, element, start, Verification.NoChange, "The click could not be dispatched.", attempts = attempts)
                }
                if (!settle.changed && secondChannel && attempts == 1) {
                    attempts++
                    settle = dispatchAndSettle(tap, fresh) ?: settle
                }
                changedResult(actionId, action, element, start, fresh, settle, attempts)
            }
            is AgentAction.InputText -> {
                val element = action.target?.let { resolve(it) ?: return blocked(actionId, action, start, "Element ${it.ref} is no longer on screen.") }
                    ?: fresh.elements.firstOrNull { it.editable && it.focused }
                    ?: return blocked(actionId, action, start, "No text field is focused; tap one first or give its element ref.")
                if (!element.editable) return blocked(actionId, action, start, "Element ${element.ref} is not a text field.", element)
                if (element.secret) return blocked(actionId, action, start, "Password fields must be filled in by the user.", element)
                // The keyboard over its own field is normal (text is set on the node); anything else hiding it is not.
                if (element.covered && element.coveredBy != WindowKind.InputMethod) return blocked(actionId, action, start, coveredMessage(element), element)
                val settle = dispatchAndSettle(DeviceCommand.SetText(element, action.text, action.submit), fresh)
                    ?: return result(actionId, action, ActionStatus.Failed, element, start, Verification.NoChange, "Text could not be entered.")
                val after = settle.screen
                val field = after?.elements?.firstOrNull { it.editable && it.resourceId == element.resourceId && it.bounds == element.bounds }
                    ?: after?.elements?.firstOrNull { it.editable && it.focused }
                val textPresent = action.text.isEmpty() || field?.value?.contains(action.text.take(40)) == true
                when {
                    textPresent || (action.submit && settle.changed) -> result(actionId, action, ActionStatus.Succeeded, element, start, Verification.Verified, screen = after)
                    settle.changed -> result(actionId, action, ActionStatus.NoEffect, element, start, Verification.Unexpected, "The screen changed but the text is not in the field.", after)
                    else -> result(actionId, action, ActionStatus.NoEffect, element, start, Verification.NoChange, "The text did not appear in the field.", after)
                }
            }
            is AgentAction.Scroll -> {
                val element = action.target?.let { resolve(it) ?: return blocked(actionId, action, start, "Element ${it.ref} is no longer on screen.") }
                    ?: fresh.elements.filter { it.scrollable }.maxByOrNull { it.bounds.area }
                    ?: return blocked(actionId, action, start, "Nothing on screen can scroll.")
                val settle = dispatchAndSettle(DeviceCommand.ScrollElement(element, action.direction), fresh)
                    ?: return result(actionId, action, ActionStatus.Failed, element, start, Verification.NoChange, "Scroll could not be dispatched.")
                if (settle.changed) {
                    result(actionId, action, ActionStatus.Succeeded, element, start, Verification.Verified, screen = settle.screen)
                } else {
                    result(actionId, action, ActionStatus.NoEffect, element, start, Verification.NoChange, "Nothing moved; probably the end of the list.", settle.screen)
                }
            }
            is AgentAction.Swipe -> {
                val cmd = DeviceCommand.Swipe(px(action.fromX, fresh.width), px(action.fromY, fresh.height), px(action.toX, fresh.width), px(action.toY, fresh.height), action.durationMs)
                val settle = dispatchAndSettle(cmd, fresh)
                    ?: return result(actionId, action, ActionStatus.Failed, null, start, Verification.NoChange, "Swipe could not be dispatched.")
                changedResult(actionId, action, null, start, fresh, settle, 1)
            }
            AgentAction.NavigateBack, AgentAction.NavigateHome -> {
                val settle = dispatchAndSettle(if (action == AgentAction.NavigateBack) DeviceCommand.Back else DeviceCommand.Home, fresh)
                    ?: return result(actionId, action, ActionStatus.Failed, null, start, Verification.NoChange, "Navigation could not be dispatched.")
                changedResult(actionId, action, null, start, fresh, settle, 1)
            }
            is AgentAction.OpenApp, is AgentAction.OpenSettings -> {
                val cmd = if (action is AgentAction.OpenApp) DeviceCommand.LaunchApp(action.app) else DeviceCommand.OpenSettings((action as AgentAction.OpenSettings).page)
                val settle = dispatchAndSettle(cmd, fresh)
                    ?: return result(actionId, action, ActionStatus.Failed, null, start, Verification.NoChange, "The app could not be opened.")
                val after = settle.screen
                when {
                    after != null && after.packageName != fresh.packageName -> result(actionId, action, ActionStatus.Succeeded, null, start, Verification.Verified, screen = after)
                    settle.changed -> result(actionId, action, ActionStatus.Succeeded, null, start, Verification.Verified, screen = after)
                    else -> result(actionId, action, ActionStatus.NoEffect, null, start, Verification.NoChange, "The app did not come to the front.", after)
                }
            }
            else -> blocked(actionId, action, start, "Unsupported action ${action.type}.")
        }
    }

    private fun coveredMessage(e: UiElement): String {
        val by = when (e.coveredBy) {
            WindowKind.InputMethod -> "the keyboard"
            WindowKind.AccessibilityOverlay -> "an overlay"
            WindowKind.System -> "a system window or dialog"
            else -> "another window"
        }
        return "Element ${e.ref} is covered by $by. Close it, go back, or scroll the element into view first."
    }

    private var lastRejection: String? = null

    private suspend fun dispatchAndSettle(command: DeviceCommand, before: ScreenState): SettleResult? {
        return when (val r = port.perform(command)) {
            CommandResult.Dispatched -> settler.awaitSettled(port, before.fingerprint)
            is CommandResult.Rejected -> {
                lastRejection = r.reason
                null
            }
        }
    }

    private fun changedResult(
        actionId: String, action: AgentAction, element: UiElement?, start: Long,
        before: ScreenState, settle: SettleResult, attempts: Int,
    ): ActionResult = when {
        settle.changed -> result(actionId, action, ActionStatus.Succeeded, element, start, Verification.Verified, screen = settle.screen, attempts = attempts)
        else -> result(actionId, action, ActionStatus.NoEffect, element, start, Verification.NoChange, "Nothing changed on screen.", settle.screen ?: before, attempts)
    }

    private fun blocked(actionId: String, action: AgentAction, start: Long, why: String, element: UiElement? = null) =
        result(actionId, action, ActionStatus.Blocked, element, start, Verification.NoChange, why)

    private fun result(
        actionId: String, action: AgentAction, status: ActionStatus, element: UiElement?, start: Long,
        verification: Verification, error: String? = null, screen: ScreenState? = null, attempts: Int = 1,
    ) = ActionResult(
        actionId = actionId,
        action = action,
        status = status,
        target = element,
        startedAtMs = start,
        durationMs = port.now() - start,
        verification = verification,
        error = error ?: lastRejection?.takeIf { status == ActionStatus.Failed },
        resultingScreen = screen,
        attempts = attempts,
    ).also { lastRejection = null }

    private fun px(normalised: Int, size: Int) = (normalised.toLong() * size / 1000).toInt()
}
