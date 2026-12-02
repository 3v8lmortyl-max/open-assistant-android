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
import ai.openassistant.android.agent.task.TaskState
import ai.openassistant.android.agent.tools.ToolRegistry
import ai.openassistant.android.voice.model.ChatGptConversationModel
import ai.openassistant.android.voice.stt.AndroidSpeechInput
import ai.openassistant.android.voice.stt.SpeechInputError
import ai.openassistant.android.voice.stt.SpeechInputEvent
import ai.openassistant.android.voice.tts.AndroidSpeechOutput
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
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

    // Voice: speak a task instead of typing it, and hear the result. Approvals stay on-screen buttons
    // only: a misheard "yes" must never approve a sending/paying/deleting action.
    private val speechInput = AndroidSpeechInput(application)
    private val speechOutput = AndroidSpeechOutput(application)
    private var listenJob: Job? = null
    private var speakResults = false
    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    /** Live transcript of what was heard (partial while talking, final once recognised). */
    private val _heard = MutableStateFlow("")
    val heard: StateFlow<String> = _heard.asStateFlow()
    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    init {
        AccessibilityBridge.onStopRequested = { cancel() }
        AccessibilityBridge.onTakeoverRequested = { takeOver() }
        refreshAudit()
        viewModelScope.launch {
            approvals.pending.filterNotNull().collect { request ->
                if (speakResults) speak("I need your OK. ${request.description}. Allow or don't, on the screen.")
            }
        }
    }

    /** Tap once to start listening, tap again to finish early. The recognised sentence starts the task. */
    fun listen() {
        if (listenJob?.isActive == true) {
            speechInput.finishListening()
            return
        }
        if (job?.isActive == true) return
        speechOutput.stop()
        _voiceError.value = null
        _heard.value = ""
        listenJob = viewModelScope.launch {
            _listening.value = true
            try {
                speechInput.listen().collect { event ->
                    when (event) {
                        is SpeechInputEvent.PartialResult -> _heard.value = event.text
                        is SpeechInputEvent.FinalResult -> {
                            _heard.value = event.text
                            run(event.text, byVoice = true)
                        }
                        is SpeechInputEvent.Failed -> _voiceError.value = event.error.userMessage()
                        else -> Unit
                    }
                }
            } finally {
                _listening.value = false
            }
        }
    }

    fun onMicrophonePermissionDenied() {
        _voiceError.value = "Microphone permission is needed to speak a task. You can still type it."
    }

    fun dismissVoiceError() {
        _voiceError.value = null
    }

    /** Stops listening (the microphone must not stay open in the background). Speech and the task continue. */
    fun cancelListening() {
        listenJob?.cancel()
    }

    private fun speak(text: String) {
        viewModelScope.launch {
            if (speechOutput.awaitReady()) runCatching { speechOutput.enqueue(text.take(MAX_SPOKEN_CHARS)) }
        }
    }

    fun run(goal: String, byVoice: Boolean = false) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty() || job?.isActive == true) return
        speakResults = byVoice
        speechOutput.stop()
        // Off the main thread: screen reads, audit and memory writes are I/O.
        job = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            AccessibilityBridge.setAgentActive(true)
            try {
                runner.run(trimmed)
            } finally {
                AccessibilityBridge.setAgentActive(false)
                refreshAudit()
                if (byVoice) runner.snapshot.value?.let { speak(spokenOutcome(it)) }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        speechOutput.stop()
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
        listenJob?.cancel()
        speechInput.release()
        speechOutput.shutdown()
        job?.cancel()
        AccessibilityBridge.setAgentActive(false)
        AccessibilityBridge.onStopRequested = null
        AccessibilityBridge.onTakeoverRequested = null
    }

    private companion object {
        const val MAX_SPOKEN_CHARS = 400

        fun spokenOutcome(t: TaskSnapshot): String = when (t.state) {
            TaskState.Completed -> t.answer?.takeIf { it.isNotBlank() } ?: "Done."
            TaskState.Cancelled -> "Stopped."
            TaskState.Failed -> "I couldn't finish that. ${t.message}"
            else -> t.message.ifBlank { "Your turn." }
        }
    }
}

internal fun SpeechInputError.userMessage(): String = when (this) {
    SpeechInputError.PermissionDenied -> "Microphone permission is needed to speak a task."
    SpeechInputError.Unavailable, SpeechInputError.LanguageUnavailable -> "Speech recognition isn't available on this device. Type the task instead."
    SpeechInputError.NoMatch, SpeechInputError.SpeechTimeout -> "I didn't catch that. Tap the mic and try again."
    SpeechInputError.Network, SpeechInputError.Server -> "Speech recognition needs a connection. Try again, or type the task."
    else -> "The microphone had a problem. Tap the mic and try again."
}
