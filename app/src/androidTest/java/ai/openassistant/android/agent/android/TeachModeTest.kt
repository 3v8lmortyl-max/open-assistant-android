package ai.openassistant.android.agent.android

import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.android.A11yTestSupport.screenWhere
import ai.openassistant.android.agent.android.A11yTestSupport.shell
import ai.openassistant.android.agent.routines.DemoEvent
import ai.openassistant.android.agent.routines.RoutineBuilder
import ai.openassistant.android.agent.routines.RoutineScript
import ai.openassistant.android.agent.routines.RoutineStep
import ai.openassistant.android.agent.routines.TeachRecorder
import ai.openassistant.android.agent.routines.describe
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalGate
import ai.openassistant.android.agent.safety.InMemoryAuditLog
import ai.openassistant.android.agent.safety.RiskClassifier
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.task.AgentPlanner
import ai.openassistant.android.agent.task.TaskRunner
import ai.openassistant.android.agent.task.TaskState
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Teach mode against the real accessibility framework: a demonstration made of real touches is
 * recorded by the service, and the learned routine replays on the device with no model at all
 * (the planner here fails the test if it is ever asked).
 */
@RunWith(AndroidJUnit4::class)
class TeachModeTest {
    private val port = AccessibilityDevicePort()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun setUp() {
        A11yTestSupport.enableService()
        shell("am force-stop $SETTINGS")
        shell("input keyevent KEYCODE_HOME")
    }

    @After fun tearDown() {
        AccessibilityBridge.stopTeaching()
        shell("input keyevent KEYCODE_HOME")
    }

