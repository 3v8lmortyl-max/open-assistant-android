package ai.openassistant.android.ui.agent

import ai.openassistant.android.ChatGptPlanClient
import ai.openassistant.android.agent.action.ActionExecutor
import ai.openassistant.android.agent.android.AccessibilityBridge
import ai.openassistant.android.agent.android.AccessibilityDevicePort
import ai.openassistant.android.agent.llm.ConversationTextModel
import ai.openassistant.android.agent.llm.PromptPlanner
import ai.openassistant.android.agent.action.DeviceCommand
import ai.openassistant.android.agent.memory.JsonFileMemoryStore
import ai.openassistant.android.agent.android.homePackages
import ai.openassistant.android.agent.routines.JsonFileRoutineStore
import ai.openassistant.android.agent.routines.PhraseMatcher
import ai.openassistant.android.agent.routines.Routine
import ai.openassistant.android.agent.routines.RoutineBuilder
import ai.openassistant.android.agent.routines.RoutineScript
import ai.openassistant.android.agent.routines.RoutineStep
import ai.openassistant.android.agent.routines.TeachRecorder
import ai.openassistant.android.agent.routines.VoiceCommand
import ai.openassistant.android.agent.routines.VoiceCommands
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalRequest
import ai.openassistant.android.agent.safety.AuditEntry
import ai.openassistant.android.agent.safety.FileAuditLog
import ai.openassistant.android.agent.safety.InteractiveApprovalGate
import ai.openassistant.android.agent.safety.RiskClassifier
import ai.openassistant.android.agent.skills.BuiltInSkills
import ai.openassistant.android.agent.skills.SkillRunner
import ai.openassistant.android.agent.skills.SkillTool
import ai.openassistant.android.agent.task.TaskConfig
import ai.openassistant.android.agent.task.TaskRunner
import ai.openassistant.android.agent.task.TaskSnapshot
import ai.openassistant.android.agent.task.TaskState
import ai.openassistant.android.agent.tools.ToolRegistry
import ai.openassistant.android.voice.brain.PhoneAgent
import ai.openassistant.android.voice.model.ChatGptConversationModel
import ai.openassistant.android.voice.stt.AndroidSpeechInput
import ai.openassistant.android.voice.stt.SpeechInputError
import ai.openassistant.android.voice.stt.SpeechInputEvent
import ai.openassistant.android.voice.tts.AndroidSpeechOutput
import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/** Where teach mode is. */
sealed interface TeachState {
    data object Idle : TeachState
    data object AskingName : TeachState
    data class Recording(val name: String, val steps: Int) : TeachState
    data class Testing(val name: String) : TeachState

    /** [unsaved] is a routine whose test run failed, which the user may still save. */
    data class Finished(val message: String, val unsaved: Routine? = null) : TeachState
}

/** Wires the agent to the real device, the ChatGPT plan model and local storage. */
class AgentViewModel(application: Application) : AndroidViewModel(application), PhoneAgent {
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
    // as the user message, so no provider-specific system prompt is needed. Phone actions are
    // latency-bound: low reasoning effort and a smaller model when the account lists one.
    private val planner = PromptPlanner(
        ConversationTextModel(
            ChatGptConversationModel(ChatGptPlanClient(application), instructions = null, reasoningEffort = "low", preferFastModel = true),
        ),
    )
    private val runner = TaskRunner(
        planner, port, executor, approvals, audit, tools, memory,
        config = TaskConfig(
            onPlannerCall = { ms, actions -> Log.i(TIMING_TAG, "agent planner ${ms}ms actions=$actions") },
            onActionDone = { ms, status -> Log.i(TIMING_TAG, "agent action ${ms}ms $status") },
        ),
    )

    // Teach mode: tasks the user shows once and that replay without a model call.
    private val routineStore = JsonFileRoutineStore(File(dir, "routines.json"))
    private val _routines = MutableStateFlow<List<Routine>>(emptyList())
    val routines: StateFlow<List<Routine>> = _routines.asStateFlow()
    private val _teach = MutableStateFlow<TeachState>(TeachState.Idle)
    val teach: StateFlow<TeachState> = _teach.asStateFlow()
    private var recorder: TeachRecorder? = null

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
        AccessibilityBridge.onTeachDone = { finishTeaching() }
        AccessibilityBridge.onTeachCancel = { cancelTeaching() }
        refreshAudit()
        refreshRoutines()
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
        if (job?.isActive == true || _teach.value is TeachState.Testing) return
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
                            submit(event.text, byVoice = true)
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

