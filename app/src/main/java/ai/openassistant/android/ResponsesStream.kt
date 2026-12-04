package ai.openassistant.android

import org.json.JSONArray
import org.json.JSONObject

/** One message of a Responses API `input` array. [role] is "user" or "assistant". */
data class ResponseInputMessage(val role: String, val text: String)

/** An OpenAI HTTP failure, keeping the status so callers can tell auth from other errors. */
class ChatGptHttpException(val status: Int, detail: String) :
    IllegalStateException("OpenAI request failed (HTTP $status): $detail")

/** A failure reported inside the event stream (`error` / `response.failed`). */
class ChatGptStreamException(message: String) : IllegalStateException(message)

internal sealed interface ResponsesStreamEvent {
    data class TextDelta(val text: String) : ResponsesStreamEvent
    /** [model] is the model that actually served the request, from the response metadata. */
    data class Completed(val model: String? = null) : ResponsesStreamEvent
    data class Started(val model: String?) : ResponsesStreamEvent
    data class Failed(val message: String) : ResponsesStreamEvent
}

/**
 * Payload construction and server-sent-event parsing for streamed `POST /v1/responses`,
 * kept free of networking so it can be unit tested.
 */
internal object ResponsesStream {
    /** [reasoningEffort] ("low", …) is sent as `reasoning.effort`; null leaves it to the server default. */
    fun buildPayload(model: String, input: List<ResponseInputMessage>, instructions: String?, reasoningEffort: String? = null): String {
        require(input.isNotEmpty()) { "input must not be empty" }
        val messages = JSONArray()
        for (message in input) {
            require(message.role == "user" || message.role == "assistant") { "Unsupported role ${message.role}" }
            messages.put(JSONObject().put("role", message.role).put("content", message.text))
        }
        val payload = JSONObject()
            .put("model", model)
            .put("input", messages)
            .put("store", false)
            .put("stream", true)
        if (!instructions.isNullOrBlank()) payload.put("instructions", instructions)
        if (!reasoningEffort.isNullOrBlank()) payload.put("reasoning", JSONObject().put("effort", reasoningEffort))
        return payload.toString()
    }

    /** Parses one SSE line. Returns null for lines that carry nothing the client needs. */
    fun parseLine(line: String): ResponsesStreamEvent? {
        if (!line.startsWith("data:")) return null
        val data = line.removePrefix("data:").trim()
        if (data.isEmpty() || data == "[DONE]") return null
        val event = runCatching { JSONObject(data) }.getOrNull() ?: return null
        return when (event.optString("type")) {
            "response.output_text.delta" -> event.optString("delta").takeIf { it.isNotEmpty() }
                ?.let { ResponsesStreamEvent.TextDelta(it) }
            "response.created" -> ResponsesStreamEvent.Started(event.servedModel())
            "response.completed", "response.incomplete" -> ResponsesStreamEvent.Completed(event.servedModel())
            "response.failed" -> ResponsesStreamEvent.Failed(
                event.optJSONObject("response")?.optJSONObject("error")?.optString("message")
                    ?.takeIf { it.isNotBlank() } ?: "The response failed."
            )
            "error" -> ResponsesStreamEvent.Failed(
                event.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: event.optString("message").takeIf { it.isNotBlank() }
                    ?: "Responses API error."
            )
            else -> null
        }
    }

    private fun JSONObject.servedModel(): String? =
        optJSONObject("response")?.optString("model")?.takeIf { it.isNotBlank() }
}
