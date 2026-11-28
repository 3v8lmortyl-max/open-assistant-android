package ai.openassistant.android.agent

import ai.openassistant.android.agent.action.CommandResult
import ai.openassistant.android.agent.action.DeviceCommand
import ai.openassistant.android.agent.action.DevicePort
import ai.openassistant.android.agent.screen.Bounds
import ai.openassistant.android.agent.screen.RawNode
import ai.openassistant.android.agent.screen.RawWindow
import ai.openassistant.android.agent.screen.ScreenNormalizer
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.screen.WindowKind
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope

const val W = 1080
const val H = 2400

private var snapshotCounter = 0
private val normalizer = ScreenNormalizer()

/** A list row: clickable container whose label comes from its children. */
fun row(index: Int, vararg texts: String, id: String? = null, checkable: Boolean = false, checked: Boolean = false, enabled: Boolean = true): RawNode {
    val top = 300 + index * 200
    return RawNode(
        className = if (checkable) "android.widget.Switch" else "android.widget.LinearLayout",
        bounds = Bounds(0, top, W, top + 180),
        clickable = true,
        checkable = checkable,
        checked = checked,
        enabled = enabled,
        viewId = id?.let { "com.android.settings:id/$it" },
        children = texts.mapIndexed { i, t ->
            RawNode(className = "android.widget.TextView", text = t, bounds = Bounds(40, top + 20 + i * 70, W - 40, top + 80 + i * 70))
        },
    )
}

fun button(index: Int, label: String, id: String? = null): RawNode {
    val top = 300 + index * 200
    return RawNode(className = "android.widget.Button", text = label, bounds = Bounds(100, top, W - 100, top + 150), clickable = true, viewId = id?.let { "app:id/$it" })
}

fun field(index: Int, hint: String, value: String? = null, password: Boolean = false, focused: Boolean = false, id: String = "input"): RawNode {
    val top = 300 + index * 200
    return RawNode(
        className = "android.widget.EditText", text = value ?: hint, hintText = hint, bounds = Bounds(60, top, W - 60, top + 150),
        clickable = true, editable = true, password = password, focused = focused, viewId = "app:id/$id",
    )
}

fun list(vararg children: RawNode) = RawNode(className = "androidx.recyclerview.widget.RecyclerView", bounds = Bounds(0, 250, W, H), scrollable = true, children = children.toList())

fun screen(pkg: String, title: String? = null, keyboard: Boolean = false, vararg nodes: RawNode): ScreenState {
    val windows = buildList {
        add(RawWindow(1, WindowKind.Application, 1, pkg, title, active = true, root = RawNode(className = "android.widget.FrameLayout", bounds = Bounds(0, 0, W, H), children = nodes.toList())))
        if (keyboard) add(RawWindow(2, WindowKind.InputMethod, 2, "com.google.android.inputmethod", null, root = RawNode(bounds = Bounds(0, 1600, W, H))))
    }
    return normalizer.normalize(windows, W, H, "s${++snapshotCounter}", 0)
}

/**
 * Scripted device: [script] maps (command, current screen) to the next screen. A changed screen
 * resets the "quiet" timer like an accessibility event would.
 */
class FakeDevice(private val scope: TestScope, initial: ScreenState?) : DevicePort {
    var current: ScreenState? = initial
    val performed = mutableListOf<DeviceCommand>()
    var script: (DeviceCommand, ScreenState?) -> ScreenState? = { _, s -> s }
    var reject: (DeviceCommand) -> String? = { null }
    var hang: (DeviceCommand) -> Boolean = { false }
    private var lastEventAt = 0L

    override suspend fun readScreen(): ScreenState? = current

    override suspend fun perform(command: DeviceCommand): CommandResult {
        performed += command
        if (hang(command)) awaitCancellation()
        reject(command)?.let { return CommandResult.Rejected(it) }
        val next = script(command, current)
        if (next != null && next !== current) {
            current = next
            lastEventAt = now()
        }
        return CommandResult.Dispatched
    }

    override fun quietForMs(): Long = now() - lastEventAt
    override fun now(): Long = scope.testScheduler.currentTime
}

object Screens {
    const val SETTINGS = "com.android.settings"

    fun settingsHome() = screen(SETTINGS, "Settings", false, list(row(0, "Network & internet", "Wi-Fi, mobile data"), row(1, "Connected devices"), row(2, "Apps")))
    fun network() = screen(SETTINGS, "Network & internet", false, list(row(0, "Wi-Fi", "HomeNet"), row(1, "Mobile network"), row(2, "Airplane mode", checkable = true)))
    fun wifi(connected: String? = "HomeNet", enabled: Boolean = true) = screen(
        SETTINGS, "Wi-Fi", false,
        RawNode(className = "android.widget.Switch", text = "Use Wi-Fi", bounds = Bounds(0, 200, W, 280), clickable = true, checkable = true, checked = enabled),
        *if (!enabled) arrayOf(RawNode(className = "android.widget.TextView", text = "Wi-Fi is off", bounds = Bounds(0, 300, W, 360)))
        else listOfNotNull(connected?.let { row(1, it, "Connected") }, row(2, "CafeGuest", "Saved"), row(3, "Neighbour5G")).toTypedArray(),
    )
}
