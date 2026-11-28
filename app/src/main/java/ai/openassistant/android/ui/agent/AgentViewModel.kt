package ai.openassistant.android.ui.agent

import ai.openassistant.android.ChatGptPlanClient
import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.android.AccessibilityBridge
import ai.openassistant.android.agent.android.AccessibilityDevicePort
import ai.openassistant.android.agent.llm.ConversationTextModel
import ai.openassistant.android.agent.llm.PromptPlanner
import ai.openassistant.android.agent.memory.JsonFileMemoryStore
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalRequest
import ai.openassistant.android.agent.safety.AuditEntry
import ai.openassistant.android.agent.safety.FileAuditLog
import ai.openassistant.android.agent.safety.InteractiveApprovalGate
import ai.openassistant.android.agent.safety.RiskClassifier
import ai.openassistant.android.agent.skills.BuiltInSkills
import ai.openassistant.android.agent.skills.SkillRunner
import ai.openassistant.android.agent.skills.SkillTool
import ai.openassistant.android.agent.task.TaskRunner
import ai.openassistant.android.agent.task.TaskSnapshot
import ai.openassistant.android.agent.tools.ToolRegistry
import ai.openassistant.android.voice.model.ChatGptConversationModel
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

/** Wires the agent to the real device, the ChatGPT plan model and local storage. */
class AgentViewModel(application: Application) : AndroidViewModel(application) {
    private val dir = File(application.filesDir, "agent")
    private val port = AccessibilityDevicePort()
    private val executor = ActionExecutor(port, allowSecondChannel = { !RiskClassifier.isOutwardOrToggle(it) })
    private val approvals = InteractiveApprovalGate()
    private val audit = FileAuditLog(File(dir, "audit.jsonl"))
    private val memory = JsonFileMemoryStore(File(dir, "memory.json"))
    private val tools = ToolRegistry().apply {
        val skills = SkillRunner(port, executor)
        BuiltInSkills.all.forEach { register(SkillTool(it, skills)) }
    }

    // Same ChatGPT plan client and model path as the voice assistant; the planner prompt is sent
    // as the user message, so no provider-specific system prompt is needed.
    private val planner = PromptPlanner(ConversationTextModel(ChatGptConversationModel(ChatGptPlanClient(application), instructions = null)))
    private val runner = TaskRunner(planner, port, executor, approvals, audit, tools, memory)

    val task: StateFlow<TaskSnapshot?> = runner.snapshot
    val pendingApproval: StateFlow<ApprovalRequest?> = approvals.pending
    val serviceEnabled: StateFlow<Boolean> = AccessibilityBridge.service
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AccessibilityBridge.service.value != null)

    private val _auditTrail = MutableStateFlow<List<AuditEntry>>(emptyList())
    val auditTrail: StateFlow<List<AuditEntry>> = _auditTrail.asStateFlow()

    private var job: Job? = null

    init {
        AccessibilityBridge.onStopRequested = { cancel() }
        AccessibilityBridge.onTakeoverRequested = { takeOver() }
        refreshAudit()
    }

    fun run(goal: String) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty() || job?.isActive == true) return
        // Off the main thread: screen reads, audit and memory writes are I/O.
        job = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            AccessibilityBridge.setAgentActive(true)
            try {
                runner.run(trimmed)
            } finally {
                AccessibilityBridge.setAgentActive(false)
                refreshAudit()
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun takeOver() = runner.requestTakeover()

    fun resume() = runner.resume()

    fun answer(request: ApprovalRequest, decision: ApprovalDecision) = approvals.answer(request.id, decision)

    fun clearMemory() {
        memory.clear()
    }

    private fun refreshAudit() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { _auditTrail.value = audit.recent(30).asReversed() }
    }

    override fun onCleared() {
        job?.cancel()
        AccessibilityBridge.setAgentActive(false)
        AccessibilityBridge.onStopRequested = null
        AccessibilityBridge.onTakeoverRequested = null
    }
}
