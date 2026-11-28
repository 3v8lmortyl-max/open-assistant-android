package ai.openassistant.android.agent.safety

import org.json.JSONObject
import java.io.File

data class AuditEntry(
    val timestampMs: Long,
    val taskId: String,
    val event: String,
    val detail: String,
    val risk: RiskLevel? = null,
)

/**
 * Append-only record of what the agent did and what the user approved. It records *actions*
 * (e.g. "click e4 'Wi-Fi'", "typed 12 characters") — never typed text, screen contents,
 * credentials or screenshots.
 */
interface AuditLog {
    fun record(entry: AuditEntry)
    fun recent(limit: Int = 100): List<AuditEntry>
}

class InMemoryAuditLog : AuditLog {
    private val entries = ArrayList<AuditEntry>()

    @Synchronized override fun record(entry: AuditEntry) {
        entries += entry
    }

    @Synchronized override fun recent(limit: Int): List<AuditEntry> = entries.takeLast(limit)
}

/** JSON-lines file in app-private storage, trimmed to [maxEntries]. */
class FileAuditLog(private val file: File, private val maxEntries: Int = 2_000) : AuditLog {
    @Synchronized override fun record(entry: AuditEntry) {
        file.parentFile?.mkdirs()
        val line = JSONObject()
            .put("t", entry.timestampMs)
            .put("task", entry.taskId)
            .put("event", entry.event)
            .put("detail", entry.detail.take(500))
            .put("risk", entry.risk?.name)
            .toString()
        file.appendText(line + "\n")
        if (file.length() > maxEntries * 400L) {
            val kept = file.readLines().takeLast(maxEntries)
            file.writeText(kept.joinToString("\n", postfix = "\n"))
        }
    }

    @Synchronized override fun recent(limit: Int): List<AuditEntry> {
        if (!file.exists()) return emptyList()
        return file.readLines().takeLast(limit).mapNotNull { line ->
            runCatching {
                val j = JSONObject(line)
                AuditEntry(
                    timestampMs = j.getLong("t"),
                    taskId = j.getString("task"),
                    event = j.getString("event"),
                    detail = j.optString("detail"),
                    risk = j.optString("risk").takeIf { it.isNotBlank() && it != "null" }?.let { RiskLevel.valueOf(it) },
                )
            }.getOrNull()
        }
    }
}
