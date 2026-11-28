package ai.openassistant.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the request shape shared with the verified POC inference call
 * (role/content input messages, store:false, stream:true) and the SSE parsing.
 */
class ResponsesStreamTest {

    @Test
    fun payloadMatchesVerifiedPlanUsageShapeAndCarriesHistory() {
        val json = JSONObject(
            ResponsesStream.buildPayload(
                model = "gpt-test",
                input = listOf(
                    ResponseInputMessage("user", "My name is Sam."),
                    ResponseInputMessage("assistant", "Hi Sam."),
                    ResponseInputMessage("user", "What is my name?"),
                ),
                instructions = "Be brief.",
            )
        )
        assertEquals("gpt-test", json.getString("model"))
        assertFalse(json.getBoolean("store"))
        assertTrue(json.getBoolean("stream"))
        assertEquals("Be brief.", json.getString("instructions"))
        val input = json.getJSONArray("input")
        assertEquals(3, input.length())
        assertEquals("assistant", input.getJSONObject(1).getString("role"))
        assertEquals("Hi Sam.", input.getJSONObject(1).getString("content"))
        assertEquals("What is my name?", input.getJSONObject(2).getString("content"))
    }

    @Test
    fun instructionsAreOmittedWhenBlank() {
        val json = JSONObject(ResponsesStream.buildPayload("m", listOf(ResponseInputMessage("user", "hi")), null))
        assertFalse(json.has("instructions"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownRoles() {
        ResponsesStream.buildPayload("m", listOf(ResponseInputMessage("system", "x")), null)
    }

    @Test
    fun parsesDeltasCompletionAndErrors() {
        assertEquals(
            ResponsesStreamEvent.TextDelta("Hel"),
            ResponsesStream.parseLine("""data: {"type":"response.output_text.delta","delta":"Hel"}"""),
        )
        assertEquals(ResponsesStreamEvent.Completed(null), ResponsesStream.parseLine("""data: {"type":"response.completed","response":{}}"""))
        assertEquals(ResponsesStreamEvent.Completed(null), ResponsesStream.parseLine("""data: {"type":"response.incomplete"}"""))
        assertEquals(
            ResponsesStreamEvent.Completed("gpt-6-luna-2026-10"),
            ResponsesStream.parseLine("""data: {"type":"response.completed","response":{"model":"gpt-6-luna-2026-10"}}"""),
        )
        assertEquals(
            ResponsesStreamEvent.Started("gpt-6-luna-2026-10"),
            ResponsesStream.parseLine("""data: {"type":"response.created","response":{"model":"gpt-6-luna-2026-10"}}"""),
        )
        assertEquals(
            ResponsesStreamEvent.Failed("quota"),
            ResponsesStream.parseLine("""data: {"type":"error","error":{"message":"quota"}}"""),
        )
        assertEquals(
            ResponsesStreamEvent.Failed("boom"),
            ResponsesStream.parseLine("""data: {"type":"response.failed","response":{"error":{"message":"boom"}}}"""),
        )
    }

    @Test
    fun ignoresNonDataAndUnknownLines() {
        assertNull(ResponsesStream.parseLine("event: response.output_text.delta"))
        assertNull(ResponsesStream.parseLine(""))
        assertNull(ResponsesStream.parseLine("data: [DONE]"))
        assertNull(ResponsesStream.parseLine("data: not json"))
        assertNull(ResponsesStream.parseLine("""data: {"type":"response.in_progress"}"""))
        assertNull(ResponsesStream.parseLine("""data: {"type":"response.output_text.delta","delta":""}"""))
    }
}
