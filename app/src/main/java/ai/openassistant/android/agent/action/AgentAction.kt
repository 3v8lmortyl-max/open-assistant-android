package ai.openassistant.android.agent.action

/** A reference to an element of a specific screen snapshot. */
data class ElementRef(val ref: String, val snapshotId: String)

enum class ScrollDirection { Up, Down, Left, Right }

/**
 * Typed, validated actions the agent may take. Names follow AndroidWorld's action space
 * (`android_world/env/json_action.py`, Apache-2.0) so benchmark tasks and agents map 1:1.
 * There is deliberately no "run code", "shell" or arbitrary-intent action.
 */
sealed interface AgentAction {
    /** AndroidWorld `action_type` name. */
    val type: String

    data class Click(val target: ElementRef) : AgentAction { override val type = "click" }
    data class LongPress(val target: ElementRef) : AgentAction { override val type = "long_press" }

    /** Types [text] into [target] (or the focused field); [submit] presses the IME action afterwards. */
    data class InputText(val text: String, val target: ElementRef?, val submit: Boolean = false) : AgentAction {
        override val type = "input_text"
    }

    /** Scrolls [target] (or the main scrollable area) so content in [direction] comes into view. */
    data class Scroll(val direction: ScrollDirection, val target: ElementRef? = null) : AgentAction { override val type = "scroll" }

    /** Coordinates normalised to 0–1000 so they are independent of resolution. */
    data class Swipe(val fromX: Int, val fromY: Int, val toX: Int, val toY: Int, val durationMs: Long = 300) : AgentAction {
        override val type = "swipe"
    }

    data object NavigateBack : AgentAction { override val type = "navigate_back" }
    data object NavigateHome : AgentAction { override val type = "navigate_home" }

    /** Opens an installed app by its user-visible name or package name. */
    data class OpenApp(val app: String) : AgentAction { override val type = "open_app" }

    /** Opens a well-known system settings page through its public intent. */
    data class OpenSettings(val page: SettingsPage) : AgentAction { override val type = "open_settings" }

    data class Wait(val millis: Long) : AgentAction { override val type = "wait" }

    /** Returns information to the user (ends the task successfully with an answer). */
    data class Answer(val text: String) : AgentAction { override val type = "answer" }

    /** Ends the task: [success] false means the goal is infeasible. */
    data class Status(val success: Boolean, val message: String) : AgentAction { override val type = "status" }

    /** Calls a registered tool or skill (see ToolRegistry); arguments are validated before use. */
    data class UseTool(val tool: String, val arguments: Map<String, String> = emptyMap()) : AgentAction {
        override val type = "use_tool"
    }

    /** Hands control to the user (login, captcha, anything the agent must not do itself). */
    data class RequestTakeover(val reason: String) : AgentAction { override val type = "request_takeover" }

    val isTerminal: Boolean get() = this is Answer || this is Status
    val touchesScreen: Boolean
        get() = this is Click || this is LongPress || this is InputText || this is Scroll || this is Swipe
}

enum class SettingsPage(val wireName: String) {
    Main("main"), Wifi("wifi"), Bluetooth("bluetooth"), Display("display"), Sound("sound"),
    Battery("battery"), Apps("apps"), Location("location"), DateTime("date_time"), Accessibility("accessibility");

    companion object {
        fun from(name: String): SettingsPage? = entries.firstOrNull { it.wireName == name.lowercase() }
    }
}
