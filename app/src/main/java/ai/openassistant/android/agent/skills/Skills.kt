package ai.openassistant.android.agent.skills

import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.action.ActionResult
import ai.openassistant.android.agent.action.ActionStatus
import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.DevicePort
import ai.openassistant.android.agent.action.ElementRef
import ai.openassistant.android.agent.action.ScrollDirection
import ai.openassistant.android.agent.action.SettingsPage
import ai.openassistant.android.agent.safety.RiskLevel
import ai.openassistant.android.agent.safety.SideEffect
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.tools.Permission
import ai.openassistant.android.agent.tools.Tool
import ai.openassistant.android.agent.tools.ToolContext
import ai.openassistant.android.agent.tools.ToolParam
import ai.openassistant.android.agent.tools.ToolResult

/** One deterministic step of a skill. */
sealed interface SkillStep {
    val description: String

    /** Runs a fixed action (no element refs). */
    data class Do(val action: AgentAction, override val description: String) : SkillStep

    /** Taps the first clickable element whose label matches one of [labels], scrolling to find it. */
    data class TapLabel(val labels: List<String>, val maxScrolls: Int = 3, override val description: String) : SkillStep

    /** Extracts a value from the current screen into the outputs under [output]. */
    data class Read(val output: String, val extract: (ScreenState) -> String?, override val description: String) : SkillStep

    /** Fails the skill unless [check] holds for the current screen. */
    data class Expect(val check: (ScreenState) -> Boolean, override val description: String) : SkillStep
}

/**
 * A reusable, independently testable workflow (metadata shaped after Ghost in the Droid's skill
 * schema and Mobile-Agent-E's "shortcuts", both MIT). Skills run deterministically through the
 * same verified [ActionExecutor] as planner actions — no model call, no hidden capability.
 */
data class Skill(
    val name: String,
    val description: String,
    val version: String,
    val requiredPermissions: Set<Permission>,
    val inputs: List<ToolParam>,
    val steps: List<SkillStep>,
    val expectedOutcome: String,
    val failureHandling: String,
    val security: RiskLevel,
    val sideEffects: Set<SideEffect> = emptySet(),
    /** Builds the user-facing message from the outputs. */
    val summarize: (Map<String, String>) -> String = { it.entries.joinToString { (k, v) -> "$k: $v" } },
)

data class SkillResult(
    val success: Boolean,
    val outputs: Map<String, String>,
    val message: String,
    val actions: List<ActionResult>,
    val failedStep: String? = null,
)

class SkillRunner(private val port: DevicePort, private val executor: ActionExecutor) {
    suspend fun run(skill: Skill, taskId: String): SkillResult {
        val outputs = LinkedHashMap<String, String>()
        val actions = mutableListOf<ActionResult>()
        var screen = port.readScreen() ?: return fail(skill, outputs, actions, "screen", "Screen access is not available.")
        for ((i, step) in skill.steps.withIndex()) {
            when (step) {
                is SkillStep.Do -> {
                    val r = executor.execute("$taskId-${skill.name}-$i", step.action, screen)
                    actions += r
                    if (r.status != ActionStatus.Succeeded && r.status != ActionStatus.NoEffect) {
                        return fail(skill, outputs, actions, step.description, r.error ?: r.status.name)
                    }
                    screen = r.resultingScreen ?: port.readScreen() ?: screen
                }
                is SkillStep.TapLabel -> {
                    var tapped = false
                    for (attempt in 0..step.maxScrolls) {
                        val target = screen.elements.firstOrNull { e ->
                            e.clickable && step.labels.any { e.label.contains(it, ignoreCase = true) }
                        }
                        if (target != null) {
                            val r = executor.execute("$taskId-${skill.name}-$i", AgentAction.Click(ElementRef(target.ref, screen.snapshotId)), screen)
                            actions += r
                            if (!r.ok) return fail(skill, outputs, actions, step.description, r.error ?: r.status.name)
                            screen = r.resultingScreen ?: screen
                            tapped = true
                            break
                        }
                        if (attempt == step.maxScrolls) break
                        val r = executor.execute("$taskId-${skill.name}-$i-scroll$attempt", AgentAction.Scroll(ScrollDirection.Down), screen)
                        actions += r
                        if (!r.ok) break
                        screen = r.resultingScreen ?: screen
                    }
                    if (!tapped) return fail(skill, outputs, actions, step.description, "Could not find ${step.labels.joinToString(" / ")}")
                }
                is SkillStep.Read -> {
                    val value = step.extract(screen) ?: return fail(skill, outputs, actions, step.description, "Value not found on screen")
                    outputs[step.output] = value
                }
                is SkillStep.Expect -> if (!step.check(screen)) {
                    return fail(skill, outputs, actions, step.description, "Unexpected screen: ${screen.screenDescription}")
                }
            }
        }
        return SkillResult(true, outputs, skill.summarize(outputs), actions)
    }

