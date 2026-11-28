package ai.openassistant.android.voice.engine

import ai.openassistant.android.voice.model.ChatMessage
import ai.openassistant.android.voice.model.ConversationModel
import ai.openassistant.android.voice.model.ConversationModelException
import ai.openassistant.android.voice.stt.SpeechInput
import ai.openassistant.android.voice.stt.SpeechInputError
import ai.openassistant.android.voice.stt.SpeechInputEvent
import ai.openassistant.android.voice.tts.SentenceChunker
import ai.openassistant.android.voice.tts.SpeechOutput
import ai.openassistant.android.voice.tts.SpeechOutputException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EngineConfig(
    /** Restarts allowed for transient recognizer errors before giving up with an error. */
    val maxRecognitionRetries: Int = 3,
    /** Base back-off between recognizer restarts; grows linearly per attempt. */
    val recognitionRetryDelayMs: Long = 300,
    /** Throw on an illegal phase transition (tests) instead of ignoring it (production). */
    val strictTransitions: Boolean = false,
    val contextWindow: ConversationContextWindow = ConversationContextWindow(),
    /** Observer for every accepted phase change (logging, tests). */
    val onTransition: (from: VoicePhase, to: VoicePhase) -> Unit = { _, _ -> },
)

/**
 * Coordinates speech input → transcription → model streaming → text-to-speech.
 *
 * Concurrency model: every input — user commands, recognizer events, model deltas and turn
 * results — is posted to a single command channel and handled one at a time by one
 * coroutine. Handlers are therefore atomic with respect to each other, so there are no data
 * races and no interleavings to reason about. Background work (a listening session, a model
 * turn) runs in child jobs that report back through the same channel tagged with a
 * session/turn id; anything tagged with an id that is no longer current is dropped. That is
 * what prevents duplicate requests and stale callbacks from acting on newer state.
 *
 * The public API is non-blocking and safe to call from any thread.
 */
