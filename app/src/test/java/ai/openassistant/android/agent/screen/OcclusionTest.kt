package ai.openassistant.android.agent.screen

import ai.openassistant.android.agent.FakeDevice
import ai.openassistant.android.agent.H
import ai.openassistant.android.agent.W
import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.action.ActionStatus
import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.DeviceCommand
import ai.openassistant.android.agent.action.ElementRef
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** C5 (occlusion-safe taps) and C6 (gesture edge guard): pure geometry plus the executor path. */
class OcclusionTest {
    private val normalizer = ScreenNormalizer()
    private var n = 0

    private fun btn(label: String, b: Bounds, id: String = label.lowercase()) =
        RawNode(className = "android.widget.Button", text = label, bounds = b, clickable = true, viewId = "app:id/$id")

    private fun app(vararg nodes: RawNode) = RawWindow(1, WindowKind.Application, 1, "com.example", "App", active = true,
        root = RawNode(className = "android.widget.FrameLayout", bounds = Bounds(0, 0, W, H), children = nodes.toList()))

    private fun keyboard(top: Int = 1600) = RawWindow(2, WindowKind.InputMethod, 3, "com.ime", null, root = RawNode(bounds = Bounds(0, top, W, H)))
    private fun dialog(b: Bounds, vararg nodes: RawNode) = RawWindow(3, WindowKind.Application, 2, "com.example", "Dialog",
        root = RawNode(className = "android.widget.FrameLayout", bounds = b, children = nodes.toList()))
    private fun overlay(b: Bounds) = RawWindow(4, WindowKind.AccessibilityOverlay, 9, "ai.openassistant.android", null, root = RawNode(bounds = b), bounds = b)

    private fun screenOf(vararg windows: RawWindow, density: Float = 1f, w: Int = W, h: Int = H) =
        normalizer.normalize(windows.toList(), w, h, "o${++n}", 0, density = density)

    private fun ScreenState.byLabel(l: String) = elements.first { it.label == l }

    // --- geometry ---

    @Test fun `largest uncovered rectangle handles bands, corners and full cover`() {
        val t = Bounds(0, 0, 100, 100)
        assertEquals(t, Occlusion.largestUncovered(t, emptyList()))
        assertEquals(Bounds(0, 0, 100, 60), Occlusion.largestUncovered(t, listOf(Bounds(-10, 60, 200, 300))))
        // Corner + side: best is the bottom-left block, which a band-only algorithm would miss.
        assertEquals(Bounds(0, 30, 70, 100), Occlusion.largestUncovered(t, listOf(Bounds(0, 0, 40, 30), Bounds(70, 0, 100, 100))))
        // A band from the right edge through the middle: three 4000 px² blocks remain; one is chosen.
        assertEquals(4000L, Occlusion.largestUncovered(t, listOf(Bounds(40, 40, 100, 60)))!!.area)
        assertNull(Occlusion.largestUncovered(t, listOf(Bounds(-5, -5, 105, 105))))
        assertNull(Occlusion.largestUncovered(t, listOf(Bounds(0, 0, 50, 100), Bounds(50, 0, 100, 100))))
    }

    @Test fun `keyboard covering a field marks it covered by the keyboard`() {
        val s = screenOf(app(RawNode(className = "android.widget.EditText", hintText = "Note", text = "Note", bounds = Bounds(60, 1700, W - 60, 1850), editable = true, clickable = true, viewId = "app:id/note")), keyboard())
        val f = s.elements.single { it.editable }
        assertTrue(f.covered)
        assertEquals(WindowKind.InputMethod, f.coveredBy)
        assertTrue(ScreenSerializer().serialize(s).contains("covered by keyboard"))
    }

    @Test fun `dialog covering a button blocks the click and nothing is dispatched`() = runTest {
        val s = screenOf(app(btn("Delete", Bounds(100, 1000, 980, 1150))), dialog(Bounds(50, 800, W - 50, 1400), btn("OK", Bounds(100, 1250, 980, 1350))))
        val target = s.byLabel("Delete")
        assertTrue(target.covered)
        val device = FakeDevice(this, s)
        val r = ActionExecutor(device).execute("a", AgentAction.Click(ElementRef(target.ref, s.snapshotId)), s)
        assertEquals(ActionStatus.Blocked, r.status)
        assertTrue(r.error!!.contains("covered"))
        assertTrue(device.performed.isEmpty())
        // The dialog's own button is on top and tappable.
        assertFalse(s.byLabel("OK").covered)
    }

