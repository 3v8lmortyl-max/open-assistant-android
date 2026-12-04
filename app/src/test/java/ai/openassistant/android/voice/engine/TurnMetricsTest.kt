package ai.openassistant.android.voice.engine

import ai.openassistant.android.voice.stt.SpeechInputEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TurnMetricsTest {
    @Test
    fun reportsTimeToFirstTextFirstSpeechAndTotal() = runTest {
        val input = FakeSpeechInput()
        val output = FakeSpeechOutput()
        val model = FakeConversationModel()
        val metrics = mutableListOf<TurnMetrics>()
        val engine = ConversationEngine(
            scope = backgroundScope,
            speechInput = input,
            speechOutput = output,
            model = model,
            config = EngineConfig(clock = { testScheduler.currentTime }, onTurnMetrics = { metrics += it }),
        )
        runCurrent()
        engine.startListening(); runCurrent()
        input.send(SpeechInputEvent.ReadyForSpeech)
        input.send(SpeechInputEvent.FinalResult("hello"))
        runCurrent()

        advanceTimeBy(300); runCurrent()
        model.stream("Hi")          // first text at 300 ms, no full sentence yet
        runCurrent()
        advanceTimeBy(200); runCurrent()
        model.stream(" there. ")    // first sentence spoken at 500 ms
        runCurrent()
        advanceTimeBy(100); runCurrent()
        model.complete()
        runCurrent()

        val m = metrics.single()
        assertTrue(m.succeeded)
        assertEquals(300L, m.firstTextMs)
        assertEquals(500L, m.firstSpeechMs)
        assertEquals(600L, m.totalMs)
    }

    @Test
    fun aFailedTurnIsReportedAsFailed() = runTest {
        val input = FakeSpeechInput()
        val model = FakeConversationModel()
        val metrics = mutableListOf<TurnMetrics>()
        val engine = ConversationEngine(
            scope = backgroundScope, speechInput = input, speechOutput = FakeSpeechOutput(), model = model,
            config = EngineConfig(clock = { testScheduler.currentTime }, onTurnMetrics = { metrics += it }),
        )
        runCurrent()
        engine.startListening(); runCurrent()
        input.send(SpeechInputEvent.ReadyForSpeech)
        input.send(SpeechInputEvent.FinalResult("hello"))
        runCurrent()
        model.fail(IllegalStateException("boom"))
        runCurrent()
        assertFalse(metrics.single().succeeded)
        assertEquals(null, metrics.single().firstTextMs)
    }
}
