package ai.openassistant.android.voice.model

import ai.openassistant.android.ChatGptHttpException
import ai.openassistant.android.ChatGptPlanClient
import ai.openassistant.android.ChatGptStreamException
import ai.openassistant.android.ResponseInputMessage
import ai.openassistant.android.auth.AuthRequiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * [ConversationModel] backed by the existing [ChatGptPlanClient]: same OAuth credentials,
 * same plan-usage request path, no API key and no fallback to API billing.
 */
class ChatGptConversationModel(
    private val client: ChatGptPlanClient,
    private val instructions: String? = VOICE_INSTRUCTIONS,
) : ConversationModel {
    private val modelLock = Mutex()
    @Volatile private var modelSlug: String? = null
    @Volatile private var instructionsRejected = false
    private val _servedModel = MutableStateFlow<String?>(null)

    /** The model the server reported for the latest response — not the model's self-description. */
    val servedModel: StateFlow<String?> = _servedModel.asStateFlow()
    private val recordModel: (String) -> Unit = { _servedModel.value = it }

    override suspend fun warmUp() {
        runCatching { resolveModel() }
    }

    override fun streamReply(messages: List<ChatMessage>): Flow<String> = flow {
        val input = messages.map { ResponseInputMessage(it.role.wireName, it.text) }
        try {
            val slug = resolveModel()
            var emitted = false
            try {
                client.streamResponse(slug, input, instructions.takeUnless { instructionsRejected }, recordModel)
                    .collect { emitted = true; emit(it) }
            } catch (e: ChatGptHttpException) {
                // `instructions` is part of the Responses API, but if this account's plan path
                // rejects it, retry once without it and remember the outcome.
                if (e.status != 400 || emitted || instructionsRejected || instructions == null ||
                    e.message?.contains("instructions", ignoreCase = true) != true
                ) throw e
                instructionsRejected = true
                client.streamResponse(slug, input, null, recordModel).collect { emit(it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConversationModelException) {
            throw e
        } catch (e: Exception) {
            throw e.toModelException()
        }
    }

    private suspend fun resolveModel(): String {
        modelSlug?.let { return it }
        return modelLock.withLock {
            modelSlug ?: (client.listModels().firstOrNull()?.slug
                ?: throw ConversationModelException(
                    "No models are available for this ChatGPT account.",
                    ConversationModelException.Kind.Server,
                )).also { modelSlug = it }
        }
    }

    private fun Exception.toModelException(): ConversationModelException = when (this) {
        is ChatGptHttpException -> when (status) {
            401, 403 -> ConversationModelException(
                "Your ChatGPT session expired or plan access was revoked. Reconnect your account.",
                ConversationModelException.Kind.AuthRequired, this,
            )
            429 -> ConversationModelException(
                "ChatGPT plan usage limit reached. Try again later.",
                ConversationModelException.Kind.Server, this,
            )
            else -> ConversationModelException(message ?: "Request failed.", ConversationModelException.Kind.Server, this)
        }
        // Refresh could not renew the sign-in (expired, revoked, never connected).
        is AuthRequiredException -> ConversationModelException(
            if (message == AuthRequiredException.NOT_CONNECTED) "Connect your ChatGPT account first." else message ?: AuthRequiredException.SIGN_IN_AGAIN,
            ConversationModelException.Kind.AuthRequired, this,
        )
        is ChatGptStreamException -> ConversationModelException(message ?: "The response failed.", ConversationModelException.Kind.Server, this)
        is IOException -> ConversationModelException("Network error. Check your connection and try again.", ConversationModelException.Kind.Network, this)
        else -> if (message == "Connect ChatGPT first.") {
            ConversationModelException("Connect your ChatGPT account first.", ConversationModelException.Kind.AuthRequired, this)
        } else {
            ConversationModelException(message ?: "The assistant could not answer.", ConversationModelException.Kind.Server, this)
        }
    }

    companion object {
        const val VOICE_INSTRUCTIONS =
            "You are Open Assistant, a helpful voice assistant on the user's Android phone. " +
                "Your replies are read aloud by text-to-speech, so answer in natural spoken sentences. " +
                "Be concise: one to three short sentences unless the user asks for more detail. " +
                "Do not use markdown, lists, tables, code blocks, emoji, or URLs unless the user explicitly asks."
    }
}
