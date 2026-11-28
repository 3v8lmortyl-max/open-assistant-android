package ai.openassistant.android.voice.stt

import kotlinx.coroutines.flow.Flow

/**
 * Replaceable speech-to-text boundary.
 *
 * [listen] is cold: each collection runs exactly one recognition session, and cancelling the
 * collector cancels the session and releases the microphone. The flow completes after it
 * emits [SpeechInputEvent.FinalResult] or [SpeechInputEvent.Failed]. Because each session is
 * scoped to its collector, callbacks from an abandoned session can never reach a newer one.
 */
interface SpeechInput {
    fun listen(): Flow<SpeechInputEvent>

    /** Stop capturing audio for the active session and deliver its final result. */
    fun finishListening()

    /** Release platform resources. The instance must not be used afterwards. */
    fun release()
}

sealed interface SpeechInputEvent {
    /** The recognizer is ready and the microphone is open. */
    data object ReadyForSpeech : SpeechInputEvent
    data object SpeechStarted : SpeechInputEvent
    data object SpeechEnded : SpeechInputEvent

    /** Input level in dB as reported by the recognizer (roughly -2..10). */
    data class LevelChanged(val rmsDb: Float) : SpeechInputEvent
    data class PartialResult(val text: String) : SpeechInputEvent
    data class FinalResult(val text: String) : SpeechInputEvent
    data class Failed(val error: SpeechInputError) : SpeechInputEvent
}

enum class SpeechInputError(val transient: Boolean) {
    /** Nothing intelligible was recognised. */
    NoMatch(transient = false),

    /** No speech was heard before the recognizer timed out. */
    SpeechTimeout(transient = false),
    Busy(transient = true),
    Network(transient = true),
    Server(transient = true),
    Client(transient = true),
    TooManyRequests(transient = true),
    /** Often transient right after another component released the microphone. */
    Audio(transient = true),
    PermissionDenied(transient = false),
    Unavailable(transient = false),
    LanguageUnavailable(transient = false),
    Unknown(transient = true),
}
