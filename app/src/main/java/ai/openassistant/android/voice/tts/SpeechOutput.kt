package ai.openassistant.android.voice.tts

/**
 * Replaceable text-to-speech boundary.
 *
 * Utterances are queued with [enqueue] so the engine can hand over the next sentence while
 * the current one is still playing (no gap waiting for a round trip). [stop] must silence
 * playback immediately and discard everything queued.
 */
interface SpeechOutput {
    /** Suspends until the engine is initialised. Returns false if TTS is unavailable. */
    suspend fun awaitReady(): Boolean

    /** Queue [text] after anything already queued. Throws [SpeechOutputException] if rejected. */
    fun enqueue(text: String)

    /**
     * Suspends until every queued utterance has finished playing (or [stop] was called).
     * Throws [SpeechOutputException] if an utterance failed.
     */
    suspend fun awaitDrained()

    /** Stop speaking now and drop the queue. Safe to call at any time, from any thread. */
    fun stop()

    fun shutdown()
}

class SpeechOutputException(message: String) : Exception(message)
