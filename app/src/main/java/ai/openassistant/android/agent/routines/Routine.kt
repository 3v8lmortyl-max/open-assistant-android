package ai.openassistant.android.agent.routines

import ai.openassistant.android.agent.memory.SensitiveDataFilter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What a recorded step acts on. It is found again by resource id, label and role, never by a
 * snapshot ref; the position is only a tie-breaker (and the last resort for unlabelled icons).
 */
data class Target(
    val role: String,
    /** Label at record time; for a text field its placeholder. May contain a slot such as `{1}`. */
    val label: String,
    val resourceId: String?,
    /** Centre, normalised to 0–1000 of the screen. */
    val x: Int,
    val y: Int,
    val editable: Boolean = false,
) {
    /** Row title ("Mom" of "Mom, see you at 6"): the part of a label that stays stable. */
    val title: String get() = label.substringBefore(", ").trim()
}

/** One step of a learned routine. [packageName] is the app it happens in, when that matters. */
sealed interface RoutineStep {
    val packageName: String?

    data object Home : RoutineStep {
        override val packageName: String? = null
    }

    data class OpenApp(val appPackage: String, val appLabel: String) : RoutineStep {
        override val packageName: String? = null
    }

    data class Tap(val target: Target, override val packageName: String?, val long: Boolean = false) : RoutineStep

    /** [text] may contain slots. */
    data class Type(val target: Target, val text: String, override val packageName: String?) : RoutineStep

    /** A step the user always does themselves (passwords, codes). Replay hands control over here. */
    data class UserStep(val reason: String, override val packageName: String?) : RoutineStep
}

/**
 * A task the user taught by doing it once. Replays run without a model call; the planner only
 * takes over when a step can no longer be found.
 */
data class Routine(
    val id: String,
    /** What the user calls it, e.g. "open my whatsapp" or "message {1}". */
    val name: String,
    val steps: List<RoutineStep>,
    /** App the task ends in; a replay that ends elsewhere did not work. */
    val endPackage: String?,
    val createdAtMs: Long,
    /** Slot values seen while teaching ("1" -> "mom"), used for the test run. */
    val examples: Map<String, String> = emptyMap(),
    /** True once a replay finished on its own. */
    val verified: Boolean = false,
    /** Contains a step that sends, pays, posts, deletes or changes an account: it always asks first. */
    val hasRiskySteps: Boolean = false,
    val runs: Int = 0,
    val successes: Int = 0,
) {
    val slots: List<String> get() = SLOT.findAll(name).map { it.groupValues[1] }.distinct().toList()

    fun displayName(values: Map<String, String> = examples): String = fill(name, values)

    companion object {
        val SLOT = Regex("\\{(\\d+)\\}")

        fun fill(template: String, values: Map<String, String>): String =
            SLOT.replace(template) { m -> values[m.groupValues[1]] ?: m.value }
    }
}

fun RoutineStep.describe(values: Map<String, String> = emptyMap()): String = when (this) {
    RoutineStep.Home -> "Go to the home screen"
    is RoutineStep.OpenApp -> "Open $appLabel"
    is RoutineStep.Tap -> (if (long) "Long-press " else "Tap ") +
        "\"${Routine.fill(target.title.ifBlank { target.resourceId ?: target.role }, values)}\""
    is RoutineStep.Type -> "Type \"${Routine.fill(text, values)}\"" +
        (target.label.takeIf { it.isNotBlank() }?.let { " into \"$it\"" } ?: "")
    is RoutineStep.UserStep -> "You: $reason"
}

/** Finds the routine a sentence asks for. Precise on purpose: a wrong replay is worse than thinking. */
object PhraseMatcher {
    data class Match(val routine: Routine, val values: Map<String, String>)

    private val leading = listOf(
        "hey jarvis", "ok jarvis", "okay jarvis", "jarvis", "please", "can you", "could you", "would you", "will you", "go and", "now",
    )
    private val trailing = listOf("please", "for me", "now", "right now", "thanks", "thank you")
    private val fillers = setOf("my", "the", "a", "an", "app", "application", "please", "for", "me", "up")

