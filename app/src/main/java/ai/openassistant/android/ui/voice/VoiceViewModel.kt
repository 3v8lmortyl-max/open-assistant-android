package ai.openassistant.android.ui.voice

import ai.openassistant.android.ChatGptPlanClient
import ai.openassistant.android.voice.bargein.AudioRecordBargeInMonitor
import ai.openassistant.android.voice.engine.ConversationEngine
import ai.openassistant.android.voice.engine.ConversationState
import ai.openassistant.android.voice.model.ChatGptConversationModel
import ai.openassistant.android.voice.stt.AndroidSpeechInput
import ai.openassistant.android.voice.tts.AndroidSpeechOutput
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Owns the [ConversationEngine] for the voice screen. The engine survives configuration
 * changes with the ViewModel and is released when the ViewModel is cleared.
 */
class VoiceViewModel(application: Application) : AndroidViewModel(application) {
    private val model = ChatGptConversationModel(ChatGptPlanClient(application))
    private val engine = ConversationEngine(
        scope = viewModelScope,
        speechInput = AndroidSpeechInput(application),
        speechOutput = AndroidSpeechOutput(application),
        model = model,
        bargeInMonitor = AudioRecordBargeInMonitor(application),
    )

    val state: StateFlow<ConversationState> = engine.state

    /** Model id from API response metadata (null until the first response). */
    val servedModel: StateFlow<String?> = model.servedModel

    init {
        viewModelScope.launch { model.warmUp() }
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
        engine.release()
    }
}
