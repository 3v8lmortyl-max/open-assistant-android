package ai.openassistant.android.voice.engine

import ai.openassistant.android.voice.bargein.BargeInMonitor
import ai.openassistant.android.voice.bargein.BargeInSignal
import ai.openassistant.android.voice.bargein.InterruptionText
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Voice barge-in (interrupting the assistant by speaking). */
data class BargeInConfig(
    val enabled: Boolean = true,
    /** Also listen while waiting for the first sentence (nothing is audible yet). */
    val monitorWhileProcessing: Boolean = true,
    /** If the recognizer has not confirmed real speech by then, the reply resumes. */
    val confirmTimeoutMs: Long = 2_500,
    /** False triggers tolerated per reply before voice interruption is switched off for it. */
    val maxFalseTriggersPerTurn: Int = 2,
    /** Detection threshold multiplier applied after each false trigger. */
    val strictnessStep: Float = 1.5f,
    /** Minimum letters in a partial transcript to count as real speech. */
    val minGenuineChars: Int = 3,
)

data class EngineConfig(
    /** Restarts allowed for transient recognizer errors before giving up with an error. */
    val maxRecognitionRetries: Int = 3,
    /** Base back-off between recognizer restarts; grows linearly per attempt. */
    val recognitionRetryDelayMs: Long = 300,
    /** Throw on an illegal phase transition (tests) instead of ignoring it (production). */
    val strictTransitions: Boolean = false,
    val contextWindow: ConversationContextWindow = ConversationContextWindow(),
    val bargeIn: BargeInConfig = BargeInConfig(),
    /** Monotonic clock in ms for interruption metrics. */
    val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Observer for every accepted phase change (logging, tests). */
    val onTransition: (from: VoicePhase, to: VoicePhase) -> Unit = { _, _ -> },
    /** Latency of each finished (not cancelled) turn, measured from the user's final transcript. */
    val onTurnMetrics: (TurnMetrics) -> Unit = {},
)

/**
 * Milliseconds from the user's final transcript to the first reply text, to the first sentence
 * handed to text-to-speech (synthesis time is not included) and to the end of the reply.
 */
data class TurnMetrics(val firstTextMs: Long?, val firstSpeechMs: Long?, val totalMs: Long, val succeeded: Boolean)

/**
 * Coordinates speech input → transcription → model streaming → text-to-speech, including
 * interruption by voice.
 *
 * Concurrency model: every input — user commands, recognizer events, barge-in signals, model
 * deltas and turn results — is posted to a single command channel and handled one at a time by
 * one coroutine. Handlers are therefore atomic with respect to each other. Background work (a
 * listening session, a barge-in monitor, a model turn) runs in child jobs that report back
 * through the same channel tagged with a session/turn id; anything tagged with an id that is no
 * longer current is dropped. That is what prevents duplicate requests and stale callbacks from
 * acting on newer state.
 *
 * Microphone ownership: at most one of {listening session, barge-in monitor} runs at a time. A
 * listening session starts only after the monitor job was cancelled *and joined*, and a monitor
 * starts only after the previous listening job finished, so the platform recognizer and the
 * monitor's AudioRecord never overlap.
 *
 * Voice barge-in ("soft interrupt"): when the monitor hears the user during Processing/Speaking,
 * speech is silenced immediately ([SpeechGate.hold]) and the recognizer starts, but the model
 * request keeps streaming. As soon as a partial transcript is real speech (not an echo of the
 * reply), the request is cancelled and the utterance becomes the next turn. If nothing real is
 * heard, the reply resumes where it stopped and the monitor becomes stricter.
 *
 * The public API is non-blocking and safe to call from any thread.
 */
