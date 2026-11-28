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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationEngineTest {

    private class Harness(scope: TestScope, handsFree: Boolean = false, maxRetries: Int = 3) {
        val input = FakeSpeechInput()
        val output = FakeSpeechOutput()
        val model = FakeConversationModel()
        val transitions = mutableListOf<Pair<VoicePhase, VoicePhase>>()
        val engine = ConversationEngine(
            scope = scope.backgroundScope,
            speechInput = input,
            speechOutput = output,
            model = model,
            config = EngineConfig(
                maxRecognitionRetries = maxRetries,
                recognitionRetryDelayMs = 100,
                strictTransitions = true,
                onTransition = { from, to -> transitions += from to to },
            ),
        )

        init {
            engine.setHandsFree(handsFree)
        }

        val state get() = engine.state.value
        val phase get() = state.phase

        /** Opens the mic, "says" [text], and returns once the request is in flight. */
        fun TestScope.say(text: String) {
            if (phase != VoicePhase.Listening) {
                engine.startListening()
                runCurrent()
            }
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.PartialResult(text.take(3)))
            input.send(SpeechInputEvent.FinalResult(text))
            runCurrent()
        }
    }

    private fun TestScope.harness(handsFree: Boolean = false, maxRetries: Int = 3) =
        Harness(this, handsFree, maxRetries).also { runCurrent() }

    // --- State transitions ---

    @Test
    fun fullTurnWalksIdleListeningProcessingSpeakingIdle() = runTest {
        val h = harness()
        with(h) {
            assertEquals(VoicePhase.Idle, phase)
            engine.startListening(); runCurrent()
            assertEquals(VoicePhase.Listening, phase)

            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.PartialResult("what is"))
            runCurrent()
            assertEquals("what is", state.partialTranscript)

            input.send(SpeechInputEvent.FinalResult("what is the time"))
            runCurrent()
            assertEquals(VoicePhase.Processing, phase)
            assertEquals("what is the time", state.pendingUserText)
            assertEquals(1, model.calls.size)

            output.autoDrain = false
            model.stream("It is noon. ")
            runCurrent()
            assertEquals(VoicePhase.Speaking, phase)
            assertEquals(listOf("It is noon."), output.spoken)

            model.reply("Anything else?")
            runCurrent()
            assertEquals(VoicePhase.Speaking, phase) // still playing
            output.finishSpeaking(); runCurrent()

            assertEquals(VoicePhase.Idle, phase)
            assertEquals(listOf(ChatTurn("what is the time", "It is noon. Anything else?")), state.turns)
            assertEquals(listOf("It is noon.", "Anything else?"), output.spoken)
            assertEquals(
                listOf(
                    VoicePhase.Idle to VoicePhase.Listening,
                    VoicePhase.Listening to VoicePhase.Processing,
                    VoicePhase.Processing to VoicePhase.Speaking,
                    VoicePhase.Speaking to VoicePhase.Idle,
                ),
                transitions,
            )
        }
    }

    @Test
    fun handsFreeSessionReopensMicAfterReplyAndEndsOnSilence() = runTest {
        val h = harness(handsFree = true)
        with(h) {
            say("hello")
            model.reply("Hi there.")
            runCurrent()
            assertEquals(VoicePhase.Listening, phase)
            assertEquals(2, input.sessions.size)

            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.Failed(SpeechInputError.SpeechTimeout))
            runCurrent()
            assertEquals(VoicePhase.Idle, phase)
            assertNull(state.error)
        }
    }

    @Test
    fun stateMachineRejectsIllegalTransitions() {
        assertTrue(VoicePhase.Idle.canTransitionTo(VoicePhase.Listening))
        assertFalse(VoicePhase.Idle.canTransitionTo(VoicePhase.Speaking))
        assertFalse(VoicePhase.Idle.canTransitionTo(VoicePhase.Processing))
        // Listening -> Speaking is legal only as the resume after a false voice barge-in.
        assertTrue(VoicePhase.Listening.canTransitionTo(VoicePhase.Speaking))
        assertFalse(VoicePhase.Idle.canTransitionTo(VoicePhase.Interrupted))
        assertFalse(VoicePhase.Interrupted.canTransitionTo(VoicePhase.Speaking))
        assertFalse(VoicePhase.Error.canTransitionTo(VoicePhase.Processing))
        assertTrue(VoicePhase.Speaking.canTransitionTo(VoicePhase.Interrupted))
        assertTrue(VoicePhase.Listening.canTransitionTo(VoicePhase.Listening))
        // Every phase can eventually get back to Idle.
        VoicePhase.entries.filter { it != VoicePhase.Idle }.forEach { phase ->
            assertTrue("$phase must be able to reach Idle", phase.canTransitionTo(VoicePhase.Idle))
        }
    }

    // --- Cancellation ---

    @Test
    fun stopWhileProcessingCancelsRequestAndDropsEmptyTurn() = runTest {
        val h = harness()
        with(h) {
            say("tell me a story")
            assertEquals(VoicePhase.Processing, phase)
            engine.stop(); runCurrent()

            assertTrue("model request must be cancelled", model.last.cancelled)
            assertEquals(VoicePhase.Interrupted, phase)
            assertTrue(state.turns.isEmpty())
            assertNull(state.pendingUserText)
            assertTrue(output.stopCount > 0)

            // Late deltas from the cancelled request are ignored.
            model.reply("Once upon a time.")
            runCurrent()
            assertEquals(VoicePhase.Interrupted, phase)
            assertEquals("", state.responseText)
            assertTrue(output.spoken.isEmpty())
        }
    }

    @Test
    fun stopWhileListeningCancelsRecognitionSession() = runTest {
        val h = harness()
        with(h) {
            engine.startListening(); runCurrent()
            val session = input.current
            engine.stop(); runCurrent()
            assertTrue(session.cancelled)
            assertEquals(VoicePhase.Idle, phase)
            // A late final result from the cancelled session starts nothing.
            input.send(SpeechInputEvent.FinalResult("too late"), session)
            runCurrent()
            assertTrue(model.calls.isEmpty())
        }
    }

    // --- Speech interruption ---

    @Test
    fun stopWhileSpeakingSilencesImmediatelyAndKeepsPartialReply() = runTest {
        val h = harness()
        with(h) {
            output.autoDrain = false
            say("explain gravity")
            model.stream("Gravity pulls masses together. ", "It also bends")
            runCurrent()
            assertEquals(VoicePhase.Speaking, phase)
            assertTrue(output.speakingNow)
            val stopsBefore = output.stopCount

            engine.stop(); runCurrent()

            assertEquals(VoicePhase.Interrupted, phase)
            assertTrue(output.stopCount > stopsBefore)
            assertFalse(output.speakingNow)
            assertTrue(model.last.cancelled)
            assertEquals(
                listOf(ChatTurn("explain gravity", "Gravity pulls masses together. It also bends", interrupted = true)),
                state.turns,
            )
            // The incomplete fragment "It also bends" was never spoken.
            assertEquals(listOf("Gravity pulls masses together."), output.spoken)
        }
    }

    @Test
    fun micPressWhileSpeakingBargesInAndStartsListening() = runTest {
        val h = harness()
        with(h) {
            output.autoDrain = false
            say("first question")
            model.stream("A long answer. ")
            runCurrent()
            assertEquals(VoicePhase.Speaking, phase)

            engine.onMicPressed(); runCurrent()

            assertEquals(VoicePhase.Listening, phase)
            assertTrue(model.last.cancelled)
            assertFalse(output.speakingNow)
            assertEquals(2, input.sessions.size)
            assertTrue(transitions.containsAll(listOf(VoicePhase.Speaking to VoicePhase.Interrupted, VoicePhase.Interrupted to VoicePhase.Listening)))

            say("second question")
            assertEquals(2, model.calls.size)
        }
    }

    // --- Duplicate input prevention ---

    @Test
    fun duplicateFinalResultsStartOnlyOneRequest() = runTest {
        val h = harness()
        with(h) {
            input.completeOnFinal = false
            engine.startListening(); runCurrent()
            // Two finals delivered back to back, before the engine reacts to either.
            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.FinalResult("turn on the lights"))
            input.send(SpeechInputEvent.FinalResult("turn on the lights"))
            runCurrent()
            assertEquals(1, model.calls.size)
            assertEquals(VoicePhase.Processing, phase)
        }
    }

    @Test
    fun repeatedStartListeningDoesNotOpenSecondSession() = runTest {
        val h = harness()
        with(h) {
            engine.startListening()
            engine.startListening()
            engine.startListening()
            runCurrent()
            assertEquals(1, input.sessions.size)
            assertEquals(VoicePhase.Listening, phase)

            // Pressing the mic while listening finishes the utterance instead of restarting.
            engine.onMicPressed(); runCurrent()
            assertEquals(1, input.finishCalls)
            assertEquals(1, input.sessions.size)
        }
    }

    @Test
    fun staleSessionEventsAfterRestartAreIgnored() = runTest {
        val h = harness()
        with(h) {
            engine.startListening(); runCurrent()
            val old = input.current
            engine.stop(); runCurrent()
            engine.startListening(); runCurrent()
            val fresh = input.current

            input.send(SpeechInputEvent.PartialResult("stale"), old)
            input.send(SpeechInputEvent.FinalResult("stale"), old)
            runCurrent()
            assertTrue(model.calls.isEmpty())
            assertEquals("", state.partialTranscript)

            input.send(SpeechInputEvent.ReadyForSpeech, fresh)
            input.send(SpeechInputEvent.FinalResult("fresh"), fresh)
            runCurrent()
            assertEquals(1, model.calls.size)
            assertEquals("fresh", model.last.messages.last().text)
        }
    }

    // --- Conversation context ---

    @Test
    fun followUpRequestCarriesPriorTurns() = runTest {
        val h = harness()
        with(h) {
            say("My name is Sam.")
            model.reply("Nice to meet you, Sam.")
            runCurrent()
            say("What is my name?")
            assertEquals(
                listOf(
                    ChatMessage(User, "My name is Sam."),
                    ChatMessage(Assistant, "Nice to meet you, Sam."),
                    ChatMessage(User, "What is my name?"),
                ),
                model.last.messages,
            )
        }
    }

    @Test
    fun interruptedReplyIsPartOfNextRequestContext() = runTest {
        val h = harness()
        with(h) {
            output.autoDrain = false
            say("Count to ten.")
            model.stream("One, two, three. ")
            runCurrent()
            engine.stop(); runCurrent()
            output.autoDrain = true

            say("Keep going.")
            assertEquals(
                listOf(
                    ChatMessage(User, "Count to ten."),
                    ChatMessage(Assistant, "One, two, three. "),
                    ChatMessage(User, "Keep going."),
                ),
                model.last.messages,
            )
        }
    }

    @Test
    fun contextWindowDropsOldestTurns() {
        val window = ConversationContextWindow(maxTurns = 2, maxChars = 1_000)
        val turns = (1..5).map { ChatTurn("q$it", "a$it") }
        val request = window.buildRequest(turns, "q6")
        assertEquals(listOf("q4", "a4", "q5", "a5", "q6"), request.map { it.text })

        val tight = ConversationContextWindow(maxTurns = 10, maxChars = 7) // "q6" + one 4-char turn fits
        assertEquals(listOf("q5", "a5", "q6"), tight.buildRequest(turns, "q6").map { it.text })
    }

    @Test
    fun clearConversationResetsHistory() = runTest {
        val h = harness()
        with(h) {
            say("hi")
            model.reply("Hello.")
            runCurrent()
            engine.clearConversation(); runCurrent()
            assertTrue(state.turns.isEmpty())
            say("again")
            assertEquals(listOf(ChatMessage(User, "again")), model.last.messages)
        }
    }

    // --- Error recovery ---

    @Test
    fun modelFailureShowsErrorAndNextTurnRecoversWithHistoryIntact() = runTest {
        val h = harness()
        with(h) {
            say("first")
            model.reply("First answer.")
            runCurrent()

            say("second")
            model.fail(ConversationModelException("Network error.", ConversationModelException.Kind.Network))
            runCurrent()
            assertEquals(VoicePhase.Error, phase)
            assertEquals(VoiceError.Kind.Network, state.error?.kind)
            assertEquals(1, state.turns.size) // failed turn with no text is not committed

            say("third")
            assertEquals(VoicePhase.Processing, phase)
            assertNull(state.error)
            assertEquals(listOf("first", "First answer.", "third"), model.last.messages.map { it.text })
            model.reply("Third answer.")
            runCurrent()
            assertEquals(VoicePhase.Idle, phase)
            assertEquals(2, state.turns.size)
        }
    }

    @Test
    fun authFailureMapsToReconnectError() = runTest {
        val h = harness()
        with(h) {
            say("hello")
            model.fail(ConversationModelException("expired", ConversationModelException.Kind.AuthRequired))
            runCurrent()
            assertEquals(VoiceError.Kind.AuthRequired, state.error?.kind)
        }
    }

    @Test
    fun unexpectedExceptionMidStreamKeepsPartialTextAndStopsSpeech() = runTest {
        val h = harness()
        with(h) {
            say("hello")
            model.stream("Partial sentence. ")
            runCurrent()
            model.fail(IOException("socket closed"))
            runCurrent()
            assertEquals(VoicePhase.Error, phase)
            assertEquals(listOf(ChatTurn("hello", "Partial sentence. ", interrupted = true)), state.turns)
            assertTrue(output.stopCount > 0)
        }
    }

    @Test
    fun transientRecognizerErrorsRetryWithBackoffThenFail() = runTest {
        val h = harness(maxRetries = 2)
        with(h) {
            engine.startListening(); runCurrent()
            input.send(SpeechInputEvent.Failed(SpeechInputError.Busy))
            runCurrent()
            assertEquals(VoicePhase.Listening, phase)
            assertEquals(1, input.sessions.size)

            advanceTimeBy(101); runCurrent()
            assertEquals(2, input.sessions.size)
            input.send(SpeechInputEvent.Failed(SpeechInputError.Network))
            runCurrent()
            advanceTimeBy(201); runCurrent()
            assertEquals(3, input.sessions.size)

            input.send(SpeechInputEvent.Failed(SpeechInputError.Network))
            runCurrent()
            assertEquals(VoicePhase.Error, phase)
            assertEquals(VoiceError.Kind.Recognition, state.error?.kind)

            // Recovery: the user taps the mic again and it works.
            engine.startListening(); runCurrent()
            assertEquals(VoicePhase.Listening, phase)
            say("works now")
            assertEquals(1, model.calls.size)
        }
    }

    @Test
    fun retryAfterTransientErrorDoesNotDoubleCountDuplicateFailures() = runTest {
        val h = harness(maxRetries = 1)
        with(h) {
            input.completeOnFinal = false
            engine.startListening(); runCurrent()
            // Two failures from the same session: the second must not exhaust retries.
            input.send(SpeechInputEvent.Failed(SpeechInputError.Client))
            input.send(SpeechInputEvent.Failed(SpeechInputError.Client))
            runCurrent()
            input.completeOnFinal = true
            assertEquals(VoicePhase.Listening, phase)
            advanceTimeBy(101); runCurrent()
            assertEquals(2, input.sessions.size)
            say("ok")
            assertEquals(VoicePhase.Processing, phase)
        }
    }

    @Test
    fun noMatchBeforeMicOpensIsRetriedButAfterIsSilence() = runTest {
        val h = harness()
        with(h) {
            engine.startListening(); runCurrent()
            input.send(SpeechInputEvent.Failed(SpeechInputError.NoMatch)) // spurious, never ready
            runCurrent()
            assertEquals(VoicePhase.Listening, phase)
            advanceTimeBy(101); runCurrent()
            assertEquals(2, input.sessions.size)

            input.send(SpeechInputEvent.ReadyForSpeech)
            input.send(SpeechInputEvent.Failed(SpeechInputError.NoMatch))
            runCurrent()
            assertEquals(VoicePhase.Idle, phase)
            assertNull(state.error)
        }
    }

    @Test
    fun permissionDeniedIsAnErrorAndCanBeRetried() = runTest {
        val h = harness()
        with(h) {
            engine.onMicrophonePermissionDenied(); runCurrent()
            assertEquals(VoicePhase.Error, phase)
            assertEquals(VoiceError.Kind.MicrophonePermission, state.error?.kind)
            engine.onMicrophonePermissionDenied(); runCurrent() // repeated denial stays in Error
            assertEquals(VoicePhase.Error, phase)
            engine.startListening(); runCurrent()
            assertEquals(VoicePhase.Listening, phase)
            assertNull(state.error)
        }
    }

    @Test
    fun recognizerPermissionErrorEndsSession() = runTest {
        val h = harness()
        with(h) {
            engine.startListening(); runCurrent()
            input.send(SpeechInputEvent.Failed(SpeechInputError.PermissionDenied))
            runCurrent()
            assertEquals(VoiceError.Kind.MicrophonePermission, state.error?.kind)
            advanceTimeBy(10_000); runCurrent()
            assertEquals(1, input.sessions.size) // no retry
        }
    }

    @Test
    fun ttsUnavailableStillShowsAndRemembersReply() = runTest {
        val h = harness()
        with(h) {
            output.available = false
            say("hello")
            model.reply("Hello there.")
            runCurrent()
            assertEquals(VoicePhase.Error, phase)
            assertEquals(VoiceError.Kind.TextToSpeech, state.error?.kind)
            assertEquals(listOf(ChatTurn("hello", "Hello there.")), state.turns)
        }
    }

    @Test
    fun ttsPlaybackFailureIsReported() = runTest {
        val h = harness()
        with(h) {
            output.failDrainWith = "engine died"
            say("hello")
            model.reply("Hello there.")
            runCurrent()
            assertEquals(VoicePhase.Error, phase)
            assertEquals(VoiceError.Kind.TextToSpeech, state.error?.kind)
        }
    }

    @Test
    fun emptyModelReplyIsAnError() = runTest {
        val h = harness()
        with(h) {
            say("hello")
            model.reply()
            runCurrent()
            assertEquals(VoicePhase.Error, phase)
            assertEquals(VoiceError.Kind.Model, state.error?.kind)
        }
    }

    @Test
    fun dismissErrorReturnsToIdle() = runTest {
        val h = harness()
        with(h) {
            engine.onMicrophonePermissionDenied(); runCurrent()
            engine.dismissError(); runCurrent()
            assertEquals(VoicePhase.Idle, phase)
            assertNull(state.error)
        }
    }

    @Test
    fun releaseShutsDownPlatformResources() = runTest {
        val h = harness()
        with(h) {
            say("hello")
            engine.release()
            runCurrent()
            assertTrue(output.shutDown)
            assertTrue(input.released)
            assertTrue(model.last.cancelled)
        }
    }
}