    private fun fail(skill: Skill, outputs: Map<String, String>, actions: List<ActionResult>, step: String, why: String) =
        SkillResult(false, outputs, "${skill.name} failed at \"$step\": $why. ${skill.failureHandling}", actions, step)
}

/** Exposes a [Skill] through the tool registry so the planner can call it by name. */
class SkillTool(private val skill: Skill, private val runner: SkillRunner) : Tool {
    override val name = "skill.${skill.name}"
    override val description = "${skill.description} Expected: ${skill.expectedOutcome}"
    override val params = skill.inputs
    override val permissions = skill.requiredPermissions
    override val risk = skill.security
    override val sideEffects = skill.sideEffects
    override val resultSchema = mapOf("message" to "string")

    override suspend fun execute(args: Map<String, String>, context: ToolContext): ToolResult {
        val r = runner.run(skill, context.taskId)
        return ToolResult(r.success, r.message, r.outputs)
    }
}

object BuiltInSkills {
    private val connectedWords = listOf("connected", "已连接", "verbunden", "connecté", "conectado", "connesso", "接続済み")
    private val offWords = listOf("wi-fi is off", "turn on wi-fi", "wlan is off", "wi‑fi is off", "已关闭")

    /**
     * Skill: check which Wi-Fi network is connected. Uses the public Wi-Fi settings intent and
     * reads the screen; it needs no location permission (which reading the SSID through
     * WifiManager would).
     */
    val checkConnectedWifi = Skill(
        name = "check_wifi",
        description = "Find out which Wi-Fi network the phone is connected to.",
        version = "1.0.0",
        requiredPermissions = setOf(Permission.ScreenRead, Permission.DeviceControl),
        inputs = emptyList(),
        steps = listOf(
            SkillStep.Do(AgentAction.OpenSettings(SettingsPage.Wifi), "Open Wi-Fi settings"),
            SkillStep.Expect({ it.packageName?.contains("settings", ignoreCase = true) == true }, "Settings is in front"),
            SkillStep.Read("network", ::connectedNetwork, "Read the connected network"),
        ),
        expectedOutcome = "The name of the connected network, or that Wi-Fi is off / not connected.",
        failureHandling = "Fall back to reading the Wi-Fi screen step by step.",
        security = RiskLevel.Low,
        summarize = { out ->
            when (val n = out["network"]) {
                null -> "Could not determine the Wi-Fi network."
                OFF -> "Wi-Fi is turned off."
                NONE -> "Wi-Fi is on but not connected to a network."
                else -> "The phone is connected to \"$n\"."
            }
        },
    )

    const val OFF = "<off>"
    const val NONE = "<none>"

    /** Finds "<network>, Connected" rows, or a "Connected" summary right after a title. */
    fun connectedNetwork(screen: ScreenState): String? {
        val lowerTexts = screen.visibleText.map { it.lowercase() }
        if (lowerTexts.any { t -> offWords.any { it in t } }) return OFF
        val wifiSwitch = screen.elements.firstOrNull { it.role == "switch" && it.label.contains("wi", ignoreCase = true) }
        if (wifiSwitch != null && wifiSwitch.checkable && !wifiSwitch.checked) return OFF

        for (e in screen.elements) {
            val parts = e.label.split(", ").map { it.trim() }
            val idx = parts.indexOfFirst { p -> connectedWords.any { p.lowercase().startsWith(it) } }
            if (idx > 0) return parts[idx - 1]
        }
        val texts = screen.visibleText
        for (i in 1 until texts.size) {
            if (connectedWords.any { texts[i].lowercase().startsWith(it) } && !texts[i - 1].contains("wi-fi", ignoreCase = true)) {
                return texts[i - 1]
            }
        }
        return if (screen.packageName?.contains("settings", ignoreCase = true) == true && wifiSwitch?.checked == true) NONE else null
    }

    val all: List<Skill> = listOf(checkConnectedWifi)
}
