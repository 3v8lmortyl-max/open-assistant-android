package ai.openassistant.android.agent.android

import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.action.ActionStatus
import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.CommandResult
import ai.openassistant.android.agent.action.DeviceCommand
import ai.openassistant.android.agent.action.ElementRef
import ai.openassistant.android.agent.action.ScrollDirection
import ai.openassistant.android.agent.action.UiSettler
import ai.openassistant.android.agent.android.A11yTestSupport.screenWhere
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalGate
import ai.openassistant.android.agent.safety.InMemoryAuditLog
import ai.openassistant.android.agent.screen.ScreenSerializer
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.screen.UiElement
import ai.openassistant.android.agent.screen.WindowKind
import ai.openassistant.android.agent.task.AgentPlanner
import ai.openassistant.android.agent.task.TaskRunner
import ai.openassistant.android.agent.task.TaskState
import ai.openassistant.android.fixture.FixtureActivity
import ai.openassistant.android.fixture.FixtureState
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * F3: the real accessibility adapter against the real Android framework, on the debug-only
 * [FixtureActivity]. JVM fakes do not prove any of this.
 */
@RunWith(AndroidJUnit4::class)
class AccessibilityAdapterTest {
    private lateinit var scenario: ActivityScenario<FixtureActivity>
    private val port = AccessibilityDevicePort()
    // Generous budget: CI emulators and software-emulated ones settle slowly. Production keeps 10 s and a 2.5 s settle cap.
    private val executor = ActionExecutor(port, UiSettler(noChangeAfterMs = 3_000, capMs = 10_000), timeoutMs = 60_000)

    @Before fun setUp() {
        A11yTestSupport.enableService()
        scenario = ActivityScenario.launch(FixtureActivity::class.java)
        runBlocking { fixture() }
    }

    @After fun tearDown() {
        scenario.close()
    }

    private suspend fun fixture(): ScreenState = port.screenWhere { s -> s.elements.any { it.label == "Fixture button" } && s.elements.none { it.label == "Fixture dialog" } }
    // System widgets (dialog buttons) may report their label in capitals.
    private fun ScreenState.byLabel(label: String): UiElement = elements.firstOrNull { it.label.equals(label, ignoreCase = true) }
        ?: throw AssertionError("No element '$label' among ${elements.map { "${it.role}:${it.label}@${it.bounds}" }}")
    private fun ScreenState.ref(label: String) = ElementRef(byLabel(label).ref, snapshotId)

    @Test fun serviceConnects() {
        assertNotNull(AccessibilityBridge.service.value)
    }

    @Test fun readsVisibleNodesOfTheFixture() = runBlocking {
        val s = fixture()
        assertEquals("ai.openassistant.android", s.packageName)
        listOf("Fixture button", "Disabled button", "Show dialog", "Touch pad", "Item 0").forEach { l ->
            assertTrue("missing $l", s.elements.any { it.label == l })
        }
        assertTrue(s.elements.any { it.editable && it.placeholder == "Plain field" || it.label == "Plain field" })
        assertFalse(s.byLabel("Disabled button").enabled)
        assertTrue(s.elements.any { it.scrollable })
        assertTrue(s.width > 0 && s.height > 0)
    }

    @Test fun passwordValueIsNeverRead() = runBlocking {
        val s = fixture()
        val secret = s.elements.single { it.secret }
        assertNull(secret.value)
        val everything = ScreenSerializer().serialize(s) + s.visibleText.joinToString() + s.elements.joinToString { "${it.label}|${it.value}|${it.placeholder}" }
        assertFalse("password leaked into the screen model", everything.contains(FixtureActivity.SECRET))
    }

    @Test fun clickRunsThroughTheExecutorAndIsVerified() = runBlocking {
        val s = fixture()
        val r = executor.execute("c", AgentAction.Click(s.ref("Fixture button")), s)
        assertEquals(ActionStatus.Succeeded, r.status)
        assertEquals(1, FixtureState.clicks)
        port.screenWhere { it.visibleText.any { t -> t == "status: clicked 1" } }
        Unit
    }