class ConversationEngine(
    private val scope: CoroutineScope,
    private val speechInput: SpeechInput,
    private val speechOutput: SpeechOutput,
    private val model: ConversationModel,
    private val config: EngineConfig = EngineConfig(),
    private val bargeInMonitor: BargeInMonitor? = null,
) {
    private val _state = MutableStateFlow(ConversationState())
    val state: StateFlow<ConversationState> = _state.asStateFlow()

    private val commands = Channel<Command>(Channel.UNLIMITED)

    // --- Mutable engine state. Only touched from the command loop. ---
    private var listenJob: Job? = null
    private var retryJob: Job? = null
    private var turnJob: Job? = null
    private var monitorJob: Job? = null
    private var confirmTimeoutJob: Job? = null
    private var sessionCounter = 0L
    private var activeSessionId: Long? = null
    private var sessionHeardReady = false
    private var recognitionRetries = 0
    private var turnCounter = 0L
    private var activeTurnId: Long? = null
    private var gate: SpeechGate? = null
    private var pendingBargeIn: PendingBargeIn? = null
    private var falseTriggers = 0
    private var strictness = 1f
    private val loop: Job

    private class PendingBargeIn(
        val turnId: Long,
        val resumeTo: VoicePhase,
        var sessionId: Long? = null,
        var confirmed: Boolean = false,
    )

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

    /** Enables or disables interrupting the assistant by speaking. */
    fun setVoiceInterrupt(enabled: Boolean) = post(Command.SetVoiceInterrupt(enabled))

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
        monitorJob?.cancel()
        confirmTimeoutJob?.cancel()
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
                clearPendingBargeIn()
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
            is Command.SetVoiceInterrupt -> onSetVoiceInterrupt(command.enabled)
            is Command.Speech -> onSpeechEvent(command.sessionId, command.event)
            is Command.SessionEnded -> if (command.sessionId == activeSessionId && phase == VoicePhase.Listening) {
                // The recognizer finished without a result.
                val pending = pendingBargeIn
                if (pending != null) onBargeInRecognitionEnded(pending, SpeechInputError.NoMatch)
                else onRecognitionError(SpeechInputError.NoMatch)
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
            is Command.BargeIn -> onBargeInSignal(command.turnId, command.signal)
            is Command.BargeInTimeout -> {
                val pending = pendingBargeIn
                if (pending != null && !pending.confirmed && pending.sessionId == command.sessionId) rejectBargeIn(pending)
            }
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
                if (pendingBargeIn != null) {
                    clearPendingBargeIn()
                    cancelTurn()
                }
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

    private fun onSetVoiceInterrupt(enabled: Boolean) {
        _state.update { it.copy(voiceInterruptEnabled = enabled) }
        val turnId = activeTurnId
        if (!enabled) {
            monitorJob?.cancel()
        } else if (turnId != null && pendingBargeIn == null && (phase == VoicePhase.Processing || phase == VoicePhase.Speaking)) {
            startMonitor(turnId)
        }
    }

    // --- Listening ---

    private suspend fun beginListeningSession() {
        retryJob?.cancel()
        retryJob = null
        // Microphone hand-off: the monitor's AudioRecord must be fully released first.
        monitorJob?.cancelAndJoin()
        monitorJob = null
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

    /** Stops the recognizer. The job reference is kept so the next mic owner can join it. */
    private fun endListeningSession() {
        activeSessionId = null
        retryJob?.cancel()
        retryJob = null
        listenJob?.cancel()
        _state.update { it.copy(inputLevel = 0f) }
    }

    private suspend fun onSpeechEvent(sessionId: Long, event: SpeechInputEvent) {
        if (sessionId != activeSessionId || phase != VoicePhase.Listening) return // stale
        if (event is SpeechInputEvent.ReadyForSpeech) sessionHeardReady = true
        if (event is SpeechInputEvent.LevelChanged) {
            _state.update { it.copy(inputLevel = ((event.rmsDb + 2f) / 12f).coerceIn(0f, 1f)) }
            return
        }
        pendingBargeIn?.let { return onBargeInSpeechEvent(it, event) }
        when (event) {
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
            else -> Unit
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

    // --- Voice barge-in ---

    private fun bargeInAllowed(): Boolean {
        val s = _state.value
        return config.bargeIn.enabled && bargeInMonitor != null && s.voiceInterruptEnabled &&
            falseTriggers < config.bargeIn.maxFalseTriggersPerTurn
    }

    private fun startMonitor(turnId: Long) {
        if (!bargeInAllowed()) return
        val monitor = bargeInMonitor ?: return
        val previousListen = listenJob
        val previousMonitor = monitorJob
        val level = strictness
        monitorJob = scope.launch {
            // Never open the mic while the recognizer (or an older monitor) may still hold it.
            previousMonitor?.cancelAndJoin()
            previousListen?.join()
            monitor.monitor(speechOutput.isSpeaking, level).collect { signal ->
                commands.send(Command.BargeIn(turnId, signal))
            }
        }
    }

    private suspend fun onBargeInSignal(turnId: Long, signal: BargeInSignal) {
        if (turnId != activeTurnId || pendingBargeIn != null) return // stale
        when (signal) {
            is BargeInSignal.Unavailable -> _state.update { it.copy(voiceInterruptAvailable = false) }
            is BargeInSignal.UserSpeech -> {
                val current = phase
                if (current != VoicePhase.Processing && current != VoicePhase.Speaking) return
                if (current == VoicePhase.Processing && !config.bargeIn.monitorWhileProcessing) return
                val g = gate ?: return
                val detectedAt = config.clock()
                g.hold() // Silence first; everything else can wait.
                val stoppedAt = config.clock()
                monitorJob?.cancel()
                val pending = PendingBargeIn(turnId, resumeTo = current)
                pendingBargeIn = pending
                _state.update { it.copy(lastInterruption = InterruptionMetrics(detectedAt, stoppedAt)) }
                transition(VoicePhase.Interrupted)
                recognitionRetries = 0
                transition(VoicePhase.Listening) { it.copy(error = null) }
                beginListeningSession()
                val sessionId = activeSessionId
                pending.sessionId = sessionId
                confirmTimeoutJob?.cancel()
                confirmTimeoutJob = scope.launch {
                    delay(config.bargeIn.confirmTimeoutMs)
                    if (sessionId != null) commands.send(Command.BargeInTimeout(sessionId))
                }
            }
        }
    }

    private suspend fun onBargeInSpeechEvent(pending: PendingBargeIn, event: SpeechInputEvent) {
        when (event) {
            is SpeechInputEvent.PartialResult -> {
                _state.update { it.copy(partialTranscript = event.text) }
                if (!pending.confirmed && isGenuine(event.text)) confirmBargeIn(pending)
            }
            is SpeechInputEvent.FinalResult -> {
                val text = event.text.trim().ifEmpty { _state.value.partialTranscript.trim() }
                if (!pending.confirmed && !isGenuine(text)) {
                    rejectBargeIn(pending)
                    return
                }
                if (!pending.confirmed) confirmBargeIn(pending)
                clearPendingBargeIn()
                endListeningSession()
                if (InterruptionText.isOnlyStopPhrase(text)) {
                    // "Stop" alone: the reply is cancelled and nothing new is asked.
                    transition(VoicePhase.Idle) { it.copy(partialTranscript = "") }
                } else {
                    startTurn(text)
                    _state.update { s ->
                        s.copy(lastInterruption = s.lastInterruption?.copy(newTurnStartedAtMs = config.clock()))
                    }
                }
            }
            is SpeechInputEvent.Failed -> onBargeInRecognitionEnded(pending, event.error)
            else -> Unit
        }
    }

    private fun onBargeInRecognitionEnded(pending: PendingBargeIn, error: SpeechInputError) {
        if (!pending.confirmed) {
            rejectBargeIn(pending)
        } else {
            clearPendingBargeIn()
            onRecognitionError(error)
        }
    }

    private fun isGenuine(text: String): Boolean =
        InterruptionText.isGenuine(text, _state.value.responseText, config.bargeIn.minGenuineChars)

    /** Real user speech: cancel the reply now; the utterance continues into the next turn. */
    private suspend fun confirmBargeIn(pending: PendingBargeIn) {
        pending.confirmed = true
        confirmTimeoutJob?.cancel()
        cancelTurn()
        val confirmedAt = config.clock()
        _state.update { s -> s.copy(lastInterruption = s.lastInterruption?.copy(confirmedAtMs = confirmedAt)) }
    }

    /** False trigger: resume the reply where it stopped and listen more strictly. */
    private fun rejectBargeIn(pending: PendingBargeIn) {
        clearPendingBargeIn()
        endListeningSession()
        falseTriggers++
        strictness *= config.bargeIn.strictnessStep
        _state.update { s ->
            s.copy(
                partialTranscript = "",
                lastInterruption = s.lastInterruption?.copy(falseTrigger = true),
                voiceInterruptAvailable = falseTriggers < config.bargeIn.maxFalseTriggersPerTurn,
            )
        }
        if (activeTurnId != pending.turnId) {
            transition(VoicePhase.Idle)
            return
        }
        val resumedSpeech = gate?.resume() ?: false
        val to = if (pending.resumeTo == VoicePhase.Speaking || resumedSpeech) VoicePhase.Speaking else VoicePhase.Processing
        transition(to)
        startMonitor(pending.turnId)
    }

    private fun clearPendingBargeIn() {
        pendingBargeIn = null
        confirmTimeoutJob?.cancel()
        confirmTimeoutJob = null
    }

    // --- Model turn ---

    private fun startTurn(userText: String) {
        if (activeTurnId != null) return // A turn is already in flight.
        recognitionRetries = 0
        falseTriggers = 0
        strictness = 1f
        val turnId = ++turnCounter
        activeTurnId = turnId
        val messages = config.contextWindow.buildRequest(_state.value.turns, userText)
        transition(VoicePhase.Processing) {
            it.copy(
                pendingUserText = userText,
                partialTranscript = "",
                responseText = "",
                inputLevel = 0f,
                voiceInterruptAvailable = true,
            )
        }
        val turnGate = SpeechGate(speechOutput)
        gate = turnGate
        turnJob = scope.launch { runTurn(turnId, messages, turnGate) }
        startMonitor(turnId)
    }

    private suspend fun runTurn(turnId: Long, messages: List<ChatMessage>, turnGate: SpeechGate) {
        val chunker = SentenceChunker()
        val text = StringBuilder()
        var speechAvailable: Boolean? = null
        val startedAt = config.clock()
        var firstTextAt: Long? = null
        var firstSpeechAt: Long? = null
        fun metrics(ok: Boolean) = TurnMetrics(
            firstTextAt?.minus(startedAt), firstSpeechAt?.minus(startedAt), config.clock() - startedAt, ok,
        )

        suspend fun speak(chunks: List<String>) {
            if (chunks.isEmpty()) return
            if (speechAvailable == null) speechAvailable = speechOutput.awaitReady()
            if (speechAvailable != true) return
            for (chunk in chunks) {
                if (turnGate.speak(chunk)) {
                    if (firstSpeechAt == null) firstSpeechAt = config.clock()
                    commands.send(Command.SpeakingStarted(turnId))
                }
            }
        }

        try {
            model.streamReply(messages).collect { delta ->
                if (firstTextAt == null) firstTextAt = config.clock()
                text.append(delta)
                commands.send(Command.ResponseDelta(turnId, text.toString()))
                speak(chunker.append(delta))
            }
            speak(chunker.flush())
            if (text.isBlank()) {
                throw ConversationModelException("The assistant returned an empty response.", ConversationModelException.Kind.Server)
            }
            // Waits through any barge-in hold: a held turn cannot complete.
            turnGate.awaitFinished()
            val outcome = if (speechAvailable == false) {
                TurnOutcome.SpeechUnavailable(text.toString())
            } else {
                TurnOutcome.Completed(text.toString())
            }
            config.onTurnMetrics(metrics(ok = true))
            commands.send(Command.TurnFinished(turnId, outcome))
        } catch (e: CancellationException) {
            // If this job was cancelled, the canceller owns cleanup. A CancellationException
            // raised while still active (e.g. an internal timeout) is an ordinary failure.
            if (!currentCoroutineContext().isActive) throw e
            speechOutput.stop()
            commands.send(Command.TurnFinished(turnId, TurnOutcome.Failed(e, text.toString())))
        } catch (e: Exception) {
            speechOutput.stop()
            config.onTurnMetrics(metrics(ok = false))
            commands.send(Command.TurnFinished(turnId, TurnOutcome.Failed(e, text.toString())))
        }
    }

    /** Cancels the in-flight turn (if any), keeping whatever reply text was already shown. */
    private suspend fun cancelTurn() {
        val hadTurn = activeTurnId != null
        activeTurnId = null
        monitorJob?.cancel()
        turnJob?.cancelAndJoin()
        turnJob = null
        gate = null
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
        gate = null
        monitorJob?.cancel()
        val user = _state.value.pendingUserText.orEmpty()

        val pending = pendingBargeIn
        if (pending != null && pending.turnId == command.turnId) {
            // The reply failed while the user was talking over it: keep what was shown, drop the
            // error and let the user's utterance become the next turn.
            val partial = when (val outcome = command.outcome) {
                is TurnOutcome.Failed -> outcome.partialText
                is TurnOutcome.Completed -> outcome.text
                is TurnOutcome.SpeechUnavailable -> outcome.text
            }.ifBlank { _state.value.responseText }
            pending.confirmed = true
            confirmTimeoutJob?.cancel()
            _state.update {
                it.copy(
                    turns = if (partial.isNotBlank()) it.turns + ChatTurn(user, partial, interrupted = true) else it.turns,
                    pendingUserText = null,
                    responseText = "",
                )
            }
            return
        }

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
        data class SetVoiceInterrupt(val enabled: Boolean) : Command
        data class Speech(val sessionId: Long, val event: SpeechInputEvent) : Command
        data class SessionEnded(val sessionId: Long) : Command
        data class RetryListening(val sessionId: Long) : Command
        data class ResponseDelta(val turnId: Long, val fullText: String) : Command
        data class SpeakingStarted(val turnId: Long) : Command
        data class TurnFinished(val turnId: Long, val outcome: TurnOutcome) : Command
        data class BargeIn(val turnId: Long, val signal: BargeInSignal) : Command
        data class BargeInTimeout(val sessionId: Long) : Command
    }
}
