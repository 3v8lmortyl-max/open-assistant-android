package ai.openassistant.android.agent.action

import ai.openassistant.android.agent.FakeDevice
import ai.openassistant.android.agent.Screens
import ai.openassistant.android.agent.button
import ai.openassistant.android.agent.field
import ai.openassistant.android.agent.row
import ai.openassistant.android.agent.screen
import ai.openassistant.android.agent.screen.RawNode
import ai.openassistant.android.agent.screen.Bounds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActionTest {

    // --- Parser ---

    @Test
    fun parsesEveryActionType() {
        fun p(json: String) = (ActionParser.parse(json, "s1") as ParseResult.Ok).decision.action
        assertEquals(AgentAction.Click(ElementRef("e3", "s1")), p("""{"action":{"action_type":"click","element":"e3"}}"""))
        assertEquals(AgentAction.LongPress(ElementRef("e1", "s1")), p("""{"action":{"action_type":"long_press","element":"[e1]"}}"""))
        assertEquals(AgentAction.InputText("hi", ElementRef("e2", "s1"), true), p("""{"action":{"action_type":"input_text","element":"e2","text":"hi","submit":true}}"""))
        assertEquals(AgentAction.Scroll(ScrollDirection.Down), p("""{"action":{"action_type":"scroll","direction":"down"}}"""))
        assertEquals(AgentAction.Swipe(500, 800, 500, 200, 300), p("""{"action":{"action_type":"swipe","from_x":500,"from_y":800,"to_x":500,"to_y":200}}"""))
        assertEquals(AgentAction.NavigateBack, p("""{"action":{"action_type":"navigate_back"}}"""))
        assertEquals(AgentAction.OpenApp("Settings"), p("""{"action":{"action_type":"open_app","app_name":"Settings"}}"""))
        assertEquals(AgentAction.OpenSettings(SettingsPage.Wifi), p("""{"action":{"action_type":"open_settings","page":"wifi"}}"""))
        assertEquals(AgentAction.Wait(500), p("""{"action":{"action_type":"wait","ms":500}}"""))
        assertEquals(AgentAction.Answer("HomeNet"), p("""{"action":{"action_type":"answer","text":"HomeNet"}}"""))
        assertEquals(AgentAction.Status(false, "no"), p("""{"action":{"action_type":"status","goal_status":"infeasible","message":"no"}}"""))
        assertEquals(AgentAction.UseTool("skill.check_wifi", mapOf("x" to "1")), p("""{"action":{"action_type":"use_tool","tool":"skill.check_wifi","args":{"x":1}}}"""))
        assertEquals(AgentAction.RequestTakeover("login"), p("""{"action":{"action_type":"request_takeover","reason":"login"}}"""))
    }

    @Test
    fun toleratesProseAndCodeFences() {
        val raw = "Sure!\n```json\n{\"thought\":\"open {wifi}\",\"action\":{\"action_type\":\"click\",\"element\":\"e4\"},\"expectation\":\"Wi-Fi page\"}\n```"
        val d = (ActionParser.parse(raw, "s7") as ParseResult.Ok).decision
        assertEquals("open {wifi}", d.thought)
        assertEquals("Wi-Fi page", d.expectation)
    }

    @Test
    fun rejectsInvalidOrUnsafeOutput() {
        fun invalid(json: String) = assertTrue(json, ActionParser.parse(json, "s1") is ParseResult.Invalid)
        invalid("no json here")
        invalid("""{"action":{"action_type":"shell","cmd":"rm -rf /"}}""")
        invalid("""{"action":{"action_type":"click"}}""")
        invalid("""{"action":{"action_type":"click","element":"button3"}}""")
        invalid("""{"action":{"action_type":"swipe","from_x":-1,"from_y":0,"to_x":5,"to_y":5}}""")
        invalid("""{"action":{"action_type":"wait","ms":600000}}""")
        invalid("""{"action":{"action_type":"input_text","text":"a\u0007b"}}""")
        invalid("""{"action":{"action_type":"open_settings","page":"developer"}}""")
        invalid("""{"action":{"action_type":"use_tool","tool":"x","args":{"a":{"nested":1}}}}""")
        invalid("""{"action":{"action_type":"answer","text":"${"x".repeat(ActionParser.MAX_TEXT + 1)}"}}""")
    }

    // --- Executor ---

    private fun executorFor(device: FakeDevice, secondChannel: Boolean = true) =
        ActionExecutor(device, UiSettler(), timeoutMs = 10_000, allowSecondChannel = { secondChannel })

    @Test
    fun clickIsVerifiedByAScreenChange() = runTest {
        val home = Screens.settingsHome()
        val device = FakeDevice(this, home).apply { script = { cmd, s -> if (cmd is DeviceCommand.ClickElement) Screens.network() else s } }
        val target = home.elements.first { it.label.startsWith("Network") }
        val r = executorFor(device).execute("a1", AgentAction.Click(ElementRef(target.ref, home.snapshotId)), home)
        assertEquals(ActionStatus.Succeeded, r.status)
        assertEquals(Verification.Verified, r.verification)
        assertEquals("Network & internet", r.resultingScreen?.screenDescription?.substringBefore(" —"))
        assertEquals(target.label, r.target?.label)
        assertTrue(r.durationMs >= 400)
    }

    @Test
    fun ineffectiveClickIsRetriedOnceThroughTheGestureChannel() = runTest {
        val home = Screens.settingsHome()
        val device = FakeDevice(this, home).apply { script = { cmd, s -> if (cmd is DeviceCommand.TapPoint) Screens.network() else s } }
        val target = home.elements.first { it.label.startsWith("Apps") }
        val r = executorFor(device).execute("a1", AgentAction.Click(ElementRef(target.ref, home.snapshotId)), home)
        assertEquals(ActionStatus.Succeeded, r.status)
        assertEquals(2, r.attempts)
        assertEquals(listOf(DeviceCommand.ClickElement::class, DeviceCommand.TapPoint::class), device.performed.map { it::class })
    }

    @Test
    fun outwardButtonsAreNeverClickedTwice() = runTest {
        val s = screen("com.whatsapp", "Chat", false, button(0, "Send"))
        val device = FakeDevice(this, s)
        val r = executorFor(device, secondChannel = false).execute("a1", AgentAction.Click(ElementRef(s.elements.single().ref, s.snapshotId)), s)
        assertEquals(ActionStatus.NoEffect, r.status)
        assertEquals(1, device.performed.size)
    }

    @Test
    fun rejectedNodeClickFallsBackToTap() = runTest {
        val s = Screens.settingsHome()
        val device = FakeDevice(this, s).apply {
            reject = { if (it is DeviceCommand.ClickElement) "ACTION_CLICK refused" else null }
            script = { cmd, cur -> if (cmd is DeviceCommand.TapPoint) Screens.network() else cur }
        }
        val r = executorFor(device).execute("a1", AgentAction.Click(ElementRef(s.elements.first { it.clickable }.ref, s.snapshotId)), s)
        assertEquals(ActionStatus.Succeeded, r.status)
    }

    @Test
    fun staleOrDisabledTargetsAreRefusedWithoutTouchingTheScreen() = runTest {
        val seen = Screens.network()
        val device = FakeDevice(this, Screens.settingsHome())
        val wifi = seen.elements.first { it.label.startsWith("Wi-Fi") }
        val stale = executorFor(device).execute("a1", AgentAction.Click(ElementRef(wifi.ref, seen.snapshotId)), seen)
        assertEquals(ActionStatus.Blocked, stale.status)
        assertTrue(device.performed.isEmpty())

        val disabledScreen = screen("app", null, false, row(0, "Locked", enabled = false))
        val d2 = FakeDevice(this, disabledScreen)
        val r = executorFor(d2).execute("a2", AgentAction.Click(ElementRef(disabledScreen.elements.first().ref, disabledScreen.snapshotId)), disabledScreen)
        assertEquals(ActionStatus.Blocked, r.status)
        assertTrue(d2.performed.isEmpty())
    }

    @Test
    fun typingIsVerifiedAndPasswordFieldsAreRefused() = runTest {
        val s = screen("app", "Search", true, field(0, "Search", focused = true))
        val device = FakeDevice(this, s).apply {
            script = { cmd, cur -> if (cmd is DeviceCommand.SetText) screen("app", "Search", true, field(0, "Search", value = cmd.text, focused = true)) else cur }
        }
        val ok = executorFor(device).execute("a1", AgentAction.InputText("weather", null), s)
        assertEquals(ActionStatus.Succeeded, ok.status)
        assertEquals(Verification.Verified, ok.verification)

        val login = screen("bank", "Login", false, field(0, "Password", password = true, focused = true))
        val d2 = FakeDevice(this, login)
        val refused = executorFor(d2).execute("a2", AgentAction.InputText("hunter2", null), login)
        assertEquals(ActionStatus.Blocked, refused.status)
        assertTrue(d2.performed.isEmpty())

        val noField = Screens.settingsHome()
        val r3 = executorFor(FakeDevice(this, noField)).execute("a3", AgentAction.InputText("x", null), noField)
        assertEquals(ActionStatus.Blocked, r3.status)
    }

    @Test
    fun scrollAtTheEndIsReportedAsNoEffect() = runTest {
        val s = Screens.settingsHome()
        val r = executorFor(FakeDevice(this, s)).execute("a1", AgentAction.Scroll(ScrollDirection.Down), s)
        assertEquals(ActionStatus.NoEffect, r.status)
        assertEquals(Verification.NoChange, r.verification)
    }

    @Test
    fun openSettingsIsVerifiedByTheForegroundApp() = runTest {
        val launcher = screen("com.android.launcher3", "Home", false, button(0, "Phone"))
        val device = FakeDevice(this, launcher).apply { script = { cmd, cur -> if (cmd is DeviceCommand.OpenSettings) Screens.wifi() else cur } }
        val r = executorFor(device).execute("a1", AgentAction.OpenSettings(SettingsPage.Wifi), launcher)
        assertEquals(ActionStatus.Succeeded, r.status)
        assertEquals("com.android.settings", r.resultingScreen?.packageName)
    }

    @Test
    fun hangingActionTimesOut() = runTest {
        val s = Screens.settingsHome()
        val device = FakeDevice(this, s).apply { hang = { true } }
        val r = ActionExecutor(device, timeoutMs = 3_000).execute("a1", AgentAction.NavigateBack, s)
        assertEquals(ActionStatus.TimedOut, r.status)
        assertEquals(3_000L, r.durationMs)
    }

    @Test
    fun executionIsCancellable() = runTest {
        val s = Screens.settingsHome()
        val device = FakeDevice(this, s).apply { hang = { true } }
        var finished = false
        val job = launch { ActionExecutor(device).execute("a1", AgentAction.NavigateHome, s); finished = true }
        runCurrent()
        job.cancel()
        advanceUntilIdle()
        assertTrue(job.isCancelled)
        assertTrue(!finished)
    }

    @Test
    fun missingAccessibilityServiceIsAFailureNotASuccess() = runTest {
        val s = Screens.settingsHome()
        val r = executorFor(FakeDevice(this, null)).execute("a1", AgentAction.NavigateBack, s)
        assertEquals(ActionStatus.Failed, r.status)
        assertTrue(r.error!!.contains("accessibility"))
    }

    // --- Settler ---

    @Test
    fun settlerWaitsForQuietBeforeDecidingNoChange() = runTest {
        val s = Screens.settingsHome()
        val device = FakeDevice(this, s)
        val r = UiSettler().awaitSettled(device, s.fingerprint)
        assertEquals(false, r.changed)
        assertTrue(r.waitedMs in 1_200..1_400)
    }

    @Test
    fun settlerGivesUpAtTheCapOnBusyScreens() = runTest {
        val s = Screens.settingsHome()
        val busy = object : DevicePort by FakeDevice(this, s) {
            override fun quietForMs(): Long = 0 // events never stop (video, timers)
        }
        val r = UiSettler().awaitSettled(busy, s.fingerprint)
        assertTrue(r.waitedMs >= 2_500)
        assertNull(null)
    }
}