    @Test fun typesIntoAnOrdinaryField() = runBlocking {
        val s = fixture()
        val field = s.elements.first { it.editable && !it.secret && (it.placeholder == "Plain field" || it.label == "Plain field") }
        val r = executor.execute("t", AgentAction.InputText("hello agent", ElementRef(field.ref, s.snapshotId)), s)
        assertEquals(r.error, ActionStatus.Succeeded, r.status)
        val after = port.screenWhere { it.elements.any { e -> e.value == "hello agent" } }
        assertTrue(after.elements.any { it.value == "hello agent" })
    }

    @Test fun scrollsTheList() = runBlocking {
        val s = fixture()
        val list = s.elements.filter { it.scrollable }.maxByOrNull { it.bounds.area }!!
        val r = executor.execute("s", AgentAction.Scroll(ScrollDirection.Down, ElementRef(list.ref, s.snapshotId)), s)
        assertEquals("${r.error}; list=${list.bounds}; before=${s.visibleText.filter { it.startsWith("Item") }}; after=${r.resultingScreen?.visibleText?.filter { it.startsWith("Item") }}", ActionStatus.Succeeded, r.status)
        assertTrue(r.resultingScreen!!.fingerprint != s.fingerprint)
    }

    @Test fun backNavigationReachesTheApp() = runBlocking {
        val s = fixture()
        val r = executor.execute("b", AgentAction.NavigateBack, s)
        assertEquals(r.error, ActionStatus.Succeeded, r.status)
        assertEquals(1, FixtureState.backPresses)
    }

    @Test fun disabledTargetIsRejected() = runBlocking {
        val s = fixture()
        val r = executor.execute("d", AgentAction.Click(s.ref("Disabled button")), s)
        assertEquals(ActionStatus.Blocked, r.status)
        assertEquals(0, FixtureState.clicks)
    }

    @Test fun staleTargetIsRejected() = runBlocking {
        val s = fixture()
        assertEquals(ActionStatus.Blocked, executor.execute("x", AgentAction.Click(ElementRef("e999", s.snapshotId)), s).status)
        assertEquals(ActionStatus.Blocked, executor.execute("y", AgentAction.Click(ElementRef("e1", "s-unknown")), s).status)
        assertEquals(0, FixtureState.clicks)
    }

    @Test fun dialogOcclusionBlocksTheButtonBelow() = runBlocking {
        val s = fixture()
        executor.execute("o", AgentAction.Click(s.ref("Show dialog")), s)
        val withDialog = port.screenWhere { it.elements.any { e -> e.label == "Fixture dialog" } }
        // Observed on API 30: Android does not expose the window under a focused modal dialog at all.
        // Either way the button must be unreachable: absent, or present and marked covered.
        val below = withDialog.elements.firstOrNull { it.label == "Fixture button" }
        assertTrue("button under a modal dialog must be unreachable", below == null || below.covered)
        // Acting on the reference the planner saw before the dialog opened is refused.
        val r = executor.execute("p", AgentAction.Click(s.ref("Fixture button")), s)
        assertEquals(ActionStatus.Blocked, r.status)
        assertEquals(0, FixtureState.clicks)
        // The dialog's own button is on top and works.
        assertFalse(withDialog.byLabel("Close").covered)
        executor.execute("q", AgentAction.Click(withDialog.ref("Close")), withDialog)
        assertFalse(fixture().byLabel("Fixture button").covered)
    }