    /**
     * What the user said or typed: a teach-mode command ("Jarvis, turn on teach mode"), the name
     * of the task being taught, or a task. Commands are recognised locally, with no model call.
     */
    fun submit(text: String, byVoice: Boolean = false) {
        if (_teach.value == TeachState.AskingName) {
            startTeaching(text)
            return
        }
        when (val c = VoiceCommands.parse(text, teaching = _teach.value is TeachState.Recording)) {
            is VoiceCommand.StartTeaching -> startTeaching(c.name)
            VoiceCommand.FinishTeaching -> finishTeaching()
            VoiceCommand.CancelTeaching -> cancelTeaching()
            is VoiceCommand.Task -> run(c.text, byVoice)
        }
    }

    // --- One brain: sentences the voice assistant hands over ---

    override fun claims(text: String): Boolean =
        _teach.value == TeachState.AskingName ||
            VoiceCommands.parse(text, teaching = _teach.value is TeachState.Recording) !is VoiceCommand.Task ||
            PhraseMatcher.match(text, _routines.value) != null

    /**
     * Starts what the voice assistant heard and returns what it should say now. The assistant does
     * the talking and listening for this turn; the agent only speaks a task's outcome later.
     */
    override fun start(text: String): String {
        if (_teach.value == TeachState.AskingName) return startTeaching(text, announce = false)
        return when (val c = VoiceCommands.parse(text, teaching = _teach.value is TeachState.Recording)) {
            is VoiceCommand.StartTeaching -> startTeaching(c.name, announce = false)
            VoiceCommand.FinishTeaching -> finishTeaching(announce = false)
            VoiceCommand.CancelTeaching -> cancelTeaching(announce = false)
            is VoiceCommand.Task -> when {
                AccessibilityBridge.service.value == null ->
                    "I need screen access to do that. On the Agent tab, turn on screen access for Open Assistant."
                busy() -> "I'm still working on the last task."
                else -> {
                    run(c.text, byVoice = true)
                    "On it."
                }
            }
        }
    }

