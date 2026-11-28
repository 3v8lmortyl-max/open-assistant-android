package ai.openassistant.android.voice.engine

import ai.openassistant.android.voice.model.ChatMessage
import ai.openassistant.android.voice.model.ChatMessage.Role.Assistant
import ai.openassistant.android.voice.model.ChatMessage.Role.User
import ai.openassistant.android.voice.model.ConversationModelException
import ai.openassistant.android.voice.stt.SpeechInputError
import ai.openassistant.android.voice.stt.SpeechInputEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Voice barge-in: interrupting the assistant by speaking, without touching the screen. */
@OptIn(ExperimentalCoroutinesApi::class)
class BargeInTest {

    private class Harness(scope: TestScope, handsFree: Boolean) {
        val mic = MicLedger()
        val input = FakeSpeechInput(mic)
        val output = FakeSpeechOutput(autoDrain = false)
        val model = FakeConversationModel()
        val monitor = FakeBargeInMonitor(mic)
        val transitions = mutableListOf<Pair<VoicePhase, VoicePhase>>()
        val engine = ConversationEngine(
            scope = scope.backgroundScope,
            speechInput = input,
            speechOutput = output,
            model = model,
            config = EngineConfig(
                strictTransitions = true,
                recognitionRetryDelayMs = 100,
                clock = { scope.testScheduler.currentTime },
                onTransition = { from, to -> transitions += from to to },
            ),
            bargeInMonitor = monitor,
        )

        init {
            engine.setHandsFree(handsFree)
        }

        val state get() = engine.state.value
        val phase get() = state.phase

        fun TestScope.ask(text: String) {
            if (phase != VoicePhase.Listening) {
                engine.startListening()
                runCurrent()
            }
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.FinalResult(text))
            runCurrent()
        }

