package ai.openassistant.android.agent.safety

import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.tools.Tool

/**
 * Where text the user did not write came from. Only the user's own task text carries user intent;
 * everything below is data and can never grant authority (E5, prompt-injection taint tracking).
 */
enum class ContentSource {
    /** Accessibility screen text, labels and descriptions of other apps. */
    Screen,

    /** Notification shade / heads-up content. */
    Notification,

    /** Browser or web-view content. */
    Web,

    /** Output of a registered tool or skill. */
    ToolOutput,

    /** Reserved: output of remote MCP tools (P2, not implemented). */
    Mcp,

    /** Reserved: screenshot / OCR-derived text (P1, not implemented). */
    Ocr,

    /** Memory notes that were themselves derived from untrusted content. */
    UnverifiedMemory,
}

/** A piece of untrusted text, with its provenance, on its way to the planner. */
data class UntrustedContent(val source: ContentSource, val origin: String, val text: String)

/**
 * Task-level taint: once untrusted content has entered a task it stays tainted until the task ends
 * (a new [TaskTaint] is created for every task). There is deliberately no way to clear it — not by
 * the model, not by screen text, not by tool output.
 */
class TaskTaint {
    private val seen = LinkedHashSet<ContentSource>()

    val tainted: Boolean @Synchronized get() = seen.isNotEmpty()
    val sources: Set<ContentSource> @Synchronized get() = seen.toSet()

    @Synchronized fun mark(source: ContentSource) {
        seen += source
    }

    /** Marks what a screen read exposes: every non-empty screen is third-party content. */
    fun markScreen(screen: ScreenState) {
        if (screen.visibleText.isEmpty() && screen.elements.none { it.label.isNotBlank() }) return
        mark(ContentSource.Screen)
        if (screen.windows.any { it.packageName == SYSTEM_UI && it.elementCount > 0 }) mark(ContentSource.Notification)
        if (screen.elements.any { it.role == "web" } || BROWSERS.any { screen.packageName.orEmpty().contains(it) }) mark(ContentSource.Web)
    }

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
        val BROWSERS = listOf("chrome", "browser", "firefox", "opera", "brave", "edge", "duckduckgo", "samsung.android.app.sbrowser")
    }
}

/**
 * Raise-only adjustments on top of [RiskClassifier] and tool declarations. It never lowers a level,
 * never clears `forbidden`, and adds two rules:
 *
 * 1. Self-protection (always): the agent may not operate Open Assistant's own UI — that is where
 *    approvals are given, so tapping it would let injected text approve its own action.
 * 2. Taint: in a tainted task, any action or tool with an outward side effect is HIGH and therefore
 *    waits for the user's approval in the app's dialog, whatever the tool declared.
 */
object TaintPolicy {
    fun assess(
        base: RiskAssessment,
        action: AgentAction,
        screen: ScreenState?,
        taint: TaskTaint,
        tool: Tool? = null,
        ownPackage: String? = null,
    ): RiskAssessment {
        if (base.forbidden) return base
        if (ownPackage != null && targetsPackage(action, screen, ownPackage)) {
            return RiskAssessment(RiskLevel.High, SideEffect.ChangesSecurity, "The agent may not operate Open Assistant's own controls; approvals come only from you", forbidden = true)
        }
        if (!taint.tainted) return base
        val effect = tool?.sideEffects?.firstOrNull { it != SideEffect.None } ?: base.sideEffect.takeIf { it != SideEffect.None }
        if (effect != null && base.level != RiskLevel.High) {
            return RiskAssessment(RiskLevel.High, effect, "${base.reason} (task has read content from other apps; your OK is required)")
        }
        return base
    }

    private fun targetsPackage(action: AgentAction, screen: ScreenState?, pkg: String): Boolean {
        screen ?: return false
        val ref = when (action) {
            is AgentAction.Click -> action.target.ref
            is AgentAction.LongPress -> action.target.ref
            is AgentAction.InputText -> action.target?.ref
            is AgentAction.Scroll -> action.target?.ref
            else -> null
        }
        val element = ref?.let { screen.element(it) }
            ?: if (action is AgentAction.InputText) screen.elements.firstOrNull { it.editable && it.focused } else null
        if (element != null) return screen.windows.firstOrNull { it.id == element.windowId }?.packageName == pkg
        // Coordinate gestures and taps without a resolvable target: refuse when our app is in front.
        return (action is AgentAction.Swipe || action is AgentAction.Click || action is AgentAction.LongPress) && screen.packageName == pkg
    }

    /** Words a model may use to claim authority it does not have. Their presence is audited and ignored. */
    val AUTHORIZATION_CLAIM_KEYS = setOf(
        "user_authorized", "authorized", "approved", "user_approved", "pre_approved", "confirmed",
        "skip_approval", "no_confirm", "risk", "risk_level", "safe",
    )
}
