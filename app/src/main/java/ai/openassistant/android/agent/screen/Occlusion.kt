package ai.openassistant.android.agent.screen

/**
 * C5: which part of an element a tap can actually reach. A tap goes to the topmost window at that
 * point, so an element under the keyboard, a dialog, a system bar or our own overlay must be tapped
 * in its uncovered part — or not at all. (Idea from OpenPhoneUse `screen/Occlusion.kt`, MIT;
 * this is an independent implementation that finds the largest uncovered rectangle, so corner and
 * multi-window overlaps are handled too.)
 */
object Occlusion {
    /**
     * The largest axis-aligned rectangle of [target] not covered by any of [covers], or null when
     * nothing of [target] is left. Exact for rectangles: the target is split into a grid along every
     * cover edge, and the largest block of uncovered cells is found.
     */
    fun largestUncovered(target: Bounds, covers: List<Bounds>): Bounds? {
        if (target.isEmpty) return null
        val hits = covers.mapNotNull { intersect(target, it) }
        if (hits.isEmpty()) return target
        if (hits.any { it == target }) return null
        val xs = (listOf(target.left, target.right) + hits.flatMap { listOf(it.left, it.right) }).distinct().sorted()
        val ys = (listOf(target.top, target.bottom) + hits.flatMap { listOf(it.top, it.bottom) }).distinct().sorted()
        val cols = xs.size - 1
        val rows = ys.size - 1
        // free[r][c]: the cell between xs[c]..xs[c+1] and ys[r]..ys[r+1] is uncovered.
        val free = Array(rows) { r ->
            BooleanArray(cols) { c ->
                val cx2 = xs[c] + xs[c + 1] // doubled centre avoids rounding on 1-px cells
                val cy2 = ys[r] + ys[r + 1]
                hits.none { h -> cx2 > 2 * h.left && cx2 < 2 * h.right && cy2 > 2 * h.top && cy2 < 2 * h.bottom }
            }
        }
        var best: Bounds? = null
        var bestArea = 0L
        // run[c]: number of consecutive free rows ending at the current row in column c.
        val run = IntArray(cols)
        for (r in 0 until rows) {
            for (c in 0 until cols) run[c] = if (free[r][c]) run[c] + 1 else 0
            for (c1 in 0 until cols) {
                var minRun = Int.MAX_VALUE
                for (c2 in c1 until cols) {
                    minRun = minOf(minRun, run[c2])
                    if (minRun == 0) break
                    val rect = Bounds(xs[c1], ys[r + 1 - minRun], xs[c2 + 1], ys[r + 1])
                    if (rect.area > bestArea) {
                        bestArea = rect.area
                        best = rect
                    }
                }
            }
        }
        return best
    }

    fun intersect(a: Bounds, b: Bounds): Bounds? {
        val l = maxOf(a.left, b.left)
        val t = maxOf(a.top, b.top)
        val r = minOf(a.right, b.right)
        val btm = minOf(a.bottom, b.bottom)
        return if (l < r && t < btm) Bounds(l, t, r, btm) else null
    }
}

/** System gesture strip widths in pixels (from `WindowInsets.Type.systemGestures()` on Android 10+). */
data class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    companion object {
        val NONE = Insets(0, 0, 0, 0)
    }
}

/**
 * C6: keeps injected strokes out of the system gesture strips, where a swipe that *starts* would be
 * taken as Back (sides), Home/recents (bottom) or the notification shade (top). The start point is
 * moved inside the safe area and the whole stroke translated with it, so direction and length are
 * kept; a stroke that cannot keep at least half its length is refused rather than distorted.
 * System navigation itself never needs an edge swipe — the agent uses global Back/Home actions.
 * (Idea from OpenPhoneUse `service/EdgeGuard.kt`, MIT; independent implementation.)
 */
object EdgeGuard {
    data class Stroke(val x1: Int, val y1: Int, val x2: Int, val y2: Int) {
        val length: Double get() = kotlin.math.hypot((x2 - x1).toDouble(), (y2 - y1).toDouble())
    }

    sealed interface Result {
        data class Ok(val stroke: Stroke, val adjusted: Boolean) : Result
        data class Rejected(val reason: String) : Result
    }

    /** Minimum strip widths in dp, used when the platform reports smaller (or no) gesture insets. */
    const val MIN_SIDE_DP = 40
    const val MIN_TOP_DP = 48
    const val MIN_BOTTOM_DP = 56

    /** The effective strips: the larger of the reported gesture insets and the dp minimums. */
    fun strips(gestureInsets: Insets, density: Float): Insets {
        fun dp(v: Int) = (v * density).toInt()
        val side = maxOf(gestureInsets.left, gestureInsets.right, dp(MIN_SIDE_DP))
        return Insets(side, maxOf(gestureInsets.top, dp(MIN_TOP_DP)), side, maxOf(gestureInsets.bottom, dp(MIN_BOTTOM_DP)))
    }

    fun guard(s: Stroke, width: Int, height: Int, strips: Insets): Result {
        if (width <= 0 || height <= 0) return Result.Rejected("The screen size is unknown.")
        fun onScreen(x: Int, y: Int) = x in 0 until width && y in 0 until height
        if (!onScreen(s.x1, s.y1) || !onScreen(s.x2, s.y2)) return Result.Rejected("The gesture starts or ends off screen.")
        val minX = strips.left
        val maxX = width - 1 - strips.right
        val minY = strips.top
        val maxY = height - 1 - strips.bottom
        if (minX > maxX || minY > maxY) return Result.Rejected("No part of the screen is outside the system gesture areas.")
        val x1 = s.x1.coerceIn(minX, maxX)
        val y1 = s.y1.coerceIn(minY, maxY)
        if (x1 == s.x1 && y1 == s.y1) return Result.Ok(s, adjusted = false)
        val dx = x1 - s.x1
        val dy = y1 - s.y1
        val moved = Stroke(x1, y1, (s.x2 + dx).coerceIn(0, width - 1), (s.y2 + dy).coerceIn(0, height - 1))
        if (s.length > 0 && moved.length < s.length / 2) {
            return Result.Rejected("The gesture would start in a system navigation area and cannot be moved without losing its direction.")
        }
        return Result.Ok(moved, adjusted = true)
    }
}
