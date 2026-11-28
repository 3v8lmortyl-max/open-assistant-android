package ai.openassistant.android.voice.model

import kotlinx.coroutines.flow.Flow

data class ChatMessage(val role: Role, val text: String) {
    enum class Role(val wireName: String) { User("user"), Assistant("assistant") }
}

/**
 * Streaming language-model boundary used by the conversation engine.
 *
 * Implementations must be cold and cancellable: collecting starts exactly one request and
 * cancelling the collector must abort the underlying network call.
 */
interface ConversationModel {
    /** Streams text deltas of the assistant reply to [messages] (oldest first). */
    fun streamReply(messages: List<ChatMessage>): Flow<String>

    /** Optional pre-fetch (e.g. model discovery) to cut first-turn latency. */
    suspend fun warmUp() {}
}

/** A model failure the engine can present to the user. */
class ConversationModelException(
    message: String,
    val kind: Kind,
    cause: Throwable? = null,
) : Exception(message, cause) {
    enum class Kind { AuthRequired, Network, Server }
}
