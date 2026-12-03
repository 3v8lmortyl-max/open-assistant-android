package ai.openassistant.android.agent.routines

import ai.openassistant.android.agent.FakeDevice
import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.action.ActionParser
import ai.openassistant.android.agent.action.DeviceCommand
import ai.openassistant.android.agent.action.ParseResult
import ai.openassistant.android.agent.button
import ai.openassistant.android.agent.field
import ai.openassistant.android.agent.list
import ai.openassistant.android.agent.memory.InMemoryMemoryStore
import ai.openassistant.android.agent.row
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalGate
import ai.openassistant.android.agent.safety.ApprovalRequest
import ai.openassistant.android.agent.safety.InMemoryAuditLog
import ai.openassistant.android.agent.safety.RiskClassifier
import ai.openassistant.android.agent.screen
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.task.AgentPlanner
import ai.openassistant.android.agent.task.PlannerOutcome
import ai.openassistant.android.agent.task.PlannerRequest
import ai.openassistant.android.agent.task.TaskRunner
import ai.openassistant.android.agent.task.TaskState
import ai.openassistant.android.agent.tools.ToolRegistry
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RoutinesTest {

    // --- A tiny chat app: launcher → chat list with search → thread with message box and Send ---

    private object Chat {
        const val LAUNCHER = "com.launcher"
        const val PKG = "com.chat"

        fun home() = screen(LAUNCHER, "Home", false, button(0, "Chat"), button(1, "Camera"))
        fun main(query: String? = null) = screen(
            PKG, "Chat", false,
            field(0, "Search", value = query, id = "search"),
            list(
                *if (query == null) arrayOf(row(1, "Mom", "See you at 6", id = "chat_row"), row(2, "Dad", "OK", id = "chat_row"))
                else arrayOf(row(1, query.replaceFirstChar { it.uppercase() }, id = "result")),
            ),
        )
        fun thread(who: String, draft: String? = null, sent: Boolean = false) = screen(
            PKG, who, false,
            *listOfNotNull(
                if (sent) row(1, "hello", "Sent") else null,
                field(3, "Message", value = draft, id = "entry"),
                button(4, "Send", id = "send"),
            ).toTypedArray(),
        )

        /** Device behaviour for the chat app. */
        fun script(cmd: DeviceCommand, s: ScreenState?): ScreenState? = when (cmd) {
            DeviceCommand.Home -> home()
            DeviceCommand.Back -> if (s?.packageName == PKG && s.screenDescription.startsWith("Chat").not()) main() else home()
            is DeviceCommand.LaunchApp -> if (cmd.query == PKG || cmd.query == "Chat") main() else s
            is DeviceCommand.SetText -> when (cmd.element.resourceId) {
                "search" -> main(cmd.text)
                "entry" -> thread(s!!.screenDescription.substringBefore(" —"), draft = cmd.text)
                else -> s
            }
            is DeviceCommand.ClickElement -> when {
                cmd.element.resourceId == "result" || cmd.element.resourceId == "chat_row" -> thread(cmd.element.label.substringBefore(", "))
                cmd.element.label == "Send" -> thread(s!!.screenDescription.substringBefore(" —"), sent = true)
                cmd.element.label == "Chat" -> main()
                else -> s
            }
            else -> s
        }
    }

    private fun target(role: String, label: String, id: String?, x: Int = 500, y: Int = 300, editable: Boolean = false) =
        Target(role, label, id, x, y, editable)

    private val search = target("textfield", "Search", "search", editable = true)
    private val entry = target("textfield", "Message", "entry", y = 600, editable = true)

    /** What the accessibility service reports while the user teaches "message mom". */
    private fun teachMessageMom(): Recording {
        val r = TeachRecorder(ownPackage = TaskRunner.OWN_PACKAGE, appLabel = { if (it == Chat.PKG) "Chat" else null })
        var t = 0L
        fun e(event: DemoEvent) = r.onEvent(event)
        e(DemoEvent.ScreenChanged(TaskRunner.OWN_PACKAGE, t))
        e(DemoEvent.Tapped(target("button", "Teaching", "done"), TaskRunner.OWN_PACKAGE, t)) // our own banner: ignored
        e(DemoEvent.ScreenChanged(Chat.LAUNCHER, t))
        e(DemoEvent.Tapped(target("button", "Chat", null), Chat.LAUNCHER, t))
        e(DemoEvent.ScreenChanged(Chat.PKG, t + 400))
        e(DemoEvent.Tapped(search, Chat.PKG, t + 1_000))
        for (typed in listOf("m", "mo", "mox", "mo", "mom")) e(DemoEvent.Typed(search, typed, false, Chat.PKG))
        e(DemoEvent.Tapped(target("item", "Mom", "result", y = 200), Chat.PKG, t + 3_000))
        e(DemoEvent.Tapped(target("item", "Mom", "result", y = 200), Chat.PKG, t + 3_100)) // double tap
        e(DemoEvent.ScreenChanged(Chat.PKG, t + 3_300))
        e(DemoEvent.Typed(entry, "hello", false, Chat.PKG))
        e(DemoEvent.Tapped(target("button", "Send", "send", y = 700), Chat.PKG, t + 5_000))
        t += 6_000
        assertEquals(5, r.stepCount)
        return r.finish()
    }

    private fun build(name: String, rec: Recording) =
        RoutineBuilder.build("r1", name, rec, now = 0, sideEffect = RiskClassifier::sideEffectOf)

    // --- Recording ---

    @Test
    fun recordingCollapsesTypingDropsFocusTapsAndTurnsIconTapsIntoOpenApp() {
        val rec = teachMessageMom()
        assertEquals(
            listOf("Open Chat", "Type \"mom\" into \"Search\"", "Tap \"Mom\"", "Type \"hello\" into \"Message\"", "Tap \"Send\""),
            rec.steps.map { it.describe() },
        )
        assertEquals(Chat.PKG, rec.endPackage)
    }

    /** The CI case: Launcher3 sent no click for the Settings icon, only the window changes. */
    @Test
    fun leavingTheHomeScreenWithoutAReportedTapStillRecordsOpenApp() {
        val r = TeachRecorder(TaskRunner.OWN_PACKAGE, { if (it == Chat.PKG) "Chat" else null }, isHome = { it == Chat.LAUNCHER })
        r.onEvent(DemoEvent.ScreenChanged(Chat.LAUNCHER, 0))
        r.onEvent(DemoEvent.ScreenChanged(Chat.PKG, 400))
        r.onEvent(DemoEvent.ScreenChanged(Chat.PKG, 500))
        r.onEvent(DemoEvent.Tapped(target("button", "Send", "send"), Chat.PKG, 1_000))
        assertEquals(2, r.stepCount)
        assertEquals(listOf("Open Chat", "Tap \"Send\""), r.finish().steps.map { it.describe() })
    }

    @Test
    fun anIconTapReportedAfterTheAppOpenedIsNotRecordedTwice() {
        val r = TeachRecorder(TaskRunner.OWN_PACKAGE, { if (it == Chat.PKG) "Chat" else null }, isHome = { it == Chat.LAUNCHER })
        r.onEvent(DemoEvent.ScreenChanged(Chat.LAUNCHER, 0))
        r.onEvent(DemoEvent.ScreenChanged(Chat.PKG, 400))
        r.onEvent(DemoEvent.Tapped(target("button", "Chat", null), Chat.LAUNCHER, 300))
        assertEquals(listOf("Open Chat"), r.finish().steps.map { it.describe() })
    }

    @Test
    fun switchingBetweenAppsOutsideTheHomeScreenAddsNoStep() {
        val r = TeachRecorder(null, { it.removePrefix("com.").replaceFirstChar(Char::uppercase) }, isHome = { it == Chat.LAUNCHER })
        r.onEvent(DemoEvent.ScreenChanged(Chat.PKG, 0))
        r.onEvent(DemoEvent.ScreenChanged("com.browser", 100)) // e.g. the app opened a link by itself
        r.onEvent(DemoEvent.ScreenChanged(Chat.PKG, 200)) // and Back returned
        assertEquals(0, r.stepCount)
    }

    @Test
    fun aRoutineThatDoesNotOpenAnAppFirstStartsFromHome() {
        val r = TeachRecorder(null, { null })
        r.onEvent(DemoEvent.Tapped(target("button", "Wi-Fi", null), "com.android.settings", 0))
        assertEquals(listOf(RoutineStep.Home, RoutineStep.Tap(target("button", "Wi-Fi", null), "com.android.settings")), r.finish().steps)
    }

    @Test
    fun passwordsAreNeverRecordedOnlyHandedToTheUser() {
        val r = TeachRecorder(null, { null })
        val pw = target("textfield", "password field", "pw", editable = true)
        r.onEvent(DemoEvent.Typed(pw, null, secret = true, packageName = "com.bank"))
        r.onEvent(DemoEvent.Typed(pw, null, secret = true, packageName = "com.bank"))
        val steps = r.finish().steps
        assertEquals(2, steps.size)
        assertTrue(steps[1] is RoutineStep.UserStep)
    }

    @Test
    fun sensitiveTypedTextIsNotSaved() {
        val rec = Recording(listOf(RoutineStep.OpenApp("com.bank", "Bank"), RoutineStep.Type(search, "my password is hunter2", "com.bank")), "com.bank")
        val routine = build("pay rent", rec)
        assertTrue(routine.steps[1] is RoutineStep.UserStep)
        assertFalse(RoutineCodec.encode(routine).toString().contains("hunter2"))
    }

    // --- Building: slots and risk ---

    @Test
    fun typedTextThatIsInTheNameBecomesASlotAndSoDoesTheRowItLeadsTo() {
        val routine = build("Message Mom", teachMessageMom())
        assertEquals("message {1}", routine.name)
        assertEquals(mapOf("1" to "mom"), routine.examples)
        assertEquals("{1}", (routine.steps[1] as RoutineStep.Type).text)
        assertEquals("{1}", (routine.steps[2] as RoutineStep.Tap).target.label)
        assertEquals("hello", (routine.steps[3] as RoutineStep.Type).text)
        assertTrue("Send makes it risky", routine.hasRiskySteps)
    }

    @Test
    fun routinesSurviveSavingAndLoading() {
        val file = File.createTempFile("routines", ".json").also { it.delete() }
        val store = JsonFileRoutineStore(file)
        val routine = build("message mom", teachMessageMom())
        store.save(routine)
        assertEquals(listOf(routine), store.all())
        // Teaching the same name again replaces it.
        store.save(routine.copy(id = "r2"))
        assertEquals(listOf("r2"), store.all().map { it.id })
        store.delete("r2")
        assertTrue(store.all().isEmpty())
        file.delete()
    }

    // --- Matching what the user says ---

    @Test
    fun matchingIgnoresTheWakeWordPolitenessAndFillerButNothingElse() {
        val whatsapp = Routine("w", "open my whatsapp", listOf(RoutineStep.OpenApp("com.whatsapp", "WhatsApp")), "com.whatsapp", 0)
        val message = build("message mom", teachMessageMom())
        val all = listOf(whatsapp, message)
        assertEquals(whatsapp, PhraseMatcher.match("Jarvis, open WhatsApp please", all)?.routine)
        assertEquals(whatsapp, PhraseMatcher.match("Hey Jarvis open the WhatsApp app", all)?.routine)
        assertNull(PhraseMatcher.match("open WhatsApp and call mom", all))
        assertNull(PhraseMatcher.match("close whatsapp", all))
        val m = PhraseMatcher.match("Jarvis, message Dad", all)
        assertEquals(message, m?.routine)
        assertEquals(mapOf("1" to "dad"), m?.values)
    }

    @Test
    fun voiceCommandsStartFinishAndCancelTeachingWithoutTheModel() {
        fun start(s: String) = (VoiceCommands.parse(s, teaching = false) as? VoiceCommand.StartTeaching)
        assertEquals(VoiceCommand.StartTeaching(null), start("Jarvis, turn on the teach mode"))
        assertEquals(VoiceCommand.StartTeaching(null), start("Jarvis start teaching"))
        assertEquals(VoiceCommand.StartTeaching(null), start("watch me"))
        assertEquals("open my whatsapp", start("Jarvis, turn on teach mode for open my WhatsApp")?.name)
        assertEquals("open my whatsapp", start("Let me show you how to open my WhatsApp")?.name)
        assertEquals("send a message to mom", start("learn how to send a message to mom")?.name)
        assertEquals("open my whatsapp", VoiceCommands.cleanName("Call it open my WhatsApp"))
        // Ordinary tasks stay tasks.
        for (task in listOf("record a video", "watch this video on youtube", "open teams", "remember this buy milk", "done")) {
            assertTrue(task, VoiceCommands.parse(task, teaching = false) is VoiceCommand.Task)
        }
        assertEquals(VoiceCommand.FinishTeaching, VoiceCommands.parse("Jarvis, I'm done", teaching = true))
        assertEquals(VoiceCommand.FinishTeaching, VoiceCommands.parse("stop teaching", teaching = true))
        assertEquals(VoiceCommand.CancelTeaching, VoiceCommands.parse("never mind", teaching = true))
    }

    // --- Replay through the TaskRunner ---

    private class NoModel : AgentPlanner {
        val requests = mutableListOf<PlannerRequest>()
        override suspend fun decide(request: PlannerRequest): PlannerOutcome {
            requests += request
            return when (val p = ActionParser.parse("""{"action":{"action_type":"status","goal_status":"infeasible","message":"planner gave up"}}""", request.screen.snapshotId)) {
                is ParseResult.Ok -> PlannerOutcome.Decided(p.decision)
                is ParseResult.Invalid -> PlannerOutcome.Invalid(p.reason)
            }
        }
    }

    private class Rig(scope: TestScope, start: ScreenState, val approve: ApprovalDecision = ApprovalDecision.Approved) {
        val planner = NoModel()
        val approvals = mutableListOf<ApprovalRequest>()
        val device = FakeDevice(scope, start).apply { script = Chat::script }
        val audit = InMemoryAuditLog()
        val executor = ActionExecutor(device, allowSecondChannel = { !RiskClassifier.isOutwardOrToggle(it) })
        val runner = TaskRunner(planner, device, executor, ApprovalGate { approvals += it; approve }, audit, ToolRegistry(), InMemoryMemoryStore())
    }

    @Test
    fun aLearnedRoutineReplaysWithNoModelCallAndStillAsksBeforeSending() = runTest {
        val routine = build("message mom", teachMessageMom())
        val rig = Rig(this, Chat.home())
        val match = PhraseMatcher.match("message dad", listOf(routine))!!
        val script = RoutineScript(match.routine, match.values)
        val result = rig.runner.run("message dad", script)

        assertEquals(result.message, TaskState.Completed, result.state)
        assertTrue("no model call", rig.planner.requests.isEmpty())
        assertTrue(script.finishedAlone)
        assertEquals(listOf("Send"), rig.approvals.map { (it.action as ai.openassistant.android.agent.action.AgentAction.Click).let { _ -> "Send" } })
        assertTrue(rig.approvals.single().description.contains("Send"))
        // It messaged Dad (the slot), not Mom (the example).
        assertTrue(rig.device.performed.any { it is DeviceCommand.SetText && it.text == "dad" })
        assertTrue(rig.device.current!!.visibleText.contains("hello"))
        assertTrue(rig.device.current!!.screenDescription.startsWith("Dad"))
    }

    @Test
    fun anAppThatReopensOnAnInnerScreenIsWalkedBackToWhereTheRoutineStarts() = runTest {
        val routine = build("message mom", teachMessageMom())
        // The chat app remembers the last thread: opening it lands there, not on the list.
        val rig = Rig(this, Chat.home())
        rig.device.script = { cmd, s -> if (cmd is DeviceCommand.LaunchApp) Chat.thread("Mom") else Chat.script(cmd, s) }
        val result = rig.runner.run("message mom", RoutineScript(routine))

        assertEquals(result.message, TaskState.Completed, result.state)
        assertTrue(rig.planner.requests.isEmpty())
        assertTrue(rig.device.performed.contains(DeviceCommand.Back))
        // It never typed the contact into the message box.
        assertFalse(rig.device.performed.any { it is DeviceCommand.SetText && it.element.resourceId == "entry" && it.text == "mom" })
    }

    @Test
    fun whenARoutineLosesItsWayThePlannerContinuesWithTheRemainingSteps() = runTest {
        val routine = build("message mom", teachMessageMom())
        val rig = Rig(this, Chat.home())
        // The app was redesigned: there is no search field any more.
        rig.device.script = { cmd, s -> if (cmd is DeviceCommand.LaunchApp) screen(Chat.PKG, "Chat", false, button(0, "New chat")) else Chat.script(cmd, s) }
        val result = rig.runner.run("message mom", RoutineScript(routine))

        assertEquals(1, rig.planner.requests.size)
        val hints = rig.planner.requests.single().hints.joinToString()
        assertTrue(hints, hints.contains("learned routine") && hints.contains("Type \"mom\""))
        assertEquals(TaskState.Failed, result.state) // the scripted planner gives up
        assertTrue(rig.audit.recent().any { it.event == "routine_lost" })
    }

    @Test
    fun aTestRunFailsInsteadOfThinkingWhenTheRoutineDoesNotWork() = runTest {
        val routine = build("message mom", teachMessageMom())
        val rig = Rig(this, Chat.home())
        rig.device.script = { cmd, s -> if (cmd is DeviceCommand.LaunchApp) screen(Chat.PKG, "Chat", false, button(0, "New chat")) else Chat.script(cmd, s) }
        val script = RoutineScript(routine)
        val result = rig.runner.run("message mom", script, fallbackToPlanner = false)

        assertEquals(TaskState.Failed, result.state)
        assertTrue(result.message, result.message.contains("Step 2"))
        assertEquals(2, script.lostAtStep)
        assertTrue(rig.planner.requests.isEmpty())
    }

    @Test
    fun decliningTheSendStepEndsTheRoutine() = runTest {
        val routine = build("message mom", teachMessageMom())
        val rig = Rig(this, Chat.home(), approve = ApprovalDecision.Denied)
        val result = rig.runner.run("message mom", RoutineScript(routine), fallbackToPlanner = false)

        assertEquals(TaskState.Failed, result.state)
        assertTrue(result.message, result.message.startsWith("You declined"))
        assertFalse(rig.device.performed.any { it is DeviceCommand.ClickElement && it.element.label == "Send" })
    }

    @Test
    fun aRoutineEndingInTheWrongAppIsNotASuccess() = runTest {
        val routine = Routine("w", "open chat", listOf(RoutineStep.OpenApp(Chat.PKG, "Chat")), Chat.PKG, 0)
        val rig = Rig(this, Chat.home())
        rig.device.script = { _, s -> s } // the app never opens
        val script = RoutineScript(routine)
        val result = rig.runner.run("open chat", script, fallbackToPlanner = false)
        assertEquals(TaskState.Failed, result.state)
        assertFalse(script.finishedAlone)
    }
}
