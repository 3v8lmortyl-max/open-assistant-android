package ai.openassistant.android.agent.screen

/**
 * Compact text rendering of a [ScreenState] for the planner, one line per element (format idea
 * from mobile-mcp's `format-elements.ts`, Apache-2.0): ref, role, quoted label, centre in
 * 0–1000 normalised coordinates, and only non-default states. Bounded by [maxElements] and
 * [maxLabelChars] so a huge list never blows up the prompt. Screenshots are never included.
 */
class ScreenSerializer(
    private val maxElements: Int = 80,
    private val maxLabelChars: Int = 80,
    private val maxTextLines: Int = 25,
) {
    fun serialize(screen: ScreenState): String = buildString {
        append("screen ").append(screen.snapshotId).append(": ").append(screen.packageName ?: "unknown app")
        screen.activityName?.let { append(" / ").append(it) }
        append(" | keyboard ").append(if (screen.keyboardVisible) "shown" else "hidden")
        append(" | tree ").append(screen.quality.name.lowercase()).append('\n')

        val shown = screen.elements.take(maxElements)
        for (e in shown) {
            append('[').append(e.ref).append("] ").append(e.role)
            if (e.label.isNotBlank()) append(" \"").append(e.label.take(maxLabelChars).replace("\"", "'")).append('"')
            e.value?.let { append(" value=\"").append(it.take(maxLabelChars).replace("\"", "'")).append('"') }
            e.placeholder?.let { if (e.value == null) append(" hint=\"").append(it.take(maxLabelChars)).append('"') }
            e.resourceId?.let { if (e.label.isBlank() || e.editable) append(" id=").append(it) }
            append(" @").append(norm(e.tapX, screen.width)).append(',').append(norm(e.tapY, screen.height))
            val flags = buildList {
                if (e.clickable) add("tap")
                if (e.longClickable) add("longpress")
                if (e.editable) add("edit")
                if (e.scrollable) add("scroll")
                if (e.checkable) add(if (e.checked) "on" else "off")
                if (e.selected) add("selected")
                if (e.focused) add("focused")
                if (!e.enabled) add("disabled")
                if (e.secret) add("secret")
                if (e.covered) add("covered by ${coverName(e.coveredBy)}")
                else if (e.coveredBy != null) add("partly covered")
            }
            if (flags.isNotEmpty()) append(" (").append(flags.joinToString(",")).append(')')
            append('\n')
        }
        if (screen.elements.size > shown.size) {
            append("… ").append(screen.elements.size - shown.size).append(" more elements; scroll or ask for a narrower view\n")
        }
        val extraText = screen.visibleText.filter { text -> shown.none { it.label == text } }.take(maxTextLines)
        if (extraText.isNotEmpty()) {
            append("text: ").append(extraText.joinToString(" | ") { it.take(maxLabelChars) }).append('\n')
        }
    }

    private fun coverName(kind: WindowKind?) = when (kind) {
        WindowKind.InputMethod -> "keyboard"
        WindowKind.AccessibilityOverlay -> "overlay"
        WindowKind.System -> "system window"
        WindowKind.Application -> "another window"
        else -> "another window"
    }

    private fun norm(v: Int, size: Int): Int = if (size <= 0) 0 else (v.toLong() * 1000 / size).toInt().coerceIn(0, 1000)
}

/** Why a referenced element can no longer be used. */
enum class StaleCause { SnapshotUnknown, RefRetired, Ambiguous }

sealed interface Resolution {
    data class Current(val element: UiElement) : Resolution

    /** The element moved to a newer snapshot under [element].ref; identity matched by role+label+id. */
    data class Relocated(val element: UiElement) : Resolution
    data class Stale(val cause: StaleCause) : Resolution
}

/**
 * Resolves a model-supplied element reference against the latest screen. A ref from an older
 * snapshot is only followed when the same element (role, label and resource id) appears exactly
 * once on the new screen and has not moved far — otherwise acting would hit the wrong target.
 * (Simplified from the stable-ref idea in Mika's `RefStabilizer`.)
 */
object ElementResolver {
    fun resolve(ref: String, snapshotId: String, original: ScreenState?, latest: ScreenState): Resolution {
        if (snapshotId == latest.snapshotId) {
            return latest.element(ref)?.let { Resolution.Current(it) } ?: Resolution.Stale(StaleCause.RefRetired)
        }
        val old = original?.takeIf { it.snapshotId == snapshotId }?.element(ref)
            ?: return Resolution.Stale(StaleCause.SnapshotUnknown)
        if (old.label.isBlank() && old.resourceId.isNullOrBlank()) return Resolution.Stale(StaleCause.Ambiguous)
        val matches = latest.elements.filter { it.role == old.role && it.label == old.label && it.resourceId == old.resourceId }
        val match = matches.singleOrNull() ?: return Resolution.Stale(if (matches.isEmpty()) StaleCause.RefRetired else StaleCause.Ambiguous)
        val limit = minOf(latest.width, latest.height) * MAX_SHIFT
        val dx = (match.bounds.centerX - old.bounds.centerX).toDouble()
        val dy = (match.bounds.centerY - old.bounds.centerY).toDouble()
        if (kotlin.math.hypot(dx, dy) > limit) return Resolution.Stale(StaleCause.RefRetired)
        return Resolution.Relocated(match)
    }

    private const val MAX_SHIFT = 0.25
}
