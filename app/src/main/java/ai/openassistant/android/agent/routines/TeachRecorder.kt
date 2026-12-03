package ai.openassistant.android.agent.routines

/** What the accessibility service saw the user do while teaching, platform-neutral. */
sealed interface DemoEvent {
    val packageName: String?

    data class Tapped(val target: Target, override val packageName: String?, val atMs: Long, val long: Boolean = false) : DemoEvent

    /** Current text of a field. [secret] fields never carry their text. */
    data class Typed(val target: Target, val text: String?, val secret: Boolean, override val packageName: String?) : DemoEvent

    /** A new window (app or screen) came to the front. */
    data class ScreenChanged(override val packageName: String?, val atMs: Long) : DemoEvent
}

data class Recording(val steps: List<RoutineStep>, val endPackage: String?)

/**
 * Turns the user's demonstration into routine steps:
 * - a tap on an icon whose label is the name of the app that then opens becomes "open <app>",
 *   so the routine does not depend on where the icon sits;
 * - typing is one step per field with the final text (keystrokes and corrections collapse),
 *   and the tap that focused the field is dropped;
 * - password fields become a step the user does themselves, and their text is never seen;
 * - double taps are collapsed, and this app's own windows (the Teaching banner) are ignored.
 * Scrolls are not recorded: replay scrolls by itself to find each target.
 */
class TeachRecorder(
    private val ownPackage: String?,
    /** User-visible name of an installed app, or null. */
    private val appLabel: (String) -> String?,
    /** True for the home screen (launcher) app. */
    private val isHome: (String) -> Boolean = { false },
    private val maxSteps: Int = MAX_STEPS,
) {
    private val steps = mutableListOf<RoutineStep>()
    private var pendingTap: DemoEvent.Tapped? = null
    private var lastPackage: String? = null
    private var lastTapAt = Long.MIN_VALUE / 2
    private var lastTapTarget: Target? = null

    @get:Synchronized val stepCount: Int get() = steps.size + if (pendingTap != null) 1 else 0

    @Synchronized fun onEvent(e: DemoEvent) {
        if (e.packageName != null && e.packageName == ownPackage) return
        when (e) {
            is DemoEvent.ScreenChanged -> {
                val tap = pendingTap
                val pkg = e.packageName
                if (tap != null && pkg != null && pkg != tap.packageName) {
                    val label = appLabel(pkg)
                    if (label != null && tap.target.title.equals(label, ignoreCase = true)) {
                        pendingTap = null
                        add(RoutineStep.OpenApp(pkg, label))
                    } else {
                        flushTap()
                    }
                } else if (tap == null && pkg != null && pkg != lastPackage && lastPackage?.let(isHome) == true && !isHome(pkg)) {
                    // The user left the home screen for an app, but the launcher did not report the
                    // icon tap (Launcher3 sometimes does not). However they opened it, the step is "open <app>".
                    appLabel(pkg)?.let { add(RoutineStep.OpenApp(pkg, it)) }
                }
                if (pkg != null) lastPackage = pkg
            }
            is DemoEvent.Tapped -> {
                if (e.target == lastTapTarget && e.atMs - lastTapAt < DOUBLE_TAP_MS) return
                // The launcher's icon tap arriving after the app already opened: that step is recorded.
                val opened = steps.lastOrNull() as? RoutineStep.OpenApp
                if (opened != null && e.packageName?.let(isHome) == true && lastPackage == opened.appPackage &&
                    e.target.title.equals(opened.appLabel, ignoreCase = true)
                ) return
                lastTapAt = e.atMs
                lastTapTarget = e.target
                flushTap()
                pendingTap = e
                e.packageName?.let { lastPackage = it }
            }
            is DemoEvent.Typed -> {
                pendingTap?.let { tap -> if (sameField(tap.target, e.target)) pendingTap = null else flushTap() }
                val last = steps.lastOrNull()
                if (e.secret) {
                    if (last !is RoutineStep.UserStep) add(RoutineStep.UserStep("enter your password", e.packageName))
                    return
                }
                val text = e.text.orEmpty()
                if (last is RoutineStep.Type && sameField(last.target, e.target)) {
                    steps.removeAt(steps.lastIndex)
                    if (text.isNotBlank()) steps += last.copy(text = text)
                } else if (text.isNotBlank()) {
                    add(RoutineStep.Type(e.target, text, e.packageName))
                }
            }
        }
    }

    /** Ends the recording. A routine starts from the home screen unless it starts by opening an app. */
    @Synchronized fun finish(): Recording {
        flushTap()
        val out = steps.toMutableList()
        if (out.isNotEmpty() && out.first() !is RoutineStep.OpenApp) out.add(0, RoutineStep.Home)
        return Recording(out, lastPackage)
    }

    private fun flushTap() {
        val tap = pendingTap ?: return
        pendingTap = null
        add(RoutineStep.Tap(tap.target, tap.packageName, tap.long))
    }

    private fun add(step: RoutineStep) {
        if (steps.size < maxSteps) steps += step
    }

    private fun sameField(a: Target, b: Target): Boolean =
        if (a.resourceId != null && b.resourceId != null) a.resourceId == b.resourceId
        else kotlin.math.abs(a.x - b.x) <= NEAR && kotlin.math.abs(a.y - b.y) <= NEAR

    companion object {
        const val MAX_STEPS = 40
        private const val DOUBLE_TAP_MS = 400L
        private const val NEAR = 30
    }
}
