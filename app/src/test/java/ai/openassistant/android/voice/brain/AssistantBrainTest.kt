package ai.openassistant.android.voice.brain

import ai.openassistant.android.agent.quick.QuickCommand
import ai.openassistant.android.agent.quick.QuickExecutor
import ai.openassistant.android.agent.quick.QuickOutcome
import ai.openassistant.android.voice.model.ChatMessage
import ai.openassistant.android.voice.model.ConversationModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantBrainTest {
    private class Chat(private val reply: List<String>) : ConversationModel {
        var calls = 0
        var deltasSent = 0
        var cancelled = false
        override fun streamReply(messages: List<ChatMessage>): Flow<String> = flow {
            calls++
            try {
                for (d in reply) { deltasSent++; emit(d) }
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
    }

    private class Agent(private val claimed: Set<String> = emptySet()) : PhoneAgent {
        val started = mutableListOf<String>()
        override fun claims(text: String) = text in claimed
        override fun start(text: String): String { started += text; return "On it." }
    }

    private class Quick(private val outcome: QuickOutcome = QuickOutcome.Done("Done.")) : QuickExecutor {
        val ran = mutableListOf<QuickCommand>()
        override suspend fun run(command: QuickCommand): QuickOutcome { ran += command; return outcome }
    }

    private fun user(text: String) = listOf(ChatMessage(ChatMessage.Role.Assistant, "Hi."), ChatMessage(ChatMessage.Role.User, text))

    private suspend fun AssistantBrain.say(text: String) = streamReply(user(text)).toList().joinToString("")

    @Test
    fun quickCommandsRunWithoutAModelCall() = runTest {
        val chat = Chat(listOf("never"))
        val quick = Quick(QuickOutcome.Done("Timer set for 5 minutes."))
        val routes = mutableListOf<Route>()
        val brain = AssistantBrain(chat, quick) { routes += it }
        assertEquals("Timer set for 5 minutes.", brain.say("set a timer for 5 minutes"))
        assertEquals(listOf<QuickCommand>(QuickCommand.SetTimer(300)), quick.ran)
        assertEquals(0, chat.calls)
        assertEquals(listOf(Route.Quick), routes)
    }

    @Test
    fun anAppThatIsNotInstalledFallsThroughToTheAgent() = runTest {
        val chat = Chat(listOf("never"))
        val agent = Agent()
        val brain = AssistantBrain(chat, Quick(QuickOutcome.NotHandled)).also { it.agent = agent }
        assertEquals("On it.", brain.say("open banking"))
        assertEquals(listOf("open banking"), agent.started)
        assertEquals(0, chat.calls)
    }

    @Test
    fun phoneTasksAndClaimedSentencesGoToTheAgent() = runTest {
        val chat = Chat(listOf("never"))
        val agent = Agent(claimed = setOf("open my bank app"))
        val quick = Quick()
        val brain = AssistantBrain(chat, quick).also { it.agent = agent }
        brain.say("open my bank app") // a taught routine wins over "open <app>"
        brain.say("Send a WhatsApp message to Mum saying I'm late")
        brain.say("turn on bluetooth")
        assertEquals(listOf("open my bank app", "Send a WhatsApp message to Mum saying I'm late", "turn on bluetooth"), agent.started)
        assertTrue(quick.ran.isEmpty())
        assertEquals(0, chat.calls)
    }

    @Test
    fun questionsAreAnsweredByTheModel() = runTest {
        val chat = Chat(listOf("Paris ", "is the capital."))
        val agent = Agent()
        val brain = AssistantBrain(chat, Quick()).also { it.agent = agent }
        assertEquals("Paris is the capital.", brain.say("What is the capital of France?"))
        assertEquals(1, chat.calls)
        assertTrue(agent.started.isEmpty())
    }

    @Test
    fun theModelHandsAPhoneTaskBackWithTheMarkerAndTheRequestStops() = runTest {
        val chat = Chat(listOf("[[", "DO]]", " order a pizza", " more", " text"))
        val agent = Agent()
        val routes = mutableListOf<Route>()
        val brain = AssistantBrain(chat, Quick()) { routes += it }.also { it.agent = agent }
        assertEquals("On it.", brain.say("get me a pizza from Domino's"))
        assertEquals(listOf("get me a pizza from Domino's"), agent.started)
        assertEquals(listOf(Route.ChatToAgent), routes)
        assertEquals(2, chat.deltasSent) // stopped as soon as the marker was complete
        assertTrue(chat.cancelled)
    }

    @Test
    fun aReplyThatOnlyStartsLikeTheMarkerIsPassedThroughWhole() = runTest {
        val chat = Chat(listOf("[", "[note]", " Sure."))
        val agent = Agent()
        val brain = AssistantBrain(chat, Quick()).also { it.agent = agent }
        assertEquals("[[note] Sure.", brain.say("write a note format"))
        assertTrue(agent.started.isEmpty())
        assertFalse(chat.cancelled)
    }

    @Test
    fun withoutAnAgentPhoneTasksAreLeftToTheModel() = runTest {
        val chat = Chat(listOf("[[DO]]"))
        val brain = AssistantBrain(chat, Quick())
        val reply = brain.say("turn on bluetooth")
        assertEquals(1, chat.calls)
        assertTrue(reply.startsWith("I can't do things on the phone"))
    }

    @Test
    fun routerSeparatesTasksFromQuestions() {
        listOf(
            "text mum I'm running late", "call dad", "turn off wifi", "play my liked songs on spotify",
            "take a screenshot", "search for flights on chrome", "check my messages", "open whatsapp and reply to Sam",
            "Jarvis, could you enable dark mode",
        ).forEach { assertTrue(it, IntentRouter.isPhoneTask(it)) }
        listOf(
            "how do I turn off wifi", "what's the weather", "tell me a joke", "send me a poem", "start a story",
            "is it going to rain", "who won the game last night", "play twenty questions with me",
        ).forEach { assertFalse(it, IntentRouter.isPhoneTask(it)) }
    }
}