    @Test fun `a focused dialog makes the whole window below unreachable, even outside its rectangle`() {
        val app = app(btn("Settings", Bounds(100, 300, 980, 450))).copy(active = false)
        val dlg = dialog(Bounds(100, 1000, 980, 1400), btn("OK", Bounds(150, 1250, 930, 1350))).copy(active = true)
        val s = screenOf(app, dlg)
        assertTrue(s.byLabel("Settings").covered)
        assertFalse(s.byLabel("OK").covered)
        // Split screen: the other app's window does not overlap, so it stays reachable.
        val left = RawWindow(1, WindowKind.Application, 1, "a", null, root = RawNode(bounds = Bounds(0, 0, W, 1190), children = listOf(btn("Top", Bounds(100, 300, 980, 450)))))
        val right = RawWindow(2, WindowKind.Application, 2, "b", null, active = true, root = RawNode(bounds = Bounds(0, 1210, W, H), children = listOf(btn("Bottom", Bounds(100, 1500, 980, 1650)))))
        assertFalse(screenOf(left, right).byLabel("Top").covered)
    }

    @Test fun `partially covered target is tapped in its uncovered part`() = runTest {
        val s = screenOf(app(btn("Next", Bounds(100, 1500, 980, 1700))), keyboard(top = 1600))
        val e = s.byLabel("Next")
        assertFalse(e.covered)
        assertEquals(Bounds(100, 1500, 980, 1600), e.tapRegion)
        assertEquals(WindowKind.InputMethod, e.coveredBy)
        assertTrue(e.tapY < 1600)
        val device = FakeDevice(this, s).apply { reject = { if (it is DeviceCommand.ClickElement) "custom view" else null } }
        ActionExecutor(device).execute("a", AgentAction.Click(ElementRef(e.ref, s.snapshotId)), s)
        val tap = device.performed.filterIsInstance<DeviceCommand.TapPoint>().single()
        assertTrue("tap ${tap.y} must be above the keyboard", tap.y in 1500 until 1600)
        assertTrue(tap.x in 100 until 980)
    }

    @Test fun `tiny uncovered sliver counts as covered, scaled by density`() {
        // 20 px of the button stay visible above the keyboard.
        val raw = arrayOf(app(btn("Go", Bounds(100, 1580, 980, 1700))), keyboard(top = 1600))
        assertFalse("20 px >= 8 dp at density 1", screenOf(*raw, density = 1f).byLabel("Go").covered)
        assertTrue("20 px < 8 dp at density 3 (24 px)", screenOf(*raw, density = 3f).byLabel("Go").covered)
        assertTrue(screenOf(app(btn("Go", Bounds(100, 1596, 980, 1700))), keyboard(top = 1600)).byLabel("Go").covered)
    }

    @Test fun `our own overlay counts as a cover`() {
        val s = screenOf(app(btn("Back", Bounds(0, 0, 200, 150))), overlay(Bounds(0, 0, W, 120)))
        val e = s.byLabel("Back")
        assertEquals(Bounds(0, 120, 200, 150), e.tapRegion)
        assertEquals(WindowKind.AccessibilityOverlay, e.coveredBy)
    }

    @Test fun `nested clickable control is avoided when the row has room elsewhere`() {
        val toggle = RawNode(className = "android.widget.Switch", bounds = Bounds(400, 300, 680, 480), clickable = true, checkable = true, contentDescription = "Toggle")
        val row = RawNode(className = "android.widget.LinearLayout", bounds = Bounds(0, 300, W, 480), clickable = true, contentDescription = "Wi-Fi row", children = listOf(toggle))
        val e = screenOf(app(row)).byLabel("Wi-Fi row")
        assertFalse(e.covered)
        assertNull("not occluded by a window", e.coveredBy)
        assertFalse("tap must not land on the switch", Bounds(400, 300, 680, 480).contains(e.tapX, e.tapY))
    }

    @Test fun `stale or moved reference is re-resolved and checked against the fresh screen`() = runTest {
        val seen = screenOf(app(btn("Pay", Bounds(100, 1000, 980, 1150))))
        val fresh = screenOf(app(btn("Pay", Bounds(100, 1000, 980, 1150))), dialog(Bounds(0, 900, W, 1300)))
        val device = FakeDevice(this, fresh)
        val r = ActionExecutor(device).execute("a", AgentAction.Click(ElementRef(seen.byLabel("Pay").ref, seen.snapshotId)), seen)
        assertEquals("the dialog appeared after the planner looked", ActionStatus.Blocked, r.status)
        assertTrue(device.performed.isEmpty())

        // Unknown snapshot: refused as stale, never tapped at an old point.
        val r2 = ActionExecutor(device).execute("b", AgentAction.Click(ElementRef("e1", "gone")), seen)
        assertEquals(ActionStatus.Blocked, r2.status)
        assertTrue(device.performed.isEmpty())
    }

