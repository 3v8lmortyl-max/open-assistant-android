package ai.openassistant.android.voice.engine

import ai.openassistant.android.voice.model.ChatMessage

/**
 * Builds the context window sent with each request.
 *
 * Requests use `store:false`, so the server keeps no conversation state: every request must
 * carry the prior turns. To bound latency and token usage the window is limited by turn
 * count and by total characters, always dropping the oldest turns first.
 */
class ConversationContextWindow(
    private val maxTurns: Int = 12,
    private val maxChars: Int = 12_000,
) {
    init {
        require(maxTurns >= 0) { "maxTurns must be >= 0" }
        require(maxChars > 0) { "maxChars must be > 0" }
    }

    fun buildRequest(turns: List<ChatTurn>, newUserText: String): List<ChatMessage> {
        val selected = ArrayDeque<ChatTurn>()
        var budget = maxChars - newUserText.length
        for (turn in turns.asReversed()) {
            if (selected.size >= maxTurns) break
            val cost = turn.user.length + turn.assistant.length
            if (cost > budget) break
            budget -= cost
            selected.addFirst(turn)
        }
        return buildList {
            for (turn in selected) {
                add(ChatMessage(ChatMessage.Role.User, turn.user))
                if (turn.assistant.isNotBlank()) {
                    add(ChatMessage(ChatMessage.Role.Assistant, turn.assistant))
                }
            }
            add(ChatMessage(ChatMessage.Role.User, newUserText))
        }
    }
}