    /** Lower case, no punctuation, no wake word or politeness around the request. */
    fun normalize(text: String): String {
        var s = text.lowercase().replace(Regex("[^\\p{L}\\p{N}{}' ]+"), " ").replace(Regex("\\s+"), " ").trim()
        var changed = true
        while (changed) {
            changed = false
            for (p in leading) if (s == p || s.startsWith("$p ")) { s = s.removePrefix(p).trim(); changed = true }
            for (p in trailing) if (s.endsWith(" $p")) { s = s.removeSuffix(p).trim(); changed = true }
        }
        return s
    }

    private fun content(s: String) = s.split(' ').filter { it.isNotBlank() && it !in fillers }

    fun match(utterance: String, routines: List<Routine>): Match? {
        val said = normalize(utterance)
        if (said.isEmpty()) return null
        // 1. Same words (ignoring "my", "the", "app" …) for routines without slots.
        routines.filter { it.slots.isEmpty() }
            .firstOrNull { content(normalize(it.name)) == content(said) }
            ?.let { return Match(it, emptyMap()) }
        // 2. Templates: "message {1}" matches "message dad".
        for (r in routines.filter { it.slots.isNotEmpty() }) {
            val template = normalize(r.name)
            val names = mutableListOf<String>()
            val pattern = buildString {
                append('^')
                var last = 0
                for (m in Routine.SLOT.findAll(template)) {
                    append(Regex.escape(template.substring(last, m.range.first)))
                    append("(.+?)")
                    names += m.groupValues[1]
                    last = m.range.last + 1
                }
                append(Regex.escape(template.substring(last)))
                append('$')
            }
            val m = Regex(pattern).find(said) ?: continue
            val values = names.zip(m.groupValues.drop(1)).toMap()
            if (values.values.all { it.isNotBlank() && it.length <= MAX_SLOT }) return Match(r, values)
        }
        return null
    }

    private const val MAX_SLOT = 60
}

/**
 * Turns a recording into a routine: finds the parts that change (slots), keeps secrets out and
 * marks outward steps. A typed text that also appears in the name ("message mom" + typed "mom")
 * becomes a slot, and so does a later tap on a row titled with that text (the "Mom" chat).
 */
object RoutineBuilder {
    fun build(
        id: String,
        name: String,
        recording: Recording,
        now: Long,
        sideEffect: (label: String, resourceId: String?) -> Any?,
    ): Routine {
        var template = PhraseMatcher.normalize(name)
        val examples = LinkedHashMap<String, String>()
        val steps = recording.steps.map { step ->
            if (step is RoutineStep.Type && SensitiveDataFilter.isSensitive(step.text)) {
                RoutineStep.UserStep("type the private text (it is never saved)", step.packageName)
            } else step
        }.map { step ->
            if (step !is RoutineStep.Type) return@map step
            val value = step.text.trim().lowercase()
            if (value.length < 2 || value.length > 60) return@map step
            val existing = examples.entries.firstOrNull { it.value == value }?.key
            val slot = existing ?: run {
                val at = Regex("(^| )" + Regex.escape(value) + "($| )").find(template) ?: return@map step
                val key = (examples.size + 1).toString()
                val g = at.groups[0]!!
                template = template.substring(0, g.range.first) + at.groupValues[1] + "{$key}" + at.groupValues[2] + template.substring(g.range.last + 1)
                examples[key] = value
                key
            }
            step.copy(text = "{$slot}")
        }.map { step ->
            if (step !is RoutineStep.Tap) return@map step
            val key = examples.entries.firstOrNull { it.value == step.target.title.lowercase() }?.key ?: return@map step
            step.copy(target = step.target.copy(label = "{$key}"))
        }
        val risky = steps.any { s ->
            (s is RoutineStep.Tap && sideEffect(s.target.label, s.target.resourceId) != null)
        }
        return Routine(
            id = id,
            name = template,
            steps = steps,
            endPackage = recording.endPackage,
            createdAtMs = now,
            examples = examples,
            hasRiskySteps = risky,
        )
    }
}

/** Learned routines, in app-private storage only. */
interface RoutineStore {
    fun all(): List<Routine>
    fun save(routine: Routine)
    fun delete(id: String)
}

