package ai.openassistant.android.voice.engine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechGateTest {
    @Test
    fun holdKeepsUnfinishedAndQueuedSentencesAndResumeReplaysThemInOrder() = runTest {
        val out = FakeSpeechOutput(autoDrain = false)
        val gate = SpeechGate(out)
        assertTrue(gate.speak("One."))
        assertFalse(gate.speak("Two."))
        out.finishOne()
        assertTrue(gate.hold())
        assertFalse(out.speakingNow)
        gate.speak("Three.")
        assertEquals(emptyList<String>(), out.queued)
        assertTrue(gate.resume())
        assertEquals(listOf("Two.", "Three."), out.queued)
    }

    @Test
    fun turnCannotFinishWhileHeld() = runTest {
        val out = FakeSpeechOutput(autoDrain = false)
        val gate = SpeechGate(out)
        gate.speak("One.")
        var finished = false
        val waiter = launch { gate.awaitFinished(); finished = true }
        runCurrent()
        gate.hold() // queue is now empty, but the turn is not finished
        runCurrent()
        assertFalse(finished)
        gate.resume()
        runCurrent()
        assertFalse(finished)
        out.finishSpeaking()
        runCurrent()
        assertTrue(finished)
        waiter.cancel()
    }

    @Test
    fun holdAndResumeAreIdempotent() = runTest {
        val gate = SpeechGate(FakeSpeechOutput(autoDrain = false))
        assertTrue(gate.hold())
        assertFalse(gate.hold())
        assertFalse(gate.resume()) // nothing to replay
        assertFalse(gate.resume())
    }
}