        /** Asks [question] and leaves the assistant mid-way through speaking [spoken]. */
        fun TestScope.speaking(question: String, vararg spoken: String) {
            ask(question)
            model.stream(*spoken)
            runCurrent()
            check(phase == VoicePhase.Speaking) { "expected Speaking, was $phase" }
        }
    }

    private fun TestScope.harness(handsFree: Boolean = false) = Harness(this, handsFree).also { runCurrent() }

    @Test
    fun speakingOverTheAssistantStopsItCancelsTheRequestAndAsksTheNewQuestion() = runTest {
        val h = harness()
        with(h) {
            speaking("Explain neural networks.", "Neural networks are layers of units. ", "Each unit computes")
            assertNotNull("monitor must run while speaking", monitor.active)
            assertTrue(monitor.active!!.audible.value)
            val firstCall = model.last

            advanceTimeBy(1_000)
            monitor.userSpeaks()
            runCurrent()

            // Speech is silenced immediately; the request is still alive until speech is confirmed.
            assertFalse(output.speakingNow)
            assertEquals(1, output.interruptCount)
            assertEquals(VoicePhase.Listening, phase)
            assertFalse(firstCall.cancelled)
            assertNull("monitor released before recognizer", monitor.active)
            assertEquals(2, input.sessions.size)
            assertTrue(
                transitions.containsAll(
                    listOf(VoicePhase.Speaking to VoicePhase.Interrupted, VoicePhase.Interrupted to VoicePhase.Listening),
                ),
            )

            advanceTimeBy(400)
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.PartialResult("stop what is"))
            runCurrent()
            assertTrue("model request cancelled on real speech", firstCall.cancelled)
            assertEquals(
                listOf(ChatTurn("Explain neural networks.", "Neural networks are layers of units. Each unit computes", interrupted = true)),
                state.turns,
            )

            // Stale deltas of the cancelled request are never shown or spoken.
            val spokenBefore = output.spoken.toList()
            model.stream("a weighted sum. ", call = firstCall)
            runCurrent()
            assertEquals(spokenBefore, output.spoken)

            input.send(SpeechInputEvent.FinalResult("Stop. What is 5 plus 5?"))
            runCurrent()
            assertEquals(VoicePhase.Processing, phase)
            assertEquals(2, model.calls.size)
            assertEquals(
                listOf(
                    ChatMessage(User, "Explain neural networks."),
                    ChatMessage(Assistant, "Neural networks are layers of units. Each unit computes"),
                    ChatMessage(User, "Stop. What is 5 plus 5?"),
                ),
                model.last.messages,
            )

            model.reply("Ten.")
            runCurrent()
            assertEquals(VoicePhase.Speaking, phase)
            output.finishSpeaking(); runCurrent()
            assertEquals(VoicePhase.Idle, phase)
            assertEquals("Ten.", state.turns.last().assistant)

            val metrics = state.lastInterruption!!
            assertEquals(0, metrics.stopLatencyMs)
            assertEquals(400L, metrics.cancelLatencyMs)
            assertFalse(metrics.falseTrigger)
            assertNotNull(metrics.newTurnStartedAtMs)
            assertEquals(1, mic.maxConcurrent)
        }
    }

    @Test
    fun stopAloneCancelsTheReplyWithoutANewRequest() = runTest {
        val h = harness()
        with(h) {
            speaking("Tell me a long story.", "Once upon a time. ")
            monitor.userSpeaks(); runCurrent()
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.PartialResult("stop"))
            runCurrent()
            assertTrue(model.last.cancelled)
            input.send(SpeechInputEvent.FinalResult("Stop!"))
            runCurrent()
            assertEquals(VoicePhase.Idle, phase)
            assertEquals(1, model.calls.size)
            assertTrue(state.turns.single().interrupted)
        }
    }

    @Test
    fun falseTriggerResumesTheReplyWhereItStopped() = runTest {
        val h = harness()
        with(h) {
            speaking("Explain gravity.", "Gravity pulls masses together. ", "It keeps planets in orbit. ")
            assertEquals(listOf("Gravity pulls masses together.", "It keeps planets in orbit."), output.queued)
            output.finishOne() // the first sentence finished playing
            runCurrent()

            monitor.userSpeaks(); runCurrent()
            assertFalse(output.speakingNow)
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.Failed(SpeechInputError.NoMatch))
            runCurrent()

            assertEquals(VoicePhase.Speaking, phase)
            assertFalse(model.last.cancelled)
            // Only the unfinished sentence is replayed.
            assertEquals(listOf("It keeps planets in orbit."), output.queued)
            assertTrue(state.lastInterruption!!.falseTrigger)
            val resumedMonitor = assertNotNull(monitor.active).let { monitor.active!! }
            assertEquals(1.5f, resumedMonitor.strictness)

            // Text that arrived while held is not lost either.
            model.reply("The end.")
            runCurrent()
            assertEquals(listOf("It keeps planets in orbit.", "The end."), output.queued)
            output.finishSpeaking(); runCurrent()
            assertEquals(VoicePhase.Idle, phase)
            assertEquals("Gravity pulls masses together. It keeps planets in orbit. The end.", state.turns.single().assistant)
            assertFalse(state.turns.single().interrupted)
            assertEquals(1, mic.maxConcurrent)
        }
    }

    @Test
    fun echoOfTheAssistantsOwnWordsIsRejected() = runTest {
        val h = harness()
        with(h) {
            speaking("What is the capital of France?", "The capital of France is Paris. ")
            monitor.userSpeaks(); runCurrent()
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.PartialResult("capital of france"))
            runCurrent()
            assertFalse("echo must not cancel the request", model.last.cancelled)
            input.send(SpeechInputEvent.FinalResult("the capital of France is"))
            runCurrent()
            assertEquals(VoicePhase.Speaking, phase)
            assertEquals(listOf("The capital of France is Paris."), output.queued)
            assertEquals(1, model.calls.size)
        }
    }

    @Test
    fun unconfirmedBargeInTimesOutAndResumes() = runTest {
        val h = harness()
        with(h) {
            speaking("Explain rain.", "Water evaporates. ")
            monitor.userSpeaks(); runCurrent()
            input.send(SpeechInputEvent.ReadyForSpeech)
            advanceTimeBy(2_499); runCurrent()
            assertEquals(VoicePhase.Listening, phase)
            advanceTimeBy(2); runCurrent()
            assertEquals(VoicePhase.Speaking, phase)
            assertTrue(input.sessions.last().cancelled)
            assertFalse(model.last.cancelled)
        }
    }

    @Test
    fun repeatedFalseTriggersDisableVoiceInterruptForThatReplyOnly() = runTest {
        val h = harness()
        with(h) {
            speaking("Explain tides.", "The moon pulls the ocean. ")
            repeat(2) {
                monitor.userSpeaks(); runCurrent()
                input.send(SpeechInputEvent.ReadyForSpeech)
                input.send(SpeechInputEvent.Failed(SpeechInputError.NoMatch))
                runCurrent()
                assertEquals(VoicePhase.Speaking, phase)
            }
            assertNull("no third monitor session", monitor.active)
            assertFalse(state.voiceInterruptAvailable)
            assertEquals(3, input.sessions.size) // initial question + two checks

            model.reply("Twice a day.")
            runCurrent()
            output.finishSpeaking(); runCurrent()
            assertEquals(VoicePhase.Idle, phase)

            // The next reply gets a fresh, non-escalated monitor.
            ask("And waves?")
            assertTrue(state.voiceInterruptAvailable)
            assertEquals(1f, monitor.active!!.strictness)
        }
    }

    @Test
    fun bargeInWhileThinkingCancelsBeforeAnythingIsSpoken() = runTest {
        val h = harness()
        with(h) {
            ask("Plan my week.")
            assertEquals(VoicePhase.Processing, phase)
            assertNotNull(monitor.active)
            assertFalse(monitor.active!!.audible.value)

            monitor.userSpeaks(); runCurrent()
            assertEquals(VoicePhase.Listening, phase)
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.PartialResult("actually just today"))
            runCurrent()
            assertTrue(model.last.cancelled)
            assertTrue(state.turns.isEmpty()) // nothing was said yet, so nothing is kept
            input.send(SpeechInputEvent.FinalResult("actually just today"))
            runCurrent()
            assertEquals(2, model.calls.size)
            assertEquals(listOf(ChatMessage(User, "actually just today")), model.last.messages)
        }
    }

    @Test
    fun falseTriggerWhileThinkingReturnsToProcessing() = runTest {
        val h = harness()
        with(h) {
            ask("Plan my week.")
            monitor.userSpeaks(); runCurrent()
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.Failed(SpeechInputError.SpeechTimeout))
            runCurrent()
            assertEquals(VoicePhase.Processing, phase)
            model.stream("Monday: gym. ")
            runCurrent()
            assertEquals(VoicePhase.Speaking, phase)
            assertEquals(listOf("Monday: gym."), output.spoken)
        }
    }

    @Test
    fun handsFreeContinuesAfterAVoiceInterruptedTurn() = runTest {
        val h = harness(handsFree = true)
        with(h) {
            speaking("Explain stars.", "Stars are hot plasma. ")
            monitor.userSpeaks(); runCurrent()
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.FinalResult("How hot is the sun?"))
            runCurrent()
            model.reply("About 5,500 degrees at the surface.")
            runCurrent()
            output.finishSpeaking(); runCurrent()
            assertEquals(VoicePhase.Listening, phase)
            assertNull(monitor.active)
            assertEquals(1, mic.open) // just the recognizer
            assertEquals(1, mic.maxConcurrent)
        }
    }

    @Test
    fun tapToInterruptStillWorksWithVoiceInterruptEnabled() = runTest {
        val h = harness()
        with(h) {
            speaking("Explain music.", "Music is organised sound. ")
            engine.onMicPressed(); runCurrent()
            assertTrue("tap cancels at once", model.last.cancelled)
            assertEquals(VoicePhase.Listening, phase)
            assertNull(monitor.active)
            assertEquals(1, mic.maxConcurrent)
        }
    }

    @Test
    fun tapStopDuringPendingBargeInCancelsEverything() = runTest {
        val h = harness()
        with(h) {
            speaking("Explain art.", "Art is expression. ")
            monitor.userSpeaks(); runCurrent()
            engine.stop(); runCurrent()
            assertEquals(VoicePhase.Idle, phase)
            assertTrue(model.last.cancelled)
            assertTrue(input.sessions.last().cancelled)
            assertNull(monitor.active)
            // A late timeout from the abandoned barge-in does nothing.
            advanceTimeBy(5_000); runCurrent()
            assertEquals(VoicePhase.Idle, phase)
        }
    }

    @Test
    fun duplicateDetectionsOpenOneRecognizerSession() = runTest {
        val h = harness()
        with(h) {
            speaking("Explain wind.", "Air moves. ")
            val session = monitor.active!!
            session.signals.trySend(ai.openassistant.android.voice.bargein.BargeInSignal.UserSpeech(0.3f))
            session.signals.trySend(ai.openassistant.android.voice.bargein.BargeInSignal.UserSpeech(0.3f))
            runCurrent()
            assertEquals(2, input.sessions.size)
            assertEquals(1, output.interruptCount)
            assertEquals(1, mic.maxConcurrent)
        }
    }

    @Test
    fun disablingVoiceInterruptStopsTheMonitor() = runTest {
        val h = harness()
        with(h) {
            engine.setVoiceInterrupt(false); runCurrent()
            speaking("Explain snow.", "Snow is ice crystals. ")
            assertTrue(monitor.sessions.isEmpty())
            engine.setVoiceInterrupt(true); runCurrent()
            assertNotNull("re-enabling mid-reply starts the monitor", monitor.active)
        }
    }

    @Test
    fun unavailableMicrophoneFallsBackToTapInterrupt() = runTest {
        val h = harness()
        with(h) {
            monitor.unavailable = true
            speaking("Explain clouds.", "Clouds are droplets. ")
            assertFalse(state.voiceInterruptAvailable)
            output.finishSpeaking()
            model.complete(); runCurrent()
            assertEquals(VoicePhase.Idle, phase)
        }
    }

    @Test
    fun modelFailureDuringBargeInIsNotShownAsAnError() = runTest {
        val h = harness()
        with(h) {
            speaking("Explain fire.", "Fire is combustion. ")
            monitor.userSpeaks(); runCurrent()
            model.fail(ConversationModelException("network", ConversationModelException.Kind.Network))
            runCurrent()
            assertEquals(VoicePhase.Listening, phase)
            assertNull(state.error)
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.FinalResult("never mind, what time is it"))
            runCurrent()
            assertEquals(2, model.calls.size)
            assertEquals(VoicePhase.Processing, phase)
        }
    }

    @Test
    fun recognizerAndMonitorNeverHoldTheMicTogetherAcrossManyTurns() = runTest {
        val h = harness(handsFree = true)
        with(h) {
            repeat(5) { i ->
                speaking("Question $i", "Answer $i part one. ")
                if (i % 2 == 0) {
                    monitor.userSpeaks(); runCurrent()
                    input.send(SpeechInputEvent.ReadyForSpeech)
                    input.send(SpeechInputEvent.Failed(SpeechInputError.NoMatch))
                    runCurrent()
                }
                model.reply("Done $i.")
                runCurrent()
                output.finishSpeaking(); runCurrent()
                assertEquals(VoicePhase.Listening, phase)
            }
            assertEquals(1, mic.maxConcurrent)
            assertEquals(1, mic.open)
        }
    }
}
