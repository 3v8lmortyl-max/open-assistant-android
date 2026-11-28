package ai.openassistant.android.agent.tools

import ai.openassistant.android.agent.safety.RiskLevel
import ai.openassistant.android.agent.safety.SideEffect
import org.json.JSONArray
import org.json.JSONObject

/** Capabilities a tool needs; checked against what the user has granted before it runs. */
enum class Permission { ScreenRead, DeviceControl, Memory }

data class ToolParam(
    val name: String,
    val type: Type,
    val description: String,
    val required: Boolean = true,
    val allowed: List<String>? = null,
    val maxLength: Int = 500,
) {
    enum class Type { String, Integer, Boolean }
}

data class ToolResult(
    val success: Boolean,
    /** Text returned to the planner (kept short). */
    val output: String,
    val data: Map<String, String> = emptyMap(),
)

/** Context handed to a running tool. */
data class ToolContext(val taskId: String, val goal: String)

/**
 * One capability the planner can call by name. Tools are typed: arguments are validated against
 * [params] before [execute] runs, the declared [risk] and [sideEffects] feed the same approval
 * policy as screen actions, and [execute] must honour coroutine cancellation.
 *
 * There is intentionally no shell, file-system, network or arbitrary-intent tool.
 */
interface Tool {
    val name: String
    val description: String
    val params: List<ToolParam>
    val permissions: Set<Permission>
    val risk: RiskLevel
    val sideEffects: Set<SideEffect> get() = emptySet()

    /** Shape of [ToolResult.data] for documentation and MCP export. */
    val resultSchema: Map<String, String> get() = emptyMap()

    suspend fun execute(args: Map<String, String>, context: ToolContext): ToolResult
}

sealed interface ToolValidation {
    data class Valid(val tool: Tool, val args: Map<String, String>) : ToolValidation
    data class Invalid(val reason: String) : ToolValidation
}

/**
 * Registry of in-app tools. New tools are added by registering them; the planner and runner do
 * not change. [describeForPlanner] and [toJsonSchema] produce the tool catalogue for prompts and
 * for exposing the same tools to an optional external MCP client later.
 */
class ToolRegistry(private val granted: () -> Set<Permission> = { Permission.entries.toSet() }) {
    private val tools = LinkedHashMap<String, Tool>()

    fun register(tool: Tool) {
        require(TOOL_NAME.matches(tool.name)) { "Invalid tool name ${tool.name}" }
        require(tool.name !in tools) { "Duplicate tool ${tool.name}" }
        tools[tool.name] = tool
    }

    fun get(name: String): Tool? = tools[name]

    fun all(): List<Tool> = tools.values.toList()

    fun validate(name: String, raw: Map<String, String>): ToolValidation {
        val tool = tools[name] ?: return ToolValidation.Invalid("Unknown tool '$name'. Available: ${tools.keys.joinToString()}")
        val missingPermissions = tool.permissions - granted()
        if (missingPermissions.isNotEmpty()) return ToolValidation.Invalid("Tool '$name' needs permissions not granted: $missingPermissions")
        val unknown = raw.keys - tool.params.map { it.name }.toSet()
        if (unknown.isNotEmpty()) return ToolValidation.Invalid("Unknown arguments for '$name': $unknown")
        val args = LinkedHashMap<String, String>()
        for (p in tool.params) {
            val v = raw[p.name]
            if (v == null) {
                if (p.required) return ToolValidation.Invalid("'$name' needs argument '${p.name}'")
                continue
            }
            if (v.length > p.maxLength) return ToolValidation.Invalid("'${p.name}' is too long")
            when (p.type) {
                ToolParam.Type.Integer -> if (v.toLongOrNull() == null) return ToolValidation.Invalid("'${p.name}' must be an integer")
                ToolParam.Type.Boolean -> if (v != "true" && v != "false") return ToolValidation.Invalid("'${p.name}' must be true or false")
                ToolParam.Type.String -> Unit
            }
            if (p.allowed != null && v !in p.allowed) return ToolValidation.Invalid("'${p.name}' must be one of ${p.allowed}")
            args[p.name] = v
        }
        return ToolValidation.Valid(tool, args)
    }

    fun describeForPlanner(): List<String> = tools.values.map { t ->
        val params = t.params.joinToString(", ") { p -> p.name + (if (p.required) "" else "?") + ": " + p.type.name.lowercase() }
        "${t.name}($params) — ${t.description}"
    }

    /** JSON-Schema style catalogue (the shape MCP `tools/list` uses). */
    fun toJsonSchema(): JSONArray = JSONArray().apply {
        tools.values.forEach { t ->
            val props = JSONObject()
            t.params.forEach { p ->
                props.put(
                    p.name,
                    JSONObject().put("type", p.type.name.lowercase()).put("description", p.description).apply {
                        p.allowed?.let { put("enum", JSONArray(it)) }
                    },
                )
            }
            put(
                JSONObject().put("name", t.name).put("description", t.description).put(
                    "inputSchema",
                    JSONObject().put("type", "object").put("properties", props)
                        .put("required", JSONArray(t.params.filter { it.required }.map { it.name })),
                ),
            )
        }
    }

    private companion object {
        val TOOL_NAME = Regex("^[a-z][a-z0-9_.]{1,48}$")
    }
}