    @Test fun keyboardCoversTheBottomField() = runBlocking {
        A11yTestSupport.shell("settings put secure show_ime_with_hard_keyboard 1")
        val s = fixture()
        val bottom = s.elements.firstOrNull { it.editable && (it.placeholder == "Bottom field" || it.label == "Bottom field") }
            ?: throw AssertionError("no bottom field before IME: ${s.elements.filter { it.editable }.map { "${it.label}@${it.bounds}" }} screen=${s.width}x${s.height}")
        executor.execute("k", AgentAction.Click(ElementRef(bottom.ref, s.snapshotId)), s)
        val withIme = runCatching { port.screenWhere(8_000) { it.keyboardVisible } }.getOrNull()
        assumeTrue("No soft keyboard appeared on this image; keyboard occlusion not testable here", withIme != null)
        // Observed on API 30: views under the IME are reported as not visible, so the field drops out of the
        // tree. Either way it must be unreachable by touch: absent, or present and covered by the keyboard.
        val covered = withIme!!.elements.firstOrNull { it.editable && (it.placeholder == "Bottom field" || it.label == "Bottom field") }
        assertTrue("field under the keyboard must be unreachable", covered == null || covered.covered || covered.coveredBy == WindowKind.InputMethod)
        // A tap planned before the keyboard opened is refused rather than landing on the keyboard.
        val r = executor.execute("k2", AgentAction.Click(ElementRef(bottom.ref, s.snapshotId)), s)
        assertEquals(ActionStatus.Blocked, r.status)
    }

    @Test fun tapIsDispatchedAtTheRequestedPixel() = runBlocking {
        val pad = fixture().byLabel("Touch pad")
        assertEquals(CommandResult.Dispatched, port.perform(DeviceCommand.TapPoint(pad.bounds.centerX, pad.bounds.centerY)))
        A11yTestSupport.waitUntil(3_000, "touch on the pad") { FixtureState.lastDown != null }
        val (x, y) = FixtureState.lastDown!!
        assertTrue(abs(x - pad.bounds.centerX) <= 2 && abs(y - pad.bounds.centerY) <= 2)
    }

    @Test fun edgeSwipeStartIsMovedOutOfTheSystemGestureStrip() = runBlocking {
        val pad = fixture().byLabel("Touch pad")
        val svc = AccessibilityBridge.service.value!!
        val (w, h, strips) = port.gestureStrips(svc)
        // Recorded so validation reports can quote the measured strip widths (DEVICE_VALIDATION.md F3-11b).
        android.util.Log.i("OA-F3", "screen=${w}x$h density=${svc.resources.displayMetrics.density} strips=$strips")
        val y = pad.bounds.centerY
        val r = port.perform(DeviceCommand.Swipe(1, y, pad.bounds.right / 2, y, 300))
        assertEquals(CommandResult.Dispatched, r)
        assertEquals(strips.left, port.lastGesture[0])
        A11yTestSupport.waitUntil(3_000, "swipe on the pad") { FixtureState.lastDown != null }
        val (x, dy) = FixtureState.lastDown!!
        android.util.Log.i("OA-F3", "swipe from x=1 dispatched at x=${port.lastGesture[0]}; app received down at x=$x")
        assertTrue("down at $x must be outside the ${strips.left}px strip", x >= strips.left - 2)
        assertTrue(abs(dy - y) <= 2)
    }

    @Test fun cancellingATaskStopsIt() = runBlocking {
        val planner = AgentPlanner { awaitCancellation() }
        val runner = TaskRunner(planner, port, executor, ApprovalGate { ApprovalDecision.Denied }, InMemoryAuditLog())
        val job = async(Dispatchers.Default) { runner.run("wait forever") }
        withTimeout(10_000) { while (runner.snapshot.value?.state != TaskState.Planning) delay(50) }
        job.cancel()
        withTimeout(10_000) { while (runner.snapshot.value?.state != TaskState.Cancelled) delay(50) }
        assertEquals(TaskState.Cancelled, runner.snapshot.value!!.state)
        assertEquals(0, FixtureState.clicks)
    }

    @Test fun serviceDisconnectionStopsTheAgentAndRefusesActions() = runBlocking {
        var stopped = false
        AccessibilityBridge.onStopRequested = { stopped = true }
        try {
            A11yTestSupport.disableService()
            assertTrue("disconnecting must stop a running task", stopped)
            assertNull(port.readScreen())
            assertTrue(port.perform(DeviceCommand.Back) is CommandResult.Rejected)
        } finally {
            AccessibilityBridge.onStopRequested = null
            A11yTestSupport.enableService()
        }
    }

    // Secure-window screenshot refusal (F3 item 13) is DEFERRED: there is no screenshot capture path in
    // P0 (it is the P1 perception feature C2), so there is nothing to refuse yet. See docs/TESTING.md.
}