class InMemoryRoutineStore : RoutineStore {
    private val items = LinkedHashMap<String, Routine>()
    @Synchronized override fun all() = items.values.toList()
    @Synchronized override fun save(routine: Routine) {
        items.remove(routine.id)
        // One routine per name: teaching a task again replaces it.
        items.values.removeAll { it.name == routine.name }
        items[routine.id] = routine
    }
    @Synchronized override fun delete(id: String) {
        items.remove(id)
    }
}

class JsonFileRoutineStore(private val file: File) : RoutineStore {
    @Synchronized override fun all(): List<Routine> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val a = JSONArray(file.readText())
            (0 until a.length()).mapNotNull { i -> runCatching { RoutineCodec.decode(a.getJSONObject(i)) }.getOrNull() }
        }.getOrElse { emptyList() }
    }

    @Synchronized override fun save(routine: Routine) {
        write(all().filterNot { it.id == routine.id || it.name == routine.name } + routine)
    }

    @Synchronized override fun delete(id: String) {
        write(all().filterNot { it.id == id })
    }

    private fun write(items: List<Routine>) {
        val text = JSONArray().apply { items.forEach { put(RoutineCodec.encode(it)) } }.toString()
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(text)
            tmp.delete()
        }
    }
}

object RoutineCodec {
    fun encode(r: Routine): JSONObject = JSONObject()
        .put("v", 1).put("id", r.id).put("name", r.name).put("end", r.endPackage ?: JSONObject.NULL)
        .put("t", r.createdAtMs).put("verified", r.verified).put("risky", r.hasRiskySteps)
        .put("runs", r.runs).put("ok", r.successes)
        .put("examples", JSONObject(r.examples as Map<*, *>))
        .put("steps", JSONArray().apply { r.steps.forEach { put(encode(it)) } })

    fun decode(o: JSONObject): Routine = Routine(
        id = o.getString("id"),
        name = o.getString("name"),
        steps = o.getJSONArray("steps").let { a -> (0 until a.length()).map { decodeStep(a.getJSONObject(it)) } },
        endPackage = o.optStringOrNull("end"),
        createdAtMs = o.getLong("t"),
        examples = o.optJSONObject("examples")?.let { e -> e.keys().asSequence().associateWith { e.getString(it) } }.orEmpty(),
        verified = o.optBoolean("verified"),
        hasRiskySteps = o.optBoolean("risky"),
        runs = o.optInt("runs"),
        successes = o.optInt("ok"),
    )

    private fun encode(s: RoutineStep): JSONObject = when (s) {
        RoutineStep.Home -> JSONObject().put("k", "home")
        is RoutineStep.OpenApp -> JSONObject().put("k", "open").put("app", s.appPackage).put("label", s.appLabel)
        is RoutineStep.Tap -> JSONObject().put("k", if (s.long) "long" else "tap").put("pkg", s.packageName ?: JSONObject.NULL).put("target", encode(s.target))
        is RoutineStep.Type -> JSONObject().put("k", "type").put("pkg", s.packageName ?: JSONObject.NULL).put("target", encode(s.target)).put("text", s.text)
        is RoutineStep.UserStep -> JSONObject().put("k", "user").put("pkg", s.packageName ?: JSONObject.NULL).put("reason", s.reason)
    }

    private fun decodeStep(o: JSONObject): RoutineStep = when (val k = o.getString("k")) {
        "home" -> RoutineStep.Home
        "open" -> RoutineStep.OpenApp(o.getString("app"), o.getString("label"))
        "tap", "long" -> RoutineStep.Tap(decodeTarget(o.getJSONObject("target")), o.optStringOrNull("pkg"), long = k == "long")
        "type" -> RoutineStep.Type(decodeTarget(o.getJSONObject("target")), o.getString("text"), o.optStringOrNull("pkg"))
        "user" -> RoutineStep.UserStep(o.getString("reason"), o.optStringOrNull("pkg"))
        else -> error("Unknown step $k")
    }

    private fun encode(t: Target) = JSONObject().put("role", t.role).put("label", t.label).put("id", t.resourceId ?: JSONObject.NULL)
        .put("x", t.x).put("y", t.y).put("edit", t.editable)

    private fun decodeTarget(o: JSONObject) = Target(
        role = o.getString("role"), label = o.getString("label"), resourceId = o.optStringOrNull("id"),
        x = o.getInt("x"), y = o.getInt("y"), editable = o.optBoolean("edit"),
    )

    private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
}
