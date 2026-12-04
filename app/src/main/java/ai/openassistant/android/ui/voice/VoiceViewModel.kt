package ai.openassistant.android.ui.voice

import ai.openassistant.android.ChatGptPlanClient
import ai.openassistant.android.agent.quick.AndroidQuickActions
import ai.openassistant.android.voice.bargein.AudioRecordBargeInMonitor
import ai.openassistant.android.voice.brain.AssistantBrain
import ai.openassistant.android.voice.brain.PhoneAgent
import ai.openassistant.android.voice.brain.Route
import ai.openassistant.android.voice.engine.ConversationEngine
import ai.openassistant.android.voice.engine.ConversationState
import ai.openassistant.android.voice.engine.EngineConfig
import ai.openassistant.android.voice.model.ChatGptConversationModel
import ai.openassistant.android.voice.stt.AndroidSpeechInput
import ai.openassistant.android.voice.tts.AndroidSpeechOutput
import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Owns the [ConversationEngine] for the voice screen. The engine survives configuration
 * changes with the ViewModel and is released when the ViewModel is cleared.
 *
 * The engine talks to an [AssistantBrain]: phone commands run at once, phone tasks go to the
 * agent once one is [attachAgent]ed, and everything else is answered by the ChatGPT plan model.
 */
class VoiceViewModel(application: Application) : AndroidViewModel(application) {
    private val model = ChatGptConversationModel(
        ChatGptPlanClient(application),
        instructions = ChatGptConversationModel.VOICE_INSTRUCTIONS + AssistantBrain.ACT_INSTRUCTION,
        reasoningEffort = "low",
    )
    @Volatile private var lastRoute: Route? = null
    private val _lastTiming = MutableStateFlow<String?>(null)

    /** The last reply's latency, shown on screen so speed can be checked without a computer. */
    val lastTiming: StateFlow<String?> = _lastTiming.asStateFlow()
    private val brain = AssistantBrain(model, AndroidQuickActions(application), onRoute = { lastRoute = it })
    private val engine = ConversationEngine(
        scope = viewModelScope,
        speechInput = AndroidSpeechInput(application),
        speechOutput = AndroidSpeechOutput(application),
        model = brain,
        config = EngineConfig(
            onTurnMetrics = { m ->
                Log.i(TIMING_TAG, "voice turn route=${lastRoute} ok=${m.succeeded} firstText=${m.firstTextMs}ms firstSpeech=${m.firstSpeechMs}ms total=${m.totalMs}ms")
                if (m.succeeded) _lastTiming.value = describeTiming(lastRoute, m.firstSpeechMs ?: m.firstTextMs)
                lastRoute = null
            },
        ),
        bargeInMonitor = AudioRecordBargeInMonitor(application),
    )

    val state: StateFlow<ConversationState> = engine.state

    /** Model id from API response metadata (null until the first response). */
    val servedModel: StateFlow<String?> = model.servedModel

    init {
        viewModelScope.launch { model.warmUp() }
    }

    /** Lets voice hand phone tasks to the agent. Pass null to detach. */
    fun attachAgent(agent: PhoneAgent?) {
        brain.agent = agent
    }

    fun onMicPressed(hasPermission: Boolean) {
        if (hasPermission) engine.onMicPressed() else engine.onMicrophonePermissionDenied()
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) engine.startListening() else engine.onMicrophonePermissionDenied()
    }

    fun stop() = engine.stop()

    fun setHandsFree(enabled: Boolean) = engine.setHandsFree(enabled)

    fun setVoiceInterrupt(enabled: Boolean) = engine.setVoiceInterrupt(enabled)

    fun clearConversation() = engine.clearConversation()

    fun dismissError() = engine.dismissError()

    /** The microphone must never stay open, and speech should not continue, in the background. */
    fun onAppBackgrounded() = engine.stop()

    override fun onCleared() {
        brain.agent = null
        engine.release()
    }

    companion object {
        /** `adb logcat -s OA.Timing` shows voice and agent latency. */
        const val TIMING_TAG = "OA.Timing"

        /** "instant · 40 ms", "1.4 s to first word". */
        fun describeTiming(route: Route?, ms: Long?): String? {
            ms ?: return null
            val time = if (ms < 1_000) "$ms ms" else "%.1f s".format(java.util.Locale.US, ms / 1_000.0)
            return when (route) {
                Route.Quick -> "instant · $time"
                Route.Agent -> "to agent · $time"
                else -> "$time to first word"
            }
        }
    }
}
