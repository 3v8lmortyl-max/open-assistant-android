package ai.openassistant.android.voice.engine

/**
 * The explicit phases of the voice conversation state machine.
 *
 * Every phase change goes through [ConversationEngine], which validates it against
 * [canTransitionTo]. Keeping the table here (instead of scattered `if`s) makes the legal
 * flow reviewable in one place and lets tests assert it directly.
 */
enum class VoicePhase {
    /** Nothing is happening; microphone is closed and nothing is being spoken. */
    Idle,

    /** The microphone is open and speech is being transcribed. */
    Listening,

    /** A transcript was submitted; waiting for the model's first speakable sentence. */
    Processing,

    /** The response is streaming and/or being spoken through text-to-speech. */
    Speaking,

    /**
     * The user stopped an in-flight request or reply. Resting state after a tap on Stop; passed
     * through on the way to [Listening] when the user interrupts by voice or by tapping the mic.
     */
    Interrupted,

    /** Something failed. Resting state; the user can retry by listening again. */
    Error;

    fun canTransitionTo(next: VoicePhase): Boolean = next in allowedTransitions.getValue(this)

    /** True while the engine owns a microphone session or an in-flight turn. */
    val isActive: Boolean get() = this == Listening || this == Processing || this == Speaking

    companion object {
        private val allowedTransitions: Map<VoicePhase, Set<VoicePhase>> = mapOf(
            Idle to setOf(Listening, Error),
            // Listening -> Listening is a controlled restart after a transient recognizer error.
            // Listening -> Speaking/Processing resumes a reply after a false voice barge-in.
            Listening to setOf(Listening, Processing, Speaking, Idle, Error),
            // Processing -> Idle/Listening happens when the reply had nothing speakable.
            Processing to setOf(Speaking, Interrupted, Error, Idle, Listening),
            // Speaking -> Listening is the hands-free continuation of a session.
            Speaking to setOf(Listening, Idle, Interrupted, Error),
            Interrupted to setOf(Listening, Idle, Error),
            Error to setOf(Listening, Idle),
        )
    }
}
