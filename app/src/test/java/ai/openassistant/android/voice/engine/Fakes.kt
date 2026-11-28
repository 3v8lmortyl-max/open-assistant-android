package ai.openassistant.android.voice.engine

import ai.openassistant.android.voice.bargein.BargeInMonitor
import ai.openassistant.android.voice.bargein.BargeInSignal
import ai.openassistant.android.voice.model.ChatMessage
import ai.openassistant.android.voice.model.ConversationModel
import ai.openassistant.android.voice.stt.SpeechInput
import ai.openassistant.android.voice.stt.SpeechInputEvent
import ai.openassistant.android.voice.tts.SpeechOutput
import ai.openassistant.android.voice.tts.SpeechOutputException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

/** Records microphone ownership across fakes so tests can assert there is never more than one. */
class MicLedger {
    var open = 0
        private set
    var maxConcurrent = 0
        private set
    var totalOpened = 0
        private set

    fun acquire() {
        open++
        totalOpened++
        maxConcurrent = maxOf(maxConcurrent, open)
    }

    fun release() {
        open--
    }
}

class FakeSpeechInput(private val mic: MicLedger = MicLedger()) : SpeechInput {
    class Session {
        val events = Channel<SpeechInputEvent>(Channel.UNLIMITED)
        var cancelled = false
        var completed = false
    }

    val sessions = mutableListOf<Session>()
    val current: Session get() = sessions.last()
    var finishCalls = 0
    var released = false
    /** Real recognizers end the session after a final result or error; false simulates a buggy one. */
    var completeOnFinal = true

    override fun listen(): Flow<SpeechInputEvent> = flow {
        val session = Session()
        sessions += session
        mic.acquire()
        try {
            for (event in session.events) {
                emit(event)
                if (completeOnFinal && (event is SpeechInputEvent.Failed || event is SpeechInputEvent.FinalResult)) break
            }
            session.completed = true
        } catch (e: CancellationException) {
            session.cancelled = true
            throw e
        } finally {
            mic.release()
        }
    }

    fun send(event: SpeechInputEvent, session: Session = current) {
        session.events.trySend(event)
    }

    override fun finishListening() {
        finishCalls++
    }

    override fun release() {
        released = true
    }
}

class FakeSpeechOutput(
    var available: Boolean = true,
    /** When false, queued speech "plays" until [finishSpeaking] is called. */
    var autoDrain: Boolean = true,
) : SpeechOutput {
    val spoken = mutableListOf<String>()
    var stopCount = 0
    var interruptCount = 0
    var shutDown = false
    var failDrainWith: String? = null
    private val pendingTexts = mutableListOf<String>()
    private val pending = MutableStateFlow(0)
    private val speaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = speaking.asStateFlow()

    override suspend fun awaitReady(): Boolean = available

    override fun enqueue(text: String) {
        spoken += text
        if (!autoDrain) {
            pendingTexts += text
            publish()
        }
    }

    override suspend fun awaitDrained() {
        pending.first { it == 0 }
        failDrainWith?.let { throw SpeechOutputException(it) }
    }

    /** Plays everything queued to the end. */
    fun finishSpeaking() {
        pendingTexts.clear()
        publish()
    }

    /** Plays only the oldest queued utterance to the end. */
    fun finishOne() {
        if (pendingTexts.isNotEmpty()) pendingTexts.removeAt(0)
        publish()
    }

    val speakingNow: Boolean get() = pending.value > 0
    val queued: List<String> get() = pendingTexts.toList()

    override fun stop() {
        stopCount++
        pendingTexts.clear()
        publish()
    }

    override fun interrupt(): List<String> {
        interruptCount++
        return pendingTexts.toList().also {
            pendingTexts.clear()
            publish()
        }
    }

    private fun publish() {
        pending.value = pendingTexts.size
        speaking.value = pendingTexts.isNotEmpty()
    }

    override fun shutdown() {
        shutDown = true
    }
}

class FakeBargeInMonitor(private val mic: MicLedger) : BargeInMonitor {
    class Session(val strictness: Float, val audible: StateFlow<Boolean>) {
        val signals = Channel<BargeInSignal>(Channel.UNLIMITED)
        var cancelled = false
    }

    val sessions = mutableListOf<Session>()
    val active: Session? get() = sessions.lastOrNull()?.takeIf { !it.cancelled }
    var unavailable = false

    override fun monitor(assistantAudible: StateFlow<Boolean>, strictness: Float): Flow<BargeInSignal> = flow {
        if (unavailable) {
            emit(BargeInSignal.Unavailable("test"))
            return@flow
        }
        val session = Session(strictness, assistantAudible)
        sessions += session
        mic.acquire()
        try {
            for (signal in session.signals) emit(signal)
        } finally {
            session.cancelled = true
            mic.release()
        }
    }

    /** Simulates the user starting to talk. */
    fun userSpeaks() {
        checkNotNull(active) { "barge-in monitor is not running" }.signals.trySend(BargeInSignal.UserSpeech(0.2f))
    }
}

class FakeConversationModel : ConversationModel {
    class Call(val messages: List<ChatMessage>) {
        val deltas = Channel<String>(Channel.UNLIMITED)
        var cancelled = false
    }

    val calls = mutableListOf<Call>()
    val last: Call get() = calls.last()

    override fun streamReply(messages: List<ChatMessage>): Flow<String> = flow {
        val call = Call(messages)
        calls += call
        try {
            for (delta in call.deltas) emit(delta)
        } catch (e: CancellationException) {
            call.cancelled = true
            throw e
        }
    }

    fun stream(vararg deltas: String, call: Call = last) {
        deltas.forEach { call.deltas.trySend(it) }
    }

    fun complete(call: Call = last) {
        call.deltas.close()
    }

    fun reply(vararg deltas: String) {
        stream(*deltas)
        complete()
    }

    fun fail(error: Throwable, call: Call = last) {
        call.deltas.close(error)
    }
}
