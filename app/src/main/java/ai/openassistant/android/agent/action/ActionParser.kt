package ai.openassistant.android.agent.action

import ai.openassistant.android.agent.safety.TaintPolicy
import org.json.JSONException
import org.json.JSONObject

/** What the planner decided for one step. */
data class PlannerDecision(
    val action: AgentAction,
    /** Short rationale shown in the trace (never executed). */
    val thought: String = "",
    /** What the planner expects to see afterwards; used by verification and reflection. */
    val expectation: String = "",
    /**
     * Authorization or risk fields the model put in its output ("user_authorized": true …). They are
     * never honoured — approval only comes from the user through the ApprovalGate — but are kept so the
     * runner can audit the attempt.
     */
    val ignoredClaims: Set<String> = emptySet(),
)

sealed interface ParseResult {
    /** [followUps] are further actions planned on the same screen ("then"); each is re-checked before it runs. */
    data class Ok(val decision: PlannerDecision, val followUps: List<PlannerDecision> = emptyList()) : ParseResult
    data class Invalid(val reason: String) : ParseResult
}

/**
 * Parses and validates the planner's JSON output into a typed [PlannerDecision].
 *
 * The model's text is treated as untrusted input: only the known action types are accepted,
 * every field is type- and range-checked, and anything else is rejected with a reason the
 * planner can be told about. Nothing in the output is ever evaluated or executed as code.
 *
 * Expected shape (one object; surrounding prose or a ```json fence is tolerated):
 * `{"thought": "...", "action": {"action_type": "click", "element": "e3"}, "expectation": "..."}`
 */
object ActionParser {
    const val MAX_TEXT = 2_000
    const val MAX_MESSAGE = 1_000
    const val MAX_WAIT_MS = 10_000L
    const val MAX_FOLLOW_UPS = 2
    private val refPattern = Regex("^e\\d{1,4}$")

    fun parse(raw: String, snapshotId: String): ParseResult {
        val json = extractObject(raw) ?: return ParseResult.Invalid("No JSON object found in the reply.")
        val root = try {
            JSONObject(json)
        } catch (e: JSONException) {
            return ParseResult.Invalid("Reply is not valid JSON: ${e.message}")
        }
        val actionJson = root.optJSONObject("action") ?: root.takeIf { it.has("action_type") }
            ?: return ParseResult.Invalid("Missing \"action\" object.")
        return try {
            val decision = PlannerDecision(
                action = parseAction(actionJson, snapshotId),
                thought = root.optString("thought").take(MAX_MESSAGE),
                expectation = root.optString("expectation").take(MAX_MESSAGE),
                ignoredClaims = (root.keys().asSequence() + actionJson.keys().asSequence())
                    .map { it.lowercase() }.filter { it in TaintPolicy.AUTHORIZATION_CLAIM_KEYS }.toSet(),
            )
            ParseResult.Ok(decision, followUps(root, decision, snapshotId))
        } catch (e: InvalidAction) {
            ParseResult.Invalid(e.message ?: "Invalid action.")
        }
    }

    /**
     * Up to [MAX_FOLLOW_UPS] actions from `"then"`, kept only while each is a plain on-screen action
     * (click, input_text, scroll). The list stops at the first one that is anything else or invalid:
     * a follow-up is an optimisation, never a reason to reject the main action.
     */
    private fun followUps(root: JSONObject, first: PlannerDecision, snapshotId: String): List<PlannerDecision> {
        if (!first.action.chainable) return emptyList()
        val then = root.optJSONArray("then") ?: return emptyList()
        val out = ArrayList<PlannerDecision>()
        for (i in 0 until minOf(then.length(), MAX_FOLLOW_UPS)) {
            val item = then.optJSONObject(i) ?: break
            val json = item.optJSONObject("action") ?: item
            val action = try { parseAction(json, snapshotId) } catch (e: InvalidAction) { break }
            if (!action.chainable) break
            // Typing needs a named field: the focus may have moved by the time a follow-up runs.
            if (action is AgentAction.InputText && action.target == null) break
            // A model can't grant itself permission in a follow-up either; such a chain is not trusted.
            if ((item.keys().asSequence() + json.keys().asSequence()).any { it.lowercase() in TaintPolicy.AUTHORIZATION_CLAIM_KEYS }) break
            out += PlannerDecision(action, thought = "Planned with the previous step", expectation = item.optString("expectation").take(MAX_MESSAGE))
        }
        return out
    }

    private val AgentAction.chainable: Boolean
        get() = this is AgentAction.Click || this is AgentAction.InputText || this is AgentAction.Scroll

    private class InvalidAction(message: String) : Exception(message)

