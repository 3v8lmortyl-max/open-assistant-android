package ai.openassistant.android.voice.engine

import ai.openassistant.android.voice.tts.SpeechOutput
import ai.openassistant.android.voice.tts.SpeechOutputException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * Per-turn valve between the response stream and text-to-speech.
 *
 * On a suspected barge-in the engine calls [hold]: speech stops at once, the unfinished
 * sentences are kept, and new sentences queue up silently while the model keeps streaming.
 * If the barge-in turns out to be real the turn is cancelled and the gate is dropped; if it was
 * a false trigger [resume] replays the unfinished sentences and lets new ones through.
 *
 * [awaitFinished] only returns once everything was spoken while the gate was open, so a turn
 * can never "complete" during a hold (which would otherwise start hands-free listening over
 * resumed speech).
 */
internal class SpeechGate(private val output: SpeechOutput) {
    private val lock = Any()
    private var held = false // guarded by lock
    private val heldChunks = ArrayList<String>() // guarded by lock
    private var failure: SpeechOutputException? = null // guarded by lock
    private val heldState = MutableStateFlow(false)
    private val epoch = MutableStateFlow(0L)

    /** True once any sentence actually reached text-to-speech. */
    @Volatile var spokeAnything = false
        private set

    val isHeld: Boolean get() = heldState.value

    /** Queues [chunk] (or keeps it while held). Returns true when this is the first sentence spoken. */
    fun speak(chunk: String): Boolean = synchronized(lock) {
        if (held) {
            heldChunks += chunk
            return false
        }
        output.enqueue(chunk)
        val first = !spokeAnything
        spokeAnything = true
        first
    }

    /** Silences speech immediately and keeps what was not finished. Returns false if already held. */
    fun hold(): Boolean = synchronized(lock) {
        if (held) return false
        held = true
        heldChunks.addAll(0, output.interrupt())
        heldState.value = true
        epoch.value += 1
        true
    }

    /** Replays the kept sentences. Returns true when anything was handed back to speech. */
    fun resume(): Boolean = synchronized(lock) {
        if (!held) return false
        held = false
        val chunks = heldChunks.toList()
        heldChunks.clear()
        try {
            chunks.forEach(output::enqueue)
            if (chunks.isNotEmpty()) spokeAnything = true
        } catch (e: SpeechOutputException) {
            output.stop()
            failure = e
        }
        heldState.value = false
        epoch.value += 1
        chunks.isNotEmpty()
    }

    suspend fun awaitFinished() {
        while (true) {
            heldState.first { !it }
            val before = epoch.value
            output.awaitDrained()
            synchronized(lock) { failure }?.let { throw it }
            if (epoch.value == before && !heldState.value) return
        }
    }
}
