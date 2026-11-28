package ai.openassistant.android.voice.engine

/** One completed (or interrupted) exchange in the conversation. */
data class ChatTurn(
    val user: String,
    val assistant: String,
    /** True when the assistant reply was cut short by the user or by a failure. */
    val interrupted: Boolean = false,
)

data class VoiceError(val kind: Kind, val message: String) {
    enum class Kind {
        MicrophonePermission,
        RecognitionUnavailable,
        Recognition,
        Network,
        AuthRequired,
        Model,
        TextToSpeech,
    }
}

/** Immutable snapshot of everything the UI needs to render the conversation. */
data class ConversationState(
    val phase: VoicePhase = VoicePhase.Idle,
    /** Live (partial) transcript of the current listening session. */
    val partialTranscript: String = "",
    /** The transcript that was submitted for the in-flight turn. */
    val pendingUserText: String? = null,
    /** Response text received so far for the in-flight turn. */
    val responseText: String = "",
    val turns: List<ChatTurn> = emptyList(),
    val error: VoiceError? = null,
    /** When true, listening restarts automatically after each spoken reply. */
    val handsFree: Boolean = true,
    /** Normalised microphone level in 0..1 while listening. */
    val inputLevel: Float = 0f,
)
