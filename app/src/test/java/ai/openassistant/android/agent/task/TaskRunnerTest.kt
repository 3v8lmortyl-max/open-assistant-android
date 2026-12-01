package ai.openassistant.android.agent.task

import ai.openassistant.android.agent.FakeDevice
import ai.openassistant.android.agent.Screens
import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.action.ActionParser
import ai.openassistant.android.agent.action.DeviceCommand
import ai.openassistant.android.agent.action.ParseResult
import ai.openassistant.android.agent.button
import ai.openassistant.android.agent.field
import ai.openassistant.android.agent.memory.InMemoryMemoryStore
import ai.openassistant.android.agent.memory.MemoryKind
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalGate
import ai.openassistant.android.agent.safety.InMemoryAuditLog
import ai.openassistant.android.agent.safety.RiskClassifier
import ai.openassistant.android.agent.screen
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.skills.BuiltInSkills
import ai.openassistant.android.agent.skills.SkillRunner
import ai.openassistant.android.agent.skills.SkillTool
import ai.openassistant.android.agent.tools.ToolRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskRunnerTest {

    /** Planner that answers from a script: given the request, return raw model JSON. */
    private class ScriptedPlanner(val script: (PlannerRequest) -> String) : AgentPlanner {
        val requests = mutableListOf<PlannerRequest>()
        override suspend fun decide(request: PlannerRequest): PlannerOutcome {
            requests += request
            return when (val p = ActionParser.parse(script(request), request.screen.snapshotId)) {
                is ParseResult.Ok -> PlannerOutcome.Decided(p.decision)
                is ParseResult.Invalid -> PlannerOutcome.Invalid(p.reason)
            }
        }
    }

    private fun ref(s: ScreenState, labelPrefix: String) = s.elements.first { it.clickable && it.label.startsWith(labelPrefix) }.ref
    private fun click(ref: String) = """{"thought":"t","action":{"action_type":"click","element":"$ref"}}"""

    private class Rig(
        scope: TestScope,
        start: ScreenState?,
        planner: AgentPlanner,
        approvals: ApprovalGate = ApprovalGate { ApprovalDecision.Approved },
        config: TaskConfig? = null,
    ) {
        val states = mutableListOf<TaskState>()
        val device = FakeDevice(scope, start)
        val audit = InMemoryAuditLog()
        val memory = InMemoryMemoryStore()
        val executor = ActionExecutor(device, allowSecondChannel = { !RiskClassifier.isOutwardOrToggle(it) })
        val tools = ToolRegistry().apply { register(SkillTool(BuiltInSkills.checkConnectedWifi, SkillRunner(device, executor))) }
        val runner = TaskRunner(
            planner, device, executor, approvals, audit, tools, memory,
            config ?: TaskConfig(strictTransitions = true, onStateChange = { s, _ -> states += s }),
        )
    }

    private fun settingsScript(cmd: DeviceCommand, s: ScreenState?): ScreenState? {
        val label = (cmd as? DeviceCommand.ClickElement)?.element?.label.orEmpty()
        return when {
            label.startsWith("Network") -> Screens.network()
            label.startsWith("Wi-Fi") -> Screens.wifi()
            cmd is DeviceCommand.OpenSettings -> Screens.wifi()
            cmd == DeviceCommand.Back -> Screens.settingsHome()
            else -> s
        }
    }

    @Test
    fun multiStepTaskNavigatesVerifiesAndAnswers() = runTest {
        val planner = ScriptedPlanner { r ->
            when (r.screen.screenDescription.substringBefore(" —")) {
                "Settings" -> click(ref(r.screen, "Network"))
                "Network & internet" -> click(ref(r.screen, "Wi-Fi"))
                else -> """{"action":{"action_type":"answer","text":"You are connected to HomeNet."}}"""
            }
        }
        val rig = Rig(this, Screens.settingsHome(), planner)
        rig.device.script = ::settingsScript
        val result = rig.runner.run("Open settings, find Wi-Fi, and tell me which network is connected")

        assertEquals(TaskState.Completed, result.state)
        assertEquals("You are connected to HomeNet.", result.answer)
        assertEquals(2, result.steps.size)
        assertTrue(result.steps.all { it.succeeded })
        assertEquals(listOf(TaskState.Created, TaskState.Planning, TaskState.Executing, TaskState.Verifying, TaskState.Planning, TaskState.Executing, TaskState.Verifying, TaskState.Planning, TaskState.Completed), rig.states)
        // The planner saw the compact screen and the history.
        assertTrue(planner.requests[1].screenText.contains("Wi-Fi"))
        assertEquals(1, planner.requests[1].history.size)
        // Audit trail and learned navigation.
        val events = rig.audit.recent().map { it.event }
        assertTrue(events.containsAll(listOf("task_started", "action", "task_completed")))
        assertTrue(rig.memory.all().any { it.kind == MemoryKind.AppKnowledge && it.text.endsWith("tap Network & internet → Wi-Fi") })
    }

    @Test
    fun skillToolAnswersTheWifiQuestionDeterministically() = runTest {
        val planner = ScriptedPlanner { r ->
            // E5: tool output now reaches the planner as untrusted content with provenance, not as feedback.
            if (r.untrusted.any { it.origin == "skill.check_wifi" }) {
                """{"action":{"action_type":"answer","text":"${r.untrusted.first { it.origin == "skill.check_wifi" }.text.replace("\"", "'")}"}}"""
            } else {
                """{"action":{"action_type":"use_tool","tool":"skill.check_wifi","args":{}}}"""
            }
        }
        val rig = Rig(this, Screens.settingsHome(), planner)
        rig.device.script = ::settingsScript
        val result = rig.runner.run("Which Wi-Fi am I on?")
        assertEquals(TaskState.Completed, result.state)
        assertEquals("The phone is connected to 'HomeNet'.", result.answer)
        assertTrue(rig.device.performed.any { it is DeviceCommand.OpenSettings })
    }

    @Test
    fun highRiskActionWaitsForApprovalAndRunsWhenApproved() = runTest {
        val chat = screen("com.whatsapp", "Chat", false, button(0, "Send"))
        var asked = 0
        val planner = ScriptedPlanner { r ->
            if (r.history.isEmpty()) click(r.screen.elements.single().ref) else """{"action":{"action_type":"status","goal_status":"complete","message":"Sent."}}"""
        }
        val rig = Rig(this, chat, planner, approvals = ApprovalGate { asked++; ApprovalDecision.Approved })
        rig.device.script = { _, _ -> screen("com.whatsapp", "Chat", false, button(0, "Message sent")) }
        val result = rig.runner.run("Send the message")
        assertEquals(TaskState.Completed, result.state)
        assertEquals(1, asked)
        assertEquals(1, rig.device.performed.size)
        assertTrue(rig.audit.recent().any { it.event == "approval_approved" })
    }

    @Test
    fun deniedActionIsNeverExecuted() = runTest {
        val chat = screen("com.whatsapp", "Chat", false, button(0, "Send"))
        val planner = ScriptedPlanner { r ->
            if (r.hints.any { it.contains("declined") }) """{"action":{"action_type":"status","goal_status":"infeasible","message":"User declined."}}"""
            else click(r.screen.elements.single().ref)
        }
        val rig = Rig(this, chat, planner, approvals = ApprovalGate { ApprovalDecision.Denied })
        val result = rig.runner.run("Send the message")
        assertEquals(TaskState.Failed, result.state)
        assertTrue(rig.device.performed.isEmpty())
        assertEquals("declined by user", result.steps.single().note)
    }

    @Test
    fun pendingApprovalIsPublishedForTheDialog() = runTest {
        val chat = screen("com.whatsapp", "Chat", false, button(0, "Send"))
        val decision = CompletableDeferred<ApprovalDecision>()
        val planner = ScriptedPlanner { click(it.screen.elements.single().ref) }
        val rig = Rig(this, chat, planner, approvals = ApprovalGate { decision.await() })
        val run = async { rig.runner.run("Send it") }
        runCurrent()
        val snap = rig.runner.snapshot.value!!
        assertEquals(TaskState.AwaitingApproval, snap.state)
        assertTrue(snap.pendingApproval!!.description.contains("Send"))
        run.cancel()
        advanceUntilIdle()
        assertEquals(TaskState.Cancelled, rig.runner.snapshot.value!!.state)
        assertTrue(rig.device.performed.isEmpty())
    }

    @Test
    fun passwordEntryIsHandedToTheUserAndTheTaskResumes() = runTest {
        val login = screen("com.bank", "Login", false, field(0, "Password", password = true, focused = true))
        val planner = ScriptedPlanner { r ->
            if (r.hints.any { it.contains("handed control back") }) """{"action":{"action_type":"answer","text":"Logged in."}}"""
            else """{"action":{"action_type":"input_text","text":"hunter2"}}"""
        }
        val rig = Rig(this, login, planner)
        val run = async { rig.runner.run("Log in to my bank") }
        runCurrent()
        assertEquals(TaskState.Waiting, rig.runner.snapshot.value!!.state)
        assertTrue(rig.device.performed.isEmpty())
        rig.runner.resume()
        val result = run.await()
        assertEquals(TaskState.Completed, result.state)
        assertTrue(rig.audit.recent().any { it.event == "forbidden" })
        assertFalse(rig.audit.recent().any { it.detail.contains("hunter2") })
    }

    @Test
    fun userCanTakeOverWhileThePlannerIsThinking() = runTest {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val planner = AgentPlanner { r ->
            calls++
            if (calls == 1) awaitCancellation() // slow model
            gate.complete(Unit)
            PlannerOutcome.Decided(ai.openassistant.android.agent.action.PlannerDecision(ai.openassistant.android.agent.action.AgentAction.Answer("ok")))
        }
        val rig = Rig(this, Screens.settingsHome(), planner)
        val run = async { rig.runner.run("anything") }
        runCurrent()
        rig.runner.requestTakeover()
        runCurrent()
        assertEquals(TaskState.Waiting, rig.runner.snapshot.value!!.state)
        rig.runner.resume()
        assertEquals(TaskState.Completed, run.await().state)
        assertEquals(2, calls)
    }

    @Test
    fun cancellationStopsTheTaskAndIsAudited() = runTest {
        val planner = AgentPlanner { awaitCancellation() }
        val rig = Rig(this, Screens.settingsHome(), planner)
        val run = async { rig.runner.run("anything") }
        runCurrent()
        run.cancel()
        advanceUntilIdle()
        assertEquals(TaskState.Cancelled, rig.runner.snapshot.value!!.state)
        assertTrue(rig.audit.recent().any { it.event == "task_cancelled" })
    }

    @Test
    fun repeatedFailuresAreBoundedAndFailTheTask() = runTest {
        // The planner keeps tapping something that never works.
        val s = Screens.settingsHome()
        val planner = ScriptedPlanner { click(ref(it.screen, "Apps")) }
        val rig = Rig(this, s, planner)
        val result = rig.runner.run("Open apps")
        assertEquals(TaskState.Failed, result.state)
        assertTrue(result.steps.size <= TaskConfig().maxConsecutiveFailures)
        assertTrue(result.message.contains("failed actions in a row") || result.message.contains("stuck"))
        // The planner was told to change approach.
        assertTrue(planner.requests.any { r -> r.hints.any { it.contains("Re-plan") || it.contains("repeated") } })
    }

    @Test
    fun loopsAreDetectedAndRecoveryIsBounded() = runTest {
        // Back and forth between two screens forever.
        val planner = ScriptedPlanner { r ->
            if (r.screen.screenDescription.startsWith("Settings")) click(ref(r.screen, "Network")) else """{"action":{"action_type":"navigate_back"}}"""
        }
        val rig = Rig(this, Screens.settingsHome(), planner)
        rig.device.script = ::settingsScript
        val result = rig.runner.run("Do nothing useful")
        assertEquals(TaskState.Failed, result.state)
        assertTrue(result.message, result.message.contains("stuck"))
        assertTrue(result.steps.size < TaskConfig().maxSteps)
    }

    @Test
    fun invalidPlannerOutputIsFedBackThenFailsWhenRepeated() = runTest {
        var n = 0
        val planner = ScriptedPlanner { r ->
            n++
            if (n == 1) "I think we should tap something" else if (r.hints.any { it.contains("rejected") }) """{"action":{"action_type":"answer","text":"ok"}}""" else "?"
        }
        val rig = Rig(this, Screens.settingsHome(), planner)
        assertEquals(TaskState.Completed, rig.runner.run("x").state)

        val always = Rig(this, Screens.settingsHome(), ScriptedPlanner { "nope" })
        val failed = always.runner.run("x")
        assertEquals(TaskState.Failed, failed.state)
        assertTrue(failed.message.contains("valid action"))
    }

    @Test
    fun unknownToolIsRejectedWithAHint() = runTest {
        val planner = ScriptedPlanner { r ->
            if (r.hints.any { it.contains("Unknown tool") }) """{"action":{"action_type":"status","goal_status":"infeasible","message":"no tool"}}"""
            else """{"action":{"action_type":"use_tool","tool":"shell.exec","args":{"cmd":"ls"}}}"""
        }
        val rig = Rig(this, Screens.settingsHome(), planner)
        val result = rig.runner.run("x")
        assertEquals(TaskState.Failed, result.state)
        assertTrue(rig.device.performed.isEmpty())
    }

    @Test
    fun missingScreenAccessFailsClearly() = runTest {
        val rig = Rig(this, null, ScriptedPlanner { "" })
        val result = rig.runner.run("x")
        assertEquals(TaskState.Failed, result.state)
        assertTrue(result.message.contains("accessibility"))
    }

    @Test
    fun onlyOneTaskRunsAtATime() = runTest {
        val rig = Rig(this, Screens.settingsHome(), AgentPlanner { awaitCancellation() })
        val first = async { rig.runner.run("one") }
        runCurrent()
        val second = rig.runner.run("two")
        assertEquals(TaskState.Failed, second.state)
        assertTrue(second.message.contains("already running"))
        first.cancel()
    }

    @Test
    fun stateMachineRejectsIllegalTransitions() {
        assertTrue(TaskState.Planning.canTransitionTo(TaskState.Executing))
        assertFalse(TaskState.Created.canTransitionTo(TaskState.Executing))
        assertFalse(TaskState.Executing.canTransitionTo(TaskState.Completed)) // must verify first
        assertFalse(TaskState.Completed.canTransitionTo(TaskState.Cancelled))
        assertTrue(TaskState.AwaitingApproval.canTransitionTo(TaskState.Cancelled))
        assertNotNull(TaskState.entries.filter { !it.isTerminal }.all { it.canTransitionTo(TaskState.Cancelled) }.takeIf { it })
    }
}
