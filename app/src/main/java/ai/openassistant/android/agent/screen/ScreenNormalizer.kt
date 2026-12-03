package ai.openassistant.android.agent.screen

/**
 * Turns raw accessibility windows into a [ScreenState].
 *
 * Algorithm re-implemented from Mika's `ScreenReader` (Apache-2.0; see NOTICE): content windows
 * only (the keyboard and accessibility overlays are not part of the app being operated, but the
 * keyboard's presence is recorded), top layer first; depth-capped traversal; tiny and invisible
 * nodes skipped; clickable containers without their own label take their children's text;
 * duplicates (same role, label and bounds) collapsed; password fields never expose their text;
 * an FNV-1a fingerprint over every visible node's class, text, bounds and state so *any* change
 * (including only focus or a checkbox) is detectable.
 */
class ScreenNormalizer(
    private val maxDepth: Int = 80,
    private val minSizePx: Int = 5,
    private val aggregateMaxChars: Int = 60,
) {
    fun normalize(
        windows: List<RawWindow>,
        width: Int,
        height: Int,
        snapshotId: String,
        timestampMs: Long,
        activityName: String? = null,
        /** Display density (px per dp), for the minimum reachable size of a partly covered element. */
        density: Float = 1f,
    ): ScreenState {
        val keyboardVisible = windows.any { it.kind == WindowKind.InputMethod }
        val content = windows
            .filter { it.kind != WindowKind.InputMethod && it.kind != WindowKind.AccessibilityOverlay }
            .sortedByDescending { it.layer }
        val elements = mutableListOf<UiElement>()
        val visibleText = mutableListOf<String>()
        val seen = HashSet<String>()
        val summaries = mutableListOf<WindowSummary>()
        var hash = FNV_OFFSET

        for (window in content) {
            val before = elements.size
            val root = window.root
            if (root != null) {
                fun visit(node: RawNode, depth: Int) {
                    if (depth > maxDepth) return
                    if (node.visible) {
                        hash = mix(hash, node.className, node.text, node.contentDescription, node.bounds.toString(), stateBits(node))
                        val bounds = node.bounds.clippedTo(width, height)
                        val own = ownLabel(node)
                        own?.let { if (!node.password) visibleText += it }
                        val usable = bounds.width >= minSizePx && bounds.height >= minSizePx
                        val interactive = node.clickable || node.longClickable || node.editable || node.scrollable || node.checkable
                        if (usable && (own != null || interactive)) {
                            val label = own ?: if (node.clickable || node.longClickable) aggregateLabel(node) else ""
                            val role = roleOf(node)
                            if (seen.add("$role|$label|$bounds")) {
                                elements += UiElement(
                                    ref = "e${elements.size + 1}",
                                    role = role,
                                    label = if (node.password) "password field" else label,
                                    bounds = bounds,
                                    resourceId = node.viewId?.substringAfter(":id/")?.takeIf { it.isNotBlank() },
                                    clickable = node.clickable,
                                    longClickable = node.longClickable,
                                    editable = node.editable,
                                    scrollable = node.scrollable,
                                    checkable = node.checkable,
                                    checked = node.checked,
                                    selected = node.selected,
                                    enabled = node.enabled,
                                    focused = node.focused,
                                    secret = node.password,
                                    placeholder = if (node.editable) node.hintText?.trim()?.takeIf { it.isNotEmpty() } else null,
                                    value = if (node.editable && !node.password) node.text?.trim()?.takeIf { it.isNotEmpty() && it != node.hintText } else null,
                                    windowId = window.id,
                                    handle = node.handle,
                                )
                            }
                        }
                    }
                    for (child in node.children) visit(child, depth + 1)
                }
                visit(root, 0)
            }
            summaries += WindowSummary(window.id, window.kind, window.packageName, window.title, elements.size - before)
        }

        occlude(elements, windows, width, height, density)

        val topApp = content.firstOrNull { it.kind == WindowKind.Application && it.root != null }
        val packageName = topApp?.packageName ?: content.firstOrNull()?.packageName
        val labelled = elements.count { it.label.isNotBlank() }
        val quality = when {
            content.none { it.root != null } -> TreeQuality.Empty
            labelled < SPARSE_LABELS -> TreeQuality.Sparse
            else -> TreeQuality.Good
        }
        val title = topApp?.title?.takeIf { it.isNotBlank() }
        return ScreenState(
            snapshotId = snapshotId,
            packageName = packageName,
            activityName = activityName,
            screenDescription = listOfNotNull(title ?: packageName, visibleText.firstOrNull()?.take(60))
                .distinct().joinToString(" — ").ifEmpty { "Unknown screen" },
            visibleText = visibleText.distinct(),
            interactiveElements = elements.filter { it.interactive },
            elements = elements,
            windows = summaries,
            width = width,
            height = height,
            keyboardVisible = keyboardVisible,
            quality = quality,
            fingerprint = hash,
            timestampMs = timestampMs,
        )
    }

    /**
     * C5: marks what of each element a tap can reach. Every window on a higher layer covers it —
     * including the keyboard and accessibility overlays (ours too), which are not content but do
     * take touches. Nested interactive elements are avoided when enough remains without them.
     */
    private fun occlude(elements: MutableList<UiElement>, windows: List<RawWindow>, width: Int, height: Int, density: Float) {
        val minSize = (MIN_TAP_DP * density).toInt().coerceAtLeast(1)
        val layers = windows.associate { it.id to it.layer }
        val windowRects = windows.mapNotNull { w -> (w.bounds ?: w.root?.bounds)?.clippedTo(width, height)?.takeIf { !it.isEmpty }?.let { w to it } }
        for (i in elements.indices) {
            val e = elements[i]
            if (e.bounds.isEmpty) continue
            val layer = layers[e.windowId] ?: continue
            val own = windowRects.firstOrNull { it.first.id == e.windowId }
            // A focused dialog or popup over this app window takes every touch on it (outside taps
            // dismiss it), not only those inside its own rectangle.
            val modal = own != null && !own.first.active && windowRects.any { (w, r) ->
                w.layer > layer && w.kind == WindowKind.Application && w.active && Occlusion.intersect(r, own.second) != null
            }
            if (modal) {
                elements[i] = e.copy(tapRegion = null, covered = true, coveredBy = WindowKind.Application)
                continue
            }
            val above = windowRects.filter { (w, r) -> w.layer > layer && Occlusion.intersect(r, e.bounds) != null }
            val hard = Occlusion.largestUncovered(e.bounds, above.map { it.second })
            val coveredBy = above.firstOrNull()?.first?.kind
            if (hard == null || hard.width < minSize || hard.height < minSize) {
                elements[i] = e.copy(tapRegion = null, covered = true, coveredBy = coveredBy ?: WindowKind.Other)
                continue
            }
            val nested = if (e.clickable || e.longClickable) {
                elements.filter { o -> o !== e && o.windowId == e.windowId && (o.clickable || o.editable || o.checkable) && o.bounds != e.bounds && inside(o.bounds, e.bounds) }
                    .map { it.bounds }
            } else emptyList()
            val soft = if (nested.isEmpty()) hard else Occlusion.largestUncovered(hard, nested)?.takeIf { it.width >= minSize && it.height >= minSize } ?: hard
            if (soft != e.bounds) elements[i] = e.copy(tapRegion = soft, coveredBy = if (hard != e.bounds) coveredBy else null)
        }
    }

    /**
     * Role, label and resource id of one node exactly as [normalize] gives its element. Teach mode
     * records the node a user tapped with this, so a replay finds it again by the same label.
     */
    fun identify(node: RawNode): ElementIdentity = ElementIdentity(
        role = roleOf(node),
        label = when {
            node.password -> "password field"
            // A field's text is what was typed; its placeholder is what identifies it.
            node.editable -> node.hintText?.trim().orEmpty()
            else -> ownLabel(node) ?: if (node.clickable || node.longClickable) aggregateLabel(node) else ""
        },
        resourceId = node.viewId?.substringAfter(":id/")?.takeIf { it.isNotBlank() },
    )

    private fun inside(inner: Bounds, outer: Bounds) =
        inner.left >= outer.left && inner.top >= outer.top && inner.right <= outer.right && inner.bottom <= outer.bottom

    private fun ownLabel(node: RawNode): String? {
        if (node.password) return node.hintText?.trim()?.takeIf { it.isNotEmpty() }
        return node.text?.trim()?.takeIf { it.isNotEmpty() }
            ?: node.contentDescription?.trim()?.takeIf { it.isNotEmpty() }
            ?: node.hintText?.trim()?.takeIf { it.isNotEmpty() && node.editable }
    }

    /** Clickable rows often carry their text on children ("Wi-Fi" + "Connected"). */
    private fun aggregateLabel(node: RawNode): String {
        val parts = mutableListOf<String>()
        fun collect(n: RawNode, depth: Int) {
            if (depth > 6 || parts.sumOf { it.length } >= aggregateMaxChars) return
            for (child in n.children) {
                if (!child.visible) continue
                if (!child.password) {
                    (child.text?.trim()?.takeIf { it.isNotEmpty() } ?: child.contentDescription?.trim()?.takeIf { it.isNotEmpty() })
                        ?.let { parts += it }
                }
                collect(child, depth + 1)
            }
        }
        collect(node, 0)
        return parts.distinct().joinToString(", ").take(aggregateMaxChars)
    }

    private fun roleOf(node: RawNode): String {
        val cls = node.className?.substringAfterLast('.').orEmpty()
        return when {
            node.editable -> "textfield"
            cls.contains("Switch") -> "switch"
            cls.contains("CheckBox") -> "checkbox"
            cls.contains("RadioButton") -> "radio"
            cls.contains("SeekBar") -> "slider"
            cls.contains("Button") -> "button"
            cls.contains("RecyclerView") || cls.contains("ListView") || cls.contains("ScrollView") || cls.contains("GridView") -> "list"
            cls.contains("Image") -> if (node.clickable) "button" else "image"
            cls.contains("WebView") -> "web"
            node.checkable -> "checkbox"
            node.scrollable -> "list"
            node.clickable -> "item"
            else -> "text"
        }
    }

    private fun stateBits(n: RawNode): String = buildString {
        if (n.checked) append('c')
        if (n.selected) append('s')
        if (n.focused) append('f')
        if (!n.enabled) append('d')
    }

    private fun mix(seed: Long, vararg parts: Any?): Long {
        var h = seed
        for (p in parts) {
            val s = p?.toString() ?: "\u0000"
            for (ch in s) {
                h = h xor ch.code.toLong()
                h *= FNV_PRIME
            }
            h = h xor 0x1F
            h *= FNV_PRIME
        }
        return h
    }

    private companion object {
        const val FNV_OFFSET = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        const val FNV_PRIME = 0x100000001b3L
        const val SPARSE_LABELS = 3
        /** Smallest uncovered side, in dp, that still counts as safely tappable. */
        const val MIN_TAP_DP = 8
    }
}

data class ElementIdentity(val role: String, val label: String, val resourceId: String?)
