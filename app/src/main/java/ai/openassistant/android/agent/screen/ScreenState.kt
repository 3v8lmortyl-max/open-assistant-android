package ai.openassistant.android.agent.screen

/** Pixel rectangle in screen coordinates. */
data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val area: Long get() = width.toLong() * height
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val isEmpty: Boolean get() = width == 0 || height == 0

    fun contains(x: Int, y: Int): Boolean = x in left until right && y in top until bottom

    fun clippedTo(width: Int, height: Int): Bounds = Bounds(
        left.coerceIn(0, width), top.coerceIn(0, height), right.coerceIn(0, width), bottom.coerceIn(0, height),
    )

    override fun toString(): String = "[$left,$top,$right,$bottom]"
}

enum class WindowKind { Application, System, InputMethod, AccessibilityOverlay, Other }

/**
 * Platform-neutral copy of one accessibility node. The Android adapter builds these from
 * `AccessibilityNodeInfo`; everything downstream is plain Kotlin and JVM-testable.
 * [handle] lets the adapter map an element back to its live node to act on it.
 */
data class RawNode(
    val className: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val hintText: String? = null,
    val viewId: String? = null,
    val bounds: Bounds,
    val visible: Boolean = true,
    val clickable: Boolean = false,
    val longClickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val focused: Boolean = false,
    val password: Boolean = false,
    val handle: Int = -1,
    val children: List<RawNode> = emptyList(),
)

data class RawWindow(
    val id: Int,
    val kind: WindowKind,
    val layer: Int,
    val packageName: String?,
    val title: String? = null,
    val active: Boolean = false,
    val root: RawNode?,
    /** Window bounds on screen; when null the root node's bounds are used. */
    val bounds: Bounds? = null,
)

/** One element the model can refer to by [ref]. */
data class UiElement(
    val ref: String,
    val role: String,
    val label: String,
    val bounds: Bounds,
    val resourceId: String? = null,
    val clickable: Boolean = false,
    val longClickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val focused: Boolean = false,
    /** Password field: its content is never read or exposed. */
    val secret: Boolean = false,
    /** Placeholder text of an empty input field. */
    val placeholder: String? = null,
    /** Current text of an input field (never set for [secret] fields). */
    val value: String? = null,
    val windowId: Int = 0,
    val handle: Int = -1,
    /**
     * C5: where a tap reaches this element — the largest part not under a higher window (and, when
     * possible, not on a nested control). Null means the whole [bounds].
     */
    val tapRegion: Bounds? = null,
    /** No usable part of the element is reachable by touch (fully or almost fully covered). */
    val covered: Boolean = false,
    /** The kind of window covering it (keyboard, dialog/system, overlay), when any is. */
    val coveredBy: WindowKind? = null,
) {
    val interactive: Boolean get() = clickable || longClickable || editable || scrollable || checkable

    /** The point a gesture on this element should use (centre of [tapRegion]). */
    val tapX: Int get() = (tapRegion ?: bounds).centerX
    val tapY: Int get() = (tapRegion ?: bounds).centerY
}

enum class TreeQuality {
    /** Enough labelled elements to act from the tree alone. */
    Good,
    /** Few labels (canvas-drawn UI, games, web views without a11y); a screenshot would help. */
    Sparse,
    /** No readable application window. */
    Empty,
}

/** A compact, model-ready description of what is on screen right now. */
data class ScreenState(
    val snapshotId: String,
    val packageName: String?,
    val activityName: String? = null,
    /** One-line summary, e.g. "Settings — Wi-Fi". */
    val screenDescription: String,
    val visibleText: List<String>,
    val interactiveElements: List<UiElement>,
    /** All referable elements (interactive and labelled text), top window first. */
    val elements: List<UiElement>,
    val windows: List<WindowSummary>,
    val width: Int,
    val height: Int,
    val keyboardVisible: Boolean,
    val quality: TreeQuality,
    /** Changes whenever any visible text, bounds or state changes. */
    val fingerprint: Long,
    val timestampMs: Long,
    /** Opaque reference to a screenshot taken for this state, if any. Never sent by default. */
    val screenshotReference: String? = null,
) {
    fun element(ref: String): UiElement? = elements.firstOrNull { it.ref == ref }
}

data class WindowSummary(val id: Int, val kind: WindowKind, val packageName: String?, val title: String?, val elementCount: Int)
