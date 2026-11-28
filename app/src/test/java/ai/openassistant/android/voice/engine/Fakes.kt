package ai.openassistant.android.voice.engine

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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

class FakeSpeechInput : SpeechInput {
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
        try {
            for (event in session.events) {
                emit(event)
                if (completeOnFinal && (event is SpeechInputEvent.Failed || event is SpeechInputEvent.FinalResult)) break
            }
            session.completed = true
        } catch (e: CancellationException) {
            session.cancelled = true
            throw e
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
    var shutDown = false
    var failDrainWith: String? = null
    private val pending = MutableStateFlow(0)

    override suspend fun awaitReady(): Boolean = available

    override fun enqueue(text: String) {
        spoken += text
        if (!autoDrain) pending.value += 1
    }

    override suspend fun awaitDrained() {
        pending.first { it == 0 }
        failDrainWith?.let { throw SpeechOutputException(it) }
    }

    fun finishSpeaking() {
        pending.value = 0
    }

    val isSpeaking: Boolean get() = pending.value > 0

    override fun stop() {
        stopCount++
        pending.value = 0
    }

    override fun shutdown() {
        shutDown = true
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
