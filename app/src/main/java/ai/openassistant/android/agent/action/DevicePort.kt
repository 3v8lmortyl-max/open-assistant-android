package ai.openassistant.android.agent.action

import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.screen.UiElement

/**
 * The only boundary between the agent and the device. Implemented on Android by the
 * accessibility adapter; implemented in tests by a scripted fake. Everything above it — target
 * resolution, verification, retries, risk and approval — is platform-independent.
 */
interface DevicePort {
    /** Current screen, or null when the accessibility service is not connected. */
    suspend fun readScreen(): ScreenState?

    /** Dispatches one primitive. Must not block for longer than the gesture itself. */
    suspend fun perform(command: DeviceCommand): CommandResult

    /** Milliseconds since the last accessibility event (UI activity). */
    fun quietForMs(): Long

    /** Monotonic clock, ms. */
    fun now(): Long
}

sealed interface DeviceCommand {
    data class ClickElement(val element: UiElement) : DeviceCommand
    data class LongPressElement(val element: UiElement) : DeviceCommand

    /** Pixel coordinates. */
    data class TapPoint(val x: Int, val y: Int) : DeviceCommand
    data class SetText(val element: UiElement, val text: String, val submit: Boolean) : DeviceCommand
    data class ScrollElement(val element: UiElement, val direction: ScrollDirection) : DeviceCommand

    /** Pixel coordinates. */
    data class Swipe(val fromX: Int, val fromY: Int, val toX: Int, val toY: Int, val durationMs: Long) : DeviceCommand
    data object Back : DeviceCommand
    data object Home : DeviceCommand
    data class LaunchApp(val query: String) : DeviceCommand
    data class OpenSettings(val page: SettingsPage) : DeviceCommand
}

sealed interface CommandResult {
    data object Dispatched : CommandResult
    data class Rejected(val reason: String) : CommandResult
}