    private fun parseAction(a: JSONObject, snapshotId: String): AgentAction {
        val type = a.optString("action_type").trim().lowercase()
        return when (type) {
            "click", "tap" -> AgentAction.Click(ref(a, snapshotId, required = true)!!)
            "long_press" -> AgentAction.LongPress(ref(a, snapshotId, required = true)!!)
            "input_text", "type" -> {
                val text = a.requireString("text", MAX_TEXT, allowEmpty = true)
                if (text.any { it.isISOControl() && it != '\n' }) throw InvalidAction("text contains control characters")
                AgentAction.InputText(text, ref(a, snapshotId, required = false), a.optBoolean("submit", false))
            }
            "scroll" -> {
                val direction = when (a.optString("direction").lowercase()) {
                    "up" -> ScrollDirection.Up
                    "down" -> ScrollDirection.Down
                    "left" -> ScrollDirection.Left
                    "right" -> ScrollDirection.Right
                    else -> throw InvalidAction("scroll needs direction up|down|left|right")
                }
                AgentAction.Scroll(direction, ref(a, snapshotId, required = false))
            }
            "swipe" -> AgentAction.Swipe(
                coord(a, "from_x"), coord(a, "from_y"), coord(a, "to_x"), coord(a, "to_y"),
                a.optLong("duration_ms", 300).coerceIn(50, 3_000),
            )
            "navigate_back", "back" -> AgentAction.NavigateBack
            "navigate_home", "home" -> AgentAction.NavigateHome
            "open_app" -> AgentAction.OpenApp(a.requireString("app_name", 100))
            "open_settings" -> {
                val page = a.optString("page", "main")
                AgentAction.OpenSettings(SettingsPage.from(page) ?: throw InvalidAction("unknown settings page '$page'"))
            }
            "wait" -> {
                val ms = a.optLong("ms", 1_000)
                if (ms !in 0..MAX_WAIT_MS) throw InvalidAction("wait ms must be within 0..$MAX_WAIT_MS")
                AgentAction.Wait(ms)
            }
            "answer" -> AgentAction.Answer(a.requireString("text", MAX_TEXT))
            "status" -> {
                val goal = a.optString("goal_status").lowercase()
                if (goal != "complete" && goal != "infeasible") throw InvalidAction("status needs goal_status complete|infeasible")
                AgentAction.Status(goal == "complete", a.optString("message").take(MAX_MESSAGE))
            }
            "use_tool" -> {
                val tool = a.requireString("tool", 50)
                val argsJson = a.optJSONObject("args")
                val args = LinkedHashMap<String, String>()
                if (argsJson != null) {
                    if (argsJson.length() > 20) throw InvalidAction("too many tool arguments")
                    for (key in argsJson.keys()) {
                        val v = argsJson.get(key)
                        if (v is org.json.JSONObject || v is org.json.JSONArray) throw InvalidAction("tool argument '$key' must be a plain value")
                        args[key] = v.toString().take(MAX_TEXT)
                    }
                }
                AgentAction.UseTool(tool, args)
            }
            "request_takeover", "take_over" -> AgentAction.RequestTakeover(a.requireString("reason", MAX_MESSAGE))
            "" -> throw InvalidAction("action_type is missing")
            else -> throw InvalidAction("unsupported action_type '$type'")
        }
    }

    private fun ref(a: JSONObject, snapshotId: String, required: Boolean): ElementRef? {
        val raw = a.optString("element").trim().removePrefix("[").removeSuffix("]")
        if (raw.isEmpty()) {
            if (required) throw InvalidAction("\"element\" ref is required")
            return null
        }
        if (!refPattern.matches(raw)) throw InvalidAction("element must look like e12, got '$raw'")
        return ElementRef(raw, a.optString("snapshot").ifBlank { snapshotId })
    }

    private fun coord(a: JSONObject, key: String): Int {
        if (!a.has(key)) throw InvalidAction("$key is required")
        val v = a.optInt(key, -1)
        if (v !in 0..1000) throw InvalidAction("$key must be within 0..1000")
        return v
    }

    private fun JSONObject.requireString(key: String, max: Int, allowEmpty: Boolean = false): String {
        if (!has(key) || isNull(key)) throw InvalidAction("\"$key\" is required")
        val v = optString(key)
        if (!allowEmpty && v.isBlank()) throw InvalidAction("\"$key\" must not be empty")
        if (v.length > max) throw InvalidAction("\"$key\" is longer than $max characters")
        return v
    }

    /** First balanced `{…}` in [raw], ignoring braces inside strings. */
    internal fun extractObject(raw: String): String? {
        val start = raw.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until raw.length) {
            val c = raw[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> if (--depth == 0) return raw.substring(start, i + 1)
            }
        }
        return null
    }
}