class ConversationEngine(
    private val scope: CoroutineScope,
    private val speechInput: SpeechInput,
    private val speechOutput: SpeechOutput,
    private val model: ConversationModel,
    private val config: EngineConfig = EngineConfig(),
) {
    private val _state = MutableStateFlow(ConversationState())
    val state: StateFlow<ConversationState> = _state.asStateFlow()

    private val commands = Channel<Command>(Channel.UNLIMITED)

    // --- Mutable engine state. Only touched from the command loop. ---
    private var listenJob: Job? = null
    private var retryJob: Job? = null
    private var turnJob: Job? = null
    private var sessionCounter = 0L
    private var activeSessionId: Long? = null
    private var sessionHeardReady = false
    private var recognitionRetries = 0
    private var turnCounter = 0L
    private var activeTurnId: Long? = null
    private val loop: Job

    init {
        loop = scope.launch {
            for (command in commands) handle(command)
        }
    }

    // --- Public API ---

    /** Opens the microphone. While a reply is in flight this interrupts it (barge-in). */
    fun startListening() = post(Command.StartListening)

    /** Ends the current utterance early and submits what was heard. */
    fun finishListening() = post(Command.FinishListening)

    /**
     * Primary mic control: idle → listen; listening → submit; processing/speaking → barge in.
     */
    fun onMicPressed() = post(Command.MicPressed)

    /** Stops everything: closes the mic, cancels any request and silences speech. */
    fun stop() = post(Command.Stop)

    fun setHandsFree(enabled: Boolean) = post(Command.SetHandsFree(enabled))

    fun clearConversation() = post(Command.Clear)

    /** Reports that RECORD_AUDIO was denied by the user. */
    fun onMicrophonePermissionDenied() = post(Command.PermissionDenied)

    fun dismissError() = post(Command.DismissError)

    /**
     * Releases platform resources. Synchronous on purpose: it must work from
     * `ViewModel.onCleared()`, where the scope may already be cancelled.
     */
    fun release() {
        commands.close()
        loop.cancel()
        listenJob?.cancel()
        retryJob?.cancel()
        turnJob?.cancel()
        speechOutput.stop()
        speechOutput.shutdown()
        speechInput.release()
    }

    private fun post(command: Command) {
        commands.trySend(command)
    }

    // --- Command handling (single-threaded) ---

    private suspend fun handle(command: Command) {
        when (command) {
            Command.StartListening -> onStartListening()
            Command.MicPressed -> when (phase) {
                VoicePhase.Listening -> onFinishListening()
                else -> onStartListening()
            }
            Command.FinishListening -> onFinishListening()
            Command.Stop -> onStop()
            Command.PermissionDenied -> {
                endListeningSession()
                cancelTurn()
                fail(VoiceError(VoiceError.Kind.MicrophonePermission, "Microphone permission is required to talk to the assistant."))
            }
            Command.DismissError -> if (phase == VoicePhase.Error) {
                transition(VoicePhase.Idle) { it.copy(error = null) }
            }
            Command.Clear -> {
                onStop()
                _state.update { it.copy(turns = emptyList(), responseText = "", pendingUserText = null, partialTranscript = "") }
                if (phase != VoicePhase.Idle) transition(VoicePhase.Idle) { it.copy(error = null) }
            }
            is Command.SetHandsFree -> _state.update { it.copy(handsFree = command.enabled) }
            is Command.Speech -> onSpeechEvent(command.sessionId, command.event)
            is Command.SessionEnded -> if (command.sessionId == activeSessionId && phase == VoicePhase.Listening) {
                // The recognizer finished without a result.
                onRecognitionError(SpeechInputError.NoMatch)
            }
            is Command.RetryListening -> if (command.sessionId == activeSessionId && phase == VoicePhase.Listening) {
                beginListeningSession()
            }
            is Command.ResponseDelta -> if (command.turnId == activeTurnId) {
                _state.update { it.copy(responseText = command.fullText) }
            }
            is Command.SpeakingStarted -> if (command.turnId == activeTurnId && phase == VoicePhase.Processing) {
                transition(VoicePhase.Speaking)
            }
            is Command.TurnFinished -> if (command.turnId == activeTurnId) onTurnFinished(command)
        }
    }

    private val phase: VoicePhase get() = _state.value.phase

    private suspend fun onStartListening() {
        when (phase) {
            VoicePhase.Listening -> return // Already listening: ignore duplicate request.
            VoicePhase.Processing, VoicePhase.Speaking -> {
                cancelTurn()
                transition(VoicePhase.Interrupted)
            }
            else -> Unit
        }
        recognitionRetries = 0
        transition(VoicePhase.Listening) { it.copy(error = null) }
        beginListeningSession()
    }

    private fun onFinishListening() {
        if (phase == VoicePhase.Listening && activeSessionId != null) speechInput.finishListening()
    }

    private suspend fun onStop() {
        when (phase) {
            VoicePhase.Listening -> {
                endListeningSession()
                transition(VoicePhase.Idle)
            }
            VoicePhase.Processing, VoicePhase.Speaking -> {
                cancelTurn()
                transition(VoicePhase.Interrupted)
            }
            else -> Unit
        }
    }

    // --- Listening ---

    private suspend fun beginListeningSession() {
        retryJob?.cancel()
        retryJob = null
        listenJob?.cancelAndJoin()
        val sessionId = ++sessionCounter
        activeSessionId = sessionId
        sessionHeardReady = false
        _state.update { it.copy(partialTranscript = "", inputLevel = 0f) }
        listenJob = scope.launch {
            try {
                speechInput.listen().collect { event -> commands.send(Command.Speech(sessionId, event)) }
                commands.send(Command.SessionEnded(sessionId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                commands.send(Command.Speech(sessionId, SpeechInputEvent.Failed(SpeechInputError.Unknown)))
            }
        }
    }

    private fun endListeningSession() {
        activeSessionId = null
        retryJob?.cancel()
        retryJob = null
        listenJob?.cancel()
        listenJob = null
        _state.update { it.copy(inputLevel = 0f) }
    }

    private suspend fun onSpeechEvent(sessionId: Long, event: SpeechInputEvent) {
        if (sessionId != activeSessionId || phase != VoicePhase.Listening) return // stale
        when (event) {
            SpeechInputEvent.ReadyForSpeech -> sessionHeardReady = true
            SpeechInputEvent.SpeechStarted, SpeechInputEvent.SpeechEnded -> Unit
            is SpeechInputEvent.LevelChanged ->
                _state.update { it.copy(inputLevel = ((event.rmsDb + 2f) / 12f).coerceIn(0f, 1f)) }
            is SpeechInputEvent.PartialResult ->
                _state.update { it.copy(partialTranscript = event.text) }
            is SpeechInputEvent.FinalResult -> {
                val text = event.text.trim().ifEmpty { _state.value.partialTranscript.trim() }
                if (text.isEmpty()) {
                    onRecognitionError(SpeechInputError.NoMatch)
                } else {
                    // Clearing the session id first guarantees a duplicate final result
                    // (some recognizers deliver more than one) cannot start a second turn.
                    endListeningSession()
                    startTurn(text)
                }
            }
            is SpeechInputEvent.Failed -> onRecognitionError(event.error)
        }
    }

    private fun onRecognitionError(error: SpeechInputError) {
        if (activeSessionId == null) return
        // Some recognizers report NO_MATCH immediately, before ever opening the mic. That is a
        // glitch, not silence from the user, so it is retried like a transient error.
        val spuriousNoMatch = !sessionHeardReady &&
            (error == SpeechInputError.NoMatch || error == SpeechInputError.SpeechTimeout)
        when {
            error == SpeechInputError.PermissionDenied -> {
                endListeningSession()
                fail(VoiceError(VoiceError.Kind.MicrophonePermission, "Microphone permission is required to talk to the assistant."))
            }
            error == SpeechInputError.Unavailable || error == SpeechInputError.LanguageUnavailable -> {
                endListeningSession()
                fail(VoiceError(VoiceError.Kind.RecognitionUnavailable, "Speech recognition is not available on this device."))
            }
            error.transient || spuriousNoMatch -> {
                if (recognitionRetries >= config.maxRecognitionRetries) {
                    endListeningSession()
                    fail(VoiceError(VoiceError.Kind.Recognition, "Speech recognition failed ($error). Tap the microphone to try again."))
                } else {
                    recognitionRetries++
                    val wait = config.recognitionRetryDelayMs * recognitionRetries
                    listenJob?.cancel()
                    listenJob = null
                    retryJob?.cancel()
                    // A fresh id: anything still queued from the failed session is now stale.
                    val retryId = ++sessionCounter
                    activeSessionId = retryId
                    sessionHeardReady = false
                    transition(VoicePhase.Listening)
                    retryJob = scope.launch {
                        delay(wait)
                        commands.send(Command.RetryListening(retryId))
                    }
                }
            }
            else -> {
                // The user said nothing: end the listening session quietly.
                endListeningSession()
                transition(VoicePhase.Idle) { it.copy(partialTranscript = "") }
            }
        }
    }

    // --- Model turn ---

    private fun startTurn(userText: String) {
        if (activeTurnId != null) return // A turn is already in flight.
        recognitionRetries = 0
        val turnId = ++turnCounter
        activeTurnId = turnId
        val messages = config.contextWindow.buildRequest(_state.value.turns, userText)
        transition(VoicePhase.Processing) {
            it.copy(pendingUserText = userText, partialTranscript = "", responseText = "", inputLevel = 0f)
        }
        turnJob = scope.launch { runTurn(turnId, messages) }
    }

    private suspend fun runTurn(turnId: Long, messages: List<ChatMessage>) {
        val chunker = SentenceChunker()
        val text = StringBuilder()
        var speechAvailable: Boolean? = null
        var spokeAnything = false

        suspend fun speak(chunks: List<String>) {
            if (chunks.isEmpty()) return
            if (speechAvailable == null) speechAvailable = speechOutput.awaitReady()
            if (speechAvailable != true) return
            for (chunk in chunks) speechOutput.enqueue(chunk)
            if (!spokeAnything) {
                spokeAnything = true
                commands.send(Command.SpeakingStarted(turnId))
            }
        }

        try {
            model.streamReply(messages).collect { delta ->
                text.append(delta)
                commands.send(Command.ResponseDelta(turnId, text.toString()))
                speak(chunker.append(delta))
            }
            speak(chunker.flush())
            if (text.isBlank()) {
                throw ConversationModelException("The assistant returned an empty response.", ConversationModelException.Kind.Server)
            }
            if (spokeAnything) speechOutput.awaitDrained()
            val outcome = if (speechAvailable == false) {
                TurnOutcome.SpeechUnavailable(text.toString())
            } else {
                TurnOutcome.Completed(text.toString())
            }
            commands.send(Command.TurnFinished(turnId, outcome))
        } catch (e: CancellationException) {
            // If this job was cancelled, the canceller owns cleanup. A CancellationException
            // raised while still active (e.g. an internal timeout) is an ordinary failure.
            if (!currentCoroutineContext().isActive) throw e
            speechOutput.stop()
            commands.send(Command.TurnFinished(turnId, TurnOutcome.Failed(e, text.toString())))
        } catch (e: Exception) {
            speechOutput.stop()
            commands.send(Command.TurnFinished(turnId, TurnOutcome.Failed(e, text.toString())))
        }
    }

    /** Cancels the in-flight turn (if any), keeping whatever reply text was already shown. */
    private suspend fun cancelTurn() {
        val hadTurn = activeTurnId != null
        activeTurnId = null
        turnJob?.cancelAndJoin()
        turnJob = null
        speechOutput.stop()
        if (!hadTurn) return
        val current = _state.value
        val user = current.pendingUserText
        _state.update {
            it.copy(
                turns = if (user != null && current.responseText.isNotBlank()) {
                    it.turns + ChatTurn(user, current.responseText, interrupted = true)
                } else {
                    it.turns
                },
                pendingUserText = null,
                responseText = "",
            )
        }
    }

    private suspend fun onTurnFinished(command: Command.TurnFinished) {
        activeTurnId = null
        turnJob = null
        val user = _state.value.pendingUserText.orEmpty()
        when (val outcome = command.outcome) {
            is TurnOutcome.Completed -> {
                _state.update {
                    it.copy(turns = it.turns + ChatTurn(user, outcome.text), pendingUserText = null, responseText = "")
                }
                if (_state.value.handsFree) {
                    recognitionRetries = 0
                    transition(VoicePhase.Listening)
                    beginListeningSession()
                } else {
                    transition(VoicePhase.Idle)
                }
            }
            is TurnOutcome.SpeechUnavailable -> {
                _state.update {
                    it.copy(turns = it.turns + ChatTurn(user, outcome.text), pendingUserText = null, responseText = "")
                }
                fail(VoiceError(VoiceError.Kind.TextToSpeech, "Text-to-speech is unavailable. The reply is shown as text."))
            }
            is TurnOutcome.Failed -> {
                _state.update {
                    it.copy(
                        turns = if (outcome.partialText.isNotBlank()) {
                            it.turns + ChatTurn(user, outcome.partialText, interrupted = true)
                        } else {
                            it.turns
                        },
                        pendingUserText = null,
                        responseText = "",
                    )
                }
                fail(outcome.error.toVoiceError())
            }
        }
    }

    // --- State machine ---

    private fun fail(error: VoiceError) {
        if (phase == VoicePhase.Error) {
            _state.update { it.copy(error = error, inputLevel = 0f) }
        } else {
            transition(VoicePhase.Error) { it.copy(error = error, inputLevel = 0f) }
        }
    }

    private fun transition(
        to: VoicePhase,
        mutate: (ConversationState) -> ConversationState = { it },
    ) {
        val from = phase
        if (!from.canTransitionTo(to)) {
            if (config.strictTransitions) error("Illegal voice transition $from -> $to")
            return
        }
        _state.update { mutate(it).copy(phase = to) }
        config.onTransition(from, to)
    }

    private fun Throwable.toVoiceError(): VoiceError = when (this) {
        is ConversationModelException -> when (kind) {
            ConversationModelException.Kind.AuthRequired ->
                VoiceError(VoiceError.Kind.AuthRequired, message ?: "Reconnect your ChatGPT account.")
            ConversationModelException.Kind.Network ->
                VoiceError(VoiceError.Kind.Network, message ?: "Network error. Check your connection.")
            ConversationModelException.Kind.Server ->
                VoiceError(VoiceError.Kind.Model, message ?: "The assistant could not answer.")
        }
        is SpeechOutputException ->
            VoiceError(VoiceError.Kind.TextToSpeech, message ?: "Text-to-speech failed.")
        else -> VoiceError(VoiceError.Kind.Model, message ?: "The assistant could not answer.")
    }

    private sealed interface TurnOutcome {
        data class Completed(val text: String) : TurnOutcome
        data class SpeechUnavailable(val text: String) : TurnOutcome
        data class Failed(val error: Throwable, val partialText: String) : TurnOutcome
    }

    private sealed interface Command {
        data object StartListening : Command
        data object FinishListening : Command
        data object MicPressed : Command
        data object Stop : Command
        data object Clear : Command
        data object PermissionDenied : Command
        data object DismissError : Command
        data class SetHandsFree(val enabled: Boolean) : Command
        data class Speech(val sessionId: Long, val event: SpeechInputEvent) : Command
        data class SessionEnded(val sessionId: Long) : Command
        data class RetryListening(val sessionId: Long) : Command
        data class ResponseDelta(val turnId: Long, val fullText: String) : Command
        data class SpeakingStarted(val turnId: Long) : Command
        data class TurnFinished(val turnId: Long, val outcome: TurnOutcome) : Command
    }
}
