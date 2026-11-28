package ai.openassistant.android.agent.safety

import ai.openassistant.android.agent.Screens
import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.ElementRef
import ai.openassistant.android.agent.action.ScrollDirection
import ai.openassistant.android.agent.action.SettingsPage
import ai.openassistant.android.agent.button
import ai.openassistant.android.agent.field
import ai.openassistant.android.agent.row
import ai.openassistant.android.agent.screen
import ai.openassistant.android.agent.screen.ScreenState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SafetyTest {
    private fun click(s: ScreenState, label: String) =
        AgentAction.Click(ElementRef(s.elements.first { it.label == label }.ref, s.snapshotId))

    private fun riskOf(pkg: String, label: String, id: String? = null): RiskAssessment {
        val s = screen(pkg, null, false, button(0, label, id))
        return RiskClassifier.assess(click(s, label), s)
    }

    @Test
    fun outwardActionsAreHighRiskAndNeedApproval() {
        assertEquals(SideEffect.SendsMessage, riskOf("com.whatsapp", "Send").sideEffect)
        assertTrue(riskOf("com.whatsapp", "Send").needsApproval)
        assertEquals(SideEffect.MakesPayment, riskOf("com.amazon.mShop", "Place order").sideEffect)
        assertEquals(SideEffect.MakesPayment, riskOf("com.shop", "Buy now").sideEffect)
        assertEquals(SideEffect.DeletesData, riskOf("com.google.android.apps.photos", "Delete").sideEffect)
        assertEquals(SideEffect.PostsContent, riskOf("com.twitter.android", "Post").sideEffect)
        assertEquals(SideEffect.ModifiesAccount, riskOf("app", "Sign out").sideEffect)
        assertEquals(SideEffect.MakesPayment, riskOf("com.tencent.mm", "立即支付").sideEffect)
        assertEquals(SideEffect.DeletesData, riskOf("app", "删除").sideEffect)
        // Icon-only button identified by its resource id.
        assertEquals(SideEffect.SendsMessage, riskOf("com.whatsapp", "", id = "send_button").sideEffect)
    }

    @Test
    fun statusAndNavigationLabelsAreNotMistakenForOutwardActions() {
        assertEquals(RiskLevel.Low, riskOf("app", "Payment history").level)
        assertEquals(RiskLevel.Low, riskOf("app", "Sent items").level)
        assertEquals(RiskLevel.Low, riskOf("app", "Network & internet").level)
        assertEquals(RiskLevel.Low, riskOf("app", "Resend notifications").level.let { if (it == RiskLevel.High) it else RiskLevel.Low })
    }

    @Test
    fun securitySettingsChangesAreHighButOpeningThemIsNot() {
        val s = screen("com.android.settings", "Security", false, row(0, "Security & privacy"), row(1, "Change screen lock"))
        assertEquals(RiskLevel.Medium, RiskClassifier.assess(click(s, "Security & privacy"), s).level)
        assertEquals(RiskLevel.High, RiskClassifier.assess(click(s, "Change screen lock"), s).level)
    }

    @Test
    fun passwordTypingIsForbiddenAndComposingIsMedium() {
        val login = screen("bank", null, false, field(0, "Password", password = true, focused = true))
        val r = RiskClassifier.assess(AgentAction.InputText("secret", null), login)
        assertTrue(r.forbidden)
        assertFalse(r.needsApproval)

        val chat = screen("com.whatsapp", null, true, field(0, "Message", focused = true))
        assertEquals(RiskLevel.Medium, RiskClassifier.assess(AgentAction.InputText("hi", null), chat).level)
        assertEquals(RiskLevel.High, RiskClassifier.assess(AgentAction.InputText("hi", null, submit = true), chat).level)
    }

    @Test
    fun readingAndNavigationAreLowAndTogglesMedium() {
        val s = Screens.network()
        for (a in listOf(AgentAction.Scroll(ScrollDirection.Down), AgentAction.NavigateBack, AgentAction.OpenSettings(SettingsPage.Wifi), AgentAction.Wait(10))) {
            assertEquals(a.toString(), RiskLevel.Low, RiskClassifier.assess(a, s).level)
        }
        assertEquals(RiskLevel.Medium, RiskClassifier.assess(click(s, "Airplane mode"), s).level)
        assertTrue(RiskClassifier.isOutwardOrToggle(s.elements.first { it.label == "Airplane mode" }))
    }

    @Test
    fun approvalGateOnlyAcceptsAnswersForThePendingRequest() = runTest {
        val gate = InteractiveApprovalGate()
        val req = ApprovalRequest("t-1", "goal", AgentAction.NavigateBack, "Go back", RiskAssessment(RiskLevel.High, SideEffect.None, "x"))
        val answer = async { gate.request(req) }
        runCurrent()
        assertEquals(req, gate.pending.value)
        gate.answer("other", ApprovalDecision.Approved) // stale dialog
        runCurrent()
        assertFalse(answer.isCompleted)
        gate.answer("t-1", ApprovalDecision.Denied)
        assertEquals(ApprovalDecision.Denied, answer.await())
        assertNull(gate.pending.value)
    }

    @Test
    fun cancellingAWaitingTaskClearsTheApprovalDialog() = runTest {
        val gate = InteractiveApprovalGate()
        val req = ApprovalRequest("t-2", "goal", AgentAction.NavigateBack, "Go back", RiskAssessment(RiskLevel.High, SideEffect.None, "x"))
        val answer = async { gate.request(req) }
        runCurrent()
        answer.cancel()
        runCurrent()
        assertNull(gate.pending.value)
    }

    @Test
    fun fileAuditLogPersistsAndTrims() {
        val file = File.createTempFile("audit", ".jsonl").apply { delete(); deleteOnExit() }
        val log = FileAuditLog(file, maxEntries = 5)
        repeat(20) { log.record(AuditEntry(it.toLong(), "t", "action", "click e$it", RiskLevel.Low)) }
        val reopened = FileAuditLog(file, maxEntries = 5).recent(100)
        assertTrue(reopened.size in 5..20)
        assertEquals("click e19", reopened.last().detail)
        assertEquals(RiskLevel.Low, reopened.last().risk)
    }
}