    /** Runs [goal]: as a learned task when one matches (no model call), otherwise with the planner. */
    fun run(goal: String, byVoice: Boolean = false) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty() || busy()) return
        val match = PhraseMatcher.match(trimmed, _routines.value)
        launchTask(trimmed, match?.let { RoutineScript(it.routine, it.values) }, byVoice)
    }

    /** Runs a learned task from the list, with the values it was taught with. */
    fun runRoutine(routine: Routine) {
        if (busy()) return
        launchTask(routine.displayName(), RoutineScript(routine), byVoice = false)
    }

    private fun busy() = job?.isActive == true || _teach.value is TeachState.Recording || _teach.value is TeachState.Testing

    private fun launchTask(goal: String, script: RoutineScript?, byVoice: Boolean) {
        speakResults = byVoice
        speechOutput.stop()
        // Off the main thread: screen reads, audit and memory writes are I/O.
        job = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            AccessibilityBridge.setAgentActive(true)
            try {
                runner.run(goal, script)
            } finally {
                AccessibilityBridge.setAgentActive(false)
                refreshAudit()
                script?.let { recordRun(it.routine, ok = it.finishedAlone) }
                if (byVoice) runner.snapshot.value?.let { speak(spokenOutcome(it)) }
            }
        }
    }

    // --- Teach mode ---

    /**
     * Starts recording what the user does. Without a [name], asks for one first. With [announce]
     * the agent says and asks things itself; without it the caller says the returned text and
     * sends the next sentence (the name) back here.
     */
    fun startTeaching(name: String?, announce: Boolean = true): String {
        if (job?.isActive == true || _teach.value is TeachState.Recording || _teach.value is TeachState.Testing) {
            return "I'm busy with something else right now."
        }
        if (AccessibilityBridge.service.value == null) {
            val message = "Turn on screen access first, so I can see what you do."
            _voiceError.value = message
            return message
        }
        val clean = name?.let(VoiceCommands::cleanName)?.takeIf { it.isNotBlank() }
        if (clean == null) {
            _teach.value = TeachState.AskingName
            if (!announce) return ASK_NAME
            viewModelScope.launch {
                if (speechOutput.awaitReady()) {
                    runCatching {
                        speechOutput.enqueue(ASK_NAME)
                        speechOutput.awaitDrained()
                    }
                }
                listen()
            }
            return ASK_NAME
        }
        val home = homePackages(getApplication<Application>().packageManager)
        val rec = TeachRecorder(TaskRunner.OWN_PACKAGE, appLabel = ::appLabel, isHome = { it in home })
        recorder = rec
        _teach.value = TeachState.Recording(clean, 0)
        AccessibilityBridge.startTeaching(clean) { event ->
            rec.onEvent(event)
            val n = rec.stepCount
            AccessibilityBridge.updateTeaching(n)
            if (recorder === rec) _teach.value = TeachState.Recording(clean, n)
        }
        val reply = "Okay. Show me how to $clean. Tap Done on the red banner when you've finished."
        if (announce) speak(reply)
        // Start from the home screen, which is where the routine will start too.
        viewModelScope.launch { port.perform(DeviceCommand.Home) }
        return reply
    }

    /** Ends the demonstration, tries the routine once and saves it if it works. Returns what to say now. */
    fun finishTeaching(announce: Boolean = true): String {
        val rec = recorder ?: return "I wasn't learning anything."
        val name = (_teach.value as? TeachState.Recording)?.name ?: return "I wasn't learning anything."
        recorder = null
        AccessibilityBridge.stopTeaching()
        val recording = rec.finish()
        if (recording.steps.none { it != RoutineStep.Home }) {
            return finishWith("I didn't see any steps. Start teach mode again and do the task while the red banner is showing.", announce = announce)
        }
        val routine = RoutineBuilder.build(UUID.randomUUID().toString().take(8), name, recording, System.currentTimeMillis(), RiskClassifier::sideEffectOf)
        if (routine.hasRiskySteps) {
            // Testing it would send, pay or delete for real. It is saved, and asks before that step every run.
            saveRoutine(routine)
            return finishWith("Saved \"${routine.displayName()}\". It sends or changes something, so I didn't test it. I'll ask you before that step every time.", announce = announce)
        }
        _teach.value = TeachState.Testing(name)
        val reply = "Got it, ${recording.steps.size} steps. Let me try it."
        if (announce) speak(reply)
        job = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            delay(TEST_DELAY_MS)
            AccessibilityBridge.setAgentActive(true)
            val script = RoutineScript(routine)
            try {
                val result = runner.run(routine.displayName(), script, fallbackToPlanner = false)
                if (result.state == TaskState.Completed && script.finishedAlone) {
                    saveRoutine(routine.copy(verified = true, runs = 1, successes = 1))
                    finishWith("It worked. Say \"${routine.displayName()}\" any time and I'll do it.")
                } else {
                    finishWith("My test run didn't work. ${result.message} You can teach me again, or save it anyway.", unsaved = routine)
                }
            } finally {
                AccessibilityBridge.setAgentActive(false)
                refreshAudit()
                if (_teach.value is TeachState.Testing) _teach.value = TeachState.Finished("Stopped.", unsaved = routine)
            }
        }
        return reply
    }

    fun cancelTeaching(announce: Boolean = true): String {
        val wasRecording = recorder != null || _teach.value == TeachState.AskingName
        recorder = null
        AccessibilityBridge.stopTeaching()
        if (_teach.value is TeachState.Testing) job?.cancel()
        _teach.value = TeachState.Idle
        val reply = if (wasRecording) "Okay, I won't save it." else "Okay."
        if (wasRecording && announce) speak(reply)
        return reply
    }

    fun saveUnsaved() {
        val routine = (_teach.value as? TeachState.Finished)?.unsaved ?: return
        saveRoutine(routine)
        _teach.value = TeachState.Finished("Saved \"${routine.displayName()}\".")
    }

    fun dismissTeach() {
        if (_teach.value is TeachState.Finished || _teach.value == TeachState.AskingName) _teach.value = TeachState.Idle
    }

    fun deleteRoutine(routine: Routine) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            routineStore.delete(routine.id)
            _routines.value = routineStore.all()
        }
    }

    private fun finishWith(message: String, unsaved: Routine? = null, announce: Boolean = true): String {
        _teach.value = TeachState.Finished(message, unsaved)
        if (announce) speak(message)
        return message
    }

    private fun saveRoutine(routine: Routine) {
        routineStore.save(routine)
        _routines.value = routineStore.all()
    }

    private fun recordRun(routine: Routine, ok: Boolean) {
        val current = routineStore.all().firstOrNull { it.id == routine.id } ?: return
        saveRoutine(current.copy(runs = current.runs + 1, successes = current.successes + if (ok) 1 else 0, verified = current.verified || ok))
    }

    private fun refreshRoutines() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { _routines.value = routineStore.all() }
    }

    private fun appLabel(pkg: String): String? = runCatching {
        val pm = getApplication<Application>().packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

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
        // Recording must never outlive the screen that started it.
        recorder = null
        AccessibilityBridge.stopTeaching()
        AccessibilityBridge.onTeachDone = null
        AccessibilityBridge.onTeachCancel = null
        listenJob?.cancel()
        speechInput.release()
        speechOutput.shutdown()
        job?.cancel()
        AccessibilityBridge.setAgentActive(false)
        AccessibilityBridge.onStopRequested = null
        AccessibilityBridge.onTakeoverRequested = null
    }

    private companion object {
        const val TIMING_TAG = "OA.Timing"
        const val ASK_NAME = "What should I call it?"
        const val MAX_SPOKEN_CHARS = 400
        /** Lets "let me try it" start before the screen starts moving. */
        const val TEST_DELAY_MS = 1_500L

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
