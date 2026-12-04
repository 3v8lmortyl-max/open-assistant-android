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
/** The two ChatGPT plan calls the model needs; a seam so the retry rules can be unit tested. */
interface PlanBackend {
    suspend fun listModelSlugs(): List<String>
    fun stream(model: String, input: List<ResponseInputMessage>, instructions: String?, reasoningEffort: String?, onServedModel: (String) -> Unit): Flow<String>
}

class ChatGptConversationModel(
    private val client: PlanBackend,
    private val instructions: String? = VOICE_INSTRUCTIONS,
    /** Sent as `reasoning.effort` ("low" answers sooner); dropped for good if the server rejects it. */
    private val reasoningEffort: String? = null,
    /** Use a smaller listed model ("…-mini") when there is one, for latency-bound work. */
    private val preferFastModel: Boolean = false,
) : ConversationModel {
    constructor(
        client: ChatGptPlanClient,
        instructions: String? = VOICE_INSTRUCTIONS,
        reasoningEffort: String? = null,
        preferFastModel: Boolean = false,
    ) : this(PlanClientBackend(client), instructions, reasoningEffort, preferFastModel)

    private val modelLock = Mutex()
    @Volatile private var modelSlug: String? = null
    @Volatile private var instructionsRejected = false
    @Volatile private var reasoningRejected = false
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
            while (true) {
                val sendInstructions = instructions != null && !instructionsRejected
                val sendReasoning = reasoningEffort != null && !reasoningRejected
                try {
                    client.stream(
                        slug, input, instructions.takeIf { sendInstructions }, reasoningEffort.takeIf { sendReasoning }, recordModel,
                    ).collect { emitted = true; emit(it) }
                    break
                } catch (e: ChatGptHttpException) {
                    // `instructions` and `reasoning` are part of the Responses API, but if this account's
                    // plan path or model rejects one, retry without it and remember the outcome.
                    if (e.status != 400 || emitted) throw e
                    val detail = e.message.orEmpty()
                    when {
                        sendReasoning && (detail.contains("reasoning", true) || detail.contains("effort", true)) -> reasoningRejected = true
                        sendInstructions && detail.contains("instructions", true) -> instructionsRejected = true
                        else -> throw e
                    }
                }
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
            modelSlug ?: (pickModel(client.listModelSlugs(), preferFastModel)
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
        /** The first listed model, or with [preferFast] the first "mini" one when the account lists one. */
        fun pickModel(slugs: List<String>, preferFast: Boolean): String? {
            if (preferFast) slugs.firstOrNull { FAST.containsMatchIn(it) }?.let { return it }
            return slugs.firstOrNull()
        }

        private val FAST = Regex("(?i)(?:^|[-_.])mini(?:$|[-_.])")

        const val VOICE_INSTRUCTIONS =
            "You are Open Assistant, a helpful voice assistant on the user's Android phone. " +
                "Your replies are read aloud by text-to-speech, so answer in natural spoken sentences. " +
                "Be concise: one to three short sentences unless the user asks for more detail. " +
                "Do not use markdown, lists, tables, code blocks, emoji, or URLs unless the user explicitly asks."
    }
}

/** [PlanBackend] over the real [ChatGptPlanClient]: same OAuth credentials and request path. */
private class PlanClientBackend(private val client: ChatGptPlanClient) : PlanBackend {
    override suspend fun listModelSlugs(): List<String> = client.listModels().map { it.slug }
    override fun stream(model: String, input: List<ResponseInputMessage>, instructions: String?, reasoningEffort: String?, onServedModel: (String) -> Unit) =
        client.streamResponse(model, input, instructions, onServedModel, reasoningEffort)
}
