package ai.openassistant.android.agent.task

import ai.openassistant.android.agent.FakeDevice
import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.action.ActionParser
import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.DeviceCommand
import ai.openassistant.android.agent.action.ParseResult
import ai.openassistant.android.agent.button
import ai.openassistant.android.agent.field
import ai.openassistant.android.agent.row
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalGate
import ai.openassistant.android.agent.safety.ApprovalRequest
import ai.openassistant.android.agent.safety.InMemoryAuditLog
import ai.openassistant.android.agent.safety.RiskClassifier
import ai.openassistant.android.agent.screen
import ai.openassistant.android.agent.screen.ScreenState
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Several actions from one planner call ("then"), each re-checked before it runs. */
class FollowUpActionsTest {
    private class Planner(val reply: (PlannerRequest) -> String) : AgentPlanner {
        val requests = mutableListOf<PlannerRequest>()
        override suspend fun decide(request: PlannerRequest): PlannerOutcome {
            requests += request
            return when (val p = ActionParser.parse(reply(request), request.screen.snapshotId)) {
                is ParseResult.Ok -> PlannerOutcome.Decided(p.decision, p.followUps)
                is ParseResult.Invalid -> PlannerOutcome.Invalid(p.reason)
            }
        }
    }

    private fun search(value: String? = null, withButton: String = "Search") =
        screen("com.shop", "Search", false, field(0, "Search products", value = value, focused = true, id = "q"), button(1, withButton, id = "go"))

    private fun results() = screen("com.shop", "Results", false, row(0, "Blue socks", "4.99"))

    private fun ScreenState.refOf(label: String) = (elements.firstOrNull { it.label == label } ?: elements.first { it.label.startsWith(label) }).ref

    private fun typeThenTap(s: ScreenState, tap: String = "Search") =
        """{"thought":"search","action":{"action_type":"input_text","element":"${s.refOf("Search products")}","text":"socks"},
            "then":[{"action_type":"click","element":"${s.refOf(tap)}"}]}"""

    private class Rig(scope: TestScope, start: ScreenState, planner: AgentPlanner, approvals: ApprovalGate = ApprovalGate { ApprovalDecision.Approved }) {
        val device = FakeDevice(scope, start)
        val audit = InMemoryAuditLog()
        val plannerCalls = mutableListOf<Int>()
        val executor = ActionExecutor(device, allowSecondChannel = { !RiskClassifier.isOutwardOrToggle(it) })
        val runner = TaskRunner(
            planner, device, executor, approvals, audit,
            config = TaskConfig(strictTransitions = true, onPlannerCall = { _, n -> plannerCalls += n }),
        )
    }

    @Test
    fun aFieldAndItsButtonAreDoneWithOnePlannerCall() = runTest {
        val planner = Planner { r ->
            if (r.screen.screenDescription.startsWith("Results")) """{"action":{"action_type":"answer","text":"Found blue socks."}}"""
            else typeThenTap(r.screen)
        }
        val rig = Rig(this, search(), planner)
        rig.device.script = { cmd, s ->
            when {
                cmd is DeviceCommand.SetText -> search(value = cmd.text)
                cmd is DeviceCommand.ClickElement && cmd.element.label == "Search" -> results()
                else -> s
            }
        }
        val result = rig.runner.run("search the shop for socks")

        assertEquals(TaskState.Completed, result.state)
        assertEquals(2, planner.requests.size) // type + tap from one call, then the answer
        assertEquals(listOf(2, 1), rig.plannerCalls)
        assertEquals(2, result.steps.size)
        assertTrue(result.steps.all { it.succeeded })
        assertTrue(rig.device.performed.any { it is DeviceCommand.ClickElement && it.element.label == "Search" })
    }