    @Test fun `typing into a field under the keyboard still works but a dialog-covered field is refused`() = runTest {
        val field = RawNode(className = "android.widget.EditText", hintText = "Note", bounds = Bounds(60, 1700, W - 60, 1850), editable = true, clickable = true, focused = true, viewId = "app:id/note")
        val kb = screenOf(app(field), keyboard())
        val dev = FakeDevice(this, kb)
        ActionExecutor(dev).execute("a", AgentAction.InputText("hi", null), kb)
        assertTrue(dev.performed.any { it is DeviceCommand.SetText })

        val dlg = screenOf(app(field), dialog(Bounds(0, 1500, W, H)))
        val dev2 = FakeDevice(this, dlg)
        val r = ActionExecutor(dev2).execute("b", AgentAction.InputText("hi", null), dlg)
        assertEquals(ActionStatus.Blocked, r.status)
        assertTrue(dev2.performed.isEmpty())
    }

    // --- C6 edge guard ---

    private val portrait = EdgeGuard.strips(Insets(60, 80, 60, 70), density = 2.75f) // side 110, top 132, bottom 154

    @Test fun `density converts the minimum strips and reported insets win when larger`() {
        assertEquals(Insets(120, 144, 120, 168), EdgeGuard.strips(Insets.NONE, 3f))
        assertEquals(Insets(200, 144, 200, 300), EdgeGuard.strips(Insets(200, 0, 10, 300), 3f))
    }

    @Test fun `a swipe starting in the side strip is moved inward and keeps its vector`() {
        val r = EdgeGuard.guard(EdgeGuard.Stroke(5, 1200, 700, 1200), W, H, portrait) as EdgeGuard.Result.Ok
        assertTrue(r.adjusted)
        assertEquals(110, r.stroke.x1)
        assertEquals(805, r.stroke.x2)
        assertEquals(1200, r.stroke.y1)
    }

    @Test fun `swipes from the top and bottom strips start in the safe area`() {
        val shade = EdgeGuard.guard(EdgeGuard.Stroke(540, 10, 540, 900), W, H, portrait) as EdgeGuard.Result.Ok
        assertEquals(132, shade.stroke.y1)
        val home = EdgeGuard.guard(EdgeGuard.Stroke(540, H - 5, 540, 1200), W, H, portrait) as EdgeGuard.Result.Ok
        assertEquals(H - 1 - 154, home.stroke.y1)
        assertTrue(home.stroke.y2 < home.stroke.y1)
    }

    @Test fun `a swipe already in the safe area is unchanged`() {
        val s = EdgeGuard.Stroke(540, 1800, 540, 600)
        assertEquals(EdgeGuard.Result.Ok(s, adjusted = false), EdgeGuard.guard(s, W, H, portrait))
    }

    @Test fun `impossible gestures are rejected`() {
        assertTrue(EdgeGuard.guard(EdgeGuard.Stroke(-1, 100, 300, 100), W, H, portrait) is EdgeGuard.Result.Rejected)
        assertTrue(EdgeGuard.guard(EdgeGuard.Stroke(100, 100, 300, H + 10), W, H, portrait) is EdgeGuard.Result.Rejected)
        assertTrue(EdgeGuard.guard(EdgeGuard.Stroke(10, 10, 20, 20), 200, 200, Insets(120, 0, 120, 0)) is EdgeGuard.Result.Rejected)
        assertTrue(EdgeGuard.guard(EdgeGuard.Stroke(10, 10, 20, 20), 0, 0, portrait) is EdgeGuard.Result.Rejected)
    }

    @Test fun `landscape uses the rotated size and its own insets`() {
        val lw = 2400
        val lh = 1080
        val landscape = EdgeGuard.strips(Insets(130, 0, 130, 60), density = 2.75f) // side 130 reported > 110 minimum
        val r = EdgeGuard.guard(EdgeGuard.Stroke(lw - 20, 500, lw - 900, 500), lw, lh, landscape) as EdgeGuard.Result.Ok
        assertEquals(lw - 1 - 130, r.stroke.x1)
        assertEquals(880, r.stroke.x1 - r.stroke.x2)
    }

    @Test fun `changed insets change the guarded start`() {
        val s = EdgeGuard.Stroke(30, 1000, 600, 1000)
        val threeButton = EdgeGuard.guard(s, W, H, EdgeGuard.strips(Insets.NONE, 1f)) as EdgeGuard.Result.Ok
        val gestureNav = EdgeGuard.guard(s, W, H, EdgeGuard.strips(Insets(90, 0, 90, 0), 1f)) as EdgeGuard.Result.Ok
        assertEquals(40, threeButton.stroke.x1)
        assertEquals(90, gestureNav.stroke.x1)
        assertNotNull(gestureNav)
    }
}
