package ai.openassistant.android.agent.memory

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Kinds of long-term memory. Conversation memory is the voice engine's context window, and
 * short-term execution context is the TaskRunner's step history — neither is stored here.
 */
enum class MemoryKind {
    /** Something the user explicitly asked to be remembered ("I prefer Celsius"). */
    Preference,

    /** How an app works ("Wi-Fi is under Network & internet in com.android.settings"). */
    AppKnowledge,

    /** Summary of a finished task: goal, outcome, number of steps. No screen content. */
    Episode,
}

data class MemoryItem(
    val id: String,
    val kind: MemoryKind,
    /** Scope key, e.g. a package name; empty for global items. */
    val key: String,
    val text: String,
    val createdAtMs: Long,
    val userApproved: Boolean = false,
    /**
     * Derived from content the user did not write (screen labels, tool output) in a tainted task.
     * Such items are never confirmed user memory: they are shown to the planner as unverified hints,
     * and a preference can never be untrusted (E5).
     */
    val untrusted: Boolean = false,
)

sealed interface MemoryWrite {
    data object Stored : MemoryWrite
    data class Rejected(val reason: String) : MemoryWrite
}

interface MemoryStore {
    fun add(item: MemoryItem): MemoryWrite
    fun all(): List<MemoryItem>
    fun forget(id: String)
    fun clear(kind: MemoryKind? = null)

    /** Items relevant to [goal] (keyword overlap) and [packageName], most recent first. */
    fun relevant(goal: String, packageName: String?, limit: Int = 8): List<MemoryItem> {
        val words = tokens(goal)
        return all()
            .filter { it.kind != MemoryKind.Episode || tokens(it.text).any(words::contains) }
            .map { item ->
                val overlap = tokens(item.text).count(words::contains)
                val scoped = packageName != null && item.key == packageName
                val relevance = overlap * 2 + (if (scoped) 3 else 0)
                item to (if (relevance > 0 && item.kind == MemoryKind.Preference) relevance + 1 else relevance)
            }
            .filter { (_, score) -> score > 0 }
            .sortedWith(compareByDescending<Pair<MemoryItem, Int>> { it.second }.thenByDescending { it.first.createdAtMs })
            .take(limit)
            .map { it.first }
    }

    private fun tokens(s: String): Set<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()
}

/**
 * Refuses to store anything that looks like a secret or private data. Memory is local, but it
 * is still fed back to the model, so credentials, one-time codes and card numbers never go in.
 */
object SensitiveDataFilter {
    private val patterns = listOf(
        Regex("(?i)\\b(password|passwd|passcode|pin|otp|verification code|one[- ]time code|cvv|cvc|secret|api[_ -]?key|token)\\b"),
        Regex("\\b\\d{4,8}\\b.*(?i)\\bcode\\b|(?i)\\bcode\\b.*\\b\\d{4,8}\\b"),
        Regex("(?i)\\b[A-Z]{2}\\d{2}[A-Z0-9]{11,30}\\b"), // IBAN-like
        Regex("[A-Za-z0-9+/]{32,}={0,2}"), // long tokens
        Regex("(密码|验证码|口令)"),
    )

    fun isSensitive(text: String): Boolean =
        patterns.any { it.containsMatchIn(text) } || containsCardNumber(text)

    private fun containsCardNumber(text: String): Boolean {
        val digits = Regex("(?:\\d[ -]?){13,19}").findAll(text).map { it.value.filter(Char::isDigit) }
        return digits.any { it.length in 13..19 && luhn(it) }
    }

    private fun luhn(number: String): Boolean {
        var sum = 0
        number.reversed().forEachIndexed { i, c ->
            var d = c - '0'
            if (i % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        return sum % 10 == 0
    }
}

/** Policy shared by all stores: preferences need explicit approval; nothing sensitive. */
abstract class PolicyMemoryStore(private val maxItems: Int) : MemoryStore {
    protected abstract fun load(): MutableList<MemoryItem>
    protected abstract fun save(items: List<MemoryItem>)

    @Synchronized override fun add(item: MemoryItem): MemoryWrite {
        if (item.text.isBlank()) return MemoryWrite.Rejected("empty")
        if (item.text.length > MAX_TEXT) return MemoryWrite.Rejected("too long")
        if (item.kind == MemoryKind.Preference && !item.userApproved) {
            return MemoryWrite.Rejected("Preferences are only stored when the user asks for it.")
        }
        if (item.untrusted && (item.kind == MemoryKind.Preference || item.userApproved)) {
            return MemoryWrite.Rejected("Content from other apps cannot become confirmed memory.")
        }
        if (SensitiveDataFilter.isSensitive(item.text)) return MemoryWrite.Rejected("Looks like private or secret data.")
        val items = load()
        items.removeAll { it.kind == item.kind && it.key == item.key && it.text.equals(item.text, ignoreCase = true) }
        items += item
        while (items.size > maxItems) {
            // Evict the oldest non-preference item first.
            val victim = items.filter { it.kind != MemoryKind.Preference }.minByOrNull { it.createdAtMs } ?: items.first()
            items.remove(victim)
        }
        save(items)
        return MemoryWrite.Stored
    }

    @Synchronized override fun all(): List<MemoryItem> = load().toList()

    @Synchronized override fun forget(id: String) {
        save(load().filterNot { it.id == id })
    }

    @Synchronized override fun clear(kind: MemoryKind?) {
        save(if (kind == null) emptyList() else load().filterNot { it.kind == kind })
    }

    private companion object {
        const val MAX_TEXT = 500
    }
}

class InMemoryMemoryStore(maxItems: Int = 200) : PolicyMemoryStore(maxItems) {
    private var items = mutableListOf<MemoryItem>()
    override fun load() = items.toMutableList()
    override fun save(items: List<MemoryItem>) {
        this.items = items.toMutableList()
    }
}

/** JSON file in app-private storage (`filesDir`); never synced or exported. */
class JsonFileMemoryStore(private val file: File, maxItems: Int = 200) : PolicyMemoryStore(maxItems) {
    override fun load(): MutableList<MemoryItem> {
        if (!file.exists()) return mutableListOf()
        return runCatching {
            val array = JSONArray(file.readText())
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                MemoryItem(
                    id = o.getString("id"),
                    kind = MemoryKind.valueOf(o.getString("kind")),
                    key = o.optString("key"),
                    text = o.getString("text"),
                    createdAtMs = o.getLong("t"),
                    userApproved = o.optBoolean("approved"),
                    untrusted = o.optBoolean("untrusted"),
                )
            }.toMutableList()
        }.getOrElse { mutableListOf() }
    }

    override fun save(items: List<MemoryItem>) {
        val array = JSONArray()
        items.forEach {
            array.put(
                JSONObject().put("id", it.id).put("kind", it.kind.name).put("key", it.key)
                    .put("text", it.text).put("t", it.createdAtMs).put("approved", it.userApproved)
                    .put("untrusted", it.untrusted),
            )
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(array.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(array.toString())
            tmp.delete()
        }
    }
}