    private fun appLabel(pkg: String): String? = runCatching {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

    /** Android writes "Wi‑Fi" with a non-breaking hyphen (U+2011). */
    private fun plain(s: String) = s.replace('\u2011', '-')

    private fun ScreenState.clickable(title: String) =
        elements.firstOrNull { it.clickable && !it.covered && plain(it.label.substringBefore(", ")).equals(title, ignoreCase = true) }

    /**
     * The Wi-Fi page: "Use Wi-Fi" on Android 11; from Android 12 the "Internet" page lists networks
     * with "Saved networks" and "Network preferences" (or "Add network").
     */
    private fun onWifiPage(s: ScreenState) = s.elements.any { e ->
        val l = plain(e.label)
        WIFI_PAGE_MARKERS.any { l.contains(it, ignoreCase = true) }
    }

    private fun describe(e: DemoEvent) = when (e) {
        is DemoEvent.Tapped -> "tap${if (e.long) "(long)" else ""} '${plain(e.target.label)}' in ${e.packageName}"
        is DemoEvent.Typed -> "type in '${plain(e.target.label)}'${if (e.secret) " (secret)" else ""} in ${e.packageName}"
        is DemoEvent.ScreenChanged -> "screen ${e.packageName}"
    }

    /** A finger tap at the control's centre, through the input system like a real touch. */
    private suspend fun userTaps(title: String, pkg: String? = null) {
        val s = port.screenWhere { s -> (pkg == null || s.packageName == pkg) && s.clickable(title) != null }
        val e = s.clickable(title)!!
        shell("input tap ${e.tapX} ${e.tapY}")
    }

    @Test fun aDemonstrationIsRecordedFromRealTouchesAndReplaysWithoutTheModel() = runBlocking {
        // --- The user teaches "open wifi settings" ---
        val homeApps = homePackages(context.packageManager)
        val recorder = TeachRecorder(TaskRunner.OWN_PACKAGE, appLabel = ::appLabel, isHome = { it in homeApps })
        AccessibilityBridge.startTeaching("open wifi settings") { recorder.onEvent(it) }
        val home = port.screenWhere { it.packageName != null && it.packageName != TaskRunner.OWN_PACKAGE }
        // Open the app drawer (a swipe, which is not recorded) and tap the Settings icon.
        // Open the app drawer with a swipe up from the dock. On a software-rendered emulator a swipe is
        // sometimes read as a long press (the home-screen menu opens), so dismiss and retry.
        for (attempt in 0 until 4) {
            shell("input swipe ${home.width / 2} ${home.height * 15 / 16} ${home.width / 2} ${home.height / 6} 500")
            val opened = runCatching { port.screenWhere(8_000) { it.clickable("Settings") != null } }.isSuccess
            if (opened) break
            shell("input keyevent KEYCODE_BACK")
            shell("input keyevent KEYCODE_HOME")
            Thread.sleep(1_000)
        }
        userTaps("Settings")
        port.screenWhere { it.packageName == SETTINGS }
        userTaps("Network & internet", SETTINGS)
        userTaps(WIFI_ENTRY, SETTINGS)
        port.screenWhere { s -> s.packageName == SETTINGS && onWifiPage(s) }
        Thread.sleep(1_000) // let the last events arrive
        val recording = recorder.finish()
        AccessibilityBridge.stopTeaching()

        assertEquals(
            listOf("Open Settings", "Tap \"Network & internet\"", "Tap \"$WIFI_ENTRY\""),
            recording.steps.map { plain(it.describe()) },
        )
        assertTrue(recording.steps.first() == RoutineStep.OpenApp(SETTINGS, "Settings"))
        assertEquals(SETTINGS, recording.endPackage)
        val routine = RoutineBuilder.build("t1", "open wifi settings", recording, 0, RiskClassifier::sideEffectOf)

        // --- Replay 1: Settings is still open on the Wi-Fi page, so it reopens there and must walk back ---
        shell("input keyevent KEYCODE_HOME")
        replayAndExpectWifi(routine)

        // --- Replay 2: from a cold start ---
        shell("am force-stop $SETTINGS")
        shell("input keyevent KEYCODE_HOME")
        replayAndExpectWifi(routine)
    }

    /**
     * The app's own flow, through the same view model the Agent screen uses: start teaching by name,
     * demonstrate, tap Done on the red banner, let it test itself, then run it by saying its name.
     */
    @Test fun teachingThroughTheAppTestsSavesAndRunsTheTaskByName() = runBlocking {
        val main = InstrumentationRegistry.getInstrumentation()
        lateinit var vm: ai.openassistant.android.ui.agent.AgentViewModel
        main.runOnMainSync { vm = ai.openassistant.android.ui.agent.AgentViewModel(context.applicationContext as android.app.Application) }
        val events = java.util.Collections.synchronizedList(mutableListOf<String>())
        val state = {
            "banner=${AccessibilityBridge.teaching.value}, teach=${vm.teach.value}, " +
                "task=${vm.task.value?.let { "${it.state} \"${it.message}\"" }}, " +
                "service=${AccessibilityBridge.service.value != null}, events=" + synchronized(events) { events.toList() }
        }
        try {
            main.runOnMainSync { vm.routines.value.filter { it.name == "open wifi settings" }.forEach(vm::deleteRoutine) }
            main.runOnMainSync { vm.submit("Jarvis, turn on teach mode for open wifi settings") }
            A11yTestSupport.waitUntil(10_000, "recording", state) { vm.teach.value is ai.openassistant.android.ui.agent.TeachState.Recording }
            assertEquals("open wifi settings", AccessibilityBridge.teaching.value?.name)
            // Diagnostics only: log every event the recorder receives, then pass it on unchanged.
            // Re-registering resets the banner to 0 steps, which is all it can show before any tap.
            val inner = AccessibilityBridge.demoListener!!
            AccessibilityBridge.startTeaching("open wifi settings") { e -> events += describe(e); inner(e) }

            // The user demonstrates (the app went to the home screen by itself).
            val home = port.screenWhere { it.packageName != null && it.packageName != TaskRunner.OWN_PACKAGE }
            for (attempt in 0 until 4) {
                shell("input swipe ${home.width / 2} ${home.height * 15 / 16} ${home.width / 2} ${home.height / 6} 500")
                if (runCatching { port.screenWhere(8_000) { it.clickable("Settings") != null } }.isSuccess) break
                shell("input keyevent KEYCODE_BACK")
                shell("input keyevent KEYCODE_HOME")
                Thread.sleep(1_000)
            }
            userTaps("Settings")
            userTaps("Network & internet", SETTINGS)
            userTaps(WIFI_ENTRY, SETTINGS)
            port.screenWhere { s -> s.packageName == SETTINGS && onWifiPage(s) }
            Thread.sleep(1_000)
            shell("screencap -p /sdcard/teach-banner.png")
            A11yTestSupport.waitUntil(5_000, "3 steps on the banner", state) { AccessibilityBridge.teaching.value?.steps == 3 }

            // Done on the red banner: it tries the task once, then saves it.
            main.runOnMainSync { AccessibilityBridge.onTeachDone!!.invoke() }
            A11yTestSupport.waitUntil(180_000, "test run finished", state) { vm.teach.value is ai.openassistant.android.ui.agent.TeachState.Finished }
            val finished = vm.teach.value as ai.openassistant.android.ui.agent.TeachState.Finished
            assertTrue(finished.message, finished.message.startsWith("It worked"))
            val saved = vm.routines.value.single { it.name == "open wifi settings" }
            assertTrue(saved.verified)

            // Next time: say the name. No model is signed in here, so finishing proves no model call.
            shell("input keyevent KEYCODE_HOME")
            val before = vm.task.value?.taskId
            main.runOnMainSync { vm.dismissTeach(); vm.submit("Jarvis, open wifi settings please") }
            // Wait for this run's own result, not the snapshot of the test run before it.
            A11yTestSupport.waitUntil(180_000, "task finished", state) {
                vm.task.value.let { t -> t != null && t.taskId != before && t.state.isTerminal } && !AccessibilityBridge.agentActive.value
            }
            assertEquals("open wifi settings please", vm.task.value?.goal?.substringAfter("Jarvis, ")?.lowercase())
            assertEquals(vm.task.value?.message, TaskState.Completed, vm.task.value?.state)
            A11yTestSupport.waitUntil(5_000, "stats saved", state) { vm.routines.value.single { it.name == "open wifi settings" }.runs == 2 }
            assertEquals(2, vm.routines.value.single { it.name == "open wifi settings" }.successes)
        } finally {
            main.runOnMainSync {
                vm.cancelTeaching()
                vm.routines.value.filter { it.name == "open wifi settings" }.forEach(vm::deleteRoutine)
                AccessibilityBridge.onTeachDone = null
                AccessibilityBridge.onTeachCancel = null
                AccessibilityBridge.onStopRequested = null
                AccessibilityBridge.onTakeoverRequested = null
            }
        }
    }

    private suspend fun replayAndExpectWifi(routine: ai.openassistant.android.agent.routines.Routine) {
        val noModel = AgentPlanner { throw AssertionError("A learned routine must not call the model") }
        val runner = TaskRunner(
            noModel, port, ActionExecutor(port, allowSecondChannel = { !RiskClassifier.isOutwardOrToggle(it) }),
            ApprovalGate { ApprovalDecision.Denied }, InMemoryAuditLog(),
        )
        val script = RoutineScript(routine)
        val result = withTimeout(180_000) { runner.run("open wifi settings", script, fallbackToPlanner = false) }
        assertEquals(result.message + " / " + result.steps.map { it.signature }, TaskState.Completed, result.state)
        assertTrue(script.finishedAlone)
        port.screenWhere { s -> s.packageName == SETTINGS && onWifiPage(s) }
    }

    private companion object {
        const val SETTINGS = "com.android.settings"
        /** Android 12 (API 31) renamed the "Wi-Fi" entry under Network & internet to "Internet". */
        val WIFI_ENTRY = if (android.os.Build.VERSION.SDK_INT >= 31) "Internet" else "Wi-Fi"
        val WIFI_PAGE_MARKERS =
            if (android.os.Build.VERSION.SDK_INT >= 31) listOf("Saved networks", "Network preferences", "Add network") else listOf("Use Wi-Fi")
    }
}