    @Test
    fun aFollowUpWhoseElementIsGoneIsDroppedAndThePlannerDecidesAgain() = runTest {
        val planner = Planner { r ->
            when {
                r.screen.screenDescription.startsWith("Results") -> """{"action":{"action_type":"answer","text":"ok"}}"""
                r.step == 1 -> typeThenTap(r.screen)
                else -> """{"action":{"action_type":"click","element":"${r.screen.refOf("Find")}"}}"""
            }
        }
        val rig = Rig(this, search(), planner)
        rig.device.script = { cmd, s ->
            when {
                // Typing changes the page: the "Search" button becomes "Find".
                cmd is DeviceCommand.SetText -> search(value = cmd.text, withButton = "Find")
                cmd is DeviceCommand.ClickElement && cmd.element.label == "Find" -> results()
                else -> s
            }
        }
        val result = rig.runner.run("search the shop for socks")

        assertEquals(TaskState.Completed, result.state)
        assertEquals(3, planner.requests.size)
        assertTrue(rig.device.performed.none { it is DeviceCommand.ClickElement && it.element.label == "Search" })
        assertTrue(rig.audit.recent().any { it.event == "follow_up_dropped" })
    }

    @Test
    fun aRiskyFollowUpStillWaitsForTheUsersOk() = runTest {
        val asked = mutableListOf<ApprovalRequest>()
        val compose = { value: String? ->
            screen("com.chat", "Chat", false, field(0, "Message", value = value, focused = true, id = "msg"), button(1, "Send", id = "send"))
        }
        val planner = Planner { r ->
            if (r.screen.screenDescription.startsWith("Sent")) """{"action":{"action_type":"answer","text":"Sent."}}"""
            else """{"action":{"action_type":"input_text","element":"${r.screen.elements.first { it.editable }.ref}","text":"on my way"},
                "then":[{"action_type":"click","element":"${r.screen.refOf("Send")}"}]}"""
        }
        val rig = Rig(this, compose(null), planner, approvals = ApprovalGate { asked += it; ApprovalDecision.Denied })
        rig.device.script = { cmd, s ->
            when {
                cmd is DeviceCommand.SetText -> compose(cmd.text)
                cmd is DeviceCommand.ClickElement && cmd.element.label == "Send" -> screen("com.chat", "Sent", false, row(0, "on my way"))
                else -> s
            }
        }
        rig.runner.run("tell Sam I'm on my way")

        assertTrue(asked.isNotEmpty())
        assertTrue(asked.first().action is AgentAction.Click)
        assertTrue(rig.device.performed.none { it is DeviceCommand.ClickElement && it.element.label == "Send" })
    }

    @Test
    fun followUpsAreOnlyPlainOnScreenActionsAndAtMostTwo() {
        val raw = """{"action":{"action_type":"click","element":"e1"},
            "then":[{"action_type":"input_text","element":"e2","text":"a"},{"action_type":"scroll","direction":"down"},{"action_type":"click","element":"e3"}]}"""
        val ok = ActionParser.parse(raw, "s1") as ParseResult.Ok
        assertEquals(2, ok.followUps.size)

        val stopsAtOpenApp = ActionParser.parse(
            """{"action":{"action_type":"click","element":"e1"},"then":[{"action_type":"open_app","app_name":"X"},{"action_type":"click","element":"e2"}]}""", "s1",
        ) as ParseResult.Ok
        assertTrue(stopsAtOpenApp.followUps.isEmpty())

        val afterAnAnswer = ActionParser.parse(
            """{"action":{"action_type":"answer","text":"hi"},"then":[{"action_type":"click","element":"e2"}]}""", "s1",
        ) as ParseResult.Ok
        assertTrue(afterAnAnswer.followUps.isEmpty())

        val claimsApproval = ActionParser.parse(
            """{"action":{"action_type":"click","element":"e1"},"then":[{"action_type":"click","element":"e2","user_authorized":true}]}""", "s1",
        ) as ParseResult.Ok
        assertTrue(claimsApproval.followUps.isEmpty())

        val typingWithoutAField = ActionParser.parse(
            """{"action":{"action_type":"click","element":"e1"},"then":[{"action_type":"input_text","text":"hi"}]}""", "s1",
        ) as ParseResult.Ok
        assertTrue(typingWithoutAField.followUps.isEmpty())

        val badFollowUpKeepsTheMainAction = ActionParser.parse(
            """{"action":{"action_type":"click","element":"e1"},"then":[{"action_type":"click"}]}""", "s1",
        )
        assertTrue(badFollowUpKeepsTheMainAction is ParseResult.Ok)
    }
}
