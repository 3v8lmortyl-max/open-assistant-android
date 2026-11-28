package ai.openassistant.android.agent

import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.action.ActionResult
import ai.openassistant.android.agent.action.ActionStatus
import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.DeviceCommand
import ai.openassistant.android.agent.action.PlannerDecision
import ai.openassistant.android.agent.action.ScrollDirection
import ai.openassistant.android.agent.action.Verification
import ai.openassistant.android.agent.llm.PromptPlanner
import ai.openassistant.android.agent.llm.TextModel
import ai.openassistant.android.agent.memory.InMemoryMemoryStore
import ai.openassistant.android.agent.memory.JsonFileMemoryStore
import ai.openassistant.android.agent.memory.MemoryItem
import ai.openassistant.android.agent.memory.MemoryKind
import ai.openassistant.android.agent.memory.MemoryWrite
import ai.openassistant.android.agent.memory.SensitiveDataFilter
import ai.openassistant.android.agent.safety.RiskAssessment
import ai.openassistant.android.agent.safety.RiskLevel
import ai.openassistant.android.agent.safety.SideEffect
import ai.openassistant.android.agent.screen.ScreenSerializer
import ai.openassistant.android.agent.skills.BuiltInSkills
import ai.openassistant.android.agent.skills.SkillRunner
import ai.openassistant.android.agent.task.LoopDetector
import ai.openassistant.android.agent.task.PlannerOutcome
import ai.openassistant.android.agent.task.PlannerRequest
import ai.openassistant.android.agent.task.StepRecord
import ai.openassistant.android.agent.tools.Permission
import ai.openassistant.android.agent.tools.Tool
import ai.openassistant.android.agent.tools.ToolContext
import ai.openassistant.android.agent.tools.ToolParam
import ai.openassistant.android.agent.tools.ToolRegistry
import ai.openassistant.android.agent.tools.ToolResult
import ai.openassistant.android.agent.tools.ToolValidation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AgentSupportTest {

    // --- Loop detection ---

    private fun step(i: Int, action: AgentAction, sig: String, ok: Boolean = true, screen: Long = i.toLong()) = StepRecord(
        i, PlannerDecision(action), RiskAssessment(RiskLevel.Low, SideEffect.None, ""), sig,
        ActionResult("a$i", action, if (ok) ActionStatus.Succeeded else ActionStatus.NoEffect, null, 0, 0, Verification.Verified), screen,
    )

    @Test
    fun loopDetectorFindsRepeatsCyclesStuckScreensAndFailures() {
        val d = LoopDetector()
        val tap = AgentAction.NavigateBack
        assertTrue(d.detect((1..3).map { step(it, tap, "click A") }).any { "repeated" in it })
        assertTrue(d.detect((1..4).map { step(it, tap, if (it % 2 == 0) "click A" else "click B") }).any { "alternating" in it })
        assertTrue(d.detect((1..6).map { step(it, tap, "click ${"ABC"[it % 3]}") }).any { "cycling" in it })
        val scrolls = (1..3).map { step(it, AgentAction.Scroll(ScrollDirection.Down), "scroll Down", screen = 7) }
        val stuck = d.detect(scrolls)
        assertTrue(stuck.any { "not changed" in it })
        assertTrue(stuck.any { "end" in it })
        assertTrue(d.detect((1..3).map { step(it, tap, "x$it", ok = false) }).any { "failed" in it })
        assertTrue(d.detect((1..3).map { step(it, tap, "x$it") }).isEmpty())
    }

    // --- Skills ---

    @Test
    fun wifiSkillReadsTheConnectedNetwork() = runTest {
        val device = FakeDevice(this, Screens.settingsHome()).apply {
            script = { cmd, s -> if (cmd is DeviceCommand.OpenSettings) Screens.wifi("HomeNet") else s }
        }
        val r = SkillRunner(device, ActionExecutor(device)).run(BuiltInSkills.checkConnectedWifi, "t")
        assertTrue(r.message, r.success)
        assertEquals("HomeNet", r.outputs["network"])
        assertEquals("The phone is connected to \"HomeNet\".", r.message)
    }

    @Test
    fun wifiSkillReportsOffAndNotConnected() {
        assertEquals(BuiltInSkills.OFF, BuiltInSkills.connectedNetwork(Screens.wifi(enabled = false)))
        assertEquals(BuiltInSkills.NONE, BuiltInSkills.connectedNetwork(Screens.wifi(connected = null)))
    }

    @Test
    fun wifiSkillFailsCleanlyWhenSettingsDoesNotOpen() = runTest {
        val device = FakeDevice(this, Screens.settingsHome()) // OpenSettings does nothing
        val r = SkillRunner(device, ActionExecutor(device)).run(BuiltInSkills.checkConnectedWifi, "t")
        assertFalse(r.success)
        assertTrue(r.message.contains("check_wifi failed"))
    }

    // --- Memory ---

    @Test
    fun memoryStoresOnlyApprovedPreferencesAndNothingSensitive() {
        val m = InMemoryMemoryStore()
        fun item(kind: MemoryKind, text: String, approved: Boolean = false) = MemoryItem(text.hashCode().toString(), kind, "", text, 1, approved)
        assertTrue(m.add(item(MemoryKind.Preference, "Use Celsius")) is MemoryWrite.Rejected)
        assertEquals(MemoryWrite.Stored, m.add(item(MemoryKind.Preference, "Use Celsius", approved = true)))
        assertTrue(m.add(item(MemoryKind.AppKnowledge, "My password is hunter2")) is MemoryWrite.Rejected)
        assertTrue(m.add(item(MemoryKind.AppKnowledge, "Your verification code is 482913")) is MemoryWrite.Rejected)
        assertTrue(m.add(item(MemoryKind.AppKnowledge, "Card 4111 1111 1111 1111")) is MemoryWrite.Rejected)
        assertEquals(MemoryWrite.Stored, m.add(item(MemoryKind.AppKnowledge, "Wi-Fi is under Network & internet")))
        assertEquals(2, m.all().size)
        assertFalse(SensitiveDataFilter.isSensitive("Order 1234 arrives Monday"))
    }

    @Test
    fun relevantMemoryIsRankedByOverlapAndScope() {
        val m = InMemoryMemoryStore()
        m.add(MemoryItem("1", MemoryKind.AppKnowledge, "com.android.settings", "Wi-Fi is under Network & internet", 1))
        m.add(MemoryItem("2", MemoryKind.AppKnowledge, "com.spotify", "Playlists are in Library", 2))
        val hits = m.relevant("check my wifi network", "com.android.settings")
        assertEquals("1", hits.first().id)
        assertFalse(hits.any { it.id == "2" })
    }

    @Test
    fun jsonMemoryStoreRoundTripsAndEvicts() {
        val file = File.createTempFile("memory", ".json").apply { delete(); deleteOnExit() }
        val store = JsonFileMemoryStore(file, maxItems = 3)
        repeat(5) { store.add(MemoryItem("$it", MemoryKind.Episode, "", "Task $it done", it.toLong())) }
        store.add(MemoryItem("p", MemoryKind.Preference, "", "Call me Sam", 10, userApproved = true))
        val reopened = JsonFileMemoryStore(file, maxItems = 3).all()
        assertEquals(3, reopened.size)
        assertTrue(reopened.any { it.kind == MemoryKind.Preference })
        store.clear(MemoryKind.Episode)
        assertEquals(listOf(MemoryKind.Preference), JsonFileMemoryStore(file).all().map { it.kind })
    }

    // --- Tools ---

    private val echo = object : Tool {
        override val name = "util.echo"
        override val description = "Echo"
        override val params = listOf(
            ToolParam("text", ToolParam.Type.String, "text"),
            ToolParam("times", ToolParam.Type.Integer, "n", required = false),
            ToolParam("mode", ToolParam.Type.String, "m", required = false, allowed = listOf("loud", "quiet")),
        )
        override val permissions = setOf(Permission.Memory)
        override val risk = RiskLevel.Low
        override suspend fun execute(args: Map<String, String>, context: ToolContext) = ToolResult(true, args["text"].orEmpty())
    }

    @Test
    fun toolArgumentsAreValidatedBeforeExecution() {
        val registry = ToolRegistry().apply { register(echo) }
        assertTrue(registry.validate("util.echo", mapOf("text" to "hi", "times" to "2")) is ToolValidation.Valid)
        assertTrue(registry.validate("util.echo", emptyMap()) is ToolValidation.Invalid)
        assertTrue(registry.validate("util.echo", mapOf("text" to "hi", "times" to "two")) is ToolValidation.Invalid)
        assertTrue(registry.validate("util.echo", mapOf("text" to "hi", "mode" to "angry")) is ToolValidation.Invalid)
        assertTrue(registry.validate("util.echo", mapOf("text" to "hi", "cmd" to "rm")) is ToolValidation.Invalid)
        assertTrue(registry.validate("shell.exec", emptyMap()) is ToolValidation.Invalid)
        val noPerms = ToolRegistry { emptySet() }.apply { register(echo) }
        assertTrue(noPerms.validate("util.echo", mapOf("text" to "hi")) is ToolValidation.Invalid)
    }

    @Test
    fun toolCatalogueExportsJsonSchema() {
        val registry = ToolRegistry().apply { register(echo) }
        val schema = registry.toJsonSchema().getJSONObject(0)
        assertEquals("util.echo", schema.getString("name"))
        assertEquals("text", schema.getJSONObject("inputSchema").getJSONArray("required").getString(0))
        assertTrue(registry.describeForPlanner().single().startsWith("util.echo(text: string, times?: integer"))
    }

    // --- Prompt planner ---

    @Test
    fun promptPlannerSendsCompactScreenAndParsesTheReply() = runTest {
        var prompt = ""
        val planner = PromptPlanner(TextModel { msgs -> prompt = msgs.single().text; """{"action":{"action_type":"open_settings","page":"wifi"}}""" })
        val s = Screens.settingsHome()
        val req = PlannerRequest("t", "Check Wi-Fi", s, ScreenSerializer().serialize(s), emptyList(), listOf("hint one"), listOf("Wi-Fi is under Network"), listOf("skill.check_wifi() — Find Wi-Fi"), 1, 25)
        val out = planner.decide(req)
        assertEquals(AgentAction.OpenSettings(ai.openassistant.android.agent.action.SettingsPage.Wifi), (out as PlannerOutcome.Decided).decision.action)
        assertTrue(prompt.contains("TASK: Check Wi-Fi"))
        assertTrue(prompt.contains("[e1]"))
        assertTrue(prompt.contains("- hint one"))
        assertTrue(prompt.contains("skill.check_wifi"))
        assertFalse("no screenshot by default", prompt.contains("VISUAL DESCRIPTION"))

        val bad = PromptPlanner(TextModel { "Let me think…" }).decide(req)
        assertTrue(bad is PlannerOutcome.Invalid)
    }
}
