package ai.openassistant.android.voice.model

import ai.openassistant.android.ChatGptHttpException
import ai.openassistant.android.ResponseInputMessage
import ai.openassistant.android.ResponsesStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGptConversationModelTest {
    private class Backend(
        val slugs: List<String> = listOf("gpt-big", "gpt-big-mini"),
        val reject: (instructions: String?, effort: String?) -> String? = { _, _ -> null },
    ) : PlanBackend {
        val sent = mutableListOf<Triple<String, String?, String?>>()
        override suspend fun listModelSlugs() = slugs
        override fun stream(model: String, input: List<ResponseInputMessage>, instructions: String?, reasoningEffort: String?, onServedModel: (String) -> Unit): Flow<String> = flow {
            sent += Triple(model, instructions, reasoningEffort)
            reject(instructions, reasoningEffort)?.let { throw ChatGptHttpException(400, it) }
            emit("ok")
        }
    }

    private val hi = listOf(ChatMessage(ChatMessage.Role.User, "hi"))

    @Test
    fun lowReasoningEffortIsSentAndKeptWhenAccepted() = runTest {
        val backend = Backend()
        val model = ChatGptConversationModel(backend, instructions = "Be brief.", reasoningEffort = "low")
        assertEquals(listOf("ok"), model.streamReply(hi).toList())
        assertEquals(Triple("gpt-big", "Be brief.", "low"), backend.sent.single())
    }

    @Test
    fun aRejectedReasoningSettingIsDroppedOnceAndRemembered() = runTest {
        val backend = Backend(reject = { _, effort -> if (effort != null) "Unsupported parameter: 'reasoning.effort'" else null })
        val model = ChatGptConversationModel(backend, instructions = "Be brief.", reasoningEffort = "low")
        assertEquals(listOf("ok"), model.streamReply(hi).toList())
        assertEquals(listOf("low", null), backend.sent.map { it.third })
        assertEquals("Be brief.", backend.sent.last().second) // instructions kept
        model.streamReply(hi).toList()
        assertEquals(3, backend.sent.size) // no second attempt with reasoning
        assertNull(backend.sent.last().third)
    }

    @Test
    fun bothSettingsCanBeDroppedButOtherErrorsAreNotRetried() = runTest {
        val backend = Backend(reject = { i, e ->
            when {
                e != null -> "reasoning is not supported"
                i != null -> "instructions are not allowed"
                else -> null
            }
        })
        val model = ChatGptConversationModel(backend, instructions = "Be brief.", reasoningEffort = "low")
        assertEquals(listOf("ok"), model.streamReply(hi).toList())
        assertEquals(3, backend.sent.size)

        val failing = Backend(reject = { _, _ -> "context too long" })
        val strict = ChatGptConversationModel(failing, instructions = "Be brief.", reasoningEffort = "low")
        val error = runCatching { strict.streamReply(hi).toList() }.exceptionOrNull()
        assertTrue(error is ConversationModelException)
        assertEquals(1, failing.sent.size)
    }

    @Test
    fun aFastModelIsPreferredOnlyWhenAskedForAndListed() = runTest {
        val backend = Backend()
        ChatGptConversationModel(backend, instructions = null, preferFastModel = true).streamReply(hi).toList()
        assertEquals("gpt-big-mini", backend.sent.single().first)

        assertEquals("gpt-5", ChatGptConversationModel.pickModel(listOf("gpt-5", "gpt-5-codex"), preferFast = true))
        assertEquals("gpt-5", ChatGptConversationModel.pickModel(listOf("gpt-5", "gpt-5-mini"), preferFast = false))
        assertEquals("o4-mini", ChatGptConversationModel.pickModel(listOf("gpt-5", "o4-mini"), preferFast = true))
        assertEquals(null, ChatGptConversationModel.pickModel(emptyList(), preferFast = true))
        // "minimal" or "gemini" are not mini models.
        assertEquals("a", ChatGptConversationModel.pickModel(listOf("a", "x-minimal", "gemini"), preferFast = true))
    }

    @Test
    fun payloadCarriesReasoningEffortOnlyWhenSet() {
        val input = listOf(ResponseInputMessage("user", "hi"))
        assertEquals("low", JSONObject(ResponsesStream.buildPayload("m", input, null, "low")).getJSONObject("reasoning").getString("effort"))
        assertFalse(JSONObject(ResponsesStream.buildPayload("m", input, null)).has("reasoning"))
    }
}
